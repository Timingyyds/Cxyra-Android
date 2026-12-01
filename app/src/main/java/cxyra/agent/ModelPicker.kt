/*
 * Cxyra —— Android 上的 AI Agent 客户端
 * Copyright (C) 2026 Timingyyds
 *
 * 本程序是自由软件：你可以依据 GNU 通用公共许可证第 3 版
 * （或由你选择的任何更新版本）重新发布和/或修改它。
 *
 * 本程序按「希望它有用」的方式发布，但不提供任何担保，
 * 甚至不包含适销性或特定用途适用性的隐含担保。
 * 详见 GNU 通用公共许可证。
 *
 * 你应当已随本程序收到一份 GNU 通用公共许可证副本；
 * 如果没有，请见 <https://www.gnu.org/licenses/>。
 *
 * 重要：本程序的修改版本一旦对外发布（分发 APK、上架应用商店、
 * 提供下载、预装进设备等），必须同样以 GPLv3 公开其完整对应源码。
 * 详见 LICENSE 与 NOTICE.md。
 */

package cxyra.agent

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import cxyra.agent.agent.AgentConfig
import cxyra.agent.agent.Vendor
import cxyra.agent.agent.Vendors
import cxyra.agent.ui.Accent500
import cxyra.agent.ui.Body2Medium
import cxyra.agent.ui.BodyMedium
import cxyra.agent.ui.BodyRegular
import cxyra.agent.ui.IcBrain
import cxyra.agent.ui.IcCheckL
import cxyra.agent.ui.IcClaude
import cxyra.agent.ui.IcGemini
import cxyra.agent.ui.IcGrok
import cxyra.agent.ui.IcImage
import cxyra.agent.ui.IcOpenAI
import cxyra.agent.ui.IcSearchL
import cxyra.agent.ui.IcXL
import cxyra.agent.ui.LingxiIcon
import cxyra.agent.ui.Tok
import cxyra.agent.ui.txt
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/* ============================== vendor glyphs ============================ */

private fun vecIcon(name: String): ImageVector = when (name) {
    "openai" -> IcOpenAI
    "claude" -> IcClaude
    "gemini" -> IcGemini
    "grok" -> IcGrok
    else -> IcBrain
}

/** 厂商图标：asset:官网 logo / lingxi:线性图标 / vec:品牌矢量。 */
@Composable
fun VendorGlyph(icon: String, size: androidx.compose.ui.unit.Dp, tint: Color, modifier: Modifier = Modifier) {
    val p = Tok
    val fallback = if (tint == Color.Unspecified) p.textSecondary else tint
    when {
        icon.startsWith("asset:") -> {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val name = icon.removePrefix("asset:")
            val bmp = remember(name) {
                try {
                    ctx.assets.open("vendor/$name.png").use { android.graphics.BitmapFactory.decodeStream(it) }
                } catch (e: Exception) { null }
            }
            if (bmp != null) {
                androidx.compose.foundation.Image(
                    bmp.asImageBitmap(),
                    null,
                    modifier = modifier.size(size),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit
                )
            } else {
                LingxiIcon("sparkle", size, fallback, modifier = modifier)
            }
        }
        icon.startsWith("lingxi:") -> {
            LingxiIcon(icon.removePrefix("lingxi:"), size, fallback, modifier = modifier)
        }
        else -> {
            androidx.compose.material3.Icon(
                vecIcon(icon.removePrefix("vec:")), null,
                tint = Color.Unspecified, modifier = modifier.size(size)
            )
        }
    }
}

/* ============================== trigger ================================== */

@Composable
fun ModelTrigger(state: AppState, modifier: Modifier = Modifier) {
    val p = Tok
    val vendor = remember(state.modelId) { AgentConfig.vendor() }
    val open = state.modelMenuOpen
    val slide by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (open) 0f else 1f,
        animationSpec = tween(200),
        label = "modelSlide"
    )
    val popRaw by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = if (open)
            androidx.compose.animation.core.spring(stiffness = 420f, dampingRatio = 0.42f)
        else
            tween(180),
        label = "modelPop"
    )
    val pop = popRaw.coerceIn(0f, 1f)

    Row(
        modifier
            .clip(CircleShape)
            .clickable {
                state.modelMenuOpen = !state.modelMenuOpen
                state.folderMenuOpen = false
                state.addMenuOpen = false
                state.mpQuery = ""
            }
            .padding(start = 2.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(20.dp)
                .graphicsLayer { translationX = slide * 10f },
            contentAlignment = Alignment.Center
        ) {
            VendorGlyph(vendor.icon, 18.dp, Color.Unspecified)
        }
        if (pop > 0.03f) {
            Text(
                state.modelId,
                style = BodyRegular.copy(fontWeight = FontWeight.Medium),
                color = if (state.modelMenuOpen) p.textPrimary else p.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .widthIn(max = 128.dp)
                    .graphicsLayer {
                        alpha = pop
                        scaleX = pop
                        scaleY = pop
                        translationX = 15f * pop
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
            )
        }
    }
}

