package com.hapticgun.watch

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TextButton
import androidx.wear.compose.material3.TextButtonDefaults
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

/**
 * HapticGun 主界面 v0.4.0（高性能 60fps 版）
 * - 启动后台预热皮肤目录，列表零阻塞
 * - 位图 LruCache + 异步解码 + 枪械页预加载横幅，甩腕 0ms 弹出
 * - 音效/视频落地全后台线程，纯黑 OLED 零渐变过绘 + GPU graphicsLayer 动画
 */
class MainActivity : ComponentActivity(), AirTriggerEngine.Listener {

    private val ui = MutableStateFlow(UiState())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val videoPrepExecutor = Executors.newSingleThreadExecutor()
    private var bannerSeq = 0L

    private lateinit var bannerPlayer: BannerVideoPlayer
    private lateinit var engine: HapticEngine
    private lateinit var tracker: KillTracker
    private lateinit var air: AirTriggerEngine

    private val baseActions get() = Presets.baseActionList()
    private var customGuns: List<GunConfig> = emptyList()
    private val actionStepCounts = mutableMapOf<String, Int>()
    private var actionSeq = 0L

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

    private fun gunsForGroup(group: String): List<GunConfig> {
        return if (group == "custom") {
            customGuns.ifEmpty { listOf(Presets.defaultRifle()) }
        } else {
            WeaponCatalog.weapons(applicationContext, group)
                .map { it.skin?.gunConfig() ?: Presets.defaultRifle() }
        }
    }

