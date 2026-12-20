package com.hapticgun.companion

import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

/**
 * 局域网直连配置下发通道（对接手表端 GunSyncServer:8765，免 GMS 依赖，小米手机 100% 必通）。
 */
class ConfigSender {

    private val json = Json { ignoreUnknownKeys = true }

    fun ping(hostIp: String, port: Int = 8765): Pair<Boolean, String> {
        return try {
            val conn = (URL("http://${hostIp.trim()}:$port/ping").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 3000
            }
            val code = conn.responseCode
            val body = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            (code == 200) to body
        } catch (e: Exception) {
            false to (e.message ?: "连接失败")
        }
    }

    fun sendGunConfig(hostIp: String, gun: GunConfig, port: Int = 8765): Pair<Boolean, String> {
        return try {
            val payload = json.encodeToString(GunConfig.serializer(), gun).toByteArray(Charsets.UTF_8)
            val conn = (URL("http://${hostIp.trim()}:$port/gunconfig").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 4000
                readTimeout = 4000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setFixedLengthStreamingMode(payload.size)
            }
            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            val body = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            (code == 200) to body
        } catch (e: Exception) {
            false to (e.message ?: "下发失败")
        }
    }
}
