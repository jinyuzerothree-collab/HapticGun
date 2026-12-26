package com.hapticgun.watch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

/**
 * HapticGun v0.6.0 —— 现代暗夜极简电竞 UI + 实时甩腕校准 + 横幅全屏/居中 + 不完全开发皮肤开关 + 手机直连同步 + 开发者页
 */
class MainActivity : ComponentActivity(), AirTriggerEngine.Listener {

    private val ui = MutableStateFlow(UiState())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgExecutor = Executors.newSingleThreadExecutor()
    private var bannerSeq = 0L

    private lateinit var bannerPlayer: BannerVideoPlayer
    private lateinit var engine: HapticEngine
    private lateinit var tracker: KillTracker
    private lateinit var air: AirTriggerEngine
    private lateinit var syncServer: GunSyncServer

    private val baseActions = Presets.baseActionList()
    private var customGuns: List<GunConfig> = emptyList()
    private val actionStepCounts = mutableMapOf<String, Int>()
    private var actionSeq = 0L

    private val rowShape = RoundedCornerShape(22.dp)
    private val pillShape = RoundedCornerShape(14.dp)

    // Apple watchOS 极简深色配色体系（纯黑 OLED + 深空灰卡片 + Apple 蓝/绿克制点缀）
    private val cardBg = Color(0xFF1C1C1E)
    private val cardBgElevated = Color(0xFF2C2C2E)
    private val cardBorder = Color(0xFF2C2C2E)
    private val accentRed = Color(0xFF0A84FF)      // 主强调色：Apple System Blue
    private val accentRedBg = Color(0xFF13253B)    // 克制的深蓝高亮底
    private val accentCyan = Color(0xFF30D158)     // 状态活跃色：Apple System Green
    private val accentGold = Color(0xFFFFD60A)     // 五杀/版本点缀：Apple System Yellow
    private val textPrimary = Color(0xFFFFFFFF)
    private val textSecondary = Color(0xFF8E8E93)

    private val clearBannerRunnable = Runnable {
        ui.update { it.copy(activeBanner = null) }
    }

    private val clearActionRunnable = Runnable {
        ui.update { it.copy(actionTriggered = false) }
    }

    private fun triggerBaseAction(action: Presets.BaseAction, status: String) {
        val wf = action.waveform
        engine.playWaveform(
            timings = LongArray(wf.size) { wf[it].ms },
            amplitudes = IntArray(wf.size) { wf[it].amp },
        )
        val step = actionStepCounts.getOrDefault(action.key, 0)
        actionStepCounts[action.key] = step + 1
        val audioAsset = action.audioAssets.getOrNull(step % action.audioAssets.size.coerceAtLeast(1))
        if (audioAsset != null) {
            val cacheFile = audioAsset.replace('/', '_')
            SoundPlayer.playAsync {
                SkinRepo.assetToFile(applicationContext, audioAsset, cacheFile)?.absolutePath
            }
        }
        mainHandler.removeCallbacks(clearActionRunnable)
        val seq = ++actionSeq
        ui.update { it.copy(statusLine = status, actionTriggered = true, actionTriggerSeq = seq) }
        mainHandler.postDelayed(clearActionRunnable, 750L)
    }

    private fun customGunsForCategory(cat: String): List<GunConfig> =
        customGuns.filter {
            when (cat) {
                "vandal" -> it.category == "暴徒"
                "phantom" -> it.category == "幻象"
                "melee" -> it.category == "近战刀" || it.category == "刀"
                "custom" -> it.category == "自定义" || it.category.isBlank()
                else -> it.category == cat
            }
        }

    private fun extraCustomCategories(): List<String> {
        val reserved = setOf("暴徒", "幻象", "近战刀", "刀", "自定义", "")
        return customGuns.map { it.category.trim() }
            .filter { it !in reserved }
            .distinct()
    }

    private fun gunsForGroup(group: String, includeIncomplete: Boolean): List<GunConfig> {
        return when (group) {
            "vandal", "phantom", "melee" -> {
                val builtIn = WeaponCatalog.weapons(applicationContext, group, includeIncomplete)
                    .map { it.skin?.gunConfig() ?: Presets.defaultRifle() }
                customGunsForCategory(group) + builtIn
            }
            else -> customGunsForCategory(group).ifEmpty { listOf(Presets.defaultRifle()) }
        }
    }

    private val currentGun: GunConfig
        get() {
            val s = ui.value
            val list = gunsForGroup(s.weaponGroup, s.showIncompleteSkins)
            return list.getOrNull(s.gunIndex) ?: Presets.defaultRifle()
        }