/* ============================== popover ================================== */

@Composable
fun ModelPickerOverlay(state: AppState) {
    if (!state.modelMenuOpen) return
    val p = Tok
    val density = LocalDensity.current
    val anchor = state.modelAnchor
    var panelHeight by remember { mutableStateOf(0) }

    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(110)) }
    val e = enter.value

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelW = minOf(372.dp, maxWidth - 24.dp)
        val panelPx = with(density) { panelW.toPx() }
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val gap = with(density) { 10.dp.toPx() }
        val edge = with(density) { 12.dp.toPx() }

        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { state.modelMenuOpen = false }
        )

        val x = anchor.left.coerceIn(edge, (maxW - panelPx - edge).coerceAtLeast(edge))
        val yPreferred = anchor.top - panelHeight - gap
        val y = if (panelHeight == 0) yPreferred
        else yPreferred.coerceAtLeast(edge).coerceAtMost(maxH - panelHeight - edge)

        Column(
            Modifier
                .width(panelW)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .onSizeChanged { panelHeight = it.height }
                .graphicsLayer {
                    alpha = e
                    val s = 0.95f + 0.05f * e
                    scaleX = s
                    scaleY = s
                    translationY = (1f - e) * gap
                    transformOrigin = TransformOrigin(0f, 1f)
                }
                .blur(((1f - e) * 2f).dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded)
                .shadow(10.dp, RoundedCornerShape(12.dp), clip = false, ambientColor = Color(0x1F000000), spotColor = Color(0x14000000))
                .clip(RoundedCornerShape(12.dp))
                .then(menuGlassBackground(state, RoundedCornerShape(12.dp)))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { }
        ) {
            ModelPickerBody(state)
        }
    }

}

