package nl.corunner.workout

import app.haaik.core.NavState
import app.haaik.core.Route
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import nl.corunner.plan.Session
import nl.corunner.shared.PhasePosition
import nl.corunner.shared.WorkoutSummary

enum class SessionStatus { IDLE, PREPARING, ACTIVE, PAUSED, ENDING, ENDED }

enum class GpsStatus(val label: String) {
    UNKNOWN("…"),
    SEARCHING("zoeken…"),
    OK("ok"),
    OFF("uit"),
    NONE("geen"),
}

data class Lap(val number: Int, val durationMs: Long, val distanceM: Double, val auto: Boolean)

enum class AlertKind { HEART, PACE, DONE, TURN, LOST }

/** Komt enkele seconden groot in beeld, naast het trillen en de stem. */
data class Alert(val kind: AlertKind, val title: String, val line: String, val question: String? = null, val atMs: Long = System.currentTimeMillis()) {
    fun shows(now: Long) = now - atMs < 8000
}

data class WorkoutState(
    val status: SessionStatus = SessionStatus.IDLE,
    val intervals: Boolean = false,
    /** De training uit het schema die je nu loopt. */
    val planned: Session? = null,
    val rounds: Int = 0,
    /** De lus die je volgt. */
    val route: Route? = null,
    val nav: NavState? = null,
    val position: Pair<Double, Double>? = null,
    /** Looprichting in graden, of null zolang die niet duidelijk is. */
    val heading: Float? = null,
    val alert: Alert? = null,
    /** Actieve tijd op het moment [checkpointWallMs]; de klok loopt van daaruit door. */
    val activeMsAtCheckpoint: Long = 0,
    val checkpointWallMs: Long = 0,
    val heartRate: Int? = null,
    val avgHr: Int? = null,
    val maxHrSeen: Int? = null,
    val hrAvailable: Boolean = false,
    val gps: GpsStatus = GpsStatus.UNKNOWN,
    val distanceM: Double = 0.0,
    val currentPaceSecPerKm: Double? = null,
    val cadence: Int? = null,
    /** Loopstijl; null als het horloge het niet meet of er nog te weinig gelopen is. */
    val contactMs: Int? = null,
    val bounceCm: Double? = null,
    val imbalance: Double? = null,
    val vo2: Double? = null,
    val armDeg: Double? = null,
    val landingG: Double? = null,
    val rhythm: Double? = null,
    val descentM: Double? = null,
    /** Tot dan volgen we na de loop je hartslag; 0 als dat niet (meer) loopt. */
    val recoveryUntilMs: Long = 0,
    val steps: Long = 0,
    val calories: Double = 0.0,
    val elevationGainM: Double = 0.0,
    val altitudeM: Double? = null,
    val interval: PhasePosition? = null,
    val intervalsFinished: Boolean = false,
    val laps: List<Lap> = emptyList(),
    val metronomeOn: Boolean = false,
    val bpm: Int = 170,
    val summary: WorkoutSummary? = null,
    val error: String? = null,
) {
    val isRunning: Boolean get() = status == SessionStatus.ACTIVE || status == SessionStatus.PAUSED

    fun activeMs(now: Long = System.currentTimeMillis()): Long =
        if (status != SessionStatus.ACTIVE || checkpointWallMs <= 0) activeMsAtCheckpoint
        else activeMsAtCheckpoint + (now - checkpointWallMs).coerceAtLeast(0)

    val avgCadence: Int? get() = WorkoutSummary.perMinute(steps, activeMs())

    /** Meter per stap, gemiddeld over de hele loop. */
    val stepLengthM: Double? get() = if (avgCadence != null && distanceM > 50) (distanceM / steps).takeIf { it in 0.3..2.5 } else null

    fun avgPaceSecPerKm(now: Long = System.currentTimeMillis()): Double? =
        if (distanceM > 50) activeMs(now) / distanceM else null
}

/** De lopende training: de service schrijft, de schermen lezen. */
object WorkoutSession {
    private val _state = MutableStateFlow(WorkoutState())
    val state: StateFlow<WorkoutState> = _state.asStateFlow()

    fun reset() {
        _state.value = WorkoutState()
    }

    internal fun update(block: (WorkoutState) -> WorkoutState) = _state.update(block)
}