    private val currentGun: GunConfig
        get() {
            val s = ui.value
            val list = gunsForGroup(s.weaponGroup)
            return list.getOrNull(s.gunIndex) ?: Presets.defaultRifle()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 启动即在后台预热 41 款皮肤目录，消除首次进枪械列表卡顿
        SkinRepo.preloadAsync(applicationContext)

        engine = HapticEngine(this)
        tracker = KillTracker(engine)
        air = AirTriggerEngine(this, this)

        // 加载用户自定义设置（默认关闭击杀边框，标准灵敏度）
        val prefs = getSharedPreferences("hapticgun_prefs", MODE_PRIVATE)
        val savedBorder = prefs.getLong("banner_border_color", 0L)
        val savedSens = prefs.getInt("sensitivity_level", 1).coerceIn(0, 2)
        applySensitivity(savedSens)
        ui.update { it.copy(bannerBorderColorHex = savedBorder, sensitivityLevel = savedSens) }

        ConfigStore.loadAll(this).let { if (it.isNotEmpty()) customGuns = it }
        if (customGuns.isEmpty()) {
            customGuns = listOf(Presets.defaultRifle())
            ConfigStore.save(this, Presets.defaultRifle())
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
                    if (isVideo && path != null) {
                        // 立即切换为全屏 5 杀遮罩，后台落地视频后自动播放
                        ui.update {
                            it.copy(
                                activeBanner = UiState.KillBannerOverlay(
                                    id = seq,
                                    bitmapPath = null,
                                    killNumber = killNumber,
                                    isSpecial = isSpecial,
                                    gunName = gunName,
                                )
                            )
                        }
                        videoPrepExecutor.execute {
                            val f = SkinRepo.assetToFile(applicationContext, path, path.replace('/', '_'))
                            if (f != null) {
                                bannerPlayer.playOnce(f.absolutePath, maxDurationMs = 4500L) {
                                    ui.update { cur ->
                                        if (cur.activeBanner?.id == seq) cur.copy(activeBanner = null) else cur
                                    }
                                }
                            } else {
                                mainHandler.postDelayed(clearBannerRunnable, 2400L)
                            }
                        }
                        return@runOnUiThread
                    }

                    // 静态横幅 / 5杀特效横幅（占满整个画面，枪械不显示，播完自动回枪）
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
                    val keepOn = state.page == UiState.Page.GUN_DETAIL || state.page == UiState.Page.ACTION_DETAIL
                    if (keepOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
                    }
                }
            }
        }
    }

    /** 命中 8MB LruCache 时 0ms 同步返回；未命中时后台异步解码，永不阻塞 UI 主线程 */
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
        val list = gunsForGroup(group)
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

    // ── 页面 1：体感动作（完整 13 款原版基础 + PRO 全解锁） ──
    @Composable
    private fun ActionsScreen(state: UiState) {
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = state.actionIndex.coerceAtLeast(0),
        )
        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 42.dp),
                modifier = Modifier.fillMaxSize().wearRotary(listState),
            ) {
                item {
                    ListHeader {
                        Text("体感动作", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    }
                }
                item {
                    TextButton(
                        onClick = { ui.update { it.copy(page = UiState.Page.GUNS) } },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 4.dp),
                        colors = TextButtonDefaults.filledTextButtonColors(),
                    ) { Text("无畏契约 枪械 →") }
                }
                item {
                    TextButton(
                        onClick = { ui.update { it.copy(page = UiState.Page.SETTINGS) } },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 3.dp),
                        colors = TextButtonDefaults.filledVariantTextButtonColors(),
                    ) { Text("设置（边框/灵敏度）") }
                }
                items(baseActions.size, key = { baseActions[it].key }) { i ->
                    val act = baseActions[i]
                    val label = if (act.isPro) "${act.name} · PRO" else act.name
                    TextButton(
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
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 3.dp),
                        colors = if (i == state.actionIndex)
                            TextButtonDefaults.filledTextButtonColors()
                        else TextButtonDefaults.filledVariantTextButtonColors(),
                    ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }

    // ── 页面 2：无畏契约分类入口 ──────────────────────────
    @Composable
    private fun GunsScreen(state: UiState) {
        val listState = rememberLazyListState()
        val vandalCnt = remember { WeaponCatalog.count(applicationContext, "vandal") }
        val phantomCnt = remember { WeaponCatalog.count(applicationContext, "phantom") }
        val meleeCnt = remember { WeaponCatalog.count(applicationContext, "melee") }
        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 36.dp),
                modifier = Modifier.fillMaxSize().wearRotary(listState),
            ) {
                item {
                    ListHeader {
                        Text("无畏契约", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    }
                }
                item {
                    TextButton(
                        onClick = {
                            ui.update {
                                if (WeaponCatalog.hasRifleSplit(applicationContext)) it.copy(page = UiState.Page.RIFLE_SPLIT)
                                else it.copy(page = UiState.Page.WEAPONS, weaponGroup = "vandal", gunIndex = 0)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 3.dp),
                        colors = TextButtonDefaults.filledTextButtonColors(),
                    ) { Text("步枪 (${vandalCnt + phantomCnt})") }
                }
                item {
                    TextButton(
                        onClick = { ui.update { it.copy(page = UiState.Page.WEAPONS, weaponGroup = "melee", gunIndex = 0) } },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 3.dp),
                        colors = TextButtonDefaults.filledVariantTextButtonColors(),
                    ) { Text("近战刀 ($meleeCnt)") }
                }
                item {
                    TextButton(
                        onClick = { ui.update { it.copy(page = UiState.Page.WEAPONS, weaponGroup = "custom", gunIndex = 0) } },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 3.dp),
                        colors = TextButtonDefaults.filledVariantTextButtonColors(),
                    ) { Text("自定义") }
                }
            }
        }
    }

    // ── 步枪分类：暴徒 / 幻象 ────────────────────────────
    @Composable
    private fun RifleSplitScreen(state: UiState) {
        val listState = rememberLazyListState()
        val vandalCnt = remember { WeaponCatalog.count(applicationContext, "vandal") }
        val phantomCnt = remember { WeaponCatalog.count(applicationContext, "phantom") }
        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 36.dp),
                modifier = Modifier.fillMaxSize().wearRotary(listState),
            ) {
                item {
                    ListHeader {
                        Text("步枪", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    }
                }
                item {
                    TextButton(
                        onClick = { ui.update { it.copy(page = UiState.Page.WEAPONS, weaponGroup = "vandal", gunIndex = 0) } },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 4.dp),
                        colors = TextButtonDefaults.filledTextButtonColors(),
                    ) { Text("暴徒 ($vandalCnt)") }
                }
                item {
                    TextButton(
                        onClick = { ui.update { it.copy(page = UiState.Page.WEAPONS, weaponGroup = "phantom", gunIndex = 0) } },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 4.dp),
                        colors = TextButtonDefaults.filledVariantTextButtonColors(),
                    ) { Text("幻象 ($phantomCnt)") }
                }
            }
        }
    }

    // ── 分类下的具体皮肤列表 ─────────────────────────────
    @Composable
    private fun WeaponsScreen(state: UiState) {
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = state.gunIndex.coerceAtLeast(0),
        )
        val title = when (state.weaponGroup) {
            "vandal" -> "暴徒"
            "phantom" -> "幻象"
            "melee" -> "近战刀"
            else -> "自定义"
        }
        val weapons = remember(state.weaponGroup) {
            if (state.weaponGroup == "custom") emptyList()
            else WeaponCatalog.weapons(applicationContext, state.weaponGroup)
        }
        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 42.dp),
                modifier = Modifier.fillMaxSize().wearRotary(listState),
            ) {
                item {
                    ListHeader {
                        Text(title, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    }
                }
                if (state.weaponGroup == "custom") {
                    if (customGuns.isEmpty()) {
                        item {
                            Text(
                                "暂无自定义枪械\n手机端编辑器下发",
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                            )
                        }
                    } else {
                        items(customGuns.size, key = { customGuns[it].id }) { i ->
                            val g = customGuns[i]
                            TextButton(
                                onClick = { openGunDetail("custom", i) },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 3.dp),
                                colors = TextButtonDefaults.filledTextButtonColors(),
                            ) {
                                Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else {
                    items(weapons.size, key = { weapons[it].name }) { i ->
                        val w = weapons[i]
                        TextButton(
                            onClick = { openGunDetail(state.weaponGroup, i) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 3.dp),
                            colors = if (i == state.gunIndex)
                                TextButtonDefaults.filledTextButtonColors()
                            else TextButtonDefaults.filledVariantTextButtonColors(),
                        ) {
                            Text(w.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }

    // ── 子页面：体感动作详情（原版待机图 ↔ 触发特效图 + 原版多段 WAV 音效） ──
    @Composable
    private fun ActionDetailScreen(state: UiState) {
        val act = baseActions[state.actionIndex.coerceIn(baseActions.indices)]
        val idleBmp = rememberAssetBitmap(act.idleImageAsset, maxDim = 320)
        val actBmp = rememberAssetBitmap(act.activeImageAsset, maxDim = 320)
        val showBmp = if (state.actionTriggered && actBmp != null) actBmp else idleBmp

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
                    text = if (act.isPro) "${act.name} · PRO" else act.name,
                    color = if (act.isPro) Color(0xFFFFD166) else Color.White,
                    fontSize = 15.sp,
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
                        .padding(horizontal = 30.dp, vertical = 44.dp),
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
                        Text(act.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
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
                            color = Color(0xFFFFD166),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Text(
                        text = "甩腕或点按触发 · 左右滑切换",
                        color = Color(0xFF7B8498),
                        fontSize = 9.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }

    // ── 核心页面：枪械展示页 ↔ 全屏击杀横幅（零过绘瞬切） ──
    @Composable
    private fun GunDetailScreen(state: UiState) {
        val guns = remember(state.weaponGroup) { gunsForGroup(state.weaponGroup) }
        val g = guns.getOrNull(state.gunIndex) ?: Presets.defaultRifle()
        val banners = g.skin?.killBanners.orEmpty()
        val chromaCount = banners.size
        val safeChroma = if (chromaCount > 0) state.chromaIndex % chromaCount else 0
        val activeBannerAsset = banners.getOrNull(safeChroma) ?: g.skin?.killBanner

        // 后台预热当前枪的击杀横幅图与 1~5 杀音效文件，甩腕瞬间 0ms 弹出与出声
        LaunchedEffect(g.id, activeBannerAsset) {
            if (activeBannerAsset != null) {
                SkinRepo.decodeAssetAsync(applicationContext, activeBannerAsset, maxDim = 360) {}
            }
            val sounds = g.skin?.killSounds?.values.orEmpty().toList()
            if (sounds.isNotEmpty()) {
                videoPrepExecutor.execute {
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

    /** 平时 / 回枪页面：纯黑 OLED 全屏居中展示一把枪 */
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
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (chromaCount > 1) {
                    Text(
                        text = "横幅炫彩 ${chromaIndex + 1}/$chromaCount",
                        color = Color(0xFF8BE9FD),
                        fontSize = 10.sp,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1A2230))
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
                    .padding(bottom = 16.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF141821))
                        .clickable(onClick = onResetCount)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    for (i in 1..target) {
                        val lit = i <= cyclePos
                        Box(
                            modifier = Modifier
                                .size(if (i == target) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        lit && i == target -> Color(0xFFFFD166)
                                        lit -> Color(0xFFFF4655)
                                        else -> Color(0xFF3A4152)
                                    }
                                )
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "$killCount 杀",
                        color = if (cyclePos == target && killCount > 0) Color(0xFFFFD166) else Color(0xFFE2E6F0),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Text(
                    text = "甩腕击杀 · 左右滑切枪",
                    color = Color(0xFF7B8498),
                    fontSize = 9.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }

    /** 甩腕击杀时：隐藏枪页，纯黑 OLED 60fps 击杀动画（冲击波扩散 + 砸入弹跳 + 五杀金色射线）且绝不遮挡横幅 */
    @Composable
    private fun FullScreenKillBanner(
        overlay: UiState.KillBannerOverlay,
        specialTarget: Int,
        borderColorHex: Long,
        onTap: () -> Unit,
    ) {
        // 横幅砸入动画（从 1.32x 砸落至 1.0x 并回弹，模拟无畏契约击杀弹出质感）
        val scale = remember(overlay.id) { Animatable(if (overlay.isSpecial) 1.38f else 1.26f) }
        // 冲击波与光芒扩散进度（0f -> 1f）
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
        val accent = if (overlay.isSpecial) Color(0xFFFFC83D) else Color(0xFFFF4655)
        val cyclePos = ((overlay.killNumber - 1) % specialTarget) + 1
        val borderMod = if (borderColorHex != 0L) {
            Modifier.border(
                width = if (overlay.isSpecial) 4.dp else 2.dp,
                color = Color(borderColorHex),
                shape = CircleShape,
            )
        } else Modifier

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .then(borderMod)
                .clickable(onClick = onTap),
            contentAlignment = Alignment.Center,
        ) {
            // 底层纯黑 OLED 60fps 击杀冲击波与五杀金色光芒动画
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = wave.value
                val alpha = (1f - p).coerceIn(0f, 1f)
                val cx = size.width / 2f
                val cy = size.height / 2f
                val maxR = size.minDimension * 0.50f

                // 主冲击波光环向外扩散
                drawCircle(
                    color = accent.copy(alpha = alpha * if (overlay.isSpecial) 0.90f else 0.72f),
                    radius = maxR * (0.28f + 0.72f * p),
                    center = Offset(cx, cy),
                    style = Stroke(width = (if (overlay.isSpecial) 10f else 6f) * (1f - p * 0.6f)),
                )

                // 五杀专属：第二圈余波 + 8 道放射金色能量射线
                if (overlay.isSpecial) {
                    val p2 = ((p - 0.14f) / 0.86f).coerceIn(0f, 1f)
                    val a2 = (1f - p2).coerceIn(0f, 1f)
                    drawCircle(
                        color = Color(0xFFFF4655).copy(alpha = a2 * 0.75f),
                        radius = maxR * (0.20f + 0.78f * p2),
                        center = Offset(cx, cy),
                        style = Stroke(width = 6f * (1f - p2 * 0.5f)),
                    )
                    for (k in 0 until 8) {
                        val angle = k * (Math.PI / 4.0)
                        val rStart = maxR * (0.34f + 0.20f * p)
                        val rEnd = maxR * (0.58f + 0.40f * p)
                        drawLine(
                            color = Color(0xFFFFD166).copy(alpha = alpha * 0.85f),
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

            // 中央无遮挡击杀横幅主体
            if (bannerBmp != null) {
                Image(
                    bitmap = bannerBmp.asImageBitmap(),
                    contentDescription = "kill banner",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize(if (overlay.isSpecial) 0.82f else 0.78f)
                        .graphicsLayer {
                            scaleX = scale.value
                            scaleY = scale.value
                            alpha = (wave.value * 4f).coerceIn(0.35f, 1f)
                        },
                )
            }

            // 极简顶部五杀标记（无黑底遮罩，贴近圆屏上缘不挡横幅）
            if (overlay.isSpecial) {
                Text(
                    text = "ACE",
                    color = Color(0xFFFFD166),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp),
                )
            }

            // 极简底部连杀点（无黑底遮罩，贴近圆屏下缘绝不挡横幅）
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
                                    overlay.isSpecial -> Color(0xFFFFD166)
                                    lit -> Color(0xFFFF4655)
                                    else -> Color(0xFF424856)
                                }
                            )
                    )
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
                        // 放行左侧 52px 边缘手势给 Wear OS 系统右滑返回，绝不抢占退出手势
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

    private fun applySensitivity(level: Int) {
        air.sensitivity = when (level) {
            0 -> 0.78f   // 高灵敏
            2 -> 1.28f   // 防误触
            else -> 1.0f // 标准
        }
    }

    private fun setBorderColor(hex: Long) {
        getSharedPreferences("hapticgun_prefs", MODE_PRIVATE)
            .edit().putLong("banner_border_color", hex).apply()
        ui.update { it.copy(bannerBorderColorHex = hex) }
    }

    private fun setSensitivityLevel(level: Int) {
        val safe = level.coerceIn(0, 2)
        getSharedPreferences("hapticgun_prefs", MODE_PRIVATE)
            .edit().putInt("sensitivity_level", safe).apply()
        applySensitivity(safe)
        ui.update { it.copy(sensitivityLevel = safe) }
    }

    /** 设置页：自定义击杀圆环边框颜色（默认关闭）与甩腕灵敏度 */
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
        val sensOptions = remember {
            listOf(
                "高灵敏（轻甩即出）" to 0,
                "标准（推荐）" to 1,
                "防误触（用力甩）" to 2,
            )
        }
        ScreenScaffold(scrollState = listState, timeText = { }) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 18.dp, bottom = 42.dp),
                modifier = Modifier.fillMaxSize().wearRotary(listState),
            ) {
                item {
                    ListHeader {
                        Text("击杀边框颜色", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    }
                }
                items(borderOptions.size) { i ->
                    val (label, hex) = borderOptions[i]
                    val selected = state.bannerBorderColorHex == hex
                    TextButton(
                        onClick = { setBorderColor(hex) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 3.dp),
                        colors = if (selected)
                            TextButtonDefaults.filledTextButtonColors()
                        else TextButtonDefaults.filledVariantTextButtonColors(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (hex != 0L) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(hex))
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(if (selected) "✓ $label" else label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                item {
                    ListHeader {
                        Text("甩腕灵敏度", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    }
                }
                items(sensOptions.size) { i ->
                    val (label, lv) = sensOptions[i]
                    val selected = state.sensitivityLevel == lv
                    TextButton(
                        onClick = { setSensitivityLevel(lv) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 3.dp),
                        colors = if (selected)
                            TextButtonDefaults.filledTextButtonColors()
                        else TextButtonDefaults.filledVariantTextButtonColors(),
                    ) {
                        Text(if (selected) "✓ $label" else label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    private fun parentOf(page: UiState.Page): UiState.Page = when (page) {
        UiState.Page.ACTION_DETAIL -> UiState.Page.ACTIONS
        UiState.Page.SETTINGS -> UiState.Page.ACTIONS
        UiState.Page.GUN_DETAIL -> UiState.Page.WEAPONS
        UiState.Page.WEAPONS -> if (ui.value.weaponGroup == "melee" || ui.value.weaponGroup == "custom")
            UiState.Page.GUNS else UiState.Page.RIFLE_SPLIT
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
        air.start()
    }

    override fun onPause() {
        super.onPause()
        air.stop()
        mainHandler.removeCallbacks(clearActionRunnable)
        dismissBannerNow()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(clearBannerRunnable)
        mainHandler.removeCallbacks(clearActionRunnable)
        bannerPlayer.stop()
        SoundPlayer.stop()
    }
}
