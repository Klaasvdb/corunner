package nl.corunner.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.BatchingMode
import androidx.health.services.client.data.DataTypeAvailability
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseEndReason
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseState
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.LocationAvailability
import androidx.health.services.client.data.WarmUpConfig
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nl.corunner.MainActivity
import nl.corunner.R
import nl.corunner.data.AppSettings
import nl.corunner.data.EventLog
import nl.corunner.data.SettingsRepository
import nl.corunner.data.WorkoutHistory
import nl.corunner.link.RunLink
import nl.corunner.shared.Format
import nl.corunner.shared.HeartRateZones
import nl.corunner.shared.IntervalPlan
import nl.corunner.shared.PhasePosition
import nl.corunner.shared.PhaseType
import nl.corunner.shared.RouteGeometry
import nl.corunner.shared.SensorWatch
import nl.corunner.shared.Split
import nl.corunner.data.PlanCopy
import nl.corunner.plan.Session
import nl.corunner.shared.Totals
import nl.corunner.shared.WorkoutSummary
import nl.corunner.workout.GpsStatus
import nl.corunner.workout.Haptics
import nl.corunner.workout.Lap
import nl.corunner.workout.Metronome
import nl.corunner.workout.SessionStatus
import nl.corunner.workout.Voice
import nl.corunner.workout.WorkoutSession
import nl.corunner.workout.WorkoutState
import kotlin.math.roundToInt

/**
 * Voert de training uit, ook met het scherm uit. Health Services levert de metingen; vier keer per seconde
 * bepaalt [tick] het interval, de hartslagzone, de kilometerrondes en de metronoom.
 */
class WorkoutService : LifecycleService() {
    private lateinit var client: ExerciseClient
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var history: WorkoutHistory
    private lateinit var haptics: Haptics
    private lateinit var voice: Voice
    private lateinit var metronome: Metronome
    private lateinit var log: EventLog

    private var settings = AppSettings()
    private var plan: IntervalPlan? = null
    private var planned: Session? = null
    private var reached = false
    private var warmHrMs = 0L
    private var supportedTypes: Set<DataType<*, *>> = emptySet()
    private var supportsAutoPause = false
    private var batching: Set<BatchingMode> = emptySet()

    private var prepareJob: Job? = null
    private var tickerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var cancelJob: Job? = null
    private var ended = false

    // Bewaking van de metingen: [base] zijn de afgesloten delen, [part] is wat Health Services nu telt.
    private val watch = SensorWatch()
    private var rescueJob: Job? = null
    private var restarting = false
    private var base = Totals()
    private var part = Totals()
    private var bridgeFrom: DoubleArray? = null
    private var bridgeFromMs = 0L

    /** Telt de trainingen, zodat het afsluiten van de vorige een nieuwe niet stopt. */
    private var session = 0

    private var startEpochMs = 0L
    private var lastTickActiveMs = 0L
    private var lastPhaseIndex = -1
    private var lastCountdown = -1
    private var lastHrAlertMs = 0L
    private var lastAutoKm = 0
    private var lapStartActiveMs = 0L
    private var lapStartDistance = 0.0
    private var lapHrSum = 0L
    private var lapHrCount = 0
    private var smoothedPace: Double? = null
    private val splits = mutableListOf<Split>()
    private val zoneMs = LongArray(5)
    private val route = mutableListOf<DoubleArray>()

    private val state: WorkoutState get() = WorkoutSession.state.value

