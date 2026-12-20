package com.hapticgun.watch

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

/**
 * 极轻量局域网 HTTP 接收服务（监听 8765 端口），用于接收手机端 HapticGun Companion 下发的自定义枪械 JSON。
 * 不依赖 Google Play Services，小米手机与 Galaxy Watch 7 同局域网直连 100% 必通。
 */
class GunSyncServer(
    private val context: Context,
    private val onGunReceived: (GunConfig) -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile
    private var running = false
    @Volatile
    private var serverSocket: ServerSocket? = null

    fun start() {
        if (running) return
        running = true
        executor.execute {
            try {
                val ss = ServerSocket(PORT)
                serverSocket = ss
                Log.i(TAG, "Listening on port $PORT (ip=${localIp()})")
                while (running) {
                    val client = try { ss.accept() } catch (_: Exception) { break }
                    handleClient(client)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Server stopped: ${e.message}")
            }
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 4000
            val inp = BufferedInputStream(socket.getInputStream())
            val headerBytes = ByteArrayOutputStream()
            var prev = 0
            var matched = 0
            while (true) {
                val b = inp.read()
                if (b == -1) break
                headerBytes.write(b)
                if ((matched == 0 && b == '\r'.code) ||
                    (matched == 1 && b == '\n'.code) ||
                    (matched == 2 && b == '\r'.code) ||
                    (matched == 3 && b == '\n'.code)
                ) {
                    matched++
                    if (matched == 4) break
                } else {
                    matched = if (b == '\r'.code) 1 else 0
                }
                prev = b
                if (headerBytes.size() > 16384) break
            }
            val headerText = headerBytes.toString("UTF-8")
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty()
            val contentLength = lines.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                ?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0

            val body = if (contentLength in 1..262144) {
                val buf = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = inp.read(buf, read, contentLength - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read, Charsets.UTF_8)
            } else ""

            val respBody = when {
                requestLine.startsWith("GET /ping") -> """{"ok":true,"app":"HapticGun","version":"0.6.0"}"""
                requestLine.startsWith("POST /gunconfig") && body.isNotBlank() -> {
                    val gun = Presets.decode(body)
                    ConfigStore.save(context, gun)
                    onGunReceived(gun)
                    """{"ok":true,"saved":"${gun.name.replace("\"", "")}"}"""
                }
                else -> """{"ok":false,"error":"unsupported"}"""
            }

            val respBytes = respBody.toByteArray(Charsets.UTF_8)
            val httpResp = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${respBytes.size}\r\n" +
                "Connection: close\r\n\r\n"
            socket.getOutputStream().write(httpResp.toByteArray(Charsets.UTF_8))
            socket.getOutputStream().write(respBytes)
            socket.getOutputStream().flush()
        } catch (e: Exception) {
            Log.w(TAG, "Client error: ${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    companion object {
        const val PORT = 8765
        private const val TAG = "GunSyncServer"

        fun localIp(): String {
            return try {
                val ifaces = NetworkInterface.getNetworkInterfaces() ?: return "未连 Wi-Fi"
                for (ni in ifaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    for (addr in ni.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            return addr.hostAddress ?: continue
                        }
                    }
                }
                "未连 Wi-Fi"
            } catch (_: Exception) {
                "未连 Wi-Fi"
            }
        }
    }
}
