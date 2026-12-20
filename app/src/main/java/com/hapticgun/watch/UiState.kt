package com.hapticgun.watch

/**
 * UI 状态模型（Compose 单一数据源）。
 */
data class UiState(
    val page: Page = Page.ACTIONS,
    val weaponGroup: String = "vandal", // vandal | phantom | melee | custom
    val groupIndex: Int = 0,
    val gunIndex: Int = 0,
    val chromaIndex: Int = 0,           // 当前枪械横幅炫彩索引
    val actionIndex: Int = 0,
    val actionTriggered: Boolean = false, // 体感动作触发瞬间切换原版特效图
    val actionTriggerSeq: Long = 0L,
    val killCount: Int = 0,             // 当前枪的实时击杀数（驱动 UI 重组）
    val lastSpecial: Boolean = false,
    val statusLine: String = "",
    val activeBanner: KillBannerOverlay? = null, // 非空时全屏显示击杀横幅并隐藏枪页
    val bannerBorderColorHex: Long = 0L, // 0L = 默认关闭边框；非 0 为自定义 ARGB 颜色
    val sensitivityLevel: Int = 1,       // 0=高灵敏 1=标准 2=防误触
) {
    data class KillBannerOverlay(
        val id: Long,
        val bitmapPath: String?,        // 静态横幅 asset 路径（可空，空时用纯矢量徽章）
        val killNumber: Int,
        val isSpecial: Boolean,         // 第 5 杀 / ACE 特殊横幅
        val gunName: String,
    )

    enum class Page {
        ACTIONS, ACTION_DETAIL,
        GUNS,          // 无畏契约：步枪/刀/自定义 分类入口
        RIFLE_SPLIT,   // 步枪：暴徒 / 幻象
        WEAPONS,       // 某分类下的具体枪列表
        GUN_DETAIL,    // 枪械展示与甩腕射击页
        SETTINGS,      // 自定义设置页（击杀边框色 / 甩腕灵敏度）
    }
}
