package com.hapticgun.companion

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.ZipFile

/** 与手表端 SkinAssets 同构 */
@Serializable
data class SkinAssets(
    val skinName: String,
    val killSounds: Map<Int, String> = emptyMap(),
    val successiveSound: String? = null,
    val killBanner: String? = null,
    val displayIcon: String? = null,
    val finisherVideo: String? = null,
)

/**
 * 皮肤导入器（手机端）—— 数据准备层。
 * 从素材 zip 解出指定皮肤文件 → 构建 SkinAssets JSON。
 * 推送到手表由 Data Layer 分文件传输，UI 按步触发。
 */
class SkinImporter {

    private val json = Json { ignoreUnknownKeys = true }

    fun extractFromZip(zipPath: String, skinFolder: String): List<File> {
        val outDir = File(context().cacheDir, "skin_export/$skinFolder").apply { mkdirs() }
        val zip = ZipFile(zipPath)
        val out = mutableListOf<File>()
        zip.entries().asSequence().forEach { e ->
            if (!e.isDirectory && e.name.contains(skinFolder)) {
                val flatName = e.name.substringAfter("$skinFolder/").replace("/", "_")
                val f = File(outDir, flatName)
                zip.getInputStream(e).use { input -> f.outputStream().use { input.copyTo(it) } }
                out.add(f)
            }
        }
        zip.close()
        return out
    }

    fun buildAssets(skinName: String, files: List<File>): SkinAssets {
        val killSounds = files.filter { it.name.matches(Regex("Kill_[1-5]\\.mp3")) }
            .associate {
                val n = Regex("Kill_([1-5])").find(it.name)!!.groupValues[1].toInt()
                n to it.name
            }
        return SkinAssets(
            skinName = skinName,
            killSounds = killSounds,
            successiveSound = files.firstOrNull { it.name == "Kill_Successive.mp3" }?.name,
            killBanner = files.firstOrNull { it.name.startsWith("Kill_Banner") }?.name,
            displayIcon = files.firstOrNull { it.name == "displayIcon.png" }?.name,
        )
    }

    fun encodeAssets(assets: SkinAssets): String = json.encodeToString(SkinAssets.serializer(), assets)

    companion object {
        @Volatile private var ctx: Context? = null
        fun init(c: Context) { ctx = c }
        fun context(): Context = ctx ?: throw IllegalStateException("SkinImporter.init not called")
    }
}
