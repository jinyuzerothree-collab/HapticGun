package com.hapticgun.watch

import kotlinx.serialization.json.Json

/**
 * 预设库 —— 完整收录 FingerGun 全部 13 款体感模式（基础 + PRO 收费全解锁）及无畏契约示例枪械。
 */
object Presets {

    private val json = Json { ignoreUnknownKeys = true }

    // ---------- 13 款体感动作定制波形 ----------

    val fingerGun = listOf(
        PulseCfg(ms = 45, amp = 255),
        PulseCfg(ms = 25, amp = 100),
        PulseCfg(ms = 120, amp = 0),
    )

    val basketball = listOf(
        PulseCfg(ms = 60, amp = 255),
        PulseCfg(ms = 40, amp = 0),
        PulseCfg(ms = 25, amp = 120),
        PulseCfg(ms = 160, amp = 0),
    )

    val katana = listOf(
        PulseCfg(ms = 18, amp = 255),
        PulseCfg(ms = 16, amp = 160),
        PulseCfg(ms = 20, amp = 90),
        PulseCfg(ms = 150, amp = 0),
    )

    val slap = listOf(
        PulseCfg(ms = 30, amp = 255),
        PulseCfg(ms = 18, amp = 80),
        PulseCfg(ms = 45, amp = 230),
        PulseCfg(ms = 180, amp = 0),
    )

    val whip = listOf(
        PulseCfg(ms = 25, amp = 100),
        PulseCfg(ms = 20, amp = 180),
        PulseCfg(ms = 35, amp = 255),
        PulseCfg(ms = 180, amp = 0),
    )

    val hadoken = listOf(
        PulseCfg(ms = 50, amp = 110),
        PulseCfg(ms = 50, amp = 170),
        PulseCfg(ms = 90, amp = 255),
        PulseCfg(ms = 40, amp = 120),
        PulseCfg(ms = 200, amp = 0),
    )

    val baseball = listOf(
        PulseCfg(ms = 55, amp = 255),
        PulseCfg(ms = 25, amp = 150),
        PulseCfg(ms = 180, amp = 0),
    )

    val fishing = listOf(
        PulseCfg(ms = 30, amp = 140),
        PulseCfg(ms = 40, amp = 0),
        PulseCfg(ms = 50, amp = 220),
        PulseCfg(ms = 30, amp = 0),
        PulseCfg(ms = 40, amp = 180),
    )

    val spiderman = listOf(
        PulseCfg(ms = 22, amp = 240),
        PulseCfg(ms = 20, amp = 110),
        PulseCfg(ms = 120, amp = 0),
    )

    val motorcycle = listOf(
        PulseCfg(ms = 40, amp = 140),
        PulseCfg(ms = 25, amp = 190),
        PulseCfg(ms = 40, amp = 240),
        PulseCfg(ms = 25, amp = 200),
        PulseCfg(ms = 50, amp = 255),
    )

    val cola = listOf(
        PulseCfg(ms = 20, amp = 160),
        PulseCfg(ms = 30, amp = 0),
        PulseCfg(ms = 25, amp = 120),
        PulseCfg(ms = 30, amp = 0),
        PulseCfg(ms = 30, amp = 100),
    )

    val guitar = listOf(
        PulseCfg(ms = 25, amp = 200),
        PulseCfg(ms = 20, amp = 140),
        PulseCfg(ms = 25, amp = 220),
        PulseCfg(ms = 20, amp = 160),
        PulseCfg(ms = 40, amp = 240),
    )

    val camera = listOf(
        PulseCfg(ms = 18, amp = 230),
        PulseCfg(ms = 22, amp = 0),
        PulseCfg(ms = 15, amp = 140),
    )

    data class BaseAction(
        val key: String,
        val name: String,
        val waveform: List<PulseCfg>,
        val idleImageAsset: String,
        val activeImageAsset: String,
        val audioAssets: List<String>,
        val isPro: Boolean = false,
    )

