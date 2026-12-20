package com.hapticgun.companion

import android.content.Context
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.serialization.json.Json

/**
 * 配置下发通道：Wearable Data Layer（MessageClient 亦可，DataMap 自带时间戳防重放）。
 *
 * 协议：
 *   路径 /gunconfig
 *   DataMap key "json" = GunConfig JSON
 * 手表端 ConfigListenerService 收到后解析并存 filesDir。
 *
 * 注意：要求手表与手机安装【同包名】App？不——Data Layer 的发送方可以是手机上的
 * com.hapticgun.companion，接收方手表 App 的包名需与手机端一致才能被默认节点路由。
 * 因此手表端 applicationId 也用 com.hapticgun.companion（或发送时指定 node）。
 * 为简单起见：两端统一包名 com.hapticgun（手机与手表不同 APK、同包名）。
 */
class ConfigSender(context: Context) {

    private val dataClient: DataClient = Wearable.getDataClient(context)
    private val json = Json { ignoreUnknownKeys = true }

    fun sendGunConfig(gun: GunConfig) {
        val jsonStr = json.encodeToString(GunConfig.serializer(), gun)
        val request = PutDataMapRequest.create("/gunconfig").apply {
            dataMap.putString("json", jsonStr)
            dataMap.putLong("ts", System.currentTimeMillis())
        }
        dataClient.putDataItem(request.asPutDataRequest())
    }

    /** 列出手表端当前配置（通过 MessageClient 请求-响应，后续实现） */
    // suspend fun listWatchConfigs(): List<GunConfig> = ...
}
