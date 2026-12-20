package com.hapticgun.watch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.util.concurrent.Executors

/**
 * 皮肤仓库 —— 主源 = APK 内置 assets/skins/<皮肤名>/（免存储权限）。
 * 内置 8MB 位图 LruCache 与后台预热，彻底消除主线程 I/O 与重复解图卡顿。
 */
object SkinRepo {

    private const val ASSET_ROOT = "skins"
    @Volatile
    private var cached: List<Skin>? = null
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val bitmapCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    data class Skin(
        val name: String,
        val displayIconPath: String?,
        val bannerPath: String?,
        val bannerPaths: List<String>,
        val bannerVideoPath: String?,
        val killSounds: Map<Int, String>,
        val successiveSound: String?,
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

    /** App 启动时在后台预扫皮肤目录，避免首次点进「无畏契约」主线程卡顿 */
    fun preloadAsync(ctx: Context) {
        val appCtx = ctx.applicationContext
        ioExecutor.execute { listSkins(appCtx) }
    }

    /** 枚举 assets/skins/ 下所有皮肤目录（带内存缓存） */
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
                )
            }
            cached = out
            return out
        }
    }

    /** 零耗时读取内存缓存位图 */
    fun getCachedBitmap(path: String, maxDim: Int = 360): Bitmap? =
        bitmapCache.get("$path@$maxDim")

    /** 解码 asset 位图（优先命中 8MB LruCache，未命中时缩小到 maxDim 解码并缓存） */
    fun decodeAsset(ctx: Context, path: String, maxDim: Int = 360): Bitmap? {
        val key = "$path@$maxDim"
        bitmapCache.get(key)?.let { return it }
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1
            while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
            val bmp = ctx.assets.open(path).use {
                BitmapFactory.decodeStream(
                    it,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                )
            }
            if (bmp != null) bitmapCache.put(key, bmp)
            bmp
        } catch (_: Exception) {
            null
        }
    }

    /** 异步解码并写入缓存 */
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

    /** 复制 asset 到私有文件（建议在后台线程调用） */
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
