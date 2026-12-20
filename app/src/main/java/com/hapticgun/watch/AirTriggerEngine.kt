package com.hapticgun.watch

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 空气投篮 / 甩腕击杀手势检测（硬件加速度计 LSM6DSV，50Hz）。
 *
 * 三路径自动识别（兼容任意佩戴方向与轻重甩腕）：
 *  1. 蓄力上甩（投篮出手）：先向下蓄力 delta < -3.2，550ms 内上甩 delta > 4.8 → onShoot
 *  2. 三维矢量瞬变甩腕（Jerk）：任意方向手腕干脆一甩（20ms 矢量跳变 > 7.0 且 |delta| > 3.8）→ onShoot
 *  3. 强单峰甩腕：|delta| > 7.2 → onShoot
 *  4. 轻拍（拍球）：未蓄力的中等单峰 → onBounce
 */
class AirTriggerEngine(context: Context, private val listener: Listener) {

    interface Listener {
        fun onShoot(strength: Float)
        fun onBounce(strength: Float)
    }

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

    /** 灵敏度：1.0 默认；调低更灵敏，调高更防误触 */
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

            val nowDown = delta < -THRESH_DOWN * sensitivity
            val nowUp = delta > THRESH_UP * sensitivity
            val nowSnap = (vecDelta > JERK_THRESH * sensitivity && absDelta > JERK_MIN_DELTA * sensitivity) ||
                absDelta > DIRECT_PEAK_THRESH * sensitivity

            if (now - lastFire > COOLDOWN_MS) {
                when {
                    armed && nowUp && now - downAt <= RELEASE_WINDOW_MS -> {
                        lastFire = now
                        armed = false
                        val strength = (delta / THRESH_UP).coerceIn(0.5f, 2.0f)
                        android.util.Log.i("AirTrigger", "SHOOT(combo) delta=%.2f vec=%.2f".format(delta, vecDelta))
                        listener.onShoot(strength)
                        return
                    }
                    nowSnap -> {
                        lastFire = now
                        armed = false
                        val strength = (maxOf(vecDelta / JERK_THRESH, absDelta / DIRECT_PEAK_THRESH)).coerceIn(0.6f, 2.0f)
                        android.util.Log.i("AirTrigger", "SHOOT(snap) delta=%.2f vec=%.2f".format(delta, vecDelta))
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
                listener.onBounce(delta / THRESH_UP)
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
        android.util.Log.i("AirTrigger", "start() sensor=" + (accel?.name ?: "null"))
        accel?.let { sm.registerListener(listenerImpl, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        if (!started) return
        started = false
        armed = false
        hasPrev = false
        sm.unregisterListener(listenerImpl)
    }

    companion object {
        private const val THRESH_DOWN = 5.5f          // m/s²：明显向下蓄力阈值（走路/放下手不误触）
        private const val THRESH_UP = 8.5f            // m/s²：蓄力后干脆上甩阈值
        private const val JERK_THRESH = 13.5f         // m/s²：单帧三维加速度矢量突变阈值（需明确甩腕）
        private const val JERK_MIN_DELTA = 7.5f       // m/s²：配合矢量突变的最小幅值变化
        private const val DIRECT_PEAK_THRESH = 14.0f  // m/s²：单次强甩直出阈值
        private const val WINDOW_MS = 750L            // 蓄力有效窗口
        private const val RELEASE_WINDOW_MS = 450L    // 蓄力后出手窗口
        private const val COOLDOWN_MS = 850L          // 防抬手/放下手双触发及 4→5 杀过密连响
    }
}
