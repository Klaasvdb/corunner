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
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.BatchingMode
import androidx.health.services.client.data.DataTypeAvailability
import androidx.health.services.client.data.DeltaDataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseEndReason
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseState
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.LocationAccuracy
import androidx.health.services.client.data.LocationAvailability
import androidx.health.services.client.data.SampleDataPoint
import androidx.health.services.client.data.WarmUpConfig
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import app.haaik.core.CueType
import app.haaik.core.NavState
import app.haaik.core.RouteFollower
import app.haaik.core.WakePlanner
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
import nl.corunner.shared.Measure
import nl.corunner.shared.PhasePosition
import nl.corunner.shared.PhaseType
import nl.corunner.shared.RouteGeometry
import nl.corunner.shared.SensorWatch
import nl.corunner.shared.Split
import nl.corunner.shared.StepRate
import nl.corunner.corunner
import nl.corunner.data.PlanCopy
import nl.corunner.plan.Alerts
import nl.corunner.plan.Session
import nl.corunner.shared.Pacer
import nl.corunner.shared.arrow
import nl.corunner.shared.course
import nl.corunner.shared.isLeft
import nl.corunner.tile.TodayTile
import nl.corunner.workout.Alert
import nl.corunner.workout.AlertKind
import nl.corunner.shared.Totals
import nl.corunner.shared.TrackLog
import nl.corunner.shared.WorkoutSummary
import nl.corunner.workout.GpsStatus
import nl.corunner.workout.Haptics
import nl.corunner.workout.Lap
import nl.corunner.workout.Metronome
import nl.corunner.workout.RunSensors
import nl.corunner.workout.SessionStatus
import nl.corunner.workout.Voice
import nl.corunner.workout.WorkoutSession
import nl.corunner.workout.WorkoutState
import java.time.Duration
import kotlin.math.round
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
    private lateinit var sensors: RunSensors

    private var settings = AppSettings()
    private var plan: IntervalPlan? = null
    private var planned: Session? = null
    private var reached = false
    private var warmHrMs = 0L
    private var supportedTypes: Set<DataType<*, *>> = emptySet()
    private var supportsAutoPause = false
    private var batching: Set<BatchingMode> = emptySet()
    private var extras = true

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

    // Het verloop. [startBootMs] is de start op de klok die ook in de metingen staat.
    private val track = TrackLog()
    private val stepRate = StepRate()
    private var startBootMs = 0L
    private var lastBalanceMs = 0L
    private var lastFormMs = 0L
    private var lastHrMs = 0L

    /** Hoogte boven zee bij de start; de luchtdruk geeft enkel het verschil daarmee. */
    private var baseHeight: Double? = null
    private var vo2: Double? = null

    // De gekozen lus, en wat er al gemeld is.
    private var alerts = Alerts()
    private var follower: RouteFollower? = null
    private var lastCueAt = -1.0
    private var wasOff = false
    private val pacer = Pacer()
    private var lastFixMs = 0L
    private var lastFlushMs = 0L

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
        sensors = RunSensors(this)
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        metronome.release()
        sensors.stop()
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
                val loop = intent.getStringExtra(EXTRA_ROUTE)
                resetSession()
                prepareJob = lifecycleScope.launch {
                    cancelJob?.join()
                    prepare(intervals, session, loop)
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
        extras = true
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
        track.clear()
        stepRate.clear()
        sensors.reset()
        lastFormMs = 0
        baseHeight = null
        lastHrMs = 0
        startBootMs = 0
        lastBalanceMs = 0
        vo2 = null
        follower = null
        lastCueAt = -1.0
        wasOff = false
        pacer.reset()
        lastFixMs = 0
        lastFlushMs = 0
    }

    private suspend fun prepare(own: Boolean, session: String?, loop: String?) {
        settings = settingsRepo.current()
        alerts = PlanCopy.alerts(applicationContext)
        val way = corunner.routes.get(loop)
        follower = way?.let { RouteFollower(it) }
        // De kaart kwam mee van de gsm; daaruit weten we aan welke splitsingen een bocht telt.
        follower?.let { f -> lifecycleScope.launch { quietly { f.cues = corunner.maps.cues(f.route, false).first } } }
        planned = session?.let { id -> PlanCopy.load(applicationContext)?.sessions?.firstOrNull { it.id == id } }
        val steps = planned?.phases.orEmpty()
        plan = if (steps.isNotEmpty()) IntervalPlan(steps, steps.count { it.type == PhaseType.RUN }) else if (own && planned == null) settings.intervalPlan else null
        val intervals = plan != null
        voice.enabled = alerts.voice
        metronome.bpm = settings.bpm
        metronome.output = settings.metronomeOutput
        WorkoutSession.update {
            it.copy(
                status = SessionStatus.PREPARING,
                intervals = intervals,
                planned = planned,
                rounds = plan?.repeats ?: 0,
                route = way,
                nav = follower?.state,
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

    private fun exerciseConfig(extra: Boolean = true): ExerciseConfig {
        val types = (if (extra) WORKOUT_TYPES + FORM_TYPES else WORKOUT_TYPES).filter {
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
        // Voor het starten zelf: de eerste metingen kunnen binnen zijn voor de start bevestigd is.
        startBootMs = SystemClock.elapsedRealtime()
        try {
            // Wil het horloge een van de extra metingen toch niet geven, dan mag dat je training niet kosten.
            if (!quietly { client.startExerciseAsync(exerciseConfig()).await() }) {
                log.add("Opnieuw zonder extra metingen")
                extras = false
                client.startExerciseAsync(exerciseConfig(false)).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Starten mislukt", e)
            log.add("Starten mislukt: $e")
            WorkoutSession.update { it.copy(error = "Starten mislukt: ${e.message}") }
            return
        }
        log.add("Start, versie ${packageManager.getPackageInfo(packageName, 0).versionName}, pakketten $batching")
        log.add("Sensoren: ${sensors.names()}")
        log.add("Extra metingen: ${FORM_TYPES.filter { it in supportedTypes }.joinToString { it.name }.ifEmpty { "geen" }}; eigen aan dit horloge: ${supportedTypes.filter { it.name.startsWith("health_services.device_private") }.joinToString { it.name }.ifEmpty { "geen" }}")
        watch.start(SystemClock.elapsedRealtime())
        startEpochMs = System.currentTimeMillis()
        lastBalanceMs = SystemClock.elapsedRealtime()
        WorkoutSession.update { it.copy(error = null) }
        acquireWakeLock()
        tickerJob?.cancel()
        tickerJob = lifecycleScope.launch {
            while (isActive) {
                tick()
                delay(250)
            }
        }
        if (plan == null) voice.say(planned?.let { if (it.timed) "${it.minutes} minuten rustig lopen" else "${it.kind.label} gestart. ${spokenKm(it.distanceM)}" } ?: "Training gestart")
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
        sensors.stop()
        val s = state
        val summary = WorkoutSummary(
            startEpochMs = startEpochMs,
            intervals = plan != null,
            activeMs = s.activeMs(),
            distanceM = s.distanceM,
            calories = s.calories,
            avgHr = s.avgHr,
            maxHr = s.maxHrSeen,
            avgCadence = WorkoutSummary.perMinute(s.steps, s.activeMs()),
            steps = s.steps,
            elevationGainM = if (sensors.air.height != null) round(sensors.air.up) else s.elevationGainM,
            splits = splits.toList(),
            zoneMs = zoneMs.toList(),
            route = route.toList(),
            sessionId = planned?.takeIf { it.counts(s.activeMs(), s.distanceM) }?.id,
            contactMs = track.mean(Measure.CONTACT)?.let { round(it) },
            bounceCm = track.mean(Measure.BOUNCE)?.let { round(it * 10) / 10 },
            imbalance = sensors.steps.percent()?.let { round(it * 10) / 10 },
            armDeg = sensors.arm.degrees()?.let { round(it) },
            landingG = sensors.steps.landing()?.let { round(it * 100) / 100 },
            rhythm = sensors.steps.rhythm()?.let { round(it * 10) / 10 },
            descentM = sensors.air.height?.let { round(sensors.air.down) },
            vo2 = vo2?.let { round(it * 10) / 10 },
            track = track.build(),
        )
        WorkoutSession.update { it.copy(status = SessionStatus.ENDED, summary = summary, error = reason, alert = null) }
        PlanCopy.pick.value = null
        log.add("Klaar: ${s.distanceM.roundToInt()} m, ${s.steps} stappen, ${summary.activeMs / 1000} s${reason?.let { ", $it" }.orEmpty()}")
        haptics.done()
        if (summary.activeMs > 0) {
            voice.say("Training klaar. ${Format.km(s.distanceM)} kilometer in ${Format.spokenDuration(summary.activeMs)}")
        }
        val endedAt = SystemClock.elapsedRealtime()
        // Een oude waarde zou je herstel vervalsen.
        val endHr = s.heartRate?.takeIf { endedAt - lastHrMs < 15_000 }
        lifecycleScope.launch {
            if (summary.activeMs > MIN_SAVED_MS) {
                try {
                    history.add(summary)
                    TodayTile.refresh(applicationContext)
                    // Staat klaar tot de gsm in de buurt is; het afsluiten wacht er niet op.
                    launch { quietly { RunLink.send(applicationContext, summary) } }
                } catch (e: java.io.IOException) {
                    Log.e(TAG, "Bewaren mislukt", e)
                    WorkoutSession.update { it.copy(error = "Training bewaren mislukt") }
                }
            }
            if (mine == session) withTimeoutOrNull(END_TIMEOUT_MS) { quietly { client.clearUpdateCallbackAsync(callback).await() } }
            delay(6000) // de stem laten uitspreken
            if (summary.activeMs >= RECOVERY_FROM_MS && mine == session) quietly { recovery(summary, endedAt, endHr, mine) }
            shutdown(mine)
        }
    }

    /** Volgt je hartslag tot een minuut na de loop. Begin je intussen aan een nieuwe training, dan laten we het zo. */
    private suspend fun recovery(done: WorkoutSummary, endedAt: Long, from: Int?, mine: Int) {
        if (from == null || !hasHeartRate()) return
        val end = endedAt + 60_000
        val last = ArrayList<Int>()
        WorkoutSession.update { it.copy(recoveryUntilMs = System.currentTimeMillis() + end - SystemClock.elapsedRealtime()) }
        // De laatste tien seconden gemiddeld; een losse slag zegt te weinig.
        withTimeoutOrNull(end - SystemClock.elapsedRealtime()) {
            sensors.heartRate().collect { if (SystemClock.elapsedRealtime() > end - 10_000) last.add(it) }
        }
        if (mine != session) return
        val drop = if (last.isEmpty()) null else (from - last.average()).roundToInt()
        log.add("Herstel: $drop slagen uit ${last.size} metingen")
        WorkoutSession.update { it.copy(recoveryUntilMs = 0) }
        // Zakt je hartslag niet, dan liep je nog door of zat het horloge los.
        if (drop == null || drop !in 1..100) return
        val new = history.edit(done.startEpochMs) { it.copy(recovery = drop) } ?: return
        WorkoutSession.update { if (it.summary?.startEpochMs == new.startEpochMs) it.copy(summary = new) else it }
        RunLink.send(applicationContext, new)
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
        val cadence = record(m)

        m.getData(DataType.LOCATION).forEach {
            val point = doubleArrayOf(it.value.latitude, it.value.longitude, sinceStart(it.timeDurationFromBoot).coerceAtLeast(0) / 100 / 10.0)
            if (!restarting) bridge(point)
            route.add(point)
            lastFixMs = SystemClock.elapsedRealtime()
            val error = (it.accuracy as? LocationAccuracy)?.horizontalPositionErrorMeters ?: 0.0
            follower?.update(point[0], point[1], it.timeDurationFromBoot.toMillis(), if (error.isFinite()) error else 0.0)
        }
        if (lastFixMs > 0) WorkoutSession.update { s -> s.copy(position = route.last().let { it[0] to it[1] }, heading = course(route) ?: s.heading, nav = follower?.state) }
        if (speed != null) {
            // Onder 0,6 m/s sta je zo goed als stil: geen tempo tonen. Anders gladstrijken.
            smoothedPace = if (speed <= 0.6) null else (1000 / speed).let { new -> smoothedPace?.let { it * 0.7 + new * 0.3 } ?: new }
        }
        if (hr != null) lastHrMs = SystemClock.elapsedRealtime()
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
                cadence = cadence?.roundToInt() ?: it.cadence,
                contactMs = m.getData(DataType.GROUND_CONTACT_TIME).lastOrNull()?.value?.toInt()?.takeIf { it > 0 } ?: it.contactMs,
                bounceCm = m.getData(DataType.VERTICAL_OSCILLATION).lastOrNull()?.value?.takeIf { it > 0 } ?: it.bounceCm,
                vo2 = vo2 ?: it.vo2,
                steps = all.steps,
                calories = all.calories,
                elevationGainM = if (sensors.air.height != null) sensors.air.up else all.elevationGainM,
                altitudeM = m.getData(DataType.ABSOLUTE_ELEVATION).lastOrNull()?.value ?: it.altitudeM,
            )
        }
    }

    /** Negatief is van voor de start. */
    private fun sinceStart(boot: Duration) = if (startBootMs == 0L) -1 else boot.toMillis() - startBootMs

    /** Zet de metingen in het verloop, elk op zijn eigen tijdstip. Geeft de cadans van nu. */
    private fun record(m: DataPointContainer): Double? {
        if (startBootMs == 0L) return null
        fun note(type: DeltaDataType<out Number, out SampleDataPoint<out Number>>, to: Measure, least: Double = 0.0) =
            m.getData(type).forEach { p -> p.value.toDouble().takeIf { it > least }?.let { track.add(to, sinceStart(p.timeDurationFromBoot), it) } }
        note(DataType.HEART_RATE_BPM, Measure.HEART)
        note(DataType.SPEED, Measure.SPEED)
        m.getData(DataType.ABSOLUTE_ELEVATION).lastOrNull()?.let { p -> if (baseHeight == null) baseHeight = p.value - (sensors.air.height ?: 0.0) }
        // De luchtdruk volgen we liever zelf, zie [form]; zonder die sensor volstaat dit.
        if (sensors.air.height == null) note(DataType.ABSOLUTE_ELEVATION, Measure.HEIGHT, -500.0)
        note(DataType.GROUND_CONTACT_TIME, Measure.CONTACT)
        note(DataType.VERTICAL_OSCILLATION, Measure.BOUNCE)
        m.getData(DataType.VO2_MAX).lastOrNull()?.value?.takeIf { it in 10.0..95.0 }?.let { vo2 = it }

        var cadence: Double? = null
        m.getData(DataType.STEPS).forEach { p ->
            val from = sinceStart(p.startDurationFromBoot)
            val to = sinceStart(p.endDurationFromBoot)
            stepRate.add(from, to, p.value)?.let {
                cadence = it
                track.spread(Measure.CADENCE, from, to, it)
            }
        }
        if (DataType.STEPS !in supportedTypes || !extras) m.getData(DataType.STEPS_PER_MINUTE).lastOrNull()?.value?.takeIf { it > 0 }?.let { cadence = it.toDouble() }
        cadence?.let(sensors::expect)
        return cadence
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
        val ok = quietly { client.startExerciseAsync(exerciseConfig(extras)).await() }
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
            keepPace(s, activeMs)
            follower?.let { navigate(it.state, s) }
            keepFresh(s)
            form()
            balance()
            val km = (s.distanceM / 1000).toInt()
            if (km > lastAutoKm) {
                lastAutoKm = km
                recordLap(auto = true)
            }
        }
        if (s.status == SessionStatus.ACTIVE) sensors.start() else sensors.stop()
        updateMetronome()
        if (sensors.check()) log.add("Ruwe sensoren stil, opnieuw aangemeld")
        guard()
    }

    /** Om de tien seconden, zoals de vakjes van het verloop. */
    private fun form() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFormMs < 10_000) return
        lastFormMs = now
        val at = now - startBootMs
        // Pas noteren als de hoogte bij de start bekend is, anders verspringt de lijn. Komt die niet, dan tellen we vanaf nul.
        if (baseHeight == null && at > 60_000) baseHeight = 0.0
        sensors.heightNow()?.let { h -> baseHeight?.let { track.add(Measure.HEIGHT, at, it + h) } }
        sensors.arm.recent()?.let { track.add(Measure.ARM, at, it) }
        sensors.steps.recentLanding()?.let { track.add(Measure.LANDING, at, it) }
        WorkoutSession.update {
            it.copy(armDeg = sensors.arm.degrees(), landingG = sensors.steps.landing(), rhythm = sensors.steps.rhythm(),
                elevationGainM = if (sensors.air.height != null) sensors.air.up else it.elevationGainM, descentM = sensors.air.height?.let { sensors.air.down })
        }
    }

    /** Elke minuut: hoe ongelijk liepen je passen? */
    private fun balance() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBalanceMs < 60_000) return
        sensors.steps.recent()?.let { track.spread(Measure.BALANCE, lastBalanceMs - startBootMs, now - startBootMs, it) }
        lastBalanceMs = now
        WorkoutSession.update { it.copy(imbalance = sensors.steps.percent()) }
    }

    /** Trilt, zegt het, en zet het even groot in beeld. */
    private fun alert(a: Alert, say: String, buzz: () -> Unit) {
        WorkoutSession.update { it.copy(alert = a) }
        buzz()
        voice.say(say)
    }

    /** Tijdens een snel stuk met een doeltempo: te snel of te traag. */
    private fun keepPace(s: WorkoutState, activeMs: Long) {
        val pos = s.interval ?: return
        val goal = pos.phase.paceSec
        if (!alerts.pace || pos.phase.type != PhaseType.RUN || goal == null) return pacer.reset()
        val advice = pacer.check(activeMs, (pos.progress * pos.phase.durationSec * 1000).toLong(), s.currentPaceSecPerKm, goal) ?: return
        val now = Format.pace(s.currentPaceSecPerKm)
        alert(Alert(AlertKind.PACE, advice.title, "$now · doel ${Format.pace(goal.toDouble())}"), "${advice.title}. Doel ${Format.spokenPace(goal.toDouble())}", haptics::alert)
    }

    /** De lus: een seintje net voor een bocht, en als je er tien seconden naast loopt. */
    private fun navigate(nav: NavState, s: WorkoutState) {
        if (!alerts.turns || !nav.joined || nav.arrived) return
        if (nav.offRoute != wasOff) {
            wasOff = nav.offRoute
            if (nav.offRoute) alert(Alert(AlertKind.LOST, "Van je lus", "${nav.offsetM.roundToInt()} m ernaast", "Kijk op de kaart"), "Je bent van je lus af", haptics::lost)
            else {
                haptics.lap()
                voice.say("Terug op je lus")
            }
            return
        }
        val cue = nav.nextCue ?: return
        if (nav.offRoute || cue.type == CueType.POINT || cue.atM == lastCueAt || nav.toCueM > WakePlanner.leadM(speed(s))) return
        lastCueAt = cue.atM
        val m = (nav.toCueM / 10).roundToInt() * 10
        alert(Alert(AlertKind.TURN, "${cue.arrow} $m m", cue.text), "Over $m meter ${cue.text.lowercase()}") { if (cue.isLeft) haptics.left() else haptics.right() }
    }

    private fun speed(s: WorkoutState) = s.currentPaceSecPerKm?.let { 1000 / it } ?: 2.8

    /**
     * Met het scherm uit spaart Health Services zijn metingen op. Wie een lus of een tempo volgt, heeft daar niets aan: dan
     * vragen we ze zelf op, net voor de volgende bocht en anders om de twintig seconden.
     */
    private fun keepFresh(s: WorkoutState) {
        val nav = follower?.state
        val every = when {
            nav != null && alerts.turns && !nav.arrived -> if (nav.offRoute || !nav.joined) 8.0 else if (nav.nextCue == null) 20.0 else ((nav.toCueM - WakePlanner.leadM(speed(s))) / speed(s)).coerceIn(4.0, 20.0)
            alerts.pace && s.interval?.phase?.paceSec != null -> 6.0
            else -> return
        } * 1000
        val now = SystemClock.elapsedRealtime()
        if (now - maxOf(lastFixMs, lastFlushMs) < every || rescueJob?.isActive == true) return
        lastFlushMs = now
        attempt("Verversen") { client.flushAsync().await() }
    }

    /** Een duurloop uit het schema: seint als de tijd erop zit, en als je hartslag een halve minuut te hoog blijft. */
    private fun guide(session: Session, s: WorkoutState, now: Long, activeMs: Long) {
        if (session.phases.isNotEmpty()) return
        if (!reached && if (session.timed) activeMs >= session.durationSec * 1000L else s.distanceM >= session.distanceM) {
            reached = true
            val far = if (session.timed) "${session.minutes} min" else "${Format.km(session.distanceM.toDouble())} km"
            alert(Alert(AlertKind.DONE, "Goed gedaan!", "$far zit erop"), "${if (session.timed) "${session.minutes} minuten" else spokenKm(session.distanceM)} gelopen. Goed gedaan!", haptics::done)
        }
        if (!alerts.heartRate) return
        val high = session.hrWarn ?: session.hrHigh ?: return
        val hr = s.heartRate
        if (hr == null || hr <= high) warmHrMs = activeMs
        else if (activeMs - warmHrMs > SLOW_DOWN_MS && now - lastHrAlertMs > HR_ALERT_INTERVAL_MS) {
            lastHrAlertMs = now
            alert(Alert(AlertKind.HEART, "Rustiger", "$hr · blijf onder $high", "Kun je nog praten?"), "Rustiger. Hartslag $hr. Kun je nog praten?", haptics::alert)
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
        if (alerts.phases && pos.remainingSec in 1..3 && pos.remainingSec != lastCountdown) {
            lastCountdown = pos.remainingSec
            voice.beep()
            haptics.countdown()
        }
        WorkoutSession.update { it.copy(interval = pos) }
    }

    private fun onPhaseChange(pos: PhasePosition, plan: IntervalPlan) {
        val phase = pos.phase
        pacer.reset()
        if (!alerts.phases) return
        if (phase.type == PhaseType.RUN) haptics.runStart() else haptics.walkStart()
        voice.beep(long = true)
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
            alert(Alert(AlertKind.HEART, "Rustiger", "$hr · alarm boven ${settings.hrAlertBpm}"), "Hartslag te hoog, $hr", haptics::alert)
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
        // De tijd per kilometer wordt altijd bewaard, maar enkel gemeld als je dat wil.
        if (auto && !alerts.perKm) return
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
        private const val RECOVERY_FROM_MS = 5 * 60_000L
        private const val END_TIMEOUT_MS = 6000L
        private const val RESCUE_TIMEOUT_MS = 20_000L
        private const val RESTART_END_MS = 6000L
        private const val MAX_RUN_SPEED = 7.0
        private const val NO_DATA = "Geen metingen, ik herstel…"
        private const val HR_ALERT_INTERVAL_MS = 60_000L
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
        private const val EXTRA_ROUTE = "lus"
        private const val EXTRA_BPM = "bpm"

        private val HEART_RATE_TYPES: Set<DataType<*, *>> = setOf(DataType.HEART_RATE_BPM, DataType.HEART_RATE_BPM_STATS)
        private val WORKOUT_TYPES: List<DataType<*, *>> = listOf(
            DataType.HEART_RATE_BPM, DataType.HEART_RATE_BPM_STATS, DataType.DISTANCE_TOTAL, DataType.SPEED,
            DataType.STEPS_PER_MINUTE, DataType.STEPS_TOTAL, DataType.CALORIES_TOTAL,
            DataType.ELEVATION_GAIN_TOTAL, DataType.ABSOLUTE_ELEVATION, DataType.LOCATION,
        )

        /** Niet elk horloge geeft deze; wat ontbreekt, laten de schermen weg. */
        private val FORM_TYPES: List<DataType<*, *>> = listOf(DataType.STEPS, DataType.GROUND_CONTACT_TIME, DataType.VERTICAL_OSCILLATION, DataType.VO2_MAX)

        val heartRatePermission: String =
            if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS

        fun prepare(context: Context, intervals: Boolean, session: String? = null, route: String? = null) {
            WorkoutSession.reset()
            ContextCompat.startForegroundService(context, intent(context, ACTION_PREPARE).putExtra(EXTRA_INTERVALS, intervals).putExtra(EXTRA_SESSION, session).putExtra(EXTRA_ROUTE, route))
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