    /** 全部 13 款原版 FingerGun 体感动作（基础 5 款 + 收费 PRO 8 款全解锁） */
    fun baseActionList(): List<BaseAction> = listOf(
        BaseAction(
            key = "gun",
            name = "手指枪",
            waveform = fingerGun,
            idleImageAsset = "fingergun/img/gun_idle.png",
            activeImageAsset = "fingergun/img/gun_act.png",
            audioAssets = listOf(
                "fingergun/audio/gun_fire.wav",
                "fingergun/audio/gun_shoot2.wav",
                "fingergun/audio/gun_fire.wav",
                "fingergun/audio/gun_shoot2.wav",
                "fingergun/audio/gun_fire.wav",
                "fingergun/audio/gun_reload.wav",
            ),
        ),
        BaseAction(
            key = "basketball",
            name = "空气投篮",
            waveform = basketball,
            idleImageAsset = "fingergun/img/basketball_idle.png",
            activeImageAsset = "fingergun/img/basketball_act.png",
            audioAssets = listOf(
                "fingergun/audio/basket_swish.wav",
                "fingergun/audio/basket_bank.wav",
                "fingergun/audio/basket_shoot.wav",
            ),
        ),
        BaseAction(
            key = "katana",
            name = "武士刀",
            waveform = katana,
            idleImageAsset = "fingergun/img/katana_idle.png",
            activeImageAsset = "fingergun/img/katana_act.png",
            audioAssets = listOf(
                "fingergun/audio/katana_slash.wav",
                "fingergun/audio/katana_miss.wav",
            ),
        ),
        BaseAction(
            key = "slap",
            name = "扇巴掌",
            waveform = slap,
            idleImageAsset = "fingergun/img/slap_idle.png",
            activeImageAsset = "fingergun/img/slap_act.png",
            audioAssets = listOf("fingergun/audio/slap.wav"),
        ),
        BaseAction(
            key = "whip",
            name = "挥鞭",
            waveform = whip,
            idleImageAsset = "fingergun/img/whip_idle.png",
            activeImageAsset = "fingergun/img/whip_act.png",
            audioAssets = listOf("fingergun/audio/whip.wav"),
        ),
        // ── 原版 PRO 收费模式（全解锁） ──
        BaseAction(
            key = "hadoken",
            name = "波动拳",
            waveform = hadoken,
            idleImageAsset = "fingergun/img/hadoken_idle.png",
            activeImageAsset = "fingergun/img/hadoken_act.png",
            audioAssets = listOf(
                "fingergun/audio/hadoken_charge.wav",
                "fingergun/audio/hadoken_fire.wav",
            ),
            isPro = true,
        ),
        BaseAction(
            key = "baseball",
            name = "棒球",
            waveform = baseball,
            idleImageAsset = "fingergun/img/baseball_idle.png",
            activeImageAsset = "fingergun/img/baseball_act.png",
            audioAssets = listOf(
                "fingergun/audio/baseball_hit.wav",
                "fingergun/audio/baseball_throw.wav",
            ),
            isPro = true,
        ),
        BaseAction(
            key = "fishing",
            name = "钓鱼",
            waveform = fishing,
            idleImageAsset = "fingergun/img/fishing_idle.png",
            activeImageAsset = "fingergun/img/fishing_act.png",
            audioAssets = listOf(
                "fingergun/audio/fishing_cast.wav",
                "fingergun/audio/fishing_catch.wav",
            ),
            isPro = true,
        ),
        BaseAction(
            key = "spiderman",
            name = "蜘蛛侠吐丝",
            waveform = spiderman,
            idleImageAsset = "fingergun/img/spiderman_idle.png",
            activeImageAsset = "fingergun/img/spiderman_act.png",
            audioAssets = listOf(
                "fingergun/audio/web1.wav",
                "fingergun/audio/web2.wav",
                "fingergun/audio/web3.wav",
            ),
            isPro = true,
        ),
        BaseAction(
            key = "moto",
            name = "摩托轰油门",
            waveform = motorcycle,
            idleImageAsset = "fingergun/img/moto_idle.png",
            activeImageAsset = "fingergun/img/moto_act.png",
            audioAssets = listOf(
                "fingergun/audio/moto_start.wav",
                "fingergun/audio/moto_rev1.wav",
                "fingergun/audio/moto_rev2.wav",
                "fingergun/audio/moto_runaway.wav",
            ),
            isPro = true,
        ),
        BaseAction(
            key = "cola",
            name = "喝可乐",
            waveform = cola,
            idleImageAsset = "fingergun/img/cola_idle.png",
            activeImageAsset = "fingergun/img/cola_act.png",
            audioAssets = listOf(
                "fingergun/audio/cola_open.wav",
                "fingergun/audio/cola_drink.wav",
                "fingergun/audio/cola_ahh.wav",
            ),
            isPro = true,
        ),
        BaseAction(
            key = "guitar",
            name = "空气吉他",
            waveform = guitar,
            idleImageAsset = "fingergun/img/guitar_idle.png",
            activeImageAsset = "fingergun/img/guitar_act.png",
            audioAssets = listOf("fingergun/audio/guitar.wav"),
            isPro = true,
        ),
        BaseAction(
            key = "camera",
            name = "相机拍照",
            waveform = camera,
            idleImageAsset = "fingergun/img/camera_idle.png",
            activeImageAsset = "fingergun/img/camera_act.png",
            audioAssets = listOf(
                "fingergun/audio/cam1.wav",
                "fingergun/audio/cam2.wav",
                "fingergun/audio/cam3.wav",
            ),
            isPro = true,
        ),
    )

    // ---------- 示例枪械 ----------

    fun rifleBurst(): List<PulseCfg> = listOf(
        PulseCfg(ms = 55, amp = 255),
        PulseCfg(ms = 25, amp = 90),
        PulseCfg(ms = 80, amp = 0),
    )

    fun handCannon(): List<PulseCfg> = listOf(
        PulseCfg(ms = 90, amp = 255),
        PulseCfg(ms = 40, amp = 110),
        PulseCfg(ms = 500, amp = 0),
    )

    fun valorantSpecial(): List<PulseCfg> = listOf(
        PulseCfg(ms = 80, amp = 100),
        PulseCfg(ms = 80, amp = 140),
        PulseCfg(ms = 80, amp = 180),
        PulseCfg(ms = 60, amp = 0),
        PulseCfg(ms = 50, amp = 255),
        PulseCfg(ms = 40, amp = 0),
        PulseCfg(ms = 50, amp = 255),
        PulseCfg(ms = 600, amp = 0),
    )

    fun defaultRifle(): GunConfig = GunConfig(
        id = "preset-rifle-01",
        name = "预设步枪",
        fireWaveform = rifleBurst(),
        killWaveform = listOf(PulseCfg(ms = 40, amp = 200), PulseCfg(ms = 60, amp = 0)),
        specialKillCount = 5,
        specialKillWaveform = valorantSpecial(),
        countMode = CountMode.PER_GUN,
        enableSpecialKill = true,
    )

    fun presetsForEditor(): List<Pair<String, List<PulseCfg>>> =
        baseActionList().map { it.name to it.waveform }

    fun encode(g: GunConfig): String = json.encodeToString(GunConfig.serializer(), g)
    fun decode(s: String): GunConfig = json.decodeFromString(GunConfig.serializer(), s)
}
