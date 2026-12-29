package com.vian.agent.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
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
import com.vian.agent.core.moss.VoiceEngineMode
import com.vian.agent.core.moss.kCuratedMossVoices
import com.vian.agent.data.store.MossSettingsSnapshot
import com.vian.agent.ui.components.VianPrimaryButton
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.components.VianSectionHeader
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * MOSS-Live 1.1 全双工实时语音设置表单（纯回调无副作用组件）。
 *
 * 与现有 `SettingsScreen` 内的 `VianCard` 表单视觉完全一致，所有可交互触控目标均 `>= 72dp`。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MossLiveForm(
    settings: MossSettingsSnapshot,
    mossState: MossLiveUiState,
    voices: List<MossVoiceItem>,
    loadingVoices: Boolean,
    voicesError: String?,
    onModeChange: (VoiceEngineMode) -> Unit,
    onSaveConfig: (MossLiveConfig) -> Unit,
    onFetchVoices: (apiKey: String, voicesUrl: String) -> Unit,
    onStartTestSession: () -> Unit,
    onStopSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val stored = settings.config

    var draftEdited by remember { mutableStateOf(false) }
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

    val draftConfig = remember(
        stored,
        apiKey,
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
    ) {
        stored.copy(
            apiKey = apiKey.trim(),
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
        )
    }

    val matchesStored = draftConfig == stored
    LaunchedEffect(stored, matchesStored) {
        if (matchesStored) {
            draftEdited = false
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
        }
    }

    fun markEdited() {
        draftEdited = true
        submitted = false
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

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        // 1. 语音引擎模式切换 + 实时状态徽章
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            VianSectionHeader(
                title = "语音交互引擎模式",
                modifier = Modifier.weight(1f),
            )
            val (badgeText, badgeTone) = mossSettingsPhaseBadge(mossState, draftConfig.isConfigured)
            VianStatusBadge(text = badgeText, tone = badgeTone)
        }

        MossModeSelector(
            selected = settings.voiceEngineMode,
            onSelect = onModeChange,
        )

        // 显式隐私披露卡片
        MossPrivacyNoticeCard(isMossMode = settings.voiceEngineMode == VoiceEngineMode.MOSS_LIVE)

        VianRowDivider()

        // 2. 服务端凭据与连接地址
        VianSectionHeader(title = "MOSS-Live 服务连接")

        MossTextField(
            label = "MOSS API Key（仅存于本机私有存储，通过 Authorization 请求头发送）",
            value = apiKey,
            onValueChange = {
                apiKey = it
                markEdited()
            },
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Next,
            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { showApiKey = !showApiKey },
                        modifier = Modifier.heightIn(min = VianSizing.touchTarget),
                    ) {
                        Text(if (showApiKey) "隐藏" else "显示")
                    }
                    if (apiKey.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                apiKey = ""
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

        MossTextField(
            label = "实时语音 WebSocket 地址",
            value = endpointUrl,
            onValueChange = {
                endpointUrl = it
                markEdited()
            },
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Next,
        )

        MossTextField(
            label = "云端音色目录地址（可选）",
            value = voicesUrl,
            onValueChange = {
                voicesUrl = it
                markEdited()
            },
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Done,
        )

        VianRowDivider()

        // 3. 音色选择
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs),
            ) {
                VianSectionHeader(title = "语音音色")
                Text(
                    text = "当前：${voiceName.ifBlank { if (voiceId.isBlank()) "服务端默认音色" else voiceId }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            VianSecondaryButton(
                text = if (loadingVoices) "正在拉取音色…" else "拉取云端音色列表",
                onClick = {
                    val keyForFetch = apiKey.trim().ifEmpty { stored.apiKey }
                    val urlForFetch = voicesUrl.trim().ifEmpty { MossLiveConfig.DEFAULT_VOICES_URL }
                    onFetchVoices(keyForFetch, urlForFetch)
                },
                enabled = !loadingVoices && (apiKey.isNotBlank() || stored.apiKey.isNotBlank()),
            )
        }

        if (!voicesError.isNullOrBlank()) {
            Text(
                text = voicesError,
                style = MaterialTheme.typography.bodySmall,
                color = extended.statusError,
            )
        }

        if (voices.size > 10) {
            MossTextField(
                label = "筛选音色名称或 ID（已加载 ${voices.size} 个云端音色）",
                value = voiceFilter,
                onValueChange = { voiceFilter = it },
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Search,
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        ) {
            MossChoiceChip(
                label = "默认音色",
                selected = voiceId.isBlank(),
                onClick = {
                    voiceId = ""
                    voiceName = ""
                    markEdited()
                },
            )
            mergedVoices.forEach { item ->
                MossChoiceChip(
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

        VianRowDivider()

        // 4. 语速、音量增益、交互风格、语言与静默超时
        VianSectionHeader(title = "播报与对话参数")

        // 语速 0.5..1.5
        TuningSliderBlock(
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

        // 音量增益 -20..+16 dB
        val volumeText = if (volumeDb > 0.05f) {
            String.format(Locale.US, "+%.0f dB", volumeDb)
        } else {
            String.format(Locale.US, "%.0f dB", if (abs(volumeDb) < 0.05f) 0f else volumeDb)
        }
        TuningSliderBlock(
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

        // 响应风格 preset
        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
            Text(
                text = "响应节奏（Scenario Preset）",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                MossChoiceChip(
                    label = "敏捷抢答 (eager)",
                    selected = scenario == MossScenarioPreset.EAGER,
                    onClick = {
                        scenario = MossScenarioPreset.EAGER
                        markEdited()
                    },
                )
                MossChoiceChip(
                    label = "标准平衡 (normal)",
                    selected = scenario == MossScenarioPreset.NORMAL,
                    onClick = {
                        scenario = MossScenarioPreset.NORMAL
                        markEdited()
                    },
                )
                MossChoiceChip(
                    label = "稳重谨慎 (cautious)",
                    selected = scenario == MossScenarioPreset.CAUTIOUS,
                    onClick = {
                        scenario = MossScenarioPreset.CAUTIOUS
                        markEdited()
                    },
                )
            }
        }

        // 回复语言 zh / en / auto
        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
            Text(
                text = "优先回复语言",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                MossChoiceChip(
                    label = "中文 (zh)",
                    selected = replyLanguage.equals("zh", ignoreCase = true),
                    onClick = {
                        replyLanguage = "zh"
                        markEdited()
                    },
                )
                MossChoiceChip(
                    label = "English (en)",
                    selected = replyLanguage.equals("en", ignoreCase = true),
                    onClick = {
                        replyLanguage = "en"
                        markEdited()
                    },
                )
                MossChoiceChip(
                    label = "自动跟随 (auto)",
                    selected = replyLanguage.equals("auto", ignoreCase = true),
                    onClick = {
                        replyLanguage = "auto"
                        markEdited()
                    },
                )
            }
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
                    MossChoiceChip(
                        label = label,
                        selected = idleTimeoutS == sec,
                        onClick = {
                            idleTimeoutS = sec
                            markEdited()
                        },
                    )
                }
                VianSecondaryButton(
                    text = "-5s",
                    onClick = {
                        idleTimeoutS = when {
                            idleTimeoutS <= 5 -> 0
                            else -> (idleTimeoutS - 5).coerceIn(5, 60)
                        }
                        markEdited()
                    },
                    enabled = idleTimeoutS > 0,
                )
                VianSecondaryButton(
                    text = "+5s",
                    onClick = {
                        idleTimeoutS = when {
                            idleTimeoutS == 0 -> 5
                            else -> (idleTimeoutS + 5).coerceIn(5, 60)
                        }
                        markEdited()
                    },
                    enabled = idleTimeoutS < 60,
                )
            }
        }

        VianRowDivider()

        // 5. 音频 DSP 与车机 AAOS 路由
        VianSectionHeader(title = "车机音频处理与 AAOS 路由")

        MossSwitchRow(
            title = "回声消除（AEC）",
            subtitle = "抑制扬声器播报回灌麦克风，提升边播边说打断识别率",
            checked = aecEnabled,
            onCheckedChange = {
                aecEnabled = it
                markEdited()
            },
        )
        MossSwitchRow(
            title = "环境降噪（NS）",
            subtitle = "滤除行驶胎噪与空调风噪",
            checked = nsEnabled,
            onCheckedChange = {
                nsEnabled = it
                markEdited()
            },
        )
        MossSwitchRow(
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
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                MossChoiceChip(
                    label = "车机语音助手 (CAR_ASSISTANT，推荐)",
                    selected = audioRouting == MossAudioRoutingMode.CAR_ASSISTANT,
                    onClick = {
                        audioRouting = MossAudioRoutingMode.CAR_ASSISTANT
                        markEdited()
                    },
                )
                MossChoiceChip(
                    label = "通话通信通道 (VOICE_COMMUNICATION)",
                    selected = audioRouting == MossAudioRoutingMode.VOICE_COMMUNICATION,
                    onClick = {
                        audioRouting = MossAudioRoutingMode.VOICE_COMMUNICATION
                        markEdited()
                    },
                )
            }
            Text(
                text = "默认 CAR_ASSISTANT 对应车机 VOICE_COMMAND 音频上下文，可自动闪避媒体且不抢占蓝牙通话。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }

        MossSwitchRow(
            title = "使用语音识别录音源（VOICE_RECOGNITION）",
            subtitle = "关闭时默认使用 VOICE_COMMUNICATION；真车调优回声时可按需切换",
            checked = captureVoiceRecognition,
            onCheckedChange = {
                captureVoiceRecognition = it
                markEdited()
            },
        )

        MossSwitchRow(
            title = "强制切换通信模式（MODE_IN_COMMUNICATION）",
            subtitle = "仅在个别车机硬件 AEC 未生效时尝试开启",
            checked = forceCommunicationMode,
            onCheckedChange = {
                forceCommunicationMode = it
                markEdited()
            },
        )
        Text(
            text = "注意：在部分 AAOS 车机上强制开启 MODE_IN_COMMUNICATION 可能导致蓝牙电话路由异常或全局媒体静音，默认请保持关闭。",
            style = MaterialTheme.typography.bodySmall,
            color = extended.statusWarning,
        )

        VianRowDivider()

        // 6. 保存与实时联调测试操作栏
        if (!mossState.errorMessage.isNullOrBlank()) {
            Text(
                text = "最近状态：${mossState.errorMessage}",
                style = MaterialTheme.typography.bodySmall,
                color = extended.statusError,
            )
        } else if (mossState.statusMessage.isNotBlank()) {
            Text(
                text = "会话状态：${mossState.statusMessage}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        ) {
            VianPrimaryButton(
                text = "保存 MOSS-Live 配置",
                onClick = {
                    showApiKey = false
                    submitted = true
                    onSaveConfig(draftConfig)
                },
                enabled = !matchesStored,
            )

            if (mossState.isSessionActive) {
                DestructiveTestButton(
                    text = "断开 MOSS-Live 测试",
                    onClick = onStopSession,
                )
            } else {
                VianSecondaryButton(
                    text = "启动 MOSS-Live 测试",
                    onClick = {
                        showApiKey = false
                        if (!matchesStored) {
                            onSaveConfig(draftConfig)
                        }
                        onStartTestSession()
                    },
                    enabled = draftConfig.isConfigured,
                )
            }
        }

        if (submitted && matchesStored) {
            Text(
                text = "MOSS-Live 配置已保存。",
                style = MaterialTheme.typography.bodySmall,
                color = extended.statusSuccess,
            )
        }
        if (!draftConfig.isConfigured) {
            Text(
                text = "请先填写有效的 MOSS API Key 与服务地址后即可启动实时语音测试。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MossModeSelector(
    selected: VoiceEngineMode,
    onSelect: (VoiceEngineMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val outerShape = RoundedCornerShape(VianSizing.controlCorner)
    val innerShape = RoundedCornerShape(12.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VianSizing.touchTarget)
            .clip(outerShape)
            .background(colors.surfaceContainer)
            .border(VianSizing.hairline, colors.outlineVariant, outerShape)
            .selectableGroup()
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val options = listOf(
            VoiceEngineMode.CLASSIC to "Classic 本地系统语音",
            VoiceEngineMode.MOSS_LIVE to "MOSS-Live 实时全双工语音",
        )
        options.forEach { (mode, label) ->
            val active = selected == mode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = VianSizing.touchTarget)
                    .clip(innerShape)
                    .background(if (active) colors.surface else Color.Transparent)
                    .border(
                        width = VianSizing.hairline,
                        color = if (active) colors.primary.copy(alpha = 0.45f) else Color.Transparent,
                        shape = innerShape,
                    )
                    .selectable(selected = active, role = Role.Tab) { onSelect(mode) }
                    .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (active) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MossPrivacyNoticeCard(isMossMode: Boolean) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    val tint = if (isMossMode) extended.statusWarning else colors.primary
    val bg = if (isMossMode) extended.warningSurface else extended.infoSurface

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(VianSizing.hairline, tint.copy(alpha = 0.45f), shape)
            .padding(VianSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        verticalAlignment = Alignment.Top,
    ) {
        ShieldCanvasIcon(tint = tint, size = 24.dp)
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
                text = "MOSS-Live 实时语音会话会将 16kHz 麦克风 PCM 音频流实时发送至您配置的 MOSS 服务端，以实现全双工语音对话与打断；Classic 系统语音与 Vosk 离线唤醒词继续仅在车机本地运行，不上传录音。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TuningSliderBlock(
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
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceContainer.copy(alpha = 0.55f))
            .border(VianSizing.hairline, colors.outlineVariant, shape)
            .padding(VianSpacing.md),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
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
                style = VianDataText.standard,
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
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        ) {
            VianSecondaryButton(
                text = "减",
                onClick = onDecrement,
                enabled = canDecrement,
                modifier = Modifier.weight(1f),
            )
            VianSecondaryButton(
                text = "默认 $resetLabel",
                onClick = onReset,
                modifier = Modifier.weight(1f),
            )
            VianSecondaryButton(
                text = "加",
                onClick = onIncrement,
                enabled = canIncrement,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MossChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    Box(
        modifier = Modifier
            .heightIn(min = VianSizing.touchTarget)
            .clip(shape)
            .background(if (selected) colors.primaryContainer else colors.surfaceContainer)
            .border(
                width = VianSizing.hairline,
                color = if (selected) colors.primary else colors.outlineVariant,
                shape = shape,
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = VianSpacing.lg, vertical = VianSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MossSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VianSizing.touchTarget)
            .clip(shape)
            .background(colors.surfaceContainer.copy(alpha = 0.55f))
            .border(VianSizing.hairline, colors.outlineVariant, shape)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun MossTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VianSizing.fieldHeight),
        label = { Text(label, style = MaterialTheme.typography.bodySmall) },
        textStyle = MaterialTheme.typography.bodyMedium,
        singleLine = true,
        shape = RoundedCornerShape(VianSizing.controlCorner),
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        trailingIcon = trailingContent,
    )
}

@Composable
private fun DestructiveTestButton(
    text: String,
    onClick: () -> Unit,
) {
    val extended = VianTheme
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    Box(
        modifier = Modifier
            .heightIn(min = VianSizing.touchTarget)
            .clip(shape)
            .background(extended.errorSurface)
            .border(VianSizing.borderWidth, extended.statusError, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = VianSpacing.xl, vertical = VianSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = extended.statusError,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
