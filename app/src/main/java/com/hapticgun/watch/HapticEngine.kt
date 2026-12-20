package com.hapticgun.watch

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * 触觉引擎核心。
 *
 * 三层能力（均为公开 API，Watch7 Wear OS 4 / API 34 全支持）：
 *  1. createWaveform(timings, amplitudes, repeat) —— 时间-幅度序列（射击节奏的核心）
 *  2. VibrationEffect.Composition —— 原语组合（THUD/CLICK/QUICK_RISE/SPIN 等马达原语）
 *  3. createOneShot —— 简单单击
 *
 * 所有预设/自定义枪械最终都编译成以上三种效果之一。
 */
class HapticEngine(context: Context) {

    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        vm.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    fun hasAmplitudeControl(): Boolean = vibrator.hasAmplitudeControl()

    /** 播放一段波形。timingMs: 每段时间长度；amps: 对应幅度 0~255（0=停顿） */
    fun playWaveform(timings: LongArray, amplitudes: IntArray, repeat: Int = -1) {
        require(timings.size == amplitudes.size) { "timings/amplitudes length mismatch" }
        val effect = VibrationEffect.createWaveform(timings, amplitudes, repeat)
        vibrator.vibrate(effect)
    }

    /** 组合原语（Watch7 线性马达效果最好的一层） */
    fun playComposition(builder: (VibrationEffect.Composition) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val comp = VibrationEffect.startComposition()
            builder(comp)
            vibrator.vibrate(comp.compose())
        } else {
            // API 30 以下退化：单次点击
            vibrator.vibrate(VibrationEffect.createOneShot(40, 200))
        }
    }

    fun stop() = vibrator.cancel()

    companion object {
        /** 便于把 JSON 配置编译成 waveform 用的数据类 */
        data class Pulse(val durationMs: Long, val amplitude: Int) // amplitude 0..255, 0 = gap
    }
}