    private val wearSyncReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                WearGunListenerService.ACTION_SENSITIVITY_SYNCED -> {
                    val sens = intent.getFloatExtra(WearGunListenerService.EXTRA_SENSITIVITY, 1.00f)
                        .coerceIn(0.40f, 1.80f)
                    air.sensitivity = sens
                    engine.playWaveform(longArrayOf(25), intArrayOf(180))
                    ui.update { it.copy(customSensitivity = sens) }
                }
                else -> {
                    val name = intent?.getStringExtra(WearGunListenerService.EXTRA_GUN_NAME).orEmpty()
                    customGuns = ConfigStore.loadAll(this@MainActivity)
                    engine.playWaveform(longArrayOf(35, 30, 50), intArrayOf(180, 0, 240))
                    ui.update {
                        it.copy(
                            customGunsVersion = it.customGunsVersion + 1,
                            lastSyncedGunName = name.ifBlank { "自定义皮肤" },
                        )
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SkinRepo.preloadAsync(applicationContext)

        engine = HapticEngine(this)
        tracker = KillTracker(engine)
        air = AirTriggerEngine(this, this)

        // 加载全部用户偏好设置（若旧版本校准存下了 >1.35f 的极端值则自动复位到标准 1.00f）
        val prefs = getSharedPreferences("hapticgun_prefs", MODE_PRIVATE)
        val savedBorder = prefs.getLong("banner_border_color", 0L)
        val savedFullScreen = prefs.getBoolean("banner_full_screen", true)
        var savedSens = prefs.getFloat("custom_sensitivity", 1.00f)
        if (savedSens > 1.35f || savedSens < 0.40f) {
            savedSens = 1.00f
            prefs.edit().putFloat("custom_sensitivity", savedSens).apply()
        }
        val savedShowIncomplete = prefs.getBoolean("show_incomplete_skins", false)
        air.sensitivity = savedSens
        ui.update {
            it.copy(
                bannerBorderColorHex = savedBorder,
                bannerFullScreen = savedFullScreen,
                customSensitivity = savedSens,
                showIncompleteSkins = savedShowIncomplete,
            )
        }

        // 注册 Wear OS 原生同步广播监听（枪械素材 + 远程灵敏度）
        val filter = IntentFilter().apply {
            addAction(WearGunListenerService.ACTION_GUN_SYNCED)
            addAction(WearGunListenerService.ACTION_SENSITIVITY_SYNCED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(wearSyncReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(wearSyncReceiver, filter)
        }

        ConfigStore.loadAll(this).let { if (it.isNotEmpty()) customGuns = it }
        if (customGuns.isEmpty()) {
            customGuns = listOf(Presets.defaultRifle())
            ConfigStore.save(this, Presets.defaultRifle())
        }

        // 启动局域网同步接收服务（手机端一键下发自定义枪械）
        syncServer = GunSyncServer(applicationContext) { newGun ->
            runOnUiThread {
                customGuns = ConfigStore.loadAll(this@MainActivity).ifEmpty { listOf(newGun) }
                engine.playWaveform(longArrayOf(35, 30, 50), intArrayOf(180, 0, 240))
                ui.update {
                    it.copy(
                        customGunsVersion = it.customGunsVersion + 1,
                        lastSyncedGunName = newGun.name,
                    )
                }
            }
        }

        bannerPlayer = BannerVideoPlayer(this)

        tracker.soundResolver = { assetPath ->
            SkinRepo.assetToFile(applicationContext, assetPath, assetPath.replace('/', '_'))?.absolutePath
        }

        tracker.listener = object : KillTracker.Listener {
            override fun onKillProcessed(gun: GunConfig, special: Boolean, killNumber: Int) {
                ui.update { s ->
                    s.copy(
                        killCount = killNumber,
                        lastSpecial = special,
                        statusLine = if (special) "五杀 ACE！（第 $killNumber 杀）" else "第 $killNumber 杀",
                    )
                }
            }

            override fun onKillBanner(
                path: String?,
                isVideo: Boolean,
                killNumber: Int,
                isSpecial: Boolean,
                gunName: String,
            ) {
                runOnUiThread {
                    mainHandler.removeCallbacks(clearBannerRunnable)
                    val seq = ++bannerSeq
                    bannerPlayer.stop()
                    ui.update {
                        it.copy(
                            activeBanner = UiState.KillBannerOverlay(
                                id = seq,
                                bitmapPath = path,
                                killNumber = killNumber,
                                isSpecial = isSpecial,
                                gunName = gunName,
                            )
                        )
                    }
                    val stayMs = if (isSpecial) 2400L else 1400L
                    mainHandler.postDelayed(clearBannerRunnable, stayMs)
                }
            }
        }

        setContent {
            MaterialTheme {
                val state by ui.asStateFlow().collectAsStateWithLifecycle()

                LaunchedEffect(state.page) {
                    val needSensor = state.page == UiState.Page.GUN_DETAIL ||
                        state.page == UiState.Page.ACTION_DETAIL ||
                        state.page == UiState.Page.CALIBRATE
                    if (needSensor) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        air.start()
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        air.stop()
                    }
                }

                BackHandler(enabled = state.page != UiState.Page.ACTIONS) {
                    dismissBannerNow()
                    ui.update { it.copy(page = parentOf(it.page), statusLine = "") }
                }

                AppScaffold {
                    when (state.page) {
                        UiState.Page.ACTIONS -> ActionsScreen(state)
                        UiState.Page.ACTION_DETAIL -> ActionDetailScreen(state)
                        UiState.Page.GUNS -> GunsScreen(state)
                        UiState.Page.RIFLE_SPLIT -> RifleSplitScreen(state)
                        UiState.Page.WEAPONS -> WeaponsScreen(state)
                        UiState.Page.GUN_DETAIL -> GunDetailScreen(state)
                        UiState.Page.SETTINGS -> SettingsScreen(state)
                        UiState.Page.CALIBRATE -> CalibrateScreen(state)
                        UiState.Page.ABOUT -> AboutScreen()
                    }
                }
            }
        }
    }

    // ── Apple watchOS 风格极简组件 ─────────────────────────
    @Composable
    private fun SectionTitle(text: String, accent: Color = textSecondary) {
        Text(
            text = text,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.4.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 5.dp),
        )
    }

    @Composable
    private fun ModernRowCard(
        title: String,
        subtitle: String? = null,
        trailing: String? = null,
        trailingColor: Color = textSecondary,
        dotColor: Color? = null,
        highlight: Boolean = false,
        onClick: () -> Unit,
    ) {
        val bg = if (highlight) cardBgElevated else cardBg
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 3.5.dp)
                .background(bg, rowShape)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(9.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = if (highlight) Color.White else textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = textSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!trailing.isNullOrBlank()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = trailing,
                    color = if (highlight) accentRed else trailingColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }

    @Composable
    private fun rememberAssetBitmap(path: String?, maxDim: Int = 360): Bitmap? {
        if (path == null) return null
        val cached = remember(path, maxDim) { SkinRepo.getCachedBitmap(path, maxDim) }
        var bmp by remember(path, maxDim) { mutableStateOf(cached) }
        LaunchedEffect(path, maxDim) {
            if (bmp == null) {
                SkinRepo.decodeAssetAsync(applicationContext, path, maxDim) { decoded ->
                    mainHandler.post { bmp = decoded }
                }
            }
        }
        return bmp
    }

    private fun dismissBannerNow() {
        mainHandler.removeCallbacks(clearBannerRunnable)
        mainHandler.removeCallbacks(clearActionRunnable)
        bannerPlayer.stop()
        SoundPlayer.stop()
        ui.update { it.copy(activeBanner = null, actionTriggered = false) }
    }

    private fun openGunDetail(group: String, index: Int) {
        val inc = ui.value.showIncompleteSkins
        val list = gunsForGroup(group, inc)
        val safeIdx = index.coerceIn(0, (list.size - 1).coerceAtLeast(0))
        val gun = list.getOrNull(safeIdx) ?: Presets.defaultRifle()
        dismissBannerNow()
        ui.update {
            it.copy(
                weaponGroup = group,
                gunIndex = safeIdx,
                chromaIndex = 0,
                killCount = tracker.currentCount(gun),
                lastSpecial = false,
                statusLine = "",
                page = UiState.Page.GUN_DETAIL,
            )
        }
    }

    @Composable
    private fun Modifier.wearRotary(listState: LazyListState): Modifier {
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }
        return this
            .rotaryScrollable(
                behavior = RotaryScrollableDefaults.behavior(listState),
                focusRequester = focusRequester,
            )
            .focusRequester(focusRequester)
    }