    override fun onCreate() {
        super.onCreate()
        client = HealthServices.getClient(this).exerciseClient
        settingsRepo = SettingsRepository(applicationContext)
        history = WorkoutHistory(this)
        haptics = Haptics(this)
        voice = Voice(this)
        metronome = Metronome(this, haptics)
        log = EventLog(this)
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        metronome.release()
        voice.release()
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_PREPARE -> {
                startInForeground()
                val intervals = intent.getBooleanExtra(EXTRA_INTERVALS, false)
                val session = intent.getStringExtra(EXTRA_SESSION)
                resetSession()
                prepareJob = lifecycleScope.launch {
                    cancelJob?.join()
                    prepare(intervals, session)
                }
            }
            ACTION_START -> lifecycleScope.launch {
                prepareJob?.join()
                start()
            }
            ACTION_PAUSE -> attempt("Pauzeren") { client.pauseExerciseAsync().await() }
            ACTION_RESUME -> attempt("Hervatten") { client.resumeExerciseAsync().await() }
            ACTION_END -> lifecycleScope.launch { endExercise() }
            ACTION_CANCEL -> cancelJob = lifecycleScope.launch { cancel() }
            ACTION_LAP -> recordLap(auto = false)
            ACTION_TOGGLE_METRONOME -> {
                WorkoutSession.update { it.copy(metronomeOn = !it.metronomeOn) }
                updateMetronome()
            }
            ACTION_SET_BPM -> {
                val bpm = intent.getIntExtra(EXTRA_BPM, metronome.bpm).coerceIn(Metronome.MIN_BPM, Metronome.MAX_BPM)
                metronome.bpm = bpm
                WorkoutSession.update { it.copy(bpm = bpm) }
                lifecycleScope.launch { settingsRepo.update { it.copy(bpm = bpm) } }
            }
        }
        return START_NOT_STICKY
    }

    // --- Voorbereiden, starten, stoppen -----------------------------------------------------------------------

    private fun resetSession() {
        session++
        tickerJob?.cancel()
        rescueJob?.cancel()
        restarting = false
        base = Totals()
        part = Totals()
        bridgeFrom = null
        ended = false
        planned = null
        reached = false
        warmHrMs = 0
        startEpochMs = 0
        lastTickActiveMs = 0
        lastPhaseIndex = -1
        lastCountdown = -1
        lastHrAlertMs = 0
        lastAutoKm = 0
        lapStartActiveMs = 0
        lapStartDistance = 0.0
        lapHrSum = 0
        lapHrCount = 0
        smoothedPace = null
        splits.clear()
        zoneMs.fill(0)
        route.clear()
    }

    private suspend fun prepare(own: Boolean, session: String?) {
        settings = settingsRepo.current()
        planned = session?.let { id -> PlanCopy.load(applicationContext)?.sessions?.firstOrNull { it.id == id } }
        val steps = planned?.phases.orEmpty()
        plan = if (steps.isNotEmpty()) IntervalPlan(steps, steps.count { it.type == PhaseType.RUN }) else if (own && planned == null) settings.intervalPlan else null
        val intervals = plan != null
        voice.enabled = settings.voiceCues
        metronome.bpm = settings.bpm
        metronome.output = settings.metronomeOutput
        WorkoutSession.update {
            it.copy(
                status = SessionStatus.PREPARING,
                intervals = intervals,
                planned = planned,
                rounds = plan?.repeats ?: 0,
                gps = if (hasLocation()) GpsStatus.SEARCHING else GpsStatus.OFF,
                metronomeOn = settings.metronomeEnabled,
                bpm = settings.bpm,
            )
        }
        try {
            val running = client.getCapabilitiesAsync().await().getExerciseTypeCapabilities(ExerciseType.RUNNING)
            supportedTypes = running.supportedDataTypes
            supportsAutoPause = running.supportsAutoPauseAndResume
            batching = client.getCapabilitiesAsync().await().supportedBatchingModeOverrides
            client.setUpdateCallback(callback)
            if (client.getCurrentExerciseInfoAsync().await().exerciseTrackedStatus == ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS) {
                WorkoutSession.update { it.copy(error = "Andere app traint al; die stopt bij start") }
            }
            // Hartslag en gps alvast laten zoeken voor je op start drukt.
            val warmUp = buildSet {
                if (hasHeartRate() && DataType.HEART_RATE_BPM in supportedTypes) add(DataType.HEART_RATE_BPM)
                if (hasLocation() && DataType.LOCATION in supportedTypes) add(DataType.LOCATION)
            }
            if (warmUp.isNotEmpty()) client.prepareExerciseAsync(WarmUpConfig(ExerciseType.RUNNING, warmUp)).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Voorbereiden mislukt", e)
            WorkoutSession.update { it.copy(error = "Sensoren niet beschikbaar: ${e.message}") }
        }
    }

    private fun exerciseConfig(): ExerciseConfig {
        val types = WORKOUT_TYPES.filter {
            it in supportedTypes &&
                (it !in HEART_RATE_TYPES || hasHeartRate()) &&
                (it != DataType.LOCATION || hasLocation())
        }.toSet()
        return ExerciseConfig.builder(ExerciseType.RUNNING)
            .setDataTypes(types)
            .setIsAutoPauseAndResumeEnabled(settings.autoPause && supportsAutoPause)
            .setIsGpsEnabled(DataType.LOCATION in types)
            // Ook met het scherm uit om de 5 seconden: de coach en het hartslagalarm hebben verse cijfers nodig.
            .setBatchingModeOverrides(batching.filter { it == BatchingMode.HEART_RATE_5_SECONDS }.toSet())
            .build()
    }

    private suspend fun start() {
        try {
            client.startExerciseAsync(exerciseConfig()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Starten mislukt", e)
            log.add("Starten mislukt: $e")
            WorkoutSession.update { it.copy(error = "Starten mislukt: ${e.message}") }
            return
        }
        log.add("Start, versie ${packageManager.getPackageInfo(packageName, 0).versionName}, pakketten $batching")
        watch.start(SystemClock.elapsedRealtime())
        startEpochMs = System.currentTimeMillis()
        WorkoutSession.update { it.copy(error = null) }
        acquireWakeLock()
        tickerJob?.cancel()
        tickerJob = lifecycleScope.launch {
            while (isActive) {
                tick()
                delay(250)
            }
        }
        if (plan == null) voice.say(planned?.let { "${it.kind.label} gestart. ${spokenKm(it.distanceM)}" } ?: "Training gestart")
    }

    private suspend fun endExercise() {
        if (startEpochMs == 0L) return cancel()
        if (state.status == SessionStatus.ENDING) return
        val mine = session
        WorkoutSession.update { it.copy(activeMsAtCheckpoint = it.activeMs(), status = SessionStatus.ENDING) }
        rescueJob?.cancel()
        restarting = false
        log.add("Stop gevraagd, laatste meting ${watch.silentMs(SystemClock.elapsedRealtime()) / 1000} s geleden")
        // Health Services stuurt hierna nog een laatste meting; die rondt de training af. Blijft die uit, dan bewaren we
        // wat er is, zodat een training nooit in het afsluiten blijft hangen.
        val ok = withTimeoutOrNull(END_TIMEOUT_MS) { quietly { client.endExerciseAsync().await() } } == true
        if (ok) delay(END_TIMEOUT_MS)
        if (mine == session) finishWorkout(null)
    }

    private suspend fun cancel() {
        val mine = session
        prepareJob?.cancel()
        rescueJob?.cancel()
        ended = true
        withTimeoutOrNull(END_TIMEOUT_MS) {
            quietly { client.endExerciseAsync().await() }
            quietly { client.clearUpdateCallbackAsync(callback).await() }
        }
        if (mine == session) WorkoutSession.reset()
        shutdown(mine)
    }

    private fun finishWorkout(reason: String?) {
        if (ended) return
        ended = true
        val mine = session
        tickerJob?.cancel()
        rescueJob?.cancel()
        metronome.stop()
        val s = state
        val summary = WorkoutSummary(
            startEpochMs = startEpochMs,
            intervals = plan != null,
            activeMs = s.activeMs(),
            distanceM = s.distanceM,
            calories = s.calories,
            avgHr = s.avgHr,
            maxHr = s.maxHrSeen,
            avgCadence = s.avgCadence,
            steps = s.steps,
            elevationGainM = s.elevationGainM,
            splits = splits.toList(),
            zoneMs = zoneMs.toList(),
            route = route.toList(),
            sessionId = planned?.id,
        )
        WorkoutSession.update { it.copy(status = SessionStatus.ENDED, summary = summary, error = reason) }
        log.add("Klaar: ${s.distanceM.roundToInt()} m, ${s.steps} stappen, ${summary.activeMs / 1000} s${reason?.let { ", $it" }.orEmpty()}")
        haptics.done()
        if (summary.activeMs > 0) {
            voice.say("Training klaar. ${Format.km(s.distanceM)} kilometer in ${Format.spokenDuration(summary.activeMs)}")
        }
        lifecycleScope.launch {
            if (summary.activeMs > MIN_SAVED_MS) {
                try {
                    history.add(summary)
                    // Staat klaar tot de gsm in de buurt is; het afsluiten wacht er niet op.
                    launch { quietly { RunLink.send(applicationContext, summary) } }
                } catch (e: java.io.IOException) {
                    Log.e(TAG, "Bewaren mislukt", e)
                    WorkoutSession.update { it.copy(error = "Training bewaren mislukt") }
                }
            }
            if (mine == session) withTimeoutOrNull(END_TIMEOUT_MS) { quietly { client.clearUpdateCallbackAsync(callback).await() } }
            delay(6000) // de stem laten uitspreken
            shutdown(mine)
        }
    }

    private fun shutdown(mine: Int) {
        if (mine != session) return
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // --- Metingen ---------------------------------------------------------------------------------------------

    private val callback = object : ExerciseUpdateCallback {
        override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
            if (ended) return
            val info = update.exerciseStateInfo
            heard(update)
            // Bij een herstart hoort dit nog bij het vorige deel: wel meetellen, niet afsluiten.
            if (restarting) return applyMetrics(update)
            if (info.state.isEnded) {
                log.add("Health Services stopte de training: ${info.endReason}")
                applyMetrics(update)
                finishWorkout(
                    when (info.endReason) {
                        ExerciseEndReason.USER_END -> null
                        ExerciseEndReason.AUTO_END_PERMISSION_LOST -> "Gestopt: toestemming ingetrokken"
                        ExerciseEndReason.AUTO_END_SUPERSEDED -> "Gestopt: een andere app startte een training"
                        else -> "Training automatisch beëindigd"
                    },
                )
                return
            }
            val before = state.status
            val now = when {
                info.state == ExerciseState.ACTIVE -> SessionStatus.ACTIVE
                info.state.isPaused -> SessionStatus.PAUSED
                info.state == ExerciseState.PREPARING -> SessionStatus.PREPARING
                info.state == ExerciseState.ENDING -> SessionStatus.ENDING
                else -> before
            }
            // Wie op stop drukte, blijft aan het afsluiten.
            if (before == SessionStatus.ENDING) return applyMetrics(update)
            WorkoutSession.update { it.copy(status = now) }
            applyMetrics(update)
            if (before == SessionStatus.ACTIVE && now == SessionStatus.PAUSED) voice.say("Gepauzeerd")
            if (before == SessionStatus.PAUSED && now == SessionStatus.ACTIVE) voice.say("Hervat")
            if (before != now) updateMetronome()
        }

        override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) {
            if (availability is LocationAvailability) {
                val gps = when (availability) {
                    LocationAvailability.ACQUIRED_TETHERED, LocationAvailability.ACQUIRED_UNTETHERED -> GpsStatus.OK
                    LocationAvailability.ACQUIRING -> GpsStatus.SEARCHING
                    LocationAvailability.NO_GNSS -> GpsStatus.NONE
                    LocationAvailability.UNAVAILABLE -> GpsStatus.OFF
                    else -> GpsStatus.UNKNOWN
                }
                WorkoutSession.update { it.copy(gps = gps) }
            } else if (dataType == DataType.HEART_RATE_BPM && availability is DataTypeAvailability) {
                WorkoutSession.update { it.copy(hrAvailable = availability == DataTypeAvailability.AVAILABLE) }
            }
        }

        override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

        override fun onRegistered() = Unit

        override fun onRegistrationFailed(throwable: Throwable) {
            Log.e(TAG, "Callback registratie mislukt", throwable)
            log.add("Aanmelden mislukt: $throwable")
            WorkoutSession.update { it.copy(error = "Sensoren niet beschikbaar") }
        }
    }

    private fun applyMetrics(update: ExerciseUpdate) {
        val m = update.latestMetrics
        val hr = m.getData(DataType.HEART_RATE_BPM).lastOrNull()?.value?.roundToInt()?.takeIf { it > 0 }
        val hrStats = m.getData(DataType.HEART_RATE_BPM_STATS)
        val speed = m.getData(DataType.SPEED).lastOrNull()?.value
        val cadenceStats = m.getData(DataType.STEPS_PER_MINUTE_STATS)

        m.getData(DataType.LOCATION).forEach {
            val point = doubleArrayOf(it.value.latitude, it.value.longitude)
            if (!restarting) bridge(point)
            route.add(point)
        }
        if (speed != null) {
            // Onder 0,6 m/s sta je zo goed als stil: geen tempo tonen. Anders gladstrijken.
            smoothedPace = if (speed <= 0.6) null else (1000 / speed).let { new -> smoothedPace?.let { it * 0.7 + new * 0.3 } ?: new }
        }
        if (hr != null && state.status == SessionStatus.ACTIVE) {
            lapHrSum += hr
            lapHrCount++
        }
        val checkpoint = update.activeDurationCheckpoint
        part = Totals(
            activeMs = checkpoint?.activeDuration?.toMillis() ?: part.activeMs,
            distanceM = m.getData(DataType.DISTANCE_TOTAL)?.total ?: part.distanceM,
            steps = m.getData(DataType.STEPS_TOTAL)?.total ?: part.steps,
            calories = m.getData(DataType.CALORIES_TOTAL)?.total ?: part.calories,
            elevationGainM = m.getData(DataType.ELEVATION_GAIN_TOTAL)?.total ?: part.elevationGainM,
            avgHr = hrStats?.average?.roundToInt() ?: part.avgHr,
            maxHr = hrStats?.max?.roundToInt() ?: part.maxHr,
            avgCadence = cadenceStats?.average?.toInt() ?: part.avgCadence,
        )
        val all = base + part
        WorkoutSession.update {
            val clock = checkpoint != null && !restarting
            it.copy(
                activeMsAtCheckpoint = if (clock) all.activeMs else it.activeMsAtCheckpoint,
                checkpointWallMs = if (clock) checkpoint.time.toEpochMilli() else it.checkpointWallMs,
                heartRate = hr ?: it.heartRate,
                avgHr = all.avgHr,
                maxHrSeen = all.maxHr,
                distanceM = all.distanceM,
                currentPaceSecPerKm = if (speed != null) smoothedPace else it.currentPaceSecPerKm,
                cadence = m.getData(DataType.STEPS_PER_MINUTE).lastOrNull()?.value?.toInt() ?: it.cadence,
                avgCadence = all.avgCadence,
                steps = all.steps,
                calories = all.calories,
                elevationGainM = all.elevationGainM,
                altitudeM = m.getData(DataType.ABSOLUTE_ELEVATION).lastOrNull()?.value ?: it.altitudeM,
            )
        }
    }

    // --- Bewaking -----------------------------------------------------------------------------------------------

    /** Enkel echte metingen tellen; een bericht zonder cijfers bewijst niet dat de sensoren werken. */
    private fun heard(update: ExerciseUpdate) {
        val m = update.latestMetrics
        if (m.sampleDataPoints.isEmpty() && m.intervalDataPoints.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        val silent = watch.silentMs(now)
        if (silent > 15_000 && state.status == SessionStatus.ACTIVE) log.add("Weer metingen na ${silent / 1000} s")
        watch.heard(now)
        if (state.error == NO_DATA) WorkoutSession.update { it.copy(error = null) }
    }

    /** De metingen vielen op dit horloge al eens stil terwijl de klok doorliep (0.1). Dat mag geen training meer kosten. */
    private fun guard() {
        val now = SystemClock.elapsedRealtime()
        if (state.status != SessionStatus.ACTIVE) return watch.rest(now)
        if (rescueJob?.isActive == true || startEpochMs == 0L) return
        val action = watch.check(now) ?: return
        val screen = if (getSystemService(PowerManager::class.java).isInteractive) "aan" else "uit"
        log.add("Geen metingen, stap $action, scherm $screen")
        if (action != SensorWatch.Action.FLUSH) WorkoutSession.update { it.copy(error = NO_DATA) }
        rescueJob = lifecycleScope.launch {
            // Health Services kan zelf vastzitten: nergens eindeloos op wachten.
            val done = withTimeoutOrNull(RESCUE_TIMEOUT_MS) {
                when (action) {
                    // Weigert Health Services, dan is de opname daar weg: niet langer wachten.
                    SensorWatch.Action.FLUSH -> if (!quietly { client.flushAsync().await() }) reregister()
                    SensorWatch.Action.REREGISTER -> reregister()
                    SensorWatch.Action.RESTART -> restart()
                }
            }
            if (done == null) log.add("Stap $action duurde te lang")
            restarting = false
        }
    }

    private suspend fun reregister() {
        quietly { client.clearUpdateCallbackAsync(callback).await() }
        client.setUpdateCallback(callback)
        var tracked = -1
        quietly { tracked = client.getCurrentExerciseInfoAsync().await().exerciseTrackedStatus }
        log.add("Opnieuw aangemeld, status $tracked")
        when (tracked) {
            ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS -> finishWorkout("Gestopt: een andere app startte een training")
            ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS -> {
                watch.restarted(SystemClock.elapsedRealtime())
                restart()
            }
            else -> quietly { client.flushAsync().await() }
        }
    }

    /** Sluit het lopende deel af en begint een nieuw. De klok, het schema en de totalen lopen gewoon door. */
    private suspend fun restart() {
        restarting = true
        val from = route.lastOrNull()
        withTimeoutOrNull(RESTART_END_MS) {
            quietly { client.endExerciseAsync().await() }
            delay(1000) // de laatste meting van het vorige deel
        }
        client.setUpdateCallback(callback)
        val ok = quietly { client.startExerciseAsync(exerciseConfig()).await() }
        log.add(if (ok) "Nieuw deel begonnen" else "Nieuw deel beginnen mislukt")
        if (!ok) return
        val now = System.currentTimeMillis()
        base = (base + part).copy(activeMs = state.activeMs(now))
        part = Totals()
        bridgeFrom = route.lastOrNull() ?: from
        bridgeFromMs = SystemClock.elapsedRealtime() - watch.silentMs(SystemClock.elapsedRealtime())
        WorkoutSession.update { it.copy(activeMsAtCheckpoint = base.activeMs, checkpointWallMs = now) }
        restarting = false
    }

    /** Telt na een gat de rechte lijn mee tussen het laatste en het eerste nieuwe punt, als je dat gelopen kunt hebben. */
    private fun bridge(point: DoubleArray) {
        val from = bridgeFrom ?: return
        bridgeFrom = null
        val m = RouteGeometry.haversine(from, point)
        val sec = (SystemClock.elapsedRealtime() - bridgeFromMs) / 1000.0
        if (m > sec * MAX_RUN_SPEED) return
        base = base.copy(distanceM = base.distanceM + m)
        log.add("Gat overbrugd: ${m.roundToInt()} m")
    }

    // --- Vier keer per seconde --------------------------------------------------------------------------------

    private fun tick() {
        val s = state
        if (s.status == SessionStatus.ACTIVE) {
            val now = System.currentTimeMillis()
            val activeMs = s.activeMs(now)
            plan?.let { updateInterval(it, activeMs, s) }
            updateHeartRate(s, now, activeMs)
            planned?.let { guide(it, s, now, activeMs) }
            val km = (s.distanceM / 1000).toInt()
            if (km > lastAutoKm) {
                lastAutoKm = km
                if (settings.autoLapKm) recordLap(auto = true)
            }
        }
        updateMetronome()
        guard()
    }

    /** Een duurloop uit het schema: seint als de afstand erop zit, en als je hartslag een halve minuut te hoog blijft. */
    private fun guide(session: Session, s: WorkoutState, now: Long, activeMs: Long) {
        if (session.phases.isNotEmpty()) return
        if (!reached && s.distanceM >= session.distanceM) {
            reached = true
            haptics.done()
            voice.say("${spokenKm(session.distanceM)} gelopen. Goed gedaan!")
        }
        val high = session.hrHigh ?: return
        val hr = s.heartRate
        if (hr == null || hr <= high) warmHrMs = activeMs
        else if (activeMs - warmHrMs > SLOW_DOWN_MS && now - lastHrAlertMs > HR_ALERT_INTERVAL_MS) {
            lastHrAlertMs = now
            haptics.alert()
            voice.say("Rustiger. Hartslag $hr, blijf onder $high")
        }
    }

    private fun spokenKm(m: Int) = if (m % 1000 == 0) "${m / 1000} kilometer" else "${m / 1000} komma ${m % 1000 / 100} kilometer"

    private fun updateInterval(plan: IntervalPlan, activeMs: Long, s: WorkoutState) {
        val pos = plan.positionAt(activeMs / 1000.0)
        if (pos == null) {
            if (!s.intervalsFinished) {
                WorkoutSession.update { it.copy(interval = null, intervalsFinished = true) }
                haptics.done()
                voice.say("Intervaltraining klaar. Goed gedaan!")
            }
            return
        }
        if (pos.index != lastPhaseIndex) {
            onPhaseChange(pos, plan)
            lastPhaseIndex = pos.index
            lastCountdown = -1
        }
        if (settings.countdownBeeps && pos.remainingSec in 1..3 && pos.remainingSec != lastCountdown) {
            lastCountdown = pos.remainingSec
            voice.beep()
            haptics.countdown()
        }
        WorkoutSession.update { it.copy(interval = pos) }
    }

    private fun onPhaseChange(pos: PhasePosition, plan: IntervalPlan) {
        val phase = pos.phase
        if (phase.type == PhaseType.RUN) haptics.runStart() else haptics.walkStart()
        if (settings.countdownBeeps) voice.beep(long = true)
        val round = if (phase.type == PhaseType.RUN) ", ronde ${phase.round} van ${plan.repeats}" else ""
        val pace = phase.paceSec?.let { ". Tempo ${Format.spokenPace(it.toDouble())}" }.orEmpty()
        voice.say("${phase.type.label}$round. ${Format.spokenDuration(phase.durationSec * 1000L)}$pace")
    }

    private fun updateHeartRate(s: WorkoutState, now: Long, activeMs: Long) {
        val elapsed = (activeMs - lastTickActiveMs).coerceIn(0, 2000)
        lastTickActiveMs = activeMs
        val hr = s.heartRate ?: return
        val zone = HeartRateZones.zoneFor(hr, settings.maxHr)
        if (zone > 0) zoneMs[zone - 1] += elapsed
        if (settings.hrAlertEnabled && hr > settings.hrAlertBpm && now - lastHrAlertMs > HR_ALERT_INTERVAL_MS) {
            lastHrAlertMs = now
            haptics.alert()
            voice.say("Hartslag te hoog, $hr")
        }
    }

    private fun recordLap(auto: Boolean) {
        val s = state
        if (!s.isRunning) return
        val activeMs = s.activeMs()
        val durationMs = activeMs - lapStartActiveMs
        val distance = s.distanceM - lapStartDistance
        val avgHr = if (lapHrCount > 0) (lapHrSum / lapHrCount).toInt() else null
        val lap = Lap(s.laps.size + 1, durationMs, distance, auto)
        if (auto) splits.add(Split(lastAutoKm, durationMs, avgHr))
        else attempt("Ronde") { client.markLapAsync().await() }

        lapStartActiveMs = activeMs
        lapStartDistance = s.distanceM
        lapHrSum = 0
        lapHrCount = 0
        WorkoutSession.update { it.copy(laps = it.laps + lap) }
        haptics.lap()
        val name = if (auto) "Kilometer $lastAutoKm" else "Ronde ${lap.number}"
        val pace = if (distance > 50) ". Tempo ${Format.spokenPace(durationMs / distance)}" else ""
        val heart = avgHr?.let { ". Hartslag $it" }.orEmpty()
        voice.say(name + pace + heart)
    }

    /** De metronoom tikt alleen tijdens het lopen, tenzij hij ook bij het wandelen aan staat. */
    private fun updateMetronome() {
        val s = state
        val phase = s.interval?.phase?.type
        val phaseOk = phase == null || phase == PhaseType.RUN || settings.metronomeDuringWalk
        val on = s.metronomeOn && s.status == SessionStatus.ACTIVE && phaseOk
        if (on && !metronome.isRunning) metronome.start(lifecycleScope)
        if (!on && metronome.isRunning) metronome.stop()
    }

    // --- Hulpjes ----------------------------------------------------------------------------------------------

    private suspend fun quietly(block: suspend () -> Unit): Boolean {
        try {
            block()
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Health Services", e)
            log.add("Health Services: $e")
            return false
        }
    }

    private fun attempt(what: String, block: suspend () -> Unit) {
        lifecycleScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "$what mislukt", e)
            }
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasLocation() = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun hasHeartRate() = granted(heartRatePermission)

    private fun acquireWakeLock() {
        releaseWakeLock()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Corunner:workout")
            .apply { acquire(6 * 60 * 60_000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun startInForeground() {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL_ID, "Training", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_run)
            .setContentTitle("Corunner")
            .setContentText("Training bezig")
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
        OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, notification)
            .setStaticIcon(R.drawable.ic_run)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate("Training bezig").build())
            .build()
            .apply(applicationContext)
        var type = 0
        if (Build.VERSION.SDK_INT >= 34 && (granted(Manifest.permission.ACTIVITY_RECOGNITION) || hasHeartRate())) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        }
        if (hasLocation()) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification.build(), type)
    }

    companion object {
        private const val TAG = "WorkoutService"
        private const val CHANNEL_ID = "workout"
        private const val NOTIFICATION_ID = 1
        private const val MIN_SAVED_MS = 30_000L
        private const val END_TIMEOUT_MS = 6000L
        private const val RESCUE_TIMEOUT_MS = 20_000L
        private const val RESTART_END_MS = 6000L
        private const val MAX_RUN_SPEED = 7.0
        private const val NO_DATA = "Geen metingen, ik herstel…"
        private const val HR_ALERT_INTERVAL_MS = 30_000L
        private const val SLOW_DOWN_MS = 30_000L

        private const val ACTION_PREPARE = "nl.corunner.PREPARE"
        private const val ACTION_START = "nl.corunner.START"
        private const val ACTION_PAUSE = "nl.corunner.PAUSE"
        private const val ACTION_RESUME = "nl.corunner.RESUME"
        private const val ACTION_END = "nl.corunner.END"
        private const val ACTION_CANCEL = "nl.corunner.CANCEL"
        private const val ACTION_LAP = "nl.corunner.LAP"
        private const val ACTION_TOGGLE_METRONOME = "nl.corunner.TOGGLE_METRONOME"
        private const val ACTION_SET_BPM = "nl.corunner.SET_BPM"
        private const val EXTRA_INTERVALS = "intervals"
        private const val EXTRA_SESSION = "sessie"
        private const val EXTRA_BPM = "bpm"

        private val HEART_RATE_TYPES: Set<DataType<*, *>> = setOf(DataType.HEART_RATE_BPM, DataType.HEART_RATE_BPM_STATS)
        private val WORKOUT_TYPES: List<DataType<*, *>> = listOf(
            DataType.HEART_RATE_BPM, DataType.HEART_RATE_BPM_STATS, DataType.DISTANCE_TOTAL, DataType.SPEED,
            DataType.STEPS_PER_MINUTE, DataType.STEPS_PER_MINUTE_STATS, DataType.STEPS_TOTAL, DataType.CALORIES_TOTAL,
            DataType.ELEVATION_GAIN_TOTAL, DataType.ABSOLUTE_ELEVATION, DataType.LOCATION,
        )

        val heartRatePermission: String =
            if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS

        fun prepare(context: Context, intervals: Boolean, session: String? = null) {
            WorkoutSession.reset()
            ContextCompat.startForegroundService(context, intent(context, ACTION_PREPARE).putExtra(EXTRA_INTERVALS, intervals).putExtra(EXTRA_SESSION, session))
        }

        fun start(context: Context) = send(context, ACTION_START)
        fun pause(context: Context) = send(context, ACTION_PAUSE)
        fun resume(context: Context) = send(context, ACTION_RESUME)
        fun end(context: Context) = send(context, ACTION_END)
        fun cancel(context: Context) = send(context, ACTION_CANCEL)
        fun lap(context: Context) = send(context, ACTION_LAP)
        fun toggleMetronome(context: Context) = send(context, ACTION_TOGGLE_METRONOME)

        fun setBpm(context: Context, bpm: Int) {
            context.startService(intent(context, ACTION_SET_BPM).putExtra(EXTRA_BPM, bpm))
        }

        private fun intent(context: Context, action: String) = Intent(context, WorkoutService::class.java).setAction(action)

        private fun send(context: Context, action: String) {
            context.startService(intent(context, action))
        }
    }
}
