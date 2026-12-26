package com.hapticgun.watch

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/**
 * 击杀事件处理器：振动与横幅在主线程零延迟触发，音效落地与解码全部走后台单线程，绝不阻塞 UI。
 */
class KillTracker(private val engine: HapticEngine, private val state: KillState = KillState()) {

    fun currentCount(gun: GunConfig): Int = when (gun.countMode) {
        CountMode.PER_GUN -> state.perGunCounts.getOrDefault(gun.id, 0)
        CountMode.GLOBAL -> state.globalCount
    }

    interface Listener {
        fun onKillProcessed(gun: GunConfig, special: Boolean, killNumber: Int = 0)
        fun onKillBanner(
            path: String?,
            isVideo: Boolean,
            killNumber: Int,
            isSpecial: Boolean,
            gunName: String,
        )
    }

    var listener: Listener? = null

    /** asset路径→本地文件 解析钩子（在后台音频线程调用） */
    var soundResolver: ((String) -> String?)? = null

    private fun resolveAudio(rawPath: String?): String? {
        if (rawPath.isNullOrBlank()) return null
        if (rawPath.startsWith("/") && File(rawPath).exists()) return rawPath
        return soundResolver?.invoke(rawPath)
    }

    fun onKill(gun: GunConfig, chromaIndex: Int = 0) {
        val (killN, special) = state.recordKill(gun)
        val skin = gun.skin

        val bannerList = skin?.killBanners.orEmpty()
        val chosenBanner = if (bannerList.isNotEmpty()) {
            bannerList[chromaIndex.coerceIn(bannerList.indices)]
        } else {
            skin?.killBanner
        }

        if (special) {
            val wf = gun.specialKillWaveform ?: gun.killWaveform
            engine.playWaveform(
                timings = LongArray(wf.size) { wf[it].ms },
                amplitudes = IntArray(wf.size) { wf[it].amp },
            )
            val rawSound = skin?.killSounds?.get(5)
                ?: skin?.killSounds?.values?.lastOrNull()
                ?: skin?.successiveSound
                ?: gun.specialKillSoundUri
            SoundPlayer.playAsync { resolveAudio(rawSound) }

            val bv = skin?.killBannerVideo
            if (bv != null) {
                listener?.onKillBanner(bv, isVideo = true, killNumber = killN, isSpecial = true, gunName = gun.name)
            } else {
                listener?.onKillBanner(chosenBanner, isVideo = false, killNumber = killN, isSpecial = true, gunName = gun.name)
            }
        } else {
            gun.killWaveform.let { wf ->
                engine.playWaveform(
                    timings = LongArray(wf.size) { wf[it].ms },
                    amplitudes = IntArray(wf.size) { wf[it].amp },
                )
            }
            val slot = ((killN - 1) % 5) + 1
            val rawSound = skin?.killSounds?.let { map ->
                map[slot] ?: map[slot.coerceAtMost(map.keys.maxOrNull() ?: 1)] ?: map.values.firstOrNull()
            } ?: gun.normalKillSoundUri
            SoundPlayer.playAsync { resolveAudio(rawSound) }

            listener?.onKillBanner(chosenBanner, isVideo = false, killNumber = killN, isSpecial = false, gunName = gun.name)
        }

        listener?.onKillProcessed(gun, special, killN)
    }

    fun reset() = state.reset()

    fun resetGun(gun: GunConfig) = state.resetGun(gun)
}

/** 后台线程音效播放器：使用 USAGE_MEDIA + FD 加载 + 失败自动重试，彻底杜绝偶发有震动无音效 */
object SoundPlayer {
    private val audioExecutor = Executors.newSingleThreadExecutor()
    @Volatile
    private var current: MediaPlayer? = null

    fun playAsync(pathProvider: () -> String?) {
        audioExecutor.execute {
            val path = pathProvider() ?: return@execute
            playInternal(path, retry = true)
        }
    }