    // ── 页面 1：主页（现代暗夜卡片列表，已去除所有 PRO 头衔） ──
    @Composable
    private fun ActionsScreen(state: UiState) {
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = state.actionIndex.coerceAtLeast(0),
        )
        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 44.dp),
                modifier = Modifier.fillMaxSize().background(Color.Black).wearRotary(listState),
            ) {
                item { SectionTitle("HapticGun", accent = Color.White) }
                item {
                    ModernRowCard(
                        title = "无畏契约",
                        subtitle = "武器皮肤 · 击杀横幅",
                        trailing = "›",
                        dotColor = accentRed,
                        highlight = true,
                        onClick = { ui.update { it.copy(page = UiState.Page.GUNS) } },
                    )
                }
                item { SectionTitle("体感动作") }
                items(baseActions.size, key = { baseActions[it].key }) { i ->
                    val act = baseActions[i]
                    ModernRowCard(
                        title = act.name,
                        trailing = "›",
                        onClick = {
                            mainHandler.removeCallbacks(clearActionRunnable)
                            ui.update {
                                it.copy(
                                    actionIndex = i,
                                    statusLine = "",
                                    actionTriggered = false,
                                    page = UiState.Page.ACTION_DETAIL,
                                )
                            }
                        },
                    )
                }
                item { SectionTitle("系统") }
                item {
                    ModernRowCard(
                        title = "偏好设置",
                        subtitle = "横幅 · 灵敏度 · 边框",
                        trailing = "›",
                        onClick = { ui.update { it.copy(page = UiState.Page.SETTINGS) } },
                    )
                }
                item {
                    ModernRowCard(
                        title = "关于开发者",
                        subtitle = "v0.6.0 · 酷安 @雪糕 Ovo",
                        trailing = "›",
                        onClick = { ui.update { it.copy(page = UiState.Page.ABOUT) } },
                    )
                }
            }
        }
    }

    // ── 页面 2：无畏契约分类入口（含「不完全开发皮肤」开关 + 手机新增动态类型） ──
    @Composable
    private fun GunsScreen(state: UiState) {
        val listState = rememberLazyListState()
        val inc = state.showIncompleteSkins
        val ver = state.customGunsVersion
        val vandalCnt = remember(inc, ver) { WeaponCatalog.count(applicationContext, "vandal", inc) + customGunsForCategory("vandal").size }
        val phantomCnt = remember(inc, ver) { WeaponCatalog.count(applicationContext, "phantom", inc) + customGunsForCategory("phantom").size }
        val meleeCnt = remember(inc, ver) { WeaponCatalog.count(applicationContext, "melee", inc) + customGunsForCategory("melee").size }
        val customCnt = remember(ver) { customGunsForCategory("custom").size }
        val extraCats = remember(ver) { extraCustomCategories() }
        val incompleteCnt = remember { WeaponCatalog.incompleteCount(applicationContext) }

        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 44.dp),
                modifier = Modifier.fillMaxSize().background(Color.Black).wearRotary(listState),
            ) {
                item { SectionTitle("无畏契约", accent = Color.White) }
                item {
                    ModernRowCard(
                        title = "不完全开发皮肤",
                        subtitle = if (inc) "已展开全部（+$incompleteCnt 款）" else "已隐藏 $incompleteCnt 款缺图/横幅",
                        trailing = if (inc) "已开启" else "已隐藏",
                        trailingColor = if (inc) accentCyan else textSecondary,
                        onClick = { setShowIncompleteSkins(!inc) },
                    )
                }
                item {
                    ModernRowCard(
                        title = "步枪",
                        subtitle = "暴徒 $vandalCnt · 幻象 $phantomCnt",
                        trailing = "${vandalCnt + phantomCnt} ›",
                        highlight = true,
                        onClick = {
                            ui.update {
                                if (WeaponCatalog.hasRifleSplit(applicationContext, inc))
                                    it.copy(page = UiState.Page.RIFLE_SPLIT)
                                else it.copy(page = UiState.Page.WEAPONS, weaponGroup = "vandal", gunIndex = 0)
                            }
                        },
                    )
                }
                item {
                    ModernRowCard(
                        title = "近战刀",
                        trailing = "$meleeCnt ›",
                        onClick = { ui.update { it.copy(page = UiState.Page.WEAPONS, weaponGroup = "melee", gunIndex = 0) } },
                    )
                }
                // 手机端新增的任意自定义类型动态入口
                items(extraCats.size, key = { "cat_${extraCats[it]}" }) { idx ->
                    val cat = extraCats[idx]
                    val cnt = customGunsForCategory(cat).size
                    ModernRowCard(
                        title = cat,
                        subtitle = "手机端新增类型",
                        trailing = "$cnt ›",
                        dotColor = accentCyan,
                        onClick = { ui.update { it.copy(page = UiState.Page.WEAPONS, weaponGroup = cat, gunIndex = 0) } },
                    )
                }
                item {
                    ModernRowCard(
                        title = "自定义",
                        subtitle = "Wear OS 蓝牙同步皮肤",
                        trailing = "$customCnt ›",
                        onClick = { ui.update { it.copy(page = UiState.Page.WEAPONS, weaponGroup = "custom", gunIndex = 0) } },
                    )
                }
            }
        }
    }

    // ── 步枪分类：暴徒 / 幻象 ────────────────────────────
    @Composable
    private fun RifleSplitScreen(state: UiState) {
        val listState = rememberLazyListState()
        val inc = state.showIncompleteSkins
        val vandalCnt = remember(inc) { WeaponCatalog.count(applicationContext, "vandal", inc) }
        val phantomCnt = remember(inc) { WeaponCatalog.count(applicationContext, "phantom", inc) }
        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 44.dp),
                modifier = Modifier.fillMaxSize().background(Color.Black).wearRotary(listState),
            ) {
                item { SectionTitle("步枪分类", accent = accentRed) }
                item {
                    ModernRowCard(
                        title = "暴徒 Vandal",
                        trailing = "$vandalCnt ›",
                        highlight = true,
                        onClick = { ui.update { it.copy(page = UiState.Page.WEAPONS, weaponGroup = "vandal", gunIndex = 0) } },
                    )
                }
                item {
                    ModernRowCard(
                        title = "幻象 Phantom",
                        trailing = "$phantomCnt ›",
                        onClick = { ui.update { it.copy(page = UiState.Page.WEAPONS, weaponGroup = "phantom", gunIndex = 0) } },
                    )
                }
            }
        }
    }

    // ── 分类下的具体皮肤列表（自动合并手机下发的自定义皮肤与新增类型） ──
    @Composable
    private fun WeaponsScreen(state: UiState) {
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = state.gunIndex.coerceAtLeast(0),
        )
        val title = when (state.weaponGroup) {
            "vandal" -> "暴徒"
            "phantom" -> "幻象"
            "melee" -> "近战刀"
            "custom" -> "自定义"
            else -> state.weaponGroup
        }
        val inc = state.showIncompleteSkins
        val isBuiltInGroup = state.weaponGroup in setOf("vandal", "phantom", "melee")
        val mergedGuns = remember(state.weaponGroup, inc, state.customGunsVersion) {
            customGuns = ConfigStore.loadAll(this@MainActivity)
            gunsForGroup(state.weaponGroup, inc)
        }

        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 44.dp),
                modifier = Modifier.fillMaxSize().background(Color.Black).wearRotary(listState),
            ) {
                item { SectionTitle(title, accent = Color.White) }
                if (!isBuiltInGroup) {
                    item {
                        ModernRowCard(
                            title = "Wear OS 蓝牙通道",
                            subtitle = "手机端可下发皮肤图/横幅/音效",
                            trailing = "已就绪",
                            trailingColor = accentCyan,
                            onClick = {},
                        )
                    }
                    if (state.lastSyncedGunName.isNotBlank()) {
                        item {
                            Text(
                                text = "最新收到：${state.lastSyncedGunName}",
                                color = accentGold,
                                fontSize = 10.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            )
                        }
                    }
                }
                items(mergedGuns.size, key = { mergedGuns[it].id }) { i ->
                    val g = mergedGuns[i]
                    val isUserCustom = g.id.startsWith("custom-")
                    ModernRowCard(
                        title = g.name,
                        subtitle = if (isUserCustom) "自定义 · 第 ${g.specialKillCount} 杀特效" else null,
                        trailing = if (isUserCustom) "自定义" else "›",
                        trailingColor = if (isUserCustom) accentCyan else textSecondary,
                        highlight = i == state.gunIndex,
                        onClick = { openGunDetail(state.weaponGroup, i) },
                    )
                }
            }
        }
    }

    // ── 子页面：体感动作详情（无 PRO 头衔，原版双态图 + 多段 WAV，进入即预热音频防首次无声） ──
    @Composable
    private fun ActionDetailScreen(state: UiState) {
        val act = baseActions[state.actionIndex.coerceIn(baseActions.indices)]
        val idleBmp = rememberAssetBitmap(act.idleImageAsset, maxDim = 320)
        val actBmp = rememberAssetBitmap(act.activeImageAsset, maxDim = 320)
        val showBmp = if (state.actionTriggered && actBmp != null) actBmp else idleBmp

        LaunchedEffect(act.key) {
            bgExecutor.execute {
                for (ap in act.audioAssets) {
                    SkinRepo.assetToFile(applicationContext, ap, ap.replace('/', '_'))
                }
            }
        }

        val popScale = remember(state.actionTriggerSeq) {
            Animatable(if (state.actionTriggered) 1.16f else 1.0f)
        }
        LaunchedEffect(state.actionTriggerSeq, state.actionTriggered) {
            if (state.actionTriggered) {
                popScale.animateTo(
                    targetValue = 1.0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                )
            }
        }

        HorizontalSwitcher(
            onLeft = {
                mainHandler.removeCallbacks(clearActionRunnable)
                ui.update {
                    it.copy(
                        actionIndex = (it.actionIndex + 1) % baseActions.size,
                        statusLine = "",
                        actionTriggered = false,
                    )
                }
            },
            onRight = {
                mainHandler.removeCallbacks(clearActionRunnable)
                ui.update {
                    it.copy(
                        actionIndex = (it.actionIndex - 1 + baseActions.size) % baseActions.size,
                        statusLine = "",
                        actionTriggered = false,
                    )
                }
            },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { triggerBaseAction(act, act.name) },
            ) {
                Text(
                    text = act.name,
                    color = textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp, start = 28.dp, end = 28.dp),
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp, vertical = 48.dp),
                ) {
                    if (showBmp != null) {
                        Image(
                            bitmap = showBmp.asImageBitmap(),
                            contentDescription = act.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = popScale.value
                                    scaleY = popScale.value
                                },
                        )
                    } else {
                        Text(act.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp),
                ) {
                    if (state.statusLine.isNotEmpty()) {
                        Text(
                            text = state.statusLine,
                            color = accentGold,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Text(
                        text = "甩腕或点按触发 · 左右滑切换",
                        color = textSecondary,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }

    // ── 核心页面：枪械展示页 ↔ 击杀横幅（支持全屏 / 居中模式） ──
    @Composable
    private fun GunDetailScreen(state: UiState) {
        val guns = remember(state.weaponGroup, state.showIncompleteSkins, state.customGunsVersion) {
            gunsForGroup(state.weaponGroup, state.showIncompleteSkins)
        }
        val g = guns.getOrNull(state.gunIndex) ?: Presets.defaultRifle()
        val banners = g.skin?.killBanners.orEmpty()
        val chromaCount = banners.size
        val safeChroma = if (chromaCount > 0) state.chromaIndex % chromaCount else 0
        val activeBannerAsset = banners.getOrNull(safeChroma) ?: g.skin?.killBanner

        LaunchedEffect(g.id, activeBannerAsset) {
            if (activeBannerAsset != null) {
                SkinRepo.decodeAssetAsync(applicationContext, activeBannerAsset, maxDim = 360) {}
            }
            val sounds = g.skin?.killSounds?.values.orEmpty().toList()
            if (sounds.isNotEmpty()) {
                bgExecutor.execute {
                    for (ap in sounds) {
                        SkinRepo.assetToFile(applicationContext, ap, ap.replace('/', '_'))
                    }
                }
            }
        }

        HorizontalSwitcher(
            onLeft = {
                if (state.activeBanner == null && guns.isNotEmpty()) {
                    openGunDetail(state.weaponGroup, (state.gunIndex + 1) % guns.size)
                }
            },
            onRight = {
                if (state.activeBanner == null && guns.isNotEmpty()) {
                    openGunDetail(state.weaponGroup, (state.gunIndex - 1 + guns.size) % guns.size)
                }
            },
        ) {
            val banner = state.activeBanner
            if (banner != null) {
                FullScreenKillBanner(
                    overlay = banner,
                    specialTarget = g.specialKillCount.coerceAtLeast(1),
                    borderColorHex = state.bannerBorderColorHex,
                    fullScreenMode = state.bannerFullScreen,
                    onTap = { tracker.onKill(g, safeChroma) },
                )
            } else {
                GunShowcaseView(
                    gun = g,
                    killCount = state.killCount,
                    chromaIndex = safeChroma,
                    chromaCount = chromaCount,
                    onTapGun = { tracker.onKill(g, safeChroma) },
                    onCycleChroma = {
                        if (chromaCount > 1) {
                            ui.update { it.copy(chromaIndex = (it.chromaIndex + 1) % chromaCount) }
                        }
                    },
                    onResetCount = {
                        tracker.resetGun(g)
                        ui.update { it.copy(killCount = 0, lastSpecial = false, statusLine = "") }
                    },
                )
            }
        }
    }

    @Composable
    private fun GunShowcaseView(
        gun: GunConfig,
        killCount: Int,
        chromaIndex: Int,
        chromaCount: Int,
        onTapGun: () -> Unit,
        onCycleChroma: () -> Unit,
        onResetCount: () -> Unit,
    ) {
        val bmp = rememberAssetBitmap(gun.skin?.displayIcon, maxDim = 360)
        val target = gun.specialKillCount.coerceAtLeast(1)
        val cyclePos = if (killCount == 0) 0 else ((killCount - 1) % target) + 1

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(onClick = onTapGun),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 18.dp, start = 28.dp, end = 28.dp),
            ) {
                Text(
                    text = gun.name,
                    color = textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (chromaCount > 1) {
                    Text(
                        text = "炫彩 ${chromaIndex + 1}/$chromaCount",
                        color = accentCyan,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(cardBg)
                            .border(1.dp, cardBorder, RoundedCornerShape(8.dp))
                            .clickable(onClick = onCycleChroma)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp, vertical = 56.dp),
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = gun.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(0.84f),
                    )
                } else {
                    Image(
                        painter = painterResource(R.drawable.gun_default),
                        contentDescription = gun.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(0.68f),
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(cardBg)
                        .border(1.dp, cardBorder, RoundedCornerShape(12.dp))
                        .clickable(onClick = onResetCount)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    for (i in 1..target) {
                        val lit = i <= cyclePos
                        Box(
                            modifier = Modifier
                                .size(if (i == target) 7.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        lit && i == target -> accentGold
                                        lit -> accentRed
                                        else -> Color(0xFF3A4152)
                                    }
                                )
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "$killCount 杀",
                        color = if (cyclePos == target && killCount > 0) accentGold else textPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Text(
                    text = "甩腕击杀 · 左右滑切枪",
                    color = textSecondary,
                    fontSize = 9.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }

    @Composable
    private fun FullScreenKillBanner(
        overlay: UiState.KillBannerOverlay,
        specialTarget: Int,
        borderColorHex: Long,
        fullScreenMode: Boolean,
        onTap: () -> Unit,
    ) {
        val scale = remember(overlay.id) { Animatable(if (overlay.isSpecial) 1.35f else 1.24f) }
        val wave = remember(overlay.id) { Animatable(0f) }

        LaunchedEffect(overlay.id) {
            scale.animateTo(
                targetValue = 1.0f,
                animationSpec = spring(
                    dampingRatio = if (overlay.isSpecial) Spring.DampingRatioLowBouncy else Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            )
        }
        LaunchedEffect(overlay.id) {
            wave.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (overlay.isSpecial) 780 else 480,
                    easing = FastOutSlowInEasing,
                ),
            )
        }

        val bannerBmp = rememberAssetBitmap(overlay.bitmapPath ?: "default_banner.png", maxDim = 380)
        val accent = if (overlay.isSpecial) Color(0xFFFFC83D) else accentRed
        val cyclePos = ((overlay.killNumber - 1) % specialTarget) + 1
        val borderMod = if (borderColorHex != 0L) {
            Modifier.border(
                width = if (overlay.isSpecial) 4.dp else 2.dp,
                color = Color(borderColorHex),
                shape = CircleShape,
            )
        } else Modifier

        // 全屏覆盖 vs 居中精简比例切换
        val bannerRatio = when {
            fullScreenMode && overlay.isSpecial -> 0.86f
            fullScreenMode -> 0.82f
            overlay.isSpecial -> 0.60f
            else -> 0.54f
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .then(borderMod)
                .clickable(onClick = onTap),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = wave.value
                val alpha = (1f - p).coerceIn(0f, 1f)
                val cx = size.width / 2f
                val cy = size.height / 2f
                val maxR = size.minDimension * if (fullScreenMode) 0.50f else 0.42f

                drawCircle(
                    color = accent.copy(alpha = alpha * if (overlay.isSpecial) 0.90f else 0.72f),
                    radius = maxR * (0.28f + 0.72f * p),
                    center = Offset(cx, cy),
                    style = Stroke(width = (if (overlay.isSpecial) 10f else 6f) * (1f - p * 0.6f)),
                )

                if (overlay.isSpecial) {
                    val p2 = ((p - 0.14f) / 0.86f).coerceIn(0f, 1f)
                    val a2 = (1f - p2).coerceIn(0f, 1f)
                    drawCircle(
                        color = accentRed.copy(alpha = a2 * 0.75f),
                        radius = maxR * (0.20f + 0.78f * p2),
                        center = Offset(cx, cy),
                        style = Stroke(width = 6f * (1f - p2 * 0.5f)),
                    )
                    for (k in 0 until 8) {
                        val angle = k * (Math.PI / 4.0)
                        val rStart = maxR * (0.34f + 0.20f * p)
                        val rEnd = maxR * (0.58f + 0.40f * p)
                        drawLine(
                            color = accentGold.copy(alpha = alpha * 0.85f),
                            start = Offset(
                                cx + (kotlin.math.cos(angle) * rStart).toFloat(),
                                cy + (kotlin.math.sin(angle) * rStart).toFloat(),
                            ),
                            end = Offset(
                                cx + (kotlin.math.cos(angle) * rEnd).toFloat(),
                                cy + (kotlin.math.sin(angle) * rEnd).toFloat(),
                            ),
                            strokeWidth = 4f * (1f - p * 0.5f),
                        )
                    }
                }
            }

            if (bannerBmp != null) {
                Image(
                    bitmap = bannerBmp.asImageBitmap(),
                    contentDescription = "kill banner",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize(bannerRatio)
                        .graphicsLayer {
                            scaleX = scale.value
                            scaleY = scale.value
                            alpha = (wave.value * 4f).coerceIn(0.35f, 1f)
                        },
                )
            }

            if (overlay.isSpecial) {
                Text(
                    text = "ACE",
                    color = accentGold,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
            ) {
                for (i in 1..specialTarget) {
                    val lit = i <= cyclePos
                    Box(
                        modifier = Modifier
                            .size(if (overlay.isSpecial) 7.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    overlay.isSpecial -> accentGold
                                    lit -> accentRed
                                    else -> Color(0xFF424856)
                                }
                            )
                    )
                }
            }
        }
    }

    // ── 设置保存方法 ──────────────────────────────────────
    private fun setBorderColor(hex: Long) {
        getSharedPreferences("hapticgun_prefs", MODE_PRIVATE)
            .edit().putLong("banner_border_color", hex).apply()
        ui.update { it.copy(bannerBorderColorHex = hex) }
    }

    private fun setBannerFullScreen(full: Boolean) {
        getSharedPreferences("hapticgun_prefs", MODE_PRIVATE)
            .edit().putBoolean("banner_full_screen", full).apply()
        ui.update { it.copy(bannerFullScreen = full) }
    }

    private fun setCustomSensitivity(value: Float) {
        val clamped = ((value * 20f).toInt() / 20f).coerceIn(0.40f, 2.00f)
        getSharedPreferences("hapticgun_prefs", MODE_PRIVATE)
            .edit().putFloat("custom_sensitivity", clamped).apply()
        air.sensitivity = clamped
        ui.update { it.copy(customSensitivity = clamped) }
    }

    private fun setShowIncompleteSkins(show: Boolean) {
        getSharedPreferences("hapticgun_prefs", MODE_PRIVATE)
            .edit().putBoolean("show_incomplete_skins", show).apply()
        ui.update { it.copy(showIncompleteSkins = show, gunIndex = 0) }
    }

    // ── 偏好设置页 ────────────────────────────────────────
    @Composable
    private fun SettingsScreen(state: UiState) {
        val listState = rememberLazyListState()
        val borderOptions = remember {
            listOf(
                "关闭边框（默认）" to 0L,
                "无畏红" to 0xFFFF4655L,
                "冠军金" to 0xFFFFC83DL,
                "科技青" to 0xFF00E5FFL,
                "暗夜紫" to 0xFFA855F7L,
                "纯白" to 0xFFFFFFFFL,
            )
        }
        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 44.dp),
                modifier = Modifier.fillMaxSize().background(Color.Black).wearRotary(listState),
            ) {
                item { SectionTitle("击杀横幅样式", accent = accentRed) }
                item {
                    ModernRowCard(
                        title = "全屏覆盖",
                        subtitle = "横幅放大铺满表盘",
                        trailing = if (state.bannerFullScreen) "✓" else "",
                        highlight = state.bannerFullScreen,
                        onClick = { setBannerFullScreen(true) },
                    )
                }
                item {
                    ModernRowCard(
                        title = "居中精简",
                        subtitle = "横幅居中留黑更克制",
                        trailing = if (!state.bannerFullScreen) "✓" else "",
                        highlight = !state.bannerFullScreen,
                        onClick = { setBannerFullScreen(false) },
                    )
                }

                item { SectionTitle("甩腕灵敏度（越小越灵敏）", accent = accentCyan) }
                item {
                    ModernRowCard(
                        title = "实时甩腕校准",
                        subtitle = "甩一下立刻点停，自动测算",
                        trailing = "测算 ›",
                        highlight = true,
                        onClick = {
                            ui.update {
                                it.copy(
                                    calPeakDelta = 0f,
                                    calPeakVec = 0f,
                                    calSampled = false,
                                    page = UiState.Page.CALIBRATE,
                                )
                            }
                        },
                    )
                }
                item {
                    // 自定义步进微调条
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardBg)
                            .border(1.dp, cardBorder, RoundedCornerShape(16.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF232A38))
                                .clickable { setCustomSensitivity(state.customSensitivity - 0.05f) },
                        ) {
                            Text("-", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = String.format("%.2fx", state.customSensitivity),
                                color = accentCyan,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text("自定义系数", color = textSecondary, fontSize = 9.sp)
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF232A38))
                                .clickable { setCustomSensitivity(state.customSensitivity + 0.05f) },
                        ) {
                            Text("+", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 3.dp),
                    ) {
                        listOf("灵敏" to 0.75f, "标准" to 1.00f, "防误触" to 1.30f).forEach { (lbl, v) ->
                            val sel = kotlin.math.abs(state.customSensitivity - v) < 0.03f
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) accentRedBg else cardBg)
                                    .border(1.dp, if (sel) accentRed else cardBorder, RoundedCornerShape(12.dp))
                                    .clickable { setCustomSensitivity(v) }
                                    .padding(vertical = 8.dp),
                            ) {
                                Text(lbl, color = if (sel) Color.White else textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                item { SectionTitle("皮肤显示") }
                item {
                    ModernRowCard(
                        title = "不完全开发皮肤",
                        subtitle = "缺专属枪皮或横幅的皮肤",
                        trailing = if (state.showIncompleteSkins) "显示" else "隐藏",
                        trailingColor = if (state.showIncompleteSkins) accentCyan else textSecondary,
                        onClick = { setShowIncompleteSkins(!state.showIncompleteSkins) },
                    )
                }

                item { SectionTitle("击杀边框颜色") }
                items(borderOptions.size) { i ->
                    val (label, hex) = borderOptions[i]
                    val selected = state.bannerBorderColorHex == hex
                    ModernRowCard(
                        title = label,
                        dotColor = if (hex != 0L) Color(hex) else null,
                        trailing = if (selected) "✓" else "",
                        highlight = selected,
                        onClick = { setBorderColor(hex) },
                    )
                }

                item { SectionTitle("关于") }
                item {
                    ModernRowCard(
                        title = "开发者详情",
                        subtitle = "酷安 @雪糕 Ovo · v0.6.0",
                        trailing = "›",
                        onClick = { ui.update { it.copy(page = UiState.Page.ABOUT) } },
                    )
                }
            }
        }
    }

    // ── 实时甩腕灵敏度校准页 ──────────────────────────────
    @Composable
    private fun CalibrateScreen(state: UiState) {
        var calSession by remember { mutableStateOf(0) }
        DisposableEffect(calSession) {
            var peakD = 0f
            var peakV = 0f
            var lastUiMs = 0L
            air.start()
            air.calibrationListener = { absD, vecD ->
                var updated = false
                if (absD > peakD && absD > 3.5f) {
                    peakD = absD; updated = true
                }
                if (vecD > peakV && vecD > 5.0f) {
                    peakV = vecD; updated = true
                }
                val now = System.currentTimeMillis()
                if (updated && now - lastUiMs > 60L) {
                    lastUiMs = now
                    val dSnap = peakD
                    val vSnap = peakV
                    runOnUiThread {
                        if (!ui.value.calSampled && (dSnap > 5.0f || vSnap > 6.5f)) {
                            engine.playWaveform(longArrayOf(25), intArrayOf(180))
                        }
                        ui.update {
                            it.copy(calPeakDelta = dSnap, calPeakVec = vSnap, calSampled = true)
                        }
                    }
                }
            }
            onDispose {
                air.calibrationListener = null
            }
        }

        val suggested = if (state.calSampled) {
            AirTriggerEngine.computeSensitivityFromPeak(state.calPeakDelta, state.calPeakVec)
        } else state.customSensitivity

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize(),
            ) {
                Text(
                    text = "实时灵敏度校准",
                    color = accentCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (state.calSampled) String.format("%.2fx", suggested) else "等待甩腕...",
                    color = if (state.calSampled) accentGold else textPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = if (state.calSampled)
                        "峰值 ${String.format("%.1f", state.calPeakVec)} m/s² · 点停即应用"
                    else
                        "按舒服力度甩一次，然后立即点停",
                    color = textSecondary,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(0.92f),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(cardBg)
                            .clickable {
                                ui.update { it.copy(calPeakDelta = 0f, calPeakVec = 0f, calSampled = false) }
                                calSession += 1
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text("重测", color = textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1.4f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (state.calSampled) accentRed else Color(0xFF282F3E))
                            .clickable(enabled = state.calSampled) {
                                air.calibrationListener = null
                                setCustomSensitivity(suggested)
                                engine.playWaveform(longArrayOf(35, 30, 50), intArrayOf(200, 0, 255))
                                ui.update { it.copy(page = UiState.Page.SETTINGS) }
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text("点停并保存", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // ── 开发者详情页（上：软件图标 → 中：版本号 → 下：开发者头像与署名 → 最下：免责声明 & GitHub 链接） ──
    @Composable
    private fun AboutScreen() {
        val avatarBmp = rememberAssetBitmap("dev_avatar.jpg", maxDim = 256)
        val listState = rememberLazyListState()
        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(top = 20.dp, bottom = 42.dp, start = 20.dp, end = 20.dp),
                modifier = Modifier.fillMaxSize().background(Color.Black).wearRotary(listState),
            ) {
                // 1. 顶部：软件图标 + 软件名
                item {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                    ) {
                        Image(
                            painter = painterResource(R.mipmap.ic_launcher),
                            contentDescription = "HapticGun Icon",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "HapticGun",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                // 2. 中间：版本号
                item {
                    Text(
                        text = "v0.8.0 · Build 22",
                        color = accentGold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(top = 4.dp, bottom = 12.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(cardBg)
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }

                // 3. 下面：开发者头像 + 署名
                item {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, accentCyan.copy(alpha = 0.85f), CircleShape)
                            .background(cardBg),
                    ) {
                        if (avatarBmp != null) {
                            Image(
                                bitmap = avatarBmp.asImageBitmap(),
                                contentDescription = "Developer Avatar",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "酷安 @雪糕 Ovo",
                        color = textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // 4. 最下面：免责声明 + GitHub 开源链接
                item {
                    Spacer(Modifier.height(10.dp))
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(cardBg)
                            .padding(vertical = 8.dp, horizontal = 10.dp),
                    ) {
                        Text(
                            text = "免责声明",
                            color = textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "仅学习交流，素材版权归原权利人所有，请于下载后 24 小时内删除。",
                            color = textSecondary,
                            fontSize = 9.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "GitHub 开源地址",
                            color = accentCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "github.com/jinyuzerothree-collab/HapticGun",
                            color = textSecondary,
                            fontSize = 9.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun HorizontalSwitcher(
        onLeft: () -> Unit,
        onRight: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        val latestLeft by rememberUpdatedState(onLeft)
        val latestRight by rememberUpdatedState(onRight)
        val cfg = remember { HorizontalSwitchConfig() }
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { off ->
                        cfg.downX = off.x
                        cfg.downY = off.y
                        cfg.consumed = off.x < 52f
                    },
                    onDragEnd = { },
                ) { change, _ ->
                    if (!cfg.consumed) {
                        val dx = change.position.x - cfg.downX
                        val dy = change.position.y - cfg.downY
                        if (kotlin.math.abs(dx) > 60f && kotlin.math.abs(dx) > 1.8f * kotlin.math.abs(dy)) {
                            cfg.consumed = true
                            if (dx < 0) latestLeft() else latestRight()
                        }
                    }
                }
            }
        ) {
            content()
        }
    }

    private class HorizontalSwitchConfig {
        var downX: Float = 0f
        var downY: Float = 0f
        var consumed: Boolean = false
    }

    private fun parentOf(page: UiState.Page): UiState.Page = when (page) {
        UiState.Page.ACTION_DETAIL -> UiState.Page.ACTIONS
        UiState.Page.SETTINGS -> UiState.Page.ACTIONS
        UiState.Page.CALIBRATE -> UiState.Page.SETTINGS
        UiState.Page.ABOUT -> UiState.Page.ACTIONS
        UiState.Page.GUN_DETAIL -> UiState.Page.WEAPONS
        UiState.Page.WEAPONS -> if (ui.value.weaponGroup == "vandal" || ui.value.weaponGroup == "phantom")
            UiState.Page.RIFLE_SPLIT else UiState.Page.GUNS
        UiState.Page.RIFLE_SPLIT -> UiState.Page.GUNS
        UiState.Page.GUNS -> UiState.Page.ACTIONS
        else -> UiState.Page.ACTIONS
    }

    override fun onShoot(strength: Float) {
        runOnUiThread {
            when (ui.value.page) {
                UiState.Page.ACTION_DETAIL -> {
                    val act = baseActions[ui.value.actionIndex.coerceIn(baseActions.indices)]
                    triggerBaseAction(
                        act,
                        "${act.name}！强度 ${(strength * 100).toInt().coerceIn(1, 100)}%",
                    )
                }
                UiState.Page.GUN_DETAIL -> {
                    val g = currentGun
                    val chromaCount = g.skin?.killBanners?.size ?: 0
                    val safeChroma = if (chromaCount > 0) ui.value.chromaIndex % chromaCount else 0
                    tracker.onKill(g, safeChroma)
                }
                else -> {}
            }
        }
    }

    override fun onBounce(strength: Float) {
        runOnUiThread {
            if (ui.value.page == UiState.Page.ACTION_DETAIL) {
                val act = baseActions[ui.value.actionIndex.coerceIn(baseActions.indices)]
                if (act.key == "basketball") {
                    val wf = Presets.basketball
                    engine.playWaveform(
                        timings = LongArray(wf.size) { wf[it].ms },
                        amplitudes = IntArray(wf.size) { wf[it].amp },
                    )
                    SoundPlayer.playAsync {
                        SkinRepo.assetToFile(applicationContext, "fingergun/audio/basket_bounce.wav", "fg_basket_bounce.wav")?.absolutePath
                    }
                    ui.update { it.copy(statusLine = "拍球！") }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val p = ui.value.page
        if (p == UiState.Page.GUN_DETAIL || p == UiState.Page.ACTION_DETAIL || p == UiState.Page.CALIBRATE) {
            air.start()
        }
        syncServer.start()
    }

    override fun onPause() {
        super.onPause()
        air.stop()
        air.calibrationListener = null
        syncServer.stop()
        mainHandler.removeCallbacks(clearActionRunnable)
        dismissBannerNow()
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { unregisterReceiver(wearSyncReceiver) }
        syncServer.stop()
        mainHandler.removeCallbacks(clearBannerRunnable)
        mainHandler.removeCallbacks(clearActionRunnable)
        bannerPlayer.stop()
        SoundPlayer.stop()
    }
}
