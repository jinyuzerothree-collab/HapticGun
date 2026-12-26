package com.hapticgun.watch

import kotlinx.serialization.Serializable

/**
 * 枪械配置模型 —— 手机端编辑器生成 JSON 下发，手表端解析执行。
 *
 * 计数模式（用户定稿）：
 *  - countMode = PER_GUN   : 仅当前——只算当前停留这把枪的杀数（推荐，切枪不生疏）
 *  - countMode = GLOBAL    : 总计——所有枪加起来到 N 杀就触发
 */
@Serializable
data class GunConfig(
    val id: String,                      // 唯一 ID（UUID）
    val name: String,                    // 显示名（如 "冠军 2021 暴徒"）
    val category: String = "自定义",      // 分类：暴徒 / 幻象 / 近战刀 / 自定义 或任意新增类型
    val fireWaveform: List<PulseCfg>,    // 单次射击的振动波形（循环到松开扳机）
    val killWaveform: List<PulseCfg>,    // 普通击杀确认的短振动
    val reloadWaveform: List<PulseCfg>? = null,  // 换弹（可选）
    // 连杀特效
    val specialKillCount: Int = 5,       // 第 N 杀触发特殊效果（默认 5 = "五杀"）
    val specialKillWaveform: List<PulseCfg>? = null,   // 特殊效果振动（长序列）
    val specialKillSoundUri: String? = null,           // 音效文件 URI（手表本地存储）
    val normalKillSoundUri: String? = null,            // 普通击杀音效
    val killImageUri: String? = null,                  // 击杀显示图片（手表屏）
    val specialKillImageUri: String? = null,
    // 计数模式
    val countMode: CountMode = CountMode.PER_GUN,
    val enableSpecialKill: Boolean = true,              // 连杀特效总开关
    // 皮肤资源（无畏契约素材包导入）
    val skin: SkinAssets? = null,
)

@Serializable
data class PulseCfg(
    val ms: Long,      // 时长
    val amp: Int       // 幅度 0..255，0 = 空隙
)

@Serializable
enum class CountMode {
    PER_GUN,   // 单枪独立计数
    GLOBAL     // 全局累计
}

/** 手表本地的运行时状态（不序列化下发） */
data class KillState(
    var perGunCounts: MutableMap<String, Int> = mutableMapOf(),
    var globalCount: Int = 0
) {
    /** 记录一次击杀，返回 (当前累计杀数, 是否触发特殊击杀) */
    fun recordKill(gun: GunConfig): Pair<Int, Boolean> {
        val count = when (gun.countMode) {
            CountMode.PER_GUN -> {
                val c = perGunCounts.getOrDefault(gun.id, 0) + 1
                perGunCounts[gun.id] = c
                c
            }
            CountMode.GLOBAL -> {
                globalCount += 1
                globalCount
            }
        }
        val target = gun.specialKillCount.coerceAtLeast(1)
        val special = gun.enableSpecialKill && (count % target == 0)
        return count to special
    }

    /** 兼容旧调用 */
    fun shouldTriggerSpecial(gun: GunConfig): Boolean = recordKill(gun).second

    fun reset() {
        perGunCounts.clear()
        globalCount = 0
    }

    fun resetGun(gun: GunConfig) {
        when (gun.countMode) {
            CountMode.PER_GUN -> perGunCounts.remove(gun.id)
            CountMode.GLOBAL -> globalCount = 0
        }
    }
}
