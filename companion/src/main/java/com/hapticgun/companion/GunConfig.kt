package com.hapticgun.companion

import kotlinx.serialization.Serializable

/**
 * 手机端编辑器的配置模型 —— 与手表端 GunConfig 同构（JSON 直接互通）。
 * 手机端编辑后的 GunConfig 通过 Wearable Data Layer 以 /gunconfig 路径下发。
 */
@Serializable
data class GunConfig(
    val id: String,
    val name: String,
    val category: String = "自定义",
    val fireWaveform: List<PulseCfg>,
    val killWaveform: List<PulseCfg>,
    val reloadWaveform: List<PulseCfg>? = null,
    val specialKillCount: Int = 5,
    val specialKillWaveform: List<PulseCfg>? = null,
    val specialKillSoundUri: String? = null,
    val normalKillSoundUri: String? = null,
    val killImageUri: String? = null,
    val specialKillImageUri: String? = null,
    val countMode: CountMode = CountMode.PER_GUN,
    val enableSpecialKill: Boolean = true,
)

@Serializable
data class PulseCfg(val ms: Long, val amp: Int)

@Serializable
enum class CountMode { PER_GUN, GLOBAL }
