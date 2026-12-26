package com.hapticgun.watch

import android.content.Intent
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Wear OS 原生蓝牙 / Data Layer 全量同步服务：
 * - /gunpackage : 接收完整自定义枪械/刀皮（JSON + 皮肤图 Asset + 击杀横幅 Asset + 1~5杀/终结音效 Asset + 新增分类）
 * - /gunconfig  : 兼容纯 JSON 快速下发
 * - /hapticgun/sensitivity : 接收手机端实时调节的触发灵敏度
 */
class WearGunListenerService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            PATH_PING -> {
                val reply = """{"ok":true,"app":"HapticGun","version":"0.8.0"}""".toByteArray(Charsets.UTF_8)
                Wearable.getMessageClient(this).sendMessage(event.sourceNodeId, PATH_PONG, reply)
            }
            PATH_SENSITIVITY -> {
                val sens = String(event.data, Charsets.UTF_8).trim().toFloatOrNull()
                if (sens != null) {
                    applySensitivitySync(sens)
                }
            }
            PATH_GUN_CONFIG -> {
                val jsonStr = String(event.data, Charsets.UTF_8)
                saveJsonOnly(jsonStr)
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (ev in dataEvents) {
            if (ev.type != DataEvent.TYPE_CHANGED) continue
            val path = ev.dataItem.uri.path ?: continue
            val map = DataMapItem.fromDataItem(ev.dataItem).dataMap
            when (path) {
                PATH_GUN_PACKAGE -> handleGunPackage(map)
                PATH_GUN_CONFIG -> {
                    val jsonStr = map.getString("json")
                    if (!jsonStr.isNullOrBlank()) saveJsonOnly(jsonStr)
                }
                PATH_SENSITIVITY -> {
                    if (map.containsKey("sensitivity")) {
                        applySensitivitySync(map.getFloat("sensitivity"))
                    }
                }
            }
        }
    }

    private fun handleGunPackage(map: com.google.android.gms.wearable.DataMap) {
        try {
            val jsonStr = map.getString("json") ?: return
            var gun = Presets.decode(jsonStr)
            val safeId = gun.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val skinDir = File(applicationContext.filesDir, "custom_skins/$safeId").apply { mkdirs() }

            fun saveAsset(key: String, outName: String): String? {
                val asset: Asset = map.getAsset(key) ?: return null
                return try {
                    val resp = Tasks.await(
                        Wearable.getDataClient(this).getFdForAsset(asset),
                        15,
                        TimeUnit.SECONDS,
                    )
                    val outFile = File(skinDir, outName)
                    resp.inputStream.use { inp ->
                        outFile.outputStream().use { inp.copyTo(it) }
                    }
                    resp.release()
                    outFile.absolutePath
                } catch (e: Exception) {
                    Log.w(TAG, "saveAsset($key) failed: ${e.message}")
                    null
                }
            }

            val iconPath = saveAsset("icon", "displayIcon.png") ?: gun.skin?.displayIcon
            val bannerPath = saveAsset("banner", "banner.png") ?: gun.skin?.killBanner

            val killSounds = gun.skin?.killSounds.orEmpty().toMutableMap()
            val commonAudio = saveAsset("audio_normal", "kill_normal.audio")
            if (commonAudio != null) {
                for (n in 1..4) killSounds[n] = commonAudio
                if (!killSounds.containsKey(5)) killSounds[5] = commonAudio
            }
            for (n in 1..5) {
                saveAsset("kill_$n", "kill_$n.audio")?.let { killSounds[n] = it }
            }
            val specialAudio = saveAsset("audio_special", "kill_5_special.audio")
                ?: saveAsset("kill_successive", "kill_successive.audio")
            if (specialAudio != null) {
                killSounds[5] = specialAudio
            }

            val mergedSkin = SkinAssets(
                skinName = gun.name,
                killSounds = killSounds,
                successiveSound = specialAudio ?: gun.skin?.successiveSound,
                killBanner = bannerPath,
                killBanners = listOfNotNull(bannerPath),
                killBannerVideo = null,
                displayIcon = iconPath,
            )
            gun = gun.copy(skin = mergedSkin)
            ConfigStore.save(applicationContext, gun)
            Log.i(TAG, "Synced full gun package: ${gun.name} [cat=${gun.category}] icon=${iconPath != null} banner=${bannerPath != null} sounds=${killSounds.size}")

            if (map.containsKey("sensitivity")) {
                val sens = map.getFloat("sensitivity")
                if (sens in 0.40f..2.00f) applySensitivitySync(sens)
            }

            sendBroadcast(
                Intent(ACTION_GUN_SYNCED)
                    .setPackage(packageName)
                    .putExtra(EXTRA_GUN_NAME, gun.name)
                    .putExtra(EXTRA_CATEGORY, gun.category)
            )
        } catch (e: Exception) {
            Log.w(TAG, "handleGunPackage failed: ${e.message}", e)
        }
    }

    private fun saveJsonOnly(jsonStr: String) {
        try {
            val gun = Presets.decode(jsonStr)
            ConfigStore.save(applicationContext, gun)
            sendBroadcast(
                Intent(ACTION_GUN_SYNCED)
                    .setPackage(packageName)
                    .putExtra(EXTRA_GUN_NAME, gun.name)
                    .putExtra(EXTRA_CATEGORY, gun.category)
            )
        } catch (e: Exception) {
            Log.w(TAG, "saveJsonOnly failed: ${e.message}")
        }
    }

    private fun applySensitivitySync(raw: Float) {
        val clamped = (kotlin.math.round(raw * 20f) / 20f).coerceIn(0.40f, 1.80f)
        getSharedPreferences("hapticgun_prefs", MODE_PRIVATE)
            .edit().putFloat("custom_sensitivity", clamped).apply()
        sendBroadcast(
            Intent(ACTION_SENSITIVITY_SYNCED)
                .setPackage(packageName)
                .putExtra(EXTRA_SENSITIVITY, clamped)
        )
    }

    companion object {
        private const val TAG = "WearGunSync"
        const val PATH_GUN_PACKAGE = "/gunpackage"
        const val PATH_GUN_CONFIG = "/gunconfig"
        const val PATH_SENSITIVITY = "/hapticgun/sensitivity"
        const val PATH_PING = "/hapticgun/ping"
        const val PATH_PONG = "/hapticgun/pong"
        const val ACTION_GUN_SYNCED = "com.hapticgun.watch.ACTION_GUN_SYNCED"
        const val ACTION_SENSITIVITY_SYNCED = "com.hapticgun.watch.ACTION_SENSITIVITY_SYNCED"
        const val EXTRA_GUN_NAME = "gun_name"
        const val EXTRA_CATEGORY = "gun_category"
        const val EXTRA_SENSITIVITY = "sensitivity"
    }
}