    fun play(path: String) {
        audioExecutor.execute { playInternal(path, retry = true) }
    }

    private fun playInternal(path: String, retry: Boolean) {
        try {
            val file = File(path)
            if (!file.exists() || file.length() == 0L) {
                Log.w("SoundPlayer", "file missing or empty: $path")
                return
            }
            stopInternal()
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setVolume(1.0f, 1.0f)
                file.inputStream().use { fis ->
                    setDataSource(fis.fd)
                }
                setOnCompletionListener { player ->
                    if (current === player) current = null
                    runCatching { player.release() }
                }
                setOnErrorListener { player, what, extra ->
                    Log.w("SoundPlayer", "MediaPlayer error what=$what extra=$extra path=$path")
                    if (current === player) current = null
                    runCatching { player.release() }
                    true
                }
                prepare()
                start()
            }
            current = mp
            Log.i("SoundPlayer", "play OK: $path")
        } catch (e: Exception) {
            Log.w("SoundPlayer", "play failed (retry=$retry): $path", e)
            stopInternal()
            if (retry) {
                runCatching { Thread.sleep(40) }
                playInternal(path, retry = false)
            }
        }
    }

    private fun stopInternal() {
        val old = current
        current = null
        if (old != null) {
            runCatching { if (old.isPlaying) old.stop() }
            runCatching { old.reset() }
            runCatching { old.release() }
        }
    }

    fun stop() {
        audioExecutor.execute { stopInternal() }
    }
}

object ConfigStore {
    fun dir(ctx: android.content.Context): File = File(ctx.filesDir, "guns").apply { mkdirs() }

    fun save(ctx: android.content.Context, gun: GunConfig) {
        val f = File(dir(ctx), gun.id + ".json")
        f.writeText(Presets.encode(gun))
    }

    fun loadAll(ctx: android.content.Context): List<GunConfig> =
        dir(ctx).listFiles()?.filter { it.extension == "json" }?.mapNotNull {
            try { Presets.decode(it.readText()) } catch (_: Exception) { null }
        } ?: emptyList()

    fun delete(ctx: android.content.Context, id: String) {
        File(dir(ctx), "$id.json").delete()
    }
}

object SkinImporter {

    const val SKIN_DIR = "skins"

    fun skinDir(ctx: android.content.Context, skinName: String): File {
        val safe = skinName.replace(Regex("[^A-Za-z0-9 _-]"), "_")
        return File(ctx.filesDir, "$SKIN_DIR/$safe").apply { mkdirs() }
    }

    fun registerFile(ctx: android.content.Context, skinName: String, fileName: String, data: ByteArray): String {
        val dir = skinDir(ctx, skinName)
        val f = File(dir, fileName)
        f.writeBytes(data)
        return f.absolutePath
    }

    fun buildAssets(ctx: android.content.Context, skinName: String): SkinAssets {
        val dir = skinDir(ctx, skinName)
        val killSounds = mutableMapOf<Int, String>()
        var successive: String? = null
        val banners = mutableListOf<String>()
        var icon: String? = null
        dir.listFiles()?.forEach { f ->
            when {
                f.name.matches(Regex("Kill_([1-5])\\.mp3", RegexOption.IGNORE_CASE)) -> {
                    val n = Regex("Kill_([1-5])", RegexOption.IGNORE_CASE).find(f.name)!!.groupValues[1].toInt()
                    killSounds[n] = f.absolutePath
                }
                f.name.equals("Kill_Successive.mp3", ignoreCase = true) -> successive = f.absolutePath
                f.name.startsWith("Kill_Banner", ignoreCase = true) -> banners += f.absolutePath
                f.name.equals("displayIcon.png", ignoreCase = true) -> icon = f.absolutePath
            }
        }
        return SkinAssets(
            skinName = skinName,
            killSounds = killSounds,
            successiveSound = successive,
            killBanner = banners.firstOrNull(),
            killBanners = banners,
            displayIcon = icon,
        )
    }
}
