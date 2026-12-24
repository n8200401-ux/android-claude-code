package dev.prizma.mr.track

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import dev.prizma.core.ImuHistory
import dev.prizma.core.Quat
import dev.prizma.core.Vec3
import dev.prizma.core.toRad

/** Поворот телефона с частотой датчиков (200 Гц). Все углы уже в системе камеры, мир с осью Y вверх. */
class ImuSource(context: Context, sensorOrientation: Int) : SensorEventListener {
    val history = ImuHistory()
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotation = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val available get() = rotation != null
    private var thread: HandlerThread? = null
    private val q = FloatArray(4)

    /** Оси камеры относительно корпуса телефона: датчик повёрнут вокруг оси взгляда. */
    private val deviceFromCamera = Quat.axisAngle(Vec3(0f, 0f, 1f), -sensorOrientation.toFloat().toRad())
    private val cameraFromDevice = deviceFromCamera.inverse()

    /** Датчики Android считают вверх осью Z, а приложение осью Y. */
    private val worldFromSensor = Quat.axisAngle(Vec3.RIGHT, (-90f).toRad())

    fun start() {
        if (thread != null) return
        val t = HandlerThread("imu").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        rotation?.let { sm.registerListener(this, it, 5000, h) }
        gyro?.let { sm.registerListener(this, it, 5000, h) }
        // Телефоны без гироскопа: хотя бы наклон.
        if (rotation == null) accel?.let { sm.registerListener(this, it, 20000, h) }
    }

    fun stop() {
        sm.unregisterListener(this)
        thread?.quitSafely()
        thread = null
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getQuaternionFromVector(q, e.values)
                val device = Quat(q[1], q[2], q[3], q[0])
                history.addRotation(e.timestamp, (worldFromSensor * device * deviceFromCamera).normalized())
            }
            Sensor.TYPE_GYROSCOPE -> history.setGyro(cameraFromDevice.rotate(Vec3(e.values[0], e.values[1], e.values[2])))
            Sensor.TYPE_ACCELEROMETER -> {
                val up = cameraFromDevice.rotate(Vec3(e.values[0], e.values[1], e.values[2])).normalized()
                val axis = up cross Vec3.UP
                val a = kotlin.math.asin(axis.length.coerceAtMost(1f))
                history.addRotation(e.timestamp, if (axis.length < 1e-4f) Quat.IDENTITY else Quat.axisAngle(axis, a))
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
