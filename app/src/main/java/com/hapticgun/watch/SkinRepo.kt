package com.hapticgun.watch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.util.concurrent.Executors

/**
 * 皮肤仓库 —— 主源 = APK 内置 assets/skins/<皮肤名>/（免存储权限）。
 * 标注「不完全开发」皮肤（无专属皮肤渲染图或无专属官方击杀横幅），支持默认隐藏与一键显示。
 */
object SkinRepo {

    private const val ASSET_ROOT = "skins"
    @Volatile
    private var cached: List<Skin>? = null
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val bitmapCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    /** 源头缺少专属皮肤图或专属横幅/音效的「不完全开发」皮肤集合（默认隐藏，可在设置/顶部开关开启） */
    private val INCOMPLETE_SKIN_NAMES = setOf(
        // 仅通用武器轮廓图（来自 01 音效小包，无专属枪皮图）
        "掠夺者 暴徒", "光谱 幻象", "故障艺术 暴徒", "上古龙炎 暴徒", "离子 幻象",
        "虚空遗器 暴徒", "奇点 幻象", "光明哨兵 暴徒", "弃王遗思 暴徒", "般若假面 幻象",
        // 源头缺失专属横幅或音效（由默认横幅/同系列音效兜底）
        "冠军 2022 幻象", "冠军 2022 蝴蝶刀",
        "冠军 2023 暴徒", "冠军 2023 苦无",
        "冠军 2026 风云断",
        "圣契命澜 暴徒", "圣契命澜 套装刀",
        "噬魂镰刀", "天罚之锤", "异星猎手小刀",
    )

    data class Skin(
        val name: String,
        val displayIconPath: String?,
        val bannerPath: String?,
        val bannerPaths: List<String>,
        val bannerVideoPath: String?,
        val killSounds: Map<Int, String>,
        val successiveSound: String?,
        val isIncomplete: Boolean = false,
    ) {
        private val cachedGunConfig: GunConfig by lazy {
            GunConfig(
                id = "skin-$name",
                name = name,
                fireWaveform = Presets.rifleBurst(),
                killWaveform = listOf(PulseCfg(ms = 40, amp = 200), PulseCfg(ms = 60, amp = 0)),
                specialKillCount = 5,
                specialKillWaveform = Presets.valorantSpecial(),
                countMode = CountMode.PER_GUN,
                enableSpecialKill = true,
                skin = SkinAssets(
                    skinName = name,
                    killSounds = killSounds,
                    successiveSound = successiveSound,
                    killBanner = bannerPath,
                    killBanners = bannerPaths,
                    killBannerVideo = bannerVideoPath,
                    displayIcon = displayIconPath,
                ),
            )
        }

        fun gunConfig(): GunConfig = cachedGunConfig
    }

    fun preloadAsync(ctx: Context) {
        val appCtx = ctx.applicationContext
        ioExecutor.execute { listSkins(appCtx) }
    }

    fun listSkins(ctx: Context): List<Skin> {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val out = mutableListOf<Skin>()
            val dirs = ctx.assets.list(ASSET_ROOT)?.sorted() ?: emptyList()
            for (skin in dirs) {
                val base = "$ASSET_ROOT/$skin"
                val rootFiles = ctx.assets.list(base)?.toList() ?: emptyList()
                val img = ctx.assets.list("$base/img")?.sorted() ?: emptyList()
                val aud = ctx.assets.list("$base/audio")?.toList() ?: emptyList()
                if (img.isEmpty() && aud.isEmpty() && rootFiles.isEmpty()) continue

                val banners = mutableListOf<String>()
                if ("banner.png" in img) banners += "$base/img/banner.png"
                img.filter { it.startsWith("banner_") && it.endsWith(".png") }
                    .forEach { banners += "$base/img/$it" }

                out += Skin(
                    name = skin,
                    displayIconPath = if ("displayIcon.png" in img) "$base/img/displayIcon.png" else null,
                    bannerPath = banners.firstOrNull(),
                    bannerPaths = banners,
                    bannerVideoPath = if ("banner_video.mp4" in rootFiles) "$base/banner_video.mp4" else null,
                    killSounds = (1..5).mapNotNull { n ->
                        if ("kill_$n.mp3" in aud) n to "$base/audio/kill_$n.mp3" else null
                    }.toMap(),
                    successiveSound = if ("kill_successive.mp3" in aud) "$base/audio/kill_successive.mp3" else null,
                    isIncomplete = skin in INCOMPLETE_SKIN_NAMES,
                )
            }
            cached = out
            return out
        }
    }

    fun getCachedBitmap(path: String, maxDim: Int = 360): Bitmap? =
        bitmapCache.get("$path@$maxDim")

    fun decodeAsset(ctx: Context, path: String, maxDim: Int = 360): Bitmap? {
        val key = "$path@$maxDim"
        bitmapCache.get(key)?.let { return it }
        return try {
            val isLocalFile = path.startsWith("/")
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (isLocalFile) {
                BitmapFactory.decodeFile(path, opts)
            } else {
                ctx.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
            }
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = if (isLocalFile) {
                BitmapFactory.decodeFile(path, decodeOpts)
            } else {
                ctx.assets.open(path).use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            }
            if (bmp != null) bitmapCache.put(key, bmp)
            bmp
        } catch (_: Exception) {
            null
        }
    }

    fun decodeAssetAsync(ctx: Context, path: String, maxDim: Int = 360, onResult: (Bitmap?) -> Unit) {
        val hit = getCachedBitmap(path, maxDim)
        if (hit != null) {
            onResult(hit)
            return
        }
        val appCtx = ctx.applicationContext
        ioExecutor.execute {
            val bmp = decodeAsset(appCtx, path, maxDim)
            onResult(bmp)
        }
    }

    fun assetToFile(ctx: Context, assetPath: String, name: String): File? = try {
        val safeName = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val f = File(ctx.filesDir, "skin_media/$safeName").apply {
            parentFile?.mkdirs()
        }
        if (!f.exists() || f.length() == 0L) {
            ctx.assets.open(assetPath).use { inp ->
                f.outputStream().use { inp.copyTo(it) }
            }
        }
        f
    } catch (e: Exception) {
        android.util.Log.w("SkinRepo", "assetToFile failed: $assetPath", e)
        null
    }
}
