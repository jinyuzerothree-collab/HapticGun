package com.hapticgun.watch

import kotlinx.serialization.Serializable

/** 皮肤配置 v3 —— 支持击杀横幅动图视频与多色炫彩横幅 */
@Serializable
data class SkinAssets(
    val skinName: String,
    val killSounds: Map<Int, String> = emptyMap(),   // 1..5 -> Kill_N.mp3 路径
    val successiveSound: String? = null,             // Kill_Successive.mp3
    val killBanner: String? = null,                  // 默认静态横幅 png
    val killBanners: List<String> = emptyList(),     // 全部炫彩横幅（含默认）
    val killBannerVideo: String? = null,             // 黑底动图 mp4（06 包）
    val displayIcon: String? = null,                 // 皮肤展示图
)
