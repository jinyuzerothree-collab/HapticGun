package com.hapticgun.companion

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * HapticGun 手机端全功能编辑器 v0.8.0（Apple iOS 18 深色极简风 + 全面屏无白条）：
 * - 新增枪械 / 刀皮名称 & 自由选择或新增类型（暴徒/幻象/近战刀/自定义/任意新类型）
 * - 导入自定义皮肤展示图、击杀横幅特效图、普通击杀音效、5杀终结音效
 * - 实时调节并同步手表触发灵敏度（Wear OS 原生蓝牙 Data Layer 打包下发）
 */
class EditorActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private lateinit var sender: ConfigSender

    private var iconUri: Uri? = null
    private var bannerUri: Uri? = null
    private var normalAudioUri: Uri? = null
    private var specialAudioUri: Uri? = null

    private lateinit var iconRow: TextView
    private lateinit var bannerRow: TextView
    private lateinit var normalAudioRow: TextView
    private lateinit var specialAudioRow: TextView

    private val waveformPresets = listOf(
        "步枪连发" to listOf(PulseCfg(55, 255), PulseCfg(25, 90), PulseCfg(80, 0)),
        "手炮重击" to listOf(PulseCfg(90, 255), PulseCfg(40, 110), PulseCfg(200, 0)),
        "轻快点射" to listOf(PulseCfg(28, 220), PulseCfg(35, 0), PulseCfg(28, 200)),
        "重锤脉冲" to listOf(PulseCfg(70, 255), PulseCfg(30, 0), PulseCfg(70, 255)),
    )

    private val quickCategories = listOf("暴徒", "幻象", "近战刀", "自定义")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 真正全面屏沉浸：透明状态栏与底部小白条
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }

        sender = ConfigSender(this)

        val bgBlack = Color.parseColor("#000000")
        val cardFill = Color.parseColor("#1C1C1E")
        val dividerColor = Color.parseColor("#2C2C2E")
        val iosBlue = Color.parseColor("#0A84FF")
        val iosGreen = Color.parseColor("#30D158")
        val iosOrange = Color.parseColor("#FF9F0A")
        val iosRed = Color.parseColor("#FF453A")
        val labelPrimary = Color.parseColor("#FFFFFF")
        val labelSecondary = Color.parseColor("#8E8E93")

        fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

        fun roundedBg(fill: Int, radiusDp: Float = 14f): GradientDrawable {
            val d = resources.displayMetrics.density
            return GradientDrawable().apply {
                setColor(fill)
                cornerRadius = radiusDp * d
            }
        }

        fun divider(): View = View(this).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        }

        fun sectionHeader(text: String): TextView = TextView(this).apply {
            this.text = text
            textSize = 12f
            setTextColor(labelSecondary)
            setPadding(dp(12), dp(18), dp(12), dp(6))
        }

        fun iosCard(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(cardFill, 16f)
            setPadding(dp(16), dp(6), dp(16), dp(6))
        }

        fun iosInput(hintText: String, initial: String = "", numeric: Boolean = false): EditText =
            EditText(this).apply {
                hint = hintText
                setHintTextColor(labelSecondary)
                setTextColor(labelPrimary)
                setText(initial)
                textSize = 15f
                background = null
                if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
                setPadding(0, dp(13), 0, dp(13))
            }

        fun iosRow(text: String, textColor: Int = labelPrimary): TextView = TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(textColor)
            setPadding(0, dp(14), 0, dp(14))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgBlack)
        }

        val titleView = TextView(this).apply {
            text = "HapticGun"
            textSize = 30f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(labelPrimary)
        }
        val subView = TextView(this).apply {
            text = "自定义皮肤 · 音效 · 分类 · 灵敏度同步 · v0.8.0"
            textSize = 13f
            setTextColor(labelSecondary)
            setPadding(0, dp(4), 0, dp(12))
        }

        // 1. 连接状态卡
        val statusCard = iosCard().apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }
        val statusView = TextView(this).apply {
            text = "正在检测 Wear OS 手表..."
            textSize = 14f
            setTextColor(iosBlue)
        }
        val refreshHint = TextView(this).apply {
            text = "点击刷新蓝牙连接状态"
            textSize = 12f
            setTextColor(labelSecondary)
            setPadding(0, dp(4), 0, 0)
        }
        statusCard.addView(statusView)
        statusCard.addView(refreshHint)

        // 2. 枪械/刀皮与分类卡
        val infoCard = iosCard()
        val nameInput = iosInput("武器/皮肤名称（如：黑波 2.0 暴徒 / 自定义蝴蝶刀）")
        val categoryInput = iosInput("所属分类（可直接输入新增类型，如：狙击枪）", "自定义")
        var quickCatIdx = 3
        val quickCatRow = iosRow("快捷切换类型：暴徒 / 幻象 / 近战刀 / 自定义 ›", iosBlue)
        val killInput = iosInput("第几杀触发特殊特效（默认 5）", "5", numeric = true)
        var countMode = CountMode.PER_GUN
        var wfIdx = 0
        val modeRow = iosRow("计数模式：单枪累计")
        val wfRow = iosRow("振感波形：${waveformPresets[0].first}")

        infoCard.addView(nameInput)
        infoCard.addView(divider())
        infoCard.addView(categoryInput)
        infoCard.addView(divider())
        infoCard.addView(quickCatRow)
        infoCard.addView(divider())
        infoCard.addView(killInput)
        infoCard.addView(divider())
        infoCard.addView(modeRow)
        infoCard.addView(divider())
        infoCard.addView(wfRow)

        // 3. 自定义素材导入卡（皮肤图 / 横幅 / 音效）
        val mediaCard = iosCard()
        iconRow = iosRow("枪械/刀皮展示图：点击从相册选择 ›")
        bannerRow = iosRow("击杀横幅特效图：点击从相册选择 ›")
        normalAudioRow = iosRow("普通击杀音效 (MP3/WAV)：点击选择 ›")
        specialAudioRow = iosRow("五杀终结音效 (MP3/WAV)：点击选择 ›")

        mediaCard.addView(iconRow)
        mediaCard.addView(divider())
        mediaCard.addView(bannerRow)
        mediaCard.addView(divider())
        mediaCard.addView(normalAudioRow)
        mediaCard.addView(divider())
        mediaCard.addView(specialAudioRow)

        // 4. 手表触发灵敏度远程自定义卡
        val sensCard = iosCard().apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }
        var currentSens = 1.00f
        val sensLabel = TextView(this).apply {
            text = "手表触发灵敏度：1.00x（越小越灵敏）"
            textSize = 14f
            setTextColor(labelPrimary)
        }
        val sensSeek = SeekBar(this).apply {
            max = 24 // 0.40 ~ 1.60, step 0.05
            progress = 12 // 1.00x
            setPadding(0, dp(12), 0, dp(12))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    currentSens = 0.40f + p * 0.05f
                    sensLabel.text = String.format("手表触发灵敏度：%.2fx（越小越灵敏）", currentSens)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        val syncSensBtn = Button(this).apply {
            text = "仅同步触发灵敏度到手表"
            isAllCaps = false
            textSize = 14f
            setTextColor(iosBlue)
            background = roundedBg(Color.parseColor("#2C2C2E"), 12f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            stateListAnimator = null
        }
        sensCard.addView(sensLabel)
        sensCard.addView(sensSeek)
        sensCard.addView(syncSensBtn)

        // 5. 主下发按钮
        val sendBtn = Button(this).apply {
            text = "打包同步枪械、皮肤与音效到手表"
            isAllCaps = false
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBg(iosBlue, 14f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            gravity = Gravity.CENTER
            stateListAnimator = null
        }

        val footerView = TextView(this).apply {
            text = "酷安 @雪糕 Ovo · Wear OS 原生蓝牙通道"
            textSize = 11f
            setTextColor(labelSecondary)
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(8))
        }

        fun refreshWatchStatus() {
            statusView.text = "正在检测 Wear OS 手表..."
            statusView.setTextColor(iosBlue)
            io.execute {
                val (ok, msg) = sender.findConnectedWatches()
                runOnUiThread {
                    statusView.text = "● $msg"
                    statusView.setTextColor(if (ok) iosGreen else iosOrange)
                }
            }
        }

        fun pickFile(mime: String, reqCode: Int) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mime
            }
            startActivityForResult(intent, reqCode)
        }

        statusCard.setOnClickListener { refreshWatchStatus() }
        quickCatRow.setOnClickListener {
            quickCatIdx = (quickCatIdx + 1) % quickCategories.size
            val chosen = quickCategories[quickCatIdx]
            categoryInput.setText(chosen)
        }
        modeRow.setOnClickListener {
            countMode = if (countMode == CountMode.PER_GUN) CountMode.GLOBAL else CountMode.PER_GUN
            modeRow.text = if (countMode == CountMode.PER_GUN) "计数模式：单枪累计" else "计数模式：全局累计"
        }
        wfRow.setOnClickListener {
            wfIdx = (wfIdx + 1) % waveformPresets.size
            wfRow.text = "振感波形：${waveformPresets[wfIdx].first}"
        }
        iconRow.setOnClickListener { pickFile("image/*", REQ_ICON) }
        bannerRow.setOnClickListener { pickFile("image/*", REQ_BANNER) }
        normalAudioRow.setOnClickListener { pickFile("audio/*", REQ_NORMAL_AUDIO) }
        specialAudioRow.setOnClickListener { pickFile("audio/*", REQ_SPECIAL_AUDIO) }

        syncSensBtn.setOnClickListener {
            statusView.text = "正在同步灵敏度..."
            statusView.setTextColor(iosBlue)
            io.execute {
                val (ok, msg) = sender.syncSensitivity(currentSens)
                runOnUiThread {
                    statusView.text = "● $msg"
                    statusView.setTextColor(if (ok) iosGreen else iosRed)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }

        sendBtn.setOnClickListener {
            val cat = categoryInput.text.toString().trim().ifBlank { "自定义" }
            val gun = GunConfig(
                id = "custom-${System.currentTimeMillis()}",
                name = nameInput.text.toString().trim().ifBlank { "自定义皮肤" },
                category = cat,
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
            val bundle = ConfigSender.CustomMediaBundle(
                iconUri = iconUri,
                bannerUri = bannerUri,
                normalAudioUri = normalAudioUri,
                specialAudioUri = specialAudioUri,
                sensitivity = currentSens,
            )
            statusView.text = "正在打包皮肤与音效并同步至手表..."
            statusView.setTextColor(iosBlue)
            io.execute {
                val (ok, msg) = sender.sendGunPackage(gun, bundle)
                runOnUiThread {
                    statusView.text = "● $msg"
                    statusView.setTextColor(if (ok) iosGreen else iosRed)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }

        root.addView(titleView)
        root.addView(subView)
        root.addView(sectionHeader("连接状态"))
        root.addView(statusCard)
        root.addView(sectionHeader("武器与分类（支持新增类型）"))
        root.addView(infoCard)
        root.addView(sectionHeader("自定义皮肤、击杀横幅与音效"))
        root.addView(mediaCard)
        root.addView(sectionHeader("触发灵敏度"))
        root.addView(sensCard)
        root.addView(sendBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(22) })
        root.addView(footerView)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bgBlack)
            isFillViewport = true
            addView(root)
        }
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val topInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.statusBars()).top
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop
            }
            val bottomInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            root.setPadding(dp(20), topInset + dp(16), dp(20), bottomInset + dp(24))
            insets
        }
        setContentView(scroll)
        refreshWatchStatus()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val name = queryFileName(uri)
        val green = Color.parseColor("#30D158")
        when (requestCode) {
            REQ_ICON -> {
                iconUri = uri
                iconRow.text = "枪械/刀皮展示图：✓ $name"
                iconRow.setTextColor(green)
            }
            REQ_BANNER -> {
                bannerUri = uri
                bannerRow.text = "击杀横幅特效图：✓ $name"
                bannerRow.setTextColor(green)
            }
            REQ_NORMAL_AUDIO -> {
                normalAudioUri = uri
                normalAudioRow.text = "普通击杀音效：✓ $name"
                normalAudioRow.setTextColor(green)
            }
            REQ_SPECIAL_AUDIO -> {
                specialAudioUri = uri
                specialAudioRow.text = "五杀终结音效：✓ $name"
                specialAudioRow.setTextColor(green)
            }
        }
    }

    private fun queryFileName(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "已选择"
        } catch (_: Exception) {
            "已选择"
        }
    }

    companion object {
        private const val REQ_ICON = 101
        private const val REQ_BANNER = 102
        private const val REQ_NORMAL_AUDIO = 103
        private const val REQ_SPECIAL_AUDIO = 104
    }
}
