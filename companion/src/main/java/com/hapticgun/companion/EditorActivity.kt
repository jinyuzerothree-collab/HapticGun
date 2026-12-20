package com.hapticgun.companion

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * HapticGun 手机端自定义枪械编辑器 v0.6.0（暗夜极简风 + 局域网直连手表同步）。
 */
class EditorActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private val sender = ConfigSender()

    private val waveformPresets = listOf(
        "步枪连发" to listOf(PulseCfg(55, 255), PulseCfg(25, 90), PulseCfg(80, 0)),
        "手炮重击" to listOf(PulseCfg(90, 255), PulseCfg(40, 110), PulseCfg(200, 0)),
        "轻快点射" to listOf(PulseCfg(28, 220), PulseCfg(35, 0), PulseCfg(28, 200)),
        "重锤脉冲" to listOf(PulseCfg(70, 255), PulseCfg(30, 0), PulseCfg(70, 255)),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("hapticgun_editor", MODE_PRIVATE)
        val savedIp = prefs.getString("watch_ip", "192.168.3.95") ?: "192.168.3.95"

        val bgDark = Color.parseColor("#0B0E14")
        val cardColor = Color.parseColor("#151A24")
        val borderColor = Color.parseColor("#262E3E")
        val accentRed = Color.parseColor("#FF4655")
        val accentCyan = Color.parseColor("#38BDF8")
        val textWhite = Color.parseColor("#F1F5F9")
        val textMuted = Color.parseColor("#94A3B8")

        fun cardBg(fill: Int = cardColor, stroke: Int = borderColor, radiusDp: Float = 16f): GradientDrawable {
            val d = resources.displayMetrics.density
            return GradientDrawable().apply {
                setColor(fill)
                setStroke((1.2f * d).toInt(), stroke)
                cornerRadius = radiusDp * d
            }
        }

        fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgDark)
            setPadding(dp(20), dp(44), dp(20), dp(36))
        }

        val titleView = TextView(this).apply {
            text = "HapticGun 手机编辑器"
            textSize = 22f
            setTextColor(textWhite)
            setPadding(0, 0, 0, dp(4))
        }
        val subView = TextView(this).apply {
            text = "v0.6.0 · 局域网直连手表下发自定义枪械 · 酷安 @雪糕 Ovo"
            textSize = 12f
            setTextColor(textMuted)
            setPadding(0, 0, 0, dp(18))
        }

        val statusView = TextView(this).apply {
            text = "请先在手表打开 HapticGun（自动监听 8765 端口）"
            textSize = 12f
            setTextColor(accentCyan)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = cardBg()
        }

        fun styledInput(hintText: String, initial: String = "", numeric: Boolean = false): EditText =
            EditText(this).apply {
                hint = hintText
                setHintTextColor(textMuted)
                setTextColor(textWhite)
                setText(initial)
                textSize = 15f
                if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
                background = cardBg()
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }

        val ipInput = styledInput("手表 Wi-Fi IP（手表「自定义枪械」页可见）", savedIp)
        val nameInput = styledInput("自定义枪械名称（如：黑波 2.0 暴徒）")
        val killInput = styledInput("第几杀触发特殊特效（默认 5）", "5", numeric = true)

        var countMode = CountMode.PER_GUN
        var wfIdx = 0

        fun styledBtn(label: String, fill: Int = cardColor, stroke: Int = borderColor): Button =
            Button(this).apply {
                text = label
                isAllCaps = false
                setTextColor(textWhite)
                textSize = 14f
                background = cardBg(fill, stroke, 14f)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                gravity = Gravity.CENTER
            }

        val pingBtn = styledBtn("测试连接手表")
        val modeBtn = styledBtn("计数模式：单枪累计（点击切换）")
        val wfBtn = styledBtn("振感风格：${waveformPresets[0].first}（点击切换）")
        val sendBtn = styledBtn("一键下发到手表", fill = accentRed, stroke = accentRed)

        pingBtn.setOnClickListener {
            val ip = ipInput.text.toString().trim()
            prefs.edit().putString("watch_ip", ip).apply()
            statusView.text = "正在连接 $ip:8765 ..."
            io.execute {
                val (ok, msg) = sender.ping(ip)
                runOnUiThread {
                    statusView.text = if (ok) "✓ 已连接手表 ($ip:8765)" else "✗ 连接失败：$msg"
                    statusView.setTextColor(if (ok) Color.parseColor("#4ADE80") else accentRed)
                }
            }
        }

        modeBtn.setOnClickListener {
            countMode = if (countMode == CountMode.PER_GUN) CountMode.GLOBAL else CountMode.PER_GUN
            modeBtn.text = if (countMode == CountMode.PER_GUN)
                "计数模式：单枪累计（点击切换）" else "计数模式：全局累计（点击切换）"
        }

        wfBtn.setOnClickListener {
            wfIdx = (wfIdx + 1) % waveformPresets.size
            wfBtn.text = "振感风格：${waveformPresets[wfIdx].first}（点击切换）"
        }

        sendBtn.setOnClickListener {
            val ip = ipInput.text.toString().trim()
            prefs.edit().putString("watch_ip", ip).apply()
            val gun = GunConfig(
                id = "custom-${System.currentTimeMillis()}",
                name = nameInput.text.toString().trim().ifBlank { "自定义枪械" },
                fireWaveform = waveformPresets[wfIdx].second,
                killWaveform = listOf(PulseCfg(40, 210), PulseCfg(60, 0)),
                specialKillCount = (killInput.text.toString().toIntOrNull() ?: 5).coerceIn(1, 20),
                specialKillWaveform = listOf(
                    PulseCfg(80, 100), PulseCfg(80, 140), PulseCfg(80, 180),
                    PulseCfg(60, 0), PulseCfg(50, 255), PulseCfg(40, 0),
                    PulseCfg(50, 255), PulseCfg(500, 0),
                ),
                countMode = countMode,
            )
            statusView.text = "正在下发「${gun.name}」到 $ip ..."
            io.execute {
                val (ok, msg) = sender.sendGunConfig(ip, gun)
                runOnUiThread {
                    if (ok) {
                        statusView.text = "✓ 已下发「${gun.name}」到手表「自定义枪械」分组！"
                        statusView.setTextColor(Color.parseColor("#4ADE80"))
                        Toast.makeText(this, "下发成功：${gun.name}", Toast.LENGTH_SHORT).show()
                    } else {
                        statusView.text = "✗ 下发失败：$msg"
                        statusView.setTextColor(accentRed)
                    }
                }
            }
        }

        fun gap(view: android.view.View, topDp: Int = 12) {
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(topDp) }
            root.addView(view, lp)
        }

        root.addView(titleView)
        root.addView(subView)
        root.addView(statusView)
        gap(ipInput, 14)
        gap(pingBtn, 10)
        gap(nameInput, 16)
        gap(killInput, 10)
        gap(modeBtn, 12)
        gap(wfBtn, 10)
        gap(sendBtn, 18)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(bgDark)
            addView(root)
        })
    }
}
