package com.hapticgun.companion


import android.app.Activity
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Button
import android.widget.Toast

/**
 * 手机端编辑器原型 v0：
 *  - 输入枪名
 *  - N 杀阈值
 *  - 计数模式切换
 *  - 一键下发（内置示例波形）
 *
 * 正式版会有波形可视化编辑器、音效选择（本地文件/内置素材）、图片上传。
 */
class EditorActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val nameInput = EditText(this).apply { hint = "枪械名称（如：无畏契约 R1 冠）" }
        val killInput = EditText(this).apply {
            hint = "N 杀阈值（默认 5）"
            setText("5")
        }

        val modeBox = arrayOf(CountMode.PER_GUN)
        val modeBtn = Button(this).apply {
            text = "计数模式：单枪累计（点击切换全局）"
            setOnClickListener {
                modeBox[0] = if (modeBox[0] == CountMode.PER_GUN) CountMode.GLOBAL
                             else CountMode.PER_GUN
                text = if (modeBox[0] == CountMode.PER_GUN)
                    "计数模式：单枪累计（点击切换全局）" else "计数模式：全局累计（点击切换单枪）"
            }
        }

        val sendBtn = Button(this).apply { text = "下发到手表" }
        sendBtn.setOnClickListener {
            val gun = GunConfig(
                id = System.currentTimeMillis().toString(),
                name = nameInput.text.toString().ifBlank { "自定义枪械" },
                fireWaveform = listOf(
                    PulseCfg(55, 255), PulseCfg(25, 90), PulseCfg(80, 0)
                ),
                killWaveform = listOf(PulseCfg(40, 200), PulseCfg(60, 0)),
                specialKillCount = killInput.text.toString().toIntOrNull() ?: 5,
                specialKillWaveform = listOf(
                    PulseCfg(80, 100), PulseCfg(80, 140), PulseCfg(80, 180),
                    PulseCfg(60, 0), PulseCfg(50, 255), PulseCfg(40, 0),
                    PulseCfg(50, 255), PulseCfg(600, 0)
                ),
                countMode = modeBox[0],
            )
            ConfigSender(this).sendGunConfig(gun)
            Toast.makeText(this, "已下发: ${gun.name}", Toast.LENGTH_SHORT).show()
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            addView(nameInput)
            addView(killInput)
            addView(modeBtn)
            addView(sendBtn)
        })
    }
}
