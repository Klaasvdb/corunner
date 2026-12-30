package nl.corunner.workout

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import nl.corunner.shared.ArmSwing
import nl.corunner.shared.Barometer
import nl.corunner.shared.StepBalance

/**
 * De ruwe sensoren van het horloge, voor alles wat Health Services niet geeft: versnelling (je passen en je landing),
 * gyroscoop (je armzwaai) en luchtdruk (klimmen en dalen). Het horloge spaart telkens een seconde metingen op, wat batterij scheelt.
 */
class RunSensors(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    val steps = StepBalance()
    val arm = ArmSwing()
    val air = Barometer()
    private val silence = Silence()
    private var on = false

    /** Voor het logboek: wat zit er in dit horloge. */
    fun names(): String = manager?.getSensorList(Sensor.TYPE_ALL).orEmpty().map { it.stringType.substringAfterLast('.') }.distinct().joinToString()

    fun reset() {
        stop()
        steps.clear()
        arm.clear()
        air.clear()
    }

    fun start() {
        if (on) return
        on = true
        silence.clear()
        listenAll()
    }

    private fun listenAll() {
        listen(Sensor.TYPE_ACCELEROMETER, 10_000)
        listen(Sensor.TYPE_GYROSCOPE, 20_000)
        listen(Sensor.TYPE_PRESSURE, 200_000)
    }

    /** Ontbreekt een sensor, dan blijft enkel dat cijfer weg. */
    private fun listen(type: Int, periodUs: Int) {
        val sensor = manager?.getDefaultSensor(type) ?: return
        if (manager.registerListener(this, sensor, periodUs, BATCH_US)) silence.expect(type, SystemClock.elapsedRealtime())
    }

    /** Valt er een sensor stil, dan melden we ze allemaal opnieuw aan. Geeft terug of dat nodig was. */
    fun check(): Boolean {
        if (!on || !silence.retry(SystemClock.elapsedRealtime())) return false
        manager?.unregisterListener(this)
        steps.pause()
        arm.pause()
        listenAll()
        return true
    }

    /** De hoogte tegenover de start, enkel als de luchtdruk nu ook echt binnenkomt. */
    fun heightNow(): Double? = air.height?.takeIf { silence.fresh(Sensor.TYPE_PRESSURE, SystemClock.elapsedRealtime()) }

    fun stop() {
        if (!on) return
        on = false
        manager?.unregisterListener(this)
        steps.pause()
        arm.pause()
    }

    fun expect(cadence: Double) {
        steps.expect(cadence)
        arm.expect(cadence)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val sec = e.timestamp / 1e9
        silence.heard(e.sensor.type, SystemClock.elapsedRealtime())
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> steps.add(sec, e.values[0], e.values[1], e.values[2])
            Sensor.TYPE_GYROSCOPE -> arm.add(sec, e.values[0], e.values[1], e.values[2])
            Sensor.TYPE_PRESSURE -> air.add(sec, e.values[0])
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** Je hartslag rechtstreeks, voor na de training als Health Services al gestopt is. */
    fun heartRate(): Flow<Int> = callbackFlow {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (e.accuracy != SensorManager.SENSOR_STATUS_NO_CONTACT && e.values[0] > 30) trySend(e.values[0].toInt())
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (sensor == null || !manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)) close()
        awaitClose { manager?.unregisterListener(listener) }
    }

    private companion object {
        const val BATCH_US = 1_000_000
    }
}
