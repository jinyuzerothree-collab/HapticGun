package com.hapticgun.watch

/**
 * UI 状态模型（Compose 单一数据源）。
 */
data class UiState(
    val page: Page = Page.ACTIONS,
    val weaponGroup: String = "vandal", // vandal | phantom | melee | custom
    val groupIndex: Int = 0,
    val gunIndex: Int = 0,
    val chromaIndex: Int = 0,
    val actionIndex: Int = 0,
    val actionTriggered: Boolean = false,
    val actionTriggerSeq: Long = 0L,
    val killCount: Int = 0,
    val lastSpecial: Boolean = false,
    val statusLine: String = "",
    val activeBanner: KillBannerOverlay? = null,
    // 自定义设置项
    val bannerBorderColorHex: Long = 0L,       // 0L = 关闭边框
    val bannerFullScreen: Boolean = true,      // true=全屏覆盖，false=居中精简
    val customSensitivity: Float = 1.00f,      // 0.40 ~ 2.00（越小越灵敏）
    val showIncompleteSkins: Boolean = false,  // 默认隐藏不完全开发皮肤
    // 实时灵敏度校准状态
    val calPeakDelta: Float = 0f,
    val calPeakVec: Float = 0f,
    val calSampled: Boolean = false,
    // 手机端同步状态
    val customGunsVersion: Int = 0,
    val lastSyncedGunName: String = "",
) {
    data class KillBannerOverlay(
        val id: Long,
        val bitmapPath: String?,
        val killNumber: Int,
        val isSpecial: Boolean,
        val gunName: String,
    )

    enum class Page {
        ACTIONS,
        ACTION_DETAIL,
        GUNS,
        RIFLE_SPLIT,
        WEAPONS,
        GUN_DETAIL,
        SETTINGS,
        CALIBRATE,   // 实时甩腕灵敏度校准页
        ABOUT,       // 开发者详情页（头像/署名/版本）
    }
}
