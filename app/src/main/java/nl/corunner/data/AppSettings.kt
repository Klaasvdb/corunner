package nl.corunner.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import nl.corunner.shared.IntervalPlan

enum class MetronomeOutput(val label: String) {
    SOUND("Geluid"),
    VIBRATE("Trillen"),
    BOTH("Geluid + trillen"),
}

data class AppSettings(
    val warmupSec: Int = 300,
    val runSec: Int = 120,
    val walkSec: Int = 60,
    val repeats: Int = 8,
    val cooldownSec: Int = 300,
    val metronomeEnabled: Boolean = false,
    val bpm: Int = 170,
    val metronomeOutput: MetronomeOutput = MetronomeOutput.SOUND,
    val metronomeDuringWalk: Boolean = false,
    val voiceCues: Boolean = true,
    val countdownBeeps: Boolean = true,
    val autoLapKm: Boolean = true,
    val autoPause: Boolean = false,
    val maxHr: Int = 190,
    val hrAlertEnabled: Boolean = false,
    val hrAlertBpm: Int = 170,
) {
    val intervalPlan: IntervalPlan get() = IntervalPlan.build(warmupSec, runSec, walkSec, repeats, cooldownSec)
}

private val Context.dataStore by preferencesDataStore("settings")

/** Zelfde bestand en sleutels als versie 0.1. */
class SettingsRepository(private val context: Context) {
    private object Keys {
        val warmup = intPreferencesKey("warmup_sec")
        val run = intPreferencesKey("run_sec")
        val walk = intPreferencesKey("walk_sec")
        val repeats = intPreferencesKey("repeats")
        val cooldown = intPreferencesKey("cooldown_sec")
        val metronomeEnabled = booleanPreferencesKey("metronome_enabled")
        val bpm = intPreferencesKey("bpm")
        val metronomeOutput = stringPreferencesKey("metronome_output")
        val metronomeDuringWalk = booleanPreferencesKey("metronome_during_walk")
        val voiceCues = booleanPreferencesKey("voice_cues")
        val countdownBeeps = booleanPreferencesKey("countdown_beeps")
        val autoLapKm = booleanPreferencesKey("auto_lap_km")
        val autoPause = booleanPreferencesKey("auto_pause")
        val maxHr = intPreferencesKey("max_hr")
        val hrAlertEnabled = booleanPreferencesKey("hr_alert_enabled")
        val hrAlertBpm = intPreferencesKey("hr_alert_bpm")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map(::read)

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(change: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val s = change(read(p))
            p[Keys.warmup] = s.warmupSec
            p[Keys.run] = s.runSec
            p[Keys.walk] = s.walkSec
            p[Keys.repeats] = s.repeats
            p[Keys.cooldown] = s.cooldownSec
            p[Keys.metronomeEnabled] = s.metronomeEnabled
            p[Keys.bpm] = s.bpm
            p[Keys.metronomeOutput] = s.metronomeOutput.name
            p[Keys.metronomeDuringWalk] = s.metronomeDuringWalk
            p[Keys.voiceCues] = s.voiceCues
            p[Keys.countdownBeeps] = s.countdownBeeps
            p[Keys.autoLapKm] = s.autoLapKm
            p[Keys.autoPause] = s.autoPause
            p[Keys.maxHr] = s.maxHr
            p[Keys.hrAlertEnabled] = s.hrAlertEnabled
            p[Keys.hrAlertBpm] = s.hrAlertBpm
        }
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            warmupSec = p[Keys.warmup] ?: d.warmupSec,
            runSec = p[Keys.run] ?: d.runSec,
            walkSec = p[Keys.walk] ?: d.walkSec,
            repeats = p[Keys.repeats] ?: d.repeats,
            cooldownSec = p[Keys.cooldown] ?: d.cooldownSec,
            metronomeEnabled = p[Keys.metronomeEnabled] ?: d.metronomeEnabled,
            bpm = p[Keys.bpm] ?: d.bpm,
            metronomeOutput = MetronomeOutput.entries.find { it.name == p[Keys.metronomeOutput] } ?: d.metronomeOutput,
            metronomeDuringWalk = p[Keys.metronomeDuringWalk] ?: d.metronomeDuringWalk,
            voiceCues = p[Keys.voiceCues] ?: d.voiceCues,
            countdownBeeps = p[Keys.countdownBeeps] ?: d.countdownBeeps,
            autoLapKm = p[Keys.autoLapKm] ?: d.autoLapKm,
            autoPause = p[Keys.autoPause] ?: d.autoPause,
            maxHr = p[Keys.maxHr] ?: d.maxHr,
            hrAlertEnabled = p[Keys.hrAlertEnabled] ?: d.hrAlertEnabled,
            hrAlertBpm = p[Keys.hrAlertBpm] ?: d.hrAlertBpm,
        )
    }
}