@Composable
private fun ModelPickerBody(state: AppState) {
    val p = Tok
    val scope = rememberCoroutineScope()
    val vendor = Vendors.all.firstOrNull { it.id == state.mpProviderId } ?: Vendors.all.first()
    val fetching = state.mpFetching && state.mpFetchVendorId == vendor.id
    /*
     * 是否已配好：Key 渠道看有没有填 Key，登录态渠道看有没有登录。
     * 没配好的厂商**不展示模型清单** —— 那些 id 只是静态兜底表，选了也调不通，
     * 只会让人以为「按钮能点、模型能用」。
     */
    val configured = remember(state.mpModelsVersion, vendor.id) {
        AgentConfig.vendorReady(vendor.id)
    }

    /* 保存 Key 后立刻拉取 /models：先落盘、马上置「刷新中」，完成后自增版本号驱动列表重组。 */
    fun refreshModelList() {
        if (state.mpFetching) return
        state.mpModelError = ""
        state.mpFetching = true
        state.mpFetchVendorId = vendor.id
        scope.launch {
            val (models, err) = state.agent?.fetchVendorModels(vendor.id)
                ?: (null to appText("引擎未初始化"))
            state.mpFetching = false
            state.mpFetchVendorId = ""
            state.mpModelError = err ?: ""
            state.mpModelsVersion++
            if (models != null && models.isNotEmpty()) {
                if (AgentConfig.vendorId == vendor.id) {
                    // 当前就在用这家厂商：保证生效模型在最新列表里
                    val chosen = if (AgentConfig.model in models) AgentConfig.model else models.first()
                    AgentConfig.selectModel(vendor.id, chosen)
                    state.modelId = chosen
                    state.thinking = "medium"
                    state.contextWindow = AgentConfig.contextWindow
                }
                state.notify(
                    appText("模型列表已更新"),
                    if (cxyra.agent.agent.AgentConfig.profileLanguage == "en")
                        "${appText(vendor.name)} · ${models.size} models · current ${AgentConfig.model}"
                    else if (AgentConfig.vendorId == vendor.id)
                        "${vendor.name} · ${models.size} 个模型 · 当前 ${AgentConfig.model}"
                    else "${vendor.name} · ${models.size} 个模型",
                    "success"
                )
            } else if (err != null) {
                state.notify(appText("模型列表刷新失败"), err.take(80), "warn")
            }
        }
    }

    Row(Modifier.height(352.dp)) {
        /* 厂商栏 */
        Column(
            Modifier
                .width(44.dp)
                .fillMaxHeight()
                .then(menuGlassBackground(state, RoundedCornerShape(0.dp)))
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Vendors.all.forEach { v ->
                val selected = v.id == vendor.id
                val ready = AgentConfig.vendorReady(v.id)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .then(if (selected) menuGlassBackground(state, RoundedCornerShape(10.dp)) else Modifier)
                            .then(
                                if (selected) Modifier.border(1.dp, p.border.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                else Modifier
                            )
                            .clickable {
                                state.mpProviderId = v.id
                                state.mpQuery = ""
                                state.mpKeyDraft = AgentConfig.keyOf(v.id)
                                state.mpModelError = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VendorGlyph(v.icon, 20.dp, if (selected || v.icon.startsWith("vec:")) Color.Unspecified else p.textSecondary)
                    }
                    if (ready) {
                        Box(Modifier.size(3.dp).clip(CircleShape).background(Accent500))
                    } else {
                        Spacer(Modifier.size(3.dp))
                    }
                }
            }
        }

        /* 右列 */
        Column(Modifier.weight(1f).widthIn(max = 388.dp)) {
            /* 头部：厂商名 + Key */
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(menuGlassBackground(state, RoundedCornerShape(0.dp)))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VendorGlyph(vendor.icon, 20.dp, Color.Unspecified)
                    Column(Modifier.weight(1f)) {
                        Text(appText(vendor.name), style = BodyMedium, color = p.textPrimary)
                        Text(appText(vendor.sub), style = Body2Medium, color = p.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (vendor.id == "custom") {
                    Spacer(Modifier.height(6.dp))
                    MiniField("端点地址（如 https://api.xxx.com/v1）", AgentConfig.customBaseUrl, glassState = state) {
                        AgentConfig.updateCustomBaseUrl(it)
                    }
                }
                if (vendor.needsKey) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.weight(1f)) {
                            MiniField(
                                if (AgentConfig.keyOf(vendor.id).isBlank()) "填写 API Key 即可调取模型" else "API Key 已配置",
                                state.mpKeyDraft,
                                secret = true,
                                glassState = state,
                            ) { state.mpKeyDraft = it }
                        }
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Accent500.copy(alpha = if (fetching) 0.08f else 0.14f))
                                .clickable(enabled = !fetching) {
                                    val key = state.mpKeyDraft.trim()
                                    AgentConfig.setKey(vendor.id, key)
                                    state.mpModelError = ""
                                    if (key.isBlank()) {
                                        state.notify(appText("未填写 API Key"), appText("填入 Key 后才能拉取模型列表"), "info")
                                    } else {
                                        refreshModelList()
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (fetching) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(10.dp),
                                    strokeWidth = 1.5.dp,
                                    color = Accent500
                                )
                            }
                            Text(
                                appText(when {
                                    fetching -> "刷新中"
                                    AgentConfig.keyOf(vendor.id).isBlank() -> "保存"
                                    else -> "更新"
                                }),
                                style = txt(10.5f, 14f, FontWeight.Medium),
                                color = if (fetching) Accent500.copy(alpha = 0.7f) else Accent500
                            )
                        }
                    }
                }
            }

            /* 模型列表 */
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(topStart = 12.dp))
                    .then(menuGlassBackground(state, RoundedCornerShape(topStart = 12.dp)))
                    .padding(8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val modelsHeader = if (AgentConfig.profileLanguage == "en") "Models (${state.mpModels(vendor.id).size})"
                    else "模型（${state.mpModels(vendor.id).size}）"
                    Text(
                        modelsHeader,
                        style = txt(11f, 16f, FontWeight.Normal, mono = true),
                        color = p.textTertiary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        appText(if (fetching) "刷新中…" else "刷新"),
                        style = txt(10.5f, 14f, FontWeight.Medium),
                        color = if (!configured || fetching) p.textTertiary else Accent500,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = configured && !fetching) {
                                refreshModelList()
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                if (fetching && state.mpModels(vendor.id).isNotEmpty()) {
                    Text(
                        appText("正在刷新模型列表…"),
                        style = txt(10f, 14f), color = p.textTertiary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                    )
                }
                if (state.mpModelError.isNotBlank()) {
                    Text(
                        state.mpModelError.take(120),
                        style = txt(10f, 14f), color = Color(0xFFB45309),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    /*
                     * 没配好的厂商不显示模型：先填 Key。
                     * 否则用户会看到一串「看着能选、其实调不通」的兜底模型 id。
                     */
                    val models = if (configured) state.mpModels(vendor.id) else emptyList()
                    if (!configured) {
                        Text(
                            appText(
                                "填入 API Key 后显示该厂商的模型"
                            ),
                            style = txt(11f, 16f), color = p.textTertiary,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    } else if (models.isEmpty()) {
                        Text(
                            appText(if (fetching) "正在拉取厂商模型列表…" else "保存 API Key 后自动拉取厂商模型列表"),
                            style = txt(11f, 16f), color = p.textTertiary,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                    models.forEach { id ->
                        val selected = id == state.modelId
                        val label = Vendors.labelFor(vendor.id, id)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .then(if (selected) menuGlassBackground(state, RoundedCornerShape(10.dp)) else Modifier)
                                .clickable {
                                    AgentConfig.selectModel(vendor.id, id)
                                    state.modelId = id
                                    state.thinking = "medium"
                                    state.contextWindow = AgentConfig.contextWindow
                                    state.notify(appText("模型已切换"), "${appText(vendor.name)} · $label · ${appText("窗口")} ${AgentConfig.contextWindow / 1000}K", "success")
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LingxiIcon("bolt", 16.dp, if (selected) p.iconPrimary else p.iconSecondary)
                            Text(
                                label,
                                style = BodyMedium,
                                color = p.textPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) Icon(IcCheckL, 14.dp, Accent500)
                        }
                    }
                }
            }

            /* footer：思考强度（枚举该模型真实支持的档位，选中值原样下发） */
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(menuGlassBackground(state, RoundedCornerShape(0.dp)))
                    .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                /*
                 * 阶梯来自目录里该模型的真实声明，不是写死的五档。
                 * 拖到哪一档，上游收到的就是哪一档 —— 不再有「显示 medium、
                 * 实际发 high」的错位。
                 */
                val ladder = remember(vendor.id, state.modelId, state.mpModelsVersion) {
                    cxyra.agent.agent.EffortLadder.forModel(vendor.id, state.modelId)
                }

                if (!ladder.supported) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Text(
                            appText("该模型不提供思考强度"),
                            style = txt(10.5f, 14f),
                            color = p.textTertiary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            appText(ladder.source),
                            style = txt(9.5f, 13f, mono = true),
                            color = p.textTertiary
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        EffortMeter(
                            count = ladder.levels.size,
                            filled = ladder.index + 1
                        )
                        Text(
                            "${appText("思考强度")} · ${ladder.levels.getOrNull(ladder.index)?.label ?: ladder.current}",
                            style = txt(11f, 16f, FontWeight.Normal, mono = true),
                            color = p.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            appText(ladder.source),
                            style = txt(9.5f, 13f, mono = true),
                            color = p.textTertiary
                        )
                    }
                    if (ladder.levels.size > 1) {
                        AmountSlider(
                            value = ladder.index,
                            min = 0,
                            max = ladder.levels.size - 1,
                            plain = true,
                            glassState = state
                        ) { idx ->
                            val level = ladder.levels.getOrNull(idx.coerceIn(0, ladder.levels.size - 1))
                                ?: return@AmountSlider
                            cxyra.agent.agent.EffortLadder.apply(ladder, level.id)
                            state.mpModelsVersion++
                        }
                        Text(
                            appText("上游取值 · " + ladder.levels.joinToString(" / ") { it.id }),
                            style = txt(9.5f, 13f, mono = true),
                            color = p.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }

            }
        }
    }
}

/* ============================== pieces ================================== */

/** AppState 扩展：读取厂商模型缓存（AgentConfig 不是 Compose 状态，经 state 触发重组）。 */
private fun AppState.mpModels(vendorId: String): List<String> {
    // 读取可观察字段以建立重组依赖：切换模型 / 刷新完成（版本号自增）都会触发重组
    @Suppress("UNUSED_VARIABLE") val touch = modelId
    @Suppress("UNUSED_VARIABLE") val version = mpModelsVersion
    return Vendors.modelsFor(vendorId)
}

@Composable
private fun MiniField(
    placeholder: String,
    value: String,
    secret: Boolean = false,
    glassState: AppState? = null,
    onChange: (String) -> Unit,
) {
    val p = Tok
    val textState = remember(value) { mutableStateOf(value) }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (glassState != null)
                    menuGlassBackground(glassState, RoundedCornerShape(8.dp))
                else Modifier.background(p.bgPrimary)
            )
            .border(1.dp, p.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        if (textState.value.isEmpty()) {
            Text(appText(placeholder), style = txt(10.5f, 14f), color = p.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicTextField(
            value = textState.value,
            onValueChange = { textState.value = it; onChange(it) },
            singleLine = true,
            textStyle = txt(11.5f, 15f, mono = true).copy(color = p.textPrimary),
            cursorBrush = SolidColor(Accent500),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun EffortMeter(count: Int, filled: Int) {
    val p = Tok
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        repeat(count) { i ->
            Box(
                Modifier
                    .width(3.dp)
                    .height((5f + i * 2.5f).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (i < filled) p.textPrimary else p.border)
            )
        }
    }
}
