package com.hapticgun.companion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * Wear OS 原生蓝牙 Data Layer 全量资产下发通道：
 * 支持同步自定义枪械/刀皮名称、新增类型、皮肤展示图、击杀横幅图、普通/五杀音效及全局触发灵敏度。
 */
class ConfigSender(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    data class CustomMediaBundle(
        val iconUri: Uri? = null,
        val bannerUri: Uri? = null,
        val normalAudioUri: Uri? = null,
        val specialAudioUri: Uri? = null,
        val sensitivity: Float? = null,
    )

    fun findConnectedWatches(): Pair<Boolean, String> {
        return try {
            val nodes = Tasks.await(Wearable.getNodeClient(context).connectedNodes, 4, TimeUnit.SECONDS)
            if (nodes.isEmpty()) {
                false to "未检测到已连接的 Wear OS 手表（请确认蓝牙已连接）"
            } else {
                val names = nodes.joinToString(", ") { it.displayName }
                true to "已连接 Wear OS 手表：$names"
            }
        } catch (e: Exception) {
            false to "Wear OS 通道不可用：${e.message}"
        }
    }

    /** 单独同步全局触发灵敏度到手表 */
    fun syncSensitivity(sensitivity: Float): Pair<Boolean, String> {
        return try {
            val req = PutDataMapRequest.create("/hapticgun/sensitivity").apply {
                dataMap.putFloat("sensitivity", sensitivity)
                dataMap.putLong("ts", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Tasks.await(Wearable.getDataClient(context).putDataItem(req), 4, TimeUnit.SECONDS)

            val nodes = Tasks.await(Wearable.getNodeClient(context).connectedNodes, 4, TimeUnit.SECONDS)
            val bytes = String.format("%.2f", sensitivity).toByteArray(Charsets.UTF_8)
            for (n in nodes) {
                Tasks.await(
                    Wearable.getMessageClient(context).sendMessage(n.id, "/hapticgun/sensitivity", bytes),
                    4,
                    TimeUnit.SECONDS,
                )
            }
            true to "已同步灵敏度 ${String.format("%.2fx", sensitivity)} 到手表"
        } catch (e: Exception) {
            false to "灵敏度同步失败：${e.message}"
        }
    }

    /** 打包下发完整自定义枪械/刀皮 + 图片/横幅/音效资产到手表 */
    fun sendGunPackage(gun: GunConfig, media: CustomMediaBundle): Pair<Boolean, String> {
        return try {
            val payloadStr = json.encodeToString(GunConfig.serializer(), gun)
            val req = PutDataMapRequest.create("/gunpackage").apply {
                dataMap.putString("json", payloadStr)
                dataMap.putLong("ts", System.currentTimeMillis())
                media.sensitivity?.let { dataMap.putFloat("sensitivity", it) }

                media.iconUri?.let { uri ->
                    compressImageToPngBytes(uri, maxDim = 432)?.let { bytes ->
                        dataMap.putAsset("icon", Asset.createFromBytes(bytes))
                    }
                }
                media.bannerUri?.let { uri ->
                    compressImageToPngBytes(uri, maxDim = 432)?.let { bytes ->
                        dataMap.putAsset("banner", Asset.createFromBytes(bytes))
                    }
                }
                media.normalAudioUri?.let { uri ->
                    readRawBytes(uri, maxBytes = 4 * 1024 * 1024)?.let { bytes ->
                        dataMap.putAsset("audio_normal", Asset.createFromBytes(bytes))
                    }
                }
                media.specialAudioUri?.let { uri ->
                    readRawBytes(uri, maxBytes = 4 * 1024 * 1024)?.let { bytes ->
                        dataMap.putAsset("audio_special", Asset.createFromBytes(bytes))
                    }
                }
            }.asPutDataRequest().setUrgent()

            Tasks.await(Wearable.getDataClient(context).putDataItem(req), 12, TimeUnit.SECONDS)
            val nodes = Tasks.await(Wearable.getNodeClient(context).connectedNodes, 4, TimeUnit.SECONDS)
            if (nodes.isNotEmpty()) {
                true to "已打包同步「${gun.name}」[${gun.category}] 到 ${nodes.first().displayName}"
            } else {
                true to "已加入 Wear OS 队列，蓝牙重连后自动接收"
            }
        } catch (e: Exception) {
            false to "同步失败：${e.message}"
        }
    }

    private fun compressImageToPngBytes(uri: Uri, maxDim: Int): ByteArray? {
        return try {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return raw
            var sample = 1
            while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(
                raw,
                0,
                raw.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return raw
            val scale = minOf(maxDim.toFloat() / bmp.width, maxDim.toFloat() / bmp.height, 1f)
            val finalBmp = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else bmp
            val out = ByteArrayOutputStream()
            finalBmp.compress(Bitmap.CompressFormat.PNG, 95, out)
            if (finalBmp !== bmp) finalBmp.recycle()
            bmp.recycle()
            out.toByteArray()
        } catch (_: Exception) {
            null
        }
    }

    private fun readRawBytes(uri: Uri, maxBytes: Int): ByteArray? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inp ->
                val data = inp.readBytes()
                if (data.size <= maxBytes) data else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
