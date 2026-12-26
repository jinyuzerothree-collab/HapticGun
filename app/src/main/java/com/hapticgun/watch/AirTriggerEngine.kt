package com.hapticgun.watch

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 空气投篮 / 甩腕击杀手势检测（硬件加速度计 LSM6DSV，50Hz）。
 * 支持实时校准采样模式（calibrationListener），可按用户单次实测甩腕自动反算专属灵敏度。
 */
class AirTriggerEngine(context: Context, private val listener: Listener) {

    interface Listener {
        fun onShoot(strength: Float)
        fun onBounce(strength: Float)
    }

    /** 实时校准监听器：在灵敏度测试页上报每帧的幅值增量与三维矢量突变 */
    var calibrationListener: ((absDelta: Float, vecDelta: Float) -> Unit)? = null

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var prevX = 0f
    private var prevY = 0f
    private var prevZ = 0f
    private var hasPrev = false

    private var downPeak = 0f
    private var downAt = 0L
    private var armed = false
    private var lastFire = 0L
    private var started = false
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null

    /** 灵敏度系数：越小越灵敏（0.40 ~ 2.00，默认 1.00） */
    @Volatile
    var sensitivity: Float = 1.0f

    private val listenerImpl = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (e.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            val now = System.currentTimeMillis()
            val ax = e.values[0]
            val ay = e.values[1]
            val az = e.values[2]

            val mag = sqrt(ax * ax + ay * ay + az * az)
            val delta = mag - SensorManager.GRAVITY_EARTH
            val absDelta = abs(delta)

            val vecDelta = if (hasPrev) {
                val dx = ax - prevX
                val dy = ay - prevY
                val dz = az - prevZ
                sqrt(dx * dx + dy * dy + dz * dz)
            } else 0f
            prevX = ax; prevY = ay; prevZ = az; hasPrev = true

            // 校准模式：只上报原始峰值，不触发普通击杀
            val cal = calibrationListener
            if (cal != null) {
                cal(absDelta, vecDelta)
                return
            }

            val s = sensitivity.coerceIn(0.40f, 2.00f)
            val nowDown = delta < -THRESH_DOWN * s
            val nowUp = delta > THRESH_UP * s
            val nowSnap = (vecDelta > JERK_THRESH * s && absDelta > JERK_MIN_DELTA * s) ||
                absDelta > DIRECT_PEAK_THRESH * s

            if (now - lastFire > COOLDOWN_MS) {
                when {
                    armed && nowUp && now - downAt <= RELEASE_WINDOW_MS -> {
                        lastFire = now
                        armed = false
                        val strength = (delta / (THRESH_UP * s)).coerceIn(0.5f, 2.0f)
                        listener.onShoot(strength)
                        return
                    }
                    nowSnap -> {
                        lastFire = now
                        armed = false
                        val strength = maxOf(
                            vecDelta / (JERK_THRESH * s),
                            absDelta / (DIRECT_PEAK_THRESH * s),
                        ).coerceIn(0.6f, 2.0f)
                        listener.onShoot(strength)
                        return
                    }
                }
            }

            if (nowDown) {
                if (!armed || now - downAt > WINDOW_MS) {
                    armed = true
                    downPeak = absDelta
                    downAt = now
                } else if (absDelta > downPeak) {
                    downPeak = absDelta
                    downAt = now
                }
            } else if (!armed && nowUp && now - lastFire > COOLDOWN_MS) {
                lastFire = now
                listener.onBounce(delta / (THRESH_UP * s))
            }

            if (armed && now - downAt > WINDOW_MS) {
                armed = false
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    fun start() {
        if (started) return
        started = true
        hasPrev = false
        val t = HandlerThread("AirTriggerSensor").apply { start() }
        val h = Handler(t.looper)
        sensorThread = t
        sensorHandler = h
        accel?.let { sm.registerListener(listenerImpl, it, SensorManager.SENSOR_DELAY_GAME, h) }
    }

    fun stop() {
        if (!started) return
        started = false
        armed = false
        hasPrev = false
        sm.unregisterListener(listenerImpl)
        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null
    }

    companion object {
        private const val THRESH_DOWN = 5.5f
        private const val THRESH_UP = 8.5f
        private const val JERK_THRESH = 13.5f
        private const val JERK_MIN_DELTA = 7.5f
        private const val DIRECT_PEAK_THRESH = 14.0f
        private const val WINDOW_MS = 750L
        private const val RELEASE_WINDOW_MS = 450L
        private const val COOLDOWN_MS = 850L

        /**
         * 根据用户校准时捕获到的甩腕峰值，反算专属灵敏度系数：
         * 校准时人通常会刻意甩得比平时更用力，取峰值的 58% 并钳位在 [0.55, 1.25]，
         * 既保证日常同力度稳出，又绝不会算出高到甩不动的异常门限。
         */
        fun computeSensitivityFromPeak(peakDelta: Float, peakVec: Float): Float {
            val fromVec = (peakVec * 0.58f) / JERK_THRESH
            val fromDelta = (peakDelta * 0.58f) / DIRECT_PEAK_THRESH
            val raw = maxOf(fromVec, fromDelta)
            val rounded = kotlin.math.round(raw * 20f) / 20f
            return rounded.coerceIn(0.55f, 1.25f)
        }
    }
}
