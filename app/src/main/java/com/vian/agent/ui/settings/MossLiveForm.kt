package com.vian.agent.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.core.moss.MossAudioRoutingMode
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossScenarioPreset
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.core.moss.MossVoiceItem
import com.vian.agent.core.moss.kCuratedMossVoices
import com.vian.agent.data.store.MossSettingsSnapshot
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.CockpitPanel
import com.vian.agent.ui.components.CockpitSegmentedSelector
import com.vian.agent.ui.components.CockpitSurfaceTone
import com.vian.agent.ui.components.CockpitWell
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.live.MossAcousticOrb
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * MOSS-Live 1.1 全双工实时语音设置表单（Vian Precision Cockpit 多面板中控布局，纯回调无副作用）。
 * 所有可交互触控目标均 >= 72dp。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MossLiveForm(
    settings: MossSettingsSnapshot,
    mossState: MossLiveUiState,
    voices: List<MossVoiceItem>,
    loadingVoices: Boolean,
    voicesError: String?,
    onSaveConfig: (MossLiveConfig) -> Unit,
    onFetchVoices: (apiKey: String, voicesUrl: String) -> Unit,
    onStartTestSession: () -> Unit,
    onStopSession: () -> Unit,
    onSaveAndStartTestSession: ((MossLiveConfig) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val stored = settings.config
    val storeLoaded = settings.loaded

    var hydratedFromStore by remember { mutableStateOf(storeLoaded) }
    var draftEdited by remember { mutableStateOf(false) }
    var apiKeyEdited by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var showApiKey by remember { mutableStateOf(false) }
    var voiceFilter by remember { mutableStateOf("") }

    var apiKey by remember { mutableStateOf(stored.apiKey) }
    var endpointUrl by remember { mutableStateOf(stored.endpointUrl) }
    var voicesUrl by remember { mutableStateOf(stored.voicesUrl) }
    var voiceId by remember { mutableStateOf(stored.voiceId) }
    var voiceName by remember { mutableStateOf(stored.voiceName) }
    var speed by remember { mutableFloatStateOf(stored.speed) }
    var volumeDb by remember { mutableFloatStateOf(stored.volumeDb) }
    var scenario by remember { mutableStateOf(stored.scenario) }
    var replyLanguage by remember { mutableStateOf(stored.replyLanguage) }
    var idleTimeoutS by remember { mutableIntStateOf(stored.idleTimeoutS) }
    var aecEnabled by remember { mutableStateOf(stored.aecEnabled) }
    var nsEnabled by remember { mutableStateOf(stored.nsEnabled) }
    var agcEnabled by remember { mutableStateOf(stored.agcEnabled) }
    var audioRouting by remember { mutableStateOf(stored.audioRouting) }
    var forceCommunicationMode by remember { mutableStateOf(stored.forceCommunicationMode) }
    var captureVoiceRecognition by remember { mutableStateOf(stored.captureVoiceRecognition) }
    var personaName by remember { mutableStateOf(stored.personaName) }
    var personaPrompt by remember { mutableStateOf(stored.personaPrompt) }
    var instructions by remember { mutableStateOf(stored.instructions) }

    val draftConfig = remember(
        stored,
        apiKey,
        apiKeyEdited,
        endpointUrl,
        voicesUrl,
        voiceId,
        voiceName,
        speed,
        volumeDb,
        scenario,
        replyLanguage,
        idleTimeoutS,
        aecEnabled,
        nsEnabled,
        agcEnabled,
        audioRouting,
        forceCommunicationMode,
        captureVoiceRecognition,
        personaName,
        personaPrompt,
        instructions,
    ) {
        val effectiveApiKey = if (!apiKeyEdited && apiKey.isBlank() && stored.apiKey.isNotBlank()) {
            stored.apiKey
        } else {
            apiKey.trim()
        }
        stored.copy(
            apiKey = effectiveApiKey,
            endpointUrl = endpointUrl.trim().ifEmpty { MossLiveConfig.DEFAULT_ENDPOINT_URL },
            voicesUrl = voicesUrl.trim().ifEmpty { MossLiveConfig.DEFAULT_VOICES_URL },
            voiceId = voiceId.trim(),
            voiceName = voiceName.trim(),
            speed = speed.coerceIn(0.5f, 1.5f),
            volumeDb = volumeDb.coerceIn(-20.0f, 16.0f),
            scenario = scenario,
            replyLanguage = replyLanguage.trim().ifEmpty { "zh" },
            idleTimeoutS = if (idleTimeoutS in 5..60) idleTimeoutS else 0,
            aecEnabled = aecEnabled,
            nsEnabled = nsEnabled,
            agcEnabled = agcEnabled,
            audioRouting = audioRouting,
            forceCommunicationMode = forceCommunicationMode,
            captureVoiceRecognition = captureVoiceRecognition,
            personaName = personaName.trim().ifEmpty { MossLiveConfig.DEFAULT_PERSONA_NAME },
            personaPrompt = personaPrompt,
            instructions = instructions,
        )
    }

    val matchesStored = draftConfig == stored
    LaunchedEffect(storeLoaded, stored, matchesStored) {
        if (!storeLoaded) return@LaunchedEffect
        val firstHydration = !hydratedFromStore
        if (firstHydration) {
            hydratedFromStore = true
        }
        if (matchesStored) {
            draftEdited = false
            apiKeyEdited = false
        }
        if (!draftEdited) {
            apiKey = stored.apiKey
            endpointUrl = stored.endpointUrl
            voicesUrl = stored.voicesUrl
            voiceId = stored.voiceId
            voiceName = stored.voiceName
            speed = stored.speed
            volumeDb = stored.volumeDb
            scenario = stored.scenario
            replyLanguage = stored.replyLanguage
            idleTimeoutS = stored.idleTimeoutS
            aecEnabled = stored.aecEnabled
            nsEnabled = stored.nsEnabled
            agcEnabled = stored.agcEnabled
            audioRouting = stored.audioRouting
            forceCommunicationMode = stored.forceCommunicationMode
            captureVoiceRecognition = stored.captureVoiceRecognition
            personaName = stored.personaName
            personaPrompt = stored.personaPrompt
            instructions = stored.instructions
        } else if (!apiKeyEdited && apiKey.isBlank() && stored.apiKey.isNotBlank()) {
            // 防止首帧 DataStore 尚未完成加载时用户先改了其他开关，导致既有 API Key 被空字符串覆盖。
            apiKey = stored.apiKey
        }
    }

    fun markEdited() {
        draftEdited = true
        submitted = false
    }

    fun startTestSessionWithSave() {
        showApiKey = false
        if (!matchesStored) {
            submitted = true
        }
        if (onSaveAndStartTestSession != null) {
            onSaveAndStartTestSession(draftConfig)
        } else {
            if (!matchesStored) {
                onSaveConfig(draftConfig)
            }
            onStartTestSession()
        }
    }

    val mergedVoices = remember(voices, voiceFilter, voiceId, voiceName) {
        val seen = linkedSetOf<String>()
        val all = mutableListOf<MossVoiceItem>()
        fun addUnique(item: MossVoiceItem) {
            if (item.id.isNotBlank() && seen.add(item.id)) {
                all += item
            }
        }
        kCuratedMossVoices.forEach(::addUnique)
        voices.forEach(::addUnique)
        if (voiceId.isNotBlank() && voiceId !in seen) {
            all.add(0, MossVoiceItem(id = voiceId, name = voiceName.ifBlank { voiceId }))
        }
        val query = voiceFilter.trim().lowercase()
        val filtered = if (query.isEmpty()) {
            all
        } else {
            all.filter {
                it.name.lowercase().contains(query) ||
                    it.id.lowercase().contains(query) ||
                    it.description.lowercase().contains(query)
            }
        }
        filtered.take(MAX_VISIBLE_VOICES)
    }

    val (badgeText, badgeTone) = mossSettingsPhaseBadge(mossState, draftConfig.isConfigured)
    val liveTone = when {
        mossState.phase == MossSessionPhase.ERROR -> CockpitSurfaceTone.AMBER
        else -> CockpitSurfaceTone.ACCENT
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // 面板 1：实时状态、声学核心与一键联调测试（Mira 蓝调 ACCENT 主控卡）
        CockpitPanel(
            eyebrow = "LIVE VOICE SESSION",
            title = "实时语音通道与联调",
            tone = liveTone,
            headerTrailing = {
                VianStatusBadge(text = badgeText, tone = badgeTone)
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.lg),
                ) {
                    MossAcousticOrb(
                        mossState = mossState,
                        size = 84.dp,
                        configured = draftConfig.isConfigured,
                        onClick = if (storeLoaded && draftConfig.isConfigured) {
                            {
                                if (mossState.isSessionActive) {
                                    onStopSession()
                                } else {
                                    startTestSessionWithSave()
                                }
                            }
                        } else {
                            null
                        },
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
                    ) {
                        val liveHeadline = when {
                            !mossState.errorMessage.isNullOrBlank() -> "连接异常：${mossState.errorMessage}"
                            mossState.statusMessage.isNotBlank() -> mossState.statusMessage
                            mossState.isSessionActive -> "全双工实时通道已连通，支持随时插话与打断"
                            draftConfig.isConfigured -> "已配置 API Key，点击右侧按钮或光球立即测试语音"
                            else -> "尚未填写 MOSS API Key，请先在下方完成服务凭据配置"
                        }
                        Text(
                            text = liveHeadline,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (!mossState.errorMessage.isNullOrBlank()) extended.statusError else colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "当前音色：${voiceName.ifBlank { if (voiceId.isBlank()) "服务端默认音色" else voiceId }} · ${String.format(Locale.US, "%.1fx", speed)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (mossState.isSessionActive) {
                        CockpitActionButton(
                            text = "断开测试",
                            style = CockpitButtonStyle.DANGER,
                            onClick = onStopSession,
                        )
                    } else {
                        CockpitActionButton(
                            text = "启动测试",
                            style = CockpitButtonStyle.PRIMARY,
                            onClick = { startTestSessionWithSave() },
                            enabled = storeLoaded && draftConfig.isConfigured,
                        )
                    }
                }

                MossPrivacyNoticeWell()
            }
        }

        // 面板 2：服务端凭据与连接地址
        CockpitPanel(
            eyebrow = "SERVICE ENDPOINTS",
            title = "凭据与服务地址",
            tone = CockpitSurfaceTone.PANEL,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                CockpitTextField(
                    label = "MOSS API Key（仅存于本机私有存储，通过 Authorization 请求头发送）",
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        apiKeyEdited = true
                        markEdited()
                    },
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { showApiKey = !showApiKey },
                                modifier = Modifier.heightIn(min = VianSizing.touchTarget),
                            ) {
                                Text(if (showApiKey) "隐藏" else "显示", color = colors.primary)
                            }
                            if (apiKey.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        apiKey = ""
                                        apiKeyEdited = true
                                        showApiKey = false
                                        markEdited()
                                    },
                                    modifier = Modifier.heightIn(min = VianSizing.touchTarget),
                                ) {
                                    Text("清空", color = extended.statusError)
                                }
                            }
                        }
                    },
                )

                CockpitTextField(
                    label = "实时语音 WebSocket 地址",
                    value = endpointUrl,
                    onValueChange = {
                        endpointUrl = it
                        markEdited()
                    },
                    textStyle = VianDataText.standard,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                )

                CockpitTextField(
                    label = "云端音色目录地址（可选）",
                    value = voicesUrl,
                    onValueChange = {
                        voicesUrl = it
                        markEdited()
                    },
                    textStyle = VianDataText.standard,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                )
            }
        }

        // 面板 3：音色目录与播报声学参数
        CockpitPanel(
            eyebrow = "VOICE & ACOUSTICS",
            title = "语音音色与播报调校",
            tone = CockpitSurfaceTone.PANEL,
            headerTrailing = {
                CockpitActionButton(
                    text = if (loadingVoices) "正在拉取…" else "拉取云端音色",
                    style = CockpitButtonStyle.SECONDARY,
                    onClick = {
                        val keyForFetch = apiKey.trim().ifEmpty { stored.apiKey }
                        val urlForFetch = voicesUrl.trim().ifEmpty { MossLiveConfig.DEFAULT_VOICES_URL }
                        onFetchVoices(keyForFetch, urlForFetch)
                    },
                    enabled = !loadingVoices && (apiKey.isNotBlank() || stored.apiKey.isNotBlank()),
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.lg)) {
                if (!voicesError.isNullOrBlank()) {
                    Note(voicesError, extended.statusError)
                }

                if (voices.size > 10) {
                    CockpitTextField(
                        label = "筛选音色名称或 ID（已加载 ${voices.size} 个云端音色）",
                        value = voiceFilter,
                        onValueChange = { voiceFilter = it },
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Search,
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CockpitChoiceTile(
                        label = "默认音色",
                        selected = voiceId.isBlank(),
                        onClick = {
                            voiceId = ""
                            voiceName = ""
                            markEdited()
                        },
                    )
                    mergedVoices.forEach { item ->
                        CockpitChoiceTile(
                            label = item.name,
                            selected = voiceId == item.id,
                            onClick = {
                                voiceId = item.id
                                voiceName = item.name
                                markEdited()
                            },
                        )
                    }
                }

                // 语速与输出音量增益（宽屏双列并排）
                val volumeText = if (volumeDb > 0.05f) {
                    String.format(Locale.US, "+%.0f dB", volumeDb)
                } else {
                    String.format(Locale.US, "%.0f dB", if (abs(volumeDb) < 0.05f) 0f else volumeDb)
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val speedBlock: @Composable (Modifier) -> Unit = { m ->
                        TuningSliderWell(
                            modifier = m,
                            title = "语速倍率",
                            valueText = String.format(Locale.US, "%.1fx", speed),
                            value = speed,
                            range = 0.5f..1.5f,
                            steps = 9,
                            onValueChange = { raw ->
                                speed = ((raw * 10f).roundToInt() / 10f).coerceIn(0.5f, 1.5f)
                                markEdited()
                            },
                            onDecrement = {
                                speed = (((speed - 0.1f) * 10f).roundToInt() / 10f).coerceIn(0.5f, 1.5f)
                                markEdited()
                            },
                            onReset = {
                                speed = 1.0f
                                markEdited()
                            },
                            onIncrement = {
                                speed = (((speed + 0.1f) * 10f).roundToInt() / 10f).coerceIn(0.5f, 1.5f)
                                markEdited()
                            },
                            resetLabel = "1.0x",
                            canDecrement = speed > 0.51f,
                            canIncrement = speed < 1.49f,
                        )
                    }
                    val volumeBlock: @Composable (Modifier) -> Unit = { m ->
                        TuningSliderWell(
                            modifier = m,
                            title = "输出音量增益",
                            valueText = volumeText,
                            value = volumeDb,
                            range = -20f..16f,
                            steps = 17,
                            onValueChange = { raw ->
                                volumeDb = (raw.roundToInt().toFloat()).coerceIn(-20f, 16f)
                                markEdited()
                            },
                            onDecrement = {
                                volumeDb = (volumeDb - 2f).coerceIn(-20f, 16f)
                                markEdited()
                            },
                            onReset = {
                                volumeDb = 0f
                                markEdited()
                            },
                            onIncrement = {
                                volumeDb = (volumeDb + 2f).coerceIn(-20f, 16f)
                                markEdited()
                            },
                            resetLabel = "0 dB",
                            canDecrement = volumeDb > -19.5f,
                            canIncrement = volumeDb < 15.5f,
                        )
                    }
                    if (maxWidth >= 760.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                        ) {
                            speedBlock(Modifier.weight(1f))
                            volumeBlock(Modifier.weight(1f))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                            speedBlock(Modifier.fillMaxWidth())
                            volumeBlock(Modifier.fillMaxWidth())
                        }
                    }
                }

                // 响应节奏与优先回复语言（实体拨片分段选择器）
                Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
                    Text(
                        text = "响应节奏（Scenario Preset）",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    CockpitSegmentedSelector(
                        options = listOf(
                            MossScenarioPreset.EAGER,
                            MossScenarioPreset.NORMAL,
                            MossScenarioPreset.CAUTIOUS,
                        ),
                        selected = scenario,
                        onSelect = {
                            scenario = it
                            markEdited()
                        },
                        label = { preset ->
                            when (preset) {
                                MossScenarioPreset.EAGER -> "敏捷抢答 (eager)"
                                MossScenarioPreset.NORMAL -> "标准平衡 (normal)"
                                MossScenarioPreset.CAUTIOUS -> "稳重谨慎 (cautious)"
                            }
                        },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
                    Text(
                        text = "优先回复语言",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    val normalizedLang = when {
                        replyLanguage.equals("en", ignoreCase = true) -> "en"
                        replyLanguage.equals("auto", ignoreCase = true) -> "auto"
                        else -> "zh"
                    }
                    CockpitSegmentedSelector(
                        options = listOf("zh", "en", "auto"),
                        selected = normalizedLang,
                        onSelect = {
                            replyLanguage = it
                            markEdited()
                        },
                        label = { lang ->
                            when (lang) {
                                "zh" -> "中文 (zh)"
                                "en" -> "English (en)"
                                else -> "自动跟随 (auto)"
                            }
                        },
                    )
                }

                // 静默超时（0 关闭，或 5..60 秒）
                Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "无人说话自动静默超时",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                        )
                        Text(
                            text = if (idleTimeoutS == 0) "关闭" else "${idleTimeoutS} 秒",
                            style = VianDataText.standard,
                            color = colors.primary,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    ) {
                        listOf(0 to "不超时 (关闭)", 15 to "15 秒", 30 to "30 秒", 60 to "60 秒").forEach { (sec, label) ->
                            CockpitChoiceTile(
                                label = label,
                                selected = idleTimeoutS == sec,
                                onClick = {
                                    idleTimeoutS = sec
                                    markEdited()
                                },
                            )
                        }
                        CockpitActionButton(
                            text = "-5s",
                            style = CockpitButtonStyle.SECONDARY,
                            onClick = {
                                idleTimeoutS = if (idleTimeoutS <= 5) 0 else (idleTimeoutS - 5).coerceIn(5, 60)
                                markEdited()
                            },
                            enabled = idleTimeoutS > 0,
                        )
                        CockpitActionButton(
                            text = "+5s",
                            style = CockpitButtonStyle.SECONDARY,
                            onClick = {
                                idleTimeoutS = if (idleTimeoutS == 0) 5 else (idleTimeoutS + 5).coerceIn(5, 60)
                                markEdited()
                            },
                            enabled = idleTimeoutS < 60,
                        )
                    }
                }
            }
        }

        // 面板 4：车机音频 DSP 与 AAOS 路由
        CockpitPanel(
            eyebrow = "AAOS AUDIO PIPELINE",
            title = "车机音频处理与通道路由",
            tone = CockpitSurfaceTone.PANEL,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                CockpitSwitchRow(
                    title = "回声消除（AEC）",
                    subtitle = "抑制扬声器播报回灌麦克风，提升边播边说打断识别率",
                    checked = aecEnabled,
                    onCheckedChange = {
                        aecEnabled = it
                        markEdited()
                    },
                )
                CockpitSwitchRow(
                    title = "环境降噪（NS）",
                    subtitle = "滤除行驶胎噪与空调风噪",
                    checked = nsEnabled,
                    onCheckedChange = {
                        nsEnabled = it
                        markEdited()
                    },
                )
                CockpitSwitchRow(
                    title = "自动增益（AGC）",
                    subtitle = "均衡主副驾不同说话音量",
                    checked = agcEnabled,
                    onCheckedChange = {
                        agcEnabled = it
                        markEdited()
                    },
                )

                Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
                    Text(
                        text = "AAOS 播放音频通道",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    CockpitSegmentedSelector(
                        options = listOf(
                            MossAudioRoutingMode.CAR_ASSISTANT,
                            MossAudioRoutingMode.VOICE_COMMUNICATION,
                        ),
                        selected = audioRouting,
                        onSelect = {
                            audioRouting = it
                            markEdited()
                        },
                        label = { mode ->
                            when (mode) {
                                MossAudioRoutingMode.CAR_ASSISTANT -> "车机语音助手 (CAR_ASSISTANT · 推荐)"
                                MossAudioRoutingMode.VOICE_COMMUNICATION -> "通话通信通道 (VOICE_COMMUNICATION)"
                            }
                        },
                    )
                    Note("默认 CAR_ASSISTANT 对应车机 VOICE_COMMAND 音频上下文，可自动闪避媒体且不抢占蓝牙通话。")
                }

                CockpitSwitchRow(
                    title = "使用语音识别录音源（VOICE_RECOGNITION）",
                    subtitle = "关闭时默认使用 VOICE_COMMUNICATION；真车调优回声时可按需切换",
                    checked = captureVoiceRecognition,
                    onCheckedChange = {
                        captureVoiceRecognition = it
                        markEdited()
                    },
                )

                CockpitSwitchRow(
                    title = "强制切换通信模式（MODE_IN_COMMUNICATION）",
                    subtitle = "仅在个别车机硬件 AEC 未生效时尝试开启",
                    checked = forceCommunicationMode,
                    onCheckedChange = {
                        forceCommunicationMode = it
                        markEdited()
                    },
                )
                Note(
                    text = "注意：在部分 AAOS 车机上强制开启 MODE_IN_COMMUNICATION 可能导致蓝牙电话路由异常或全局媒体静音，默认请保持关闭。",
                    color = extended.amberAccent,
                )
            }
        }

        // 面板 5：助手角色、指令与保存操作栏
        CockpitPanel(
            eyebrow = "CO-PILOT PERSONA",
            title = "助手人设与系统指令",
            tone = CockpitSurfaceTone.PANEL,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                CockpitTextField(
                    label = "助手名称（Persona Name）",
                    value = personaName,
                    onValueChange = {
                        personaName = it
                        markEdited()
                    },
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                )

                CockpitTextField(
                    label = "人设提示词（Persona Prompt）",
                    value = personaPrompt,
                    onValueChange = {
                        personaPrompt = it
                        markEdited()
                    },
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Default,
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                )

                CockpitTextField(
                    label = "系统指令（Instructions）",
                    value = instructions,
                    onValueChange = {
                        instructions = it
                        markEdited()
                    },
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Default,
                    singleLine = false,
                    minLines = 3,
                    maxLines = 5,
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    CockpitActionButton(
                        text = "保存 MOSS-Live 配置",
                        style = CockpitButtonStyle.PRIMARY,
                        onClick = {
                            showApiKey = false
                            submitted = true
                            onSaveConfig(draftConfig)
                        },
                        enabled = storeLoaded && !matchesStored,
                    )

                    if (mossState.isSessionActive) {
                        CockpitActionButton(
                            text = "断开 MOSS-Live 测试",
                            style = CockpitButtonStyle.DANGER,
                            onClick = onStopSession,
                        )
                    } else {
                        CockpitActionButton(
                            text = "启动 MOSS-Live 测试",
                            style = CockpitButtonStyle.SECONDARY,
                            onClick = { startTestSessionWithSave() },
                            enabled = storeLoaded && draftConfig.isConfigured,
                        )
                    }
                }

                if (!storeLoaded) {
                    Note("正在读取本机 MOSS-Live 配置，加载完成后可保存或测试。")
                } else if (submitted && matchesStored) {
                    VianStatusBadge(text = "MOSS-Live 配置已保存", tone = VianStatusTone.SUCCESS)
                }
                if (storeLoaded && !draftConfig.isConfigured) {
                    Note("请先填写有效的 MOSS API Key 与服务地址后即可启动实时语音测试。")
                }
            }
        }
    }
}

@Composable
private fun MossPrivacyNoticeWell() {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    CockpitWell(
        modifier = Modifier.fillMaxWidth(),
        borderColor = extended.amberAccent.copy(alpha = 0.48f),
        contentPadding = PaddingValues(VianSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            verticalAlignment = Alignment.Top,
        ) {
            ShieldCanvasIcon(tint = extended.amberAccent, size = 22.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
            ) {
                Text(
                    text = "音频隐私边界说明",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                )
                Text(
                    text = "MOSS-Live 实时语音会话开启后，会将 16kHz 麦克风 PCM 音频流实时发送至您配置的 MOSS 服务端，以实现全双工语音对话、随时打断与控车协作；未开启实时语音会话时不采集也不上传音频。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TuningSliderWell(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onDecrement: () -> Unit,
    onReset: () -> Unit,
    onIncrement: () -> Unit,
    resetLabel: String,
    canDecrement: Boolean,
    canIncrement: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    CockpitWell(
        modifier = modifier,
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                )
                Text(
                    text = valueText,
                    style = VianDataText.standard.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.primary,
                )
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = range,
                steps = steps,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = VianSizing.touchTarget),
                colors = SliderDefaults.colors(
                    thumbColor = colors.primary,
                    activeTrackColor = colors.primary,
                    inactiveTrackColor = extended.panelElevated,
                    activeTickColor = colors.onPrimary.copy(alpha = 0.45f),
                    inactiveTickColor = colors.outlineVariant,
                ),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                CockpitActionButton(
                    text = "减",
                    style = CockpitButtonStyle.SECONDARY,
                    onClick = onDecrement,
                    enabled = canDecrement,
                    modifier = Modifier.weight(1f),
                )
                CockpitActionButton(
                    text = resetLabel,
                    style = CockpitButtonStyle.SUBTLE,
                    onClick = onReset,
                    modifier = Modifier.weight(1.1f),
                )
                CockpitActionButton(
                    text = "加",
                    style = CockpitButtonStyle.SECONDARY,
                    onClick = onIncrement,
                    enabled = canIncrement,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ShieldCanvasIcon(tint: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension
        val sw = s * 0.095f
        val path = Path().apply {
            moveTo(s * 0.50f, s * 0.12f)
            lineTo(s * 0.82f, s * 0.24f)
            lineTo(s * 0.82f, s * 0.52f)
            quadraticTo(s * 0.82f, s * 0.76f, s * 0.50f, s * 0.88f)
            quadraticTo(s * 0.18f, s * 0.76f, s * 0.18f, s * 0.52f)
            lineTo(s * 0.18f, s * 0.24f)
            close()
        }
        drawPath(path, tint, style = Stroke(width = sw, join = StrokeJoin.Round))
    }
}

private fun mossSettingsPhaseBadge(
    state: MossLiveUiState,
    configured: Boolean,
): Pair<String, VianStatusTone> = when {
    state.phase == MossSessionPhase.ERROR -> "连接异常" to VianStatusTone.ERROR
    state.phase == MossSessionPhase.CONNECTING -> "连接中" to VianStatusTone.WARNING
    state.phase == MossSessionPhase.RECONNECTING -> "重连中" to VianStatusTone.WARNING
    state.phase == MossSessionPhase.READY -> "会话在线" to VianStatusTone.SUCCESS
    state.phase == MossSessionPhase.PAUSED -> "会话暂停" to VianStatusTone.WARNING
    state.phase == MossSessionPhase.CLOSING -> "断开中" to VianStatusTone.NEUTRAL
    configured -> "已配置" to VianStatusTone.INFO
    else -> "未配置" to VianStatusTone.NEUTRAL
}

private const val MAX_VISIBLE_VOICES = 24
