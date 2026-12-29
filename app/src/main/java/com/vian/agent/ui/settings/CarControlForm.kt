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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.core.control.AdbAuthMode
import com.vian.agent.core.control.ControlBackendMode
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.control.LocalAdbClient
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.skydive.SkydivePhase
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

/**
 * 车机跨应用操控（Car Skydive）设置与自检表单（纯回调无副作用组件）。
 *
 * 展示回环 ADB、无障碍语义树、玻璃悬浮层与内置中文输入法四项实时能力矩阵，
 * 提供一键本机 ADB 自引导授权、ADB 端点配置、视觉兜底开关、快捷自检与安全边界披露。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarControlForm(
    status: ControlBackendStatus,
    canDrawOverlay: Boolean,
    skydiveHudState: SkydiveHudState,
    adbHost: String,
    adbPort: Int,
    visionFallback: Boolean,
    onBootstrap: () -> Unit,
    onRefreshStatus: () -> Unit,
    onUpdateAdbEndpoint: (String, Int) -> Unit,
    onToggleVisionFallback: (Boolean) -> Unit,
    onQuickInspect: () -> Unit,
    onQuickDemo: (String) -> Unit,
    onStopSkydive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme

    var endpointEdited by remember { mutableStateOf(false) }
    var hostDraft by remember { mutableStateOf(adbHost) }
    var portDraft by remember { mutableStateOf(adbPort.toString()) }

    val parsedPort = portDraft.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val cleanHost = hostDraft.trim()
    val matchesEndpoint = cleanHost == adbHost && parsedPort == adbPort

    LaunchedEffect(adbHost, adbPort, matchesEndpoint) {
        if (matchesEndpoint) {
            endpointEdited = false
        }
        if (!endpointEdited) {
            hostDraft = adbHost
            portDraft = adbPort.toString()
        }
    }

    val (modeLabel, modeTone) = backendModeMeta(status.mode)
    val overlayActive = canDrawOverlay || status.overlayGranted

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        // 1. 标题行 + 后端模式徽章 + 刷新按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
            ) {
                VianSectionHeader(title = "车机操控能力状态")
                VianStatusBadge(text = modeLabel, tone = modeTone)
            }
            VianSecondaryButton(
                text = "刷新状态",
                onClick = onRefreshStatus,
            )
        }

        if (status.detail.isNotBlank()) {
            Text(
                text = status.detail,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }

        // 2. 四项实时能力状态矩阵
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        ) {
            val adbDetail = buildString {
                append("${status.adbHost}:${status.adbPort}")
                if (status.adbConnected) {
                    append(" · ")
                    append(adbAuthLabel(status.adbAuthMode))
                    status.adbShellUid?.let { uid ->
                        append(if (uid == 0) " · uid=0(root)" else " · uid=$uid")
                    }
                } else {
                    append(" · 请确认车机已开启 TCP ADB 调试端口")
                }
            }
            CapabilityStatusRow(
                title = "本机回环 ADB",
                detail = adbDetail,
                badgeText = if (status.adbConnected) "已连通" else "未连通",
                tone = if (status.adbConnected) VianStatusTone.SUCCESS else VianStatusTone.ERROR,
            )

            CapabilityStatusRow(
                title = "无障碍语义服务（VianAccessibilityService）",
                detail = if (status.accessibilityConnected) {
                    "约 10ms 实时界面语义树、原生手势与中文直接注入已就绪"
                } else {
                    "未启用；可通过下方自引导追加启用（绝不覆盖原厂语音无障碍服务）"
                },
                badgeText = if (status.accessibilityConnected) "运行中" else "未开启",
                tone = if (status.accessibilityConnected) VianStatusTone.SUCCESS else VianStatusTone.WARNING,
            )

            CapabilityStatusRow(
                title = "玻璃悬浮层（SYSTEM_ALERT_WINDOW）",
                detail = if (overlayActive) {
                    "跨应用实时显示操作标注、一键急停胶囊与敏感确认卡片"
                } else {
                    "未授权；任务期间将自动降级为应用内横幅展示"
                },
                badgeText = if (overlayActive) "已授权" else "未授权",
                tone = if (overlayActive) VianStatusTone.SUCCESS else VianStatusTone.WARNING,
            )

            CapabilityStatusRow(
                title = "内置中文输入法（VianAdbIme）",
                detail = if (status.imeEnabled) {
                    "已就绪；仅在无障碍无法直写中文时临时切入，结束后立即恢复原输入法"
                } else {
                    "待启用；自引导时仅注册启用，不会修改当前默认输入法"
                },
                badgeText = if (status.imeEnabled) "已启用" else "待启用",
                tone = if (status.imeEnabled) VianStatusTone.SUCCESS else VianStatusTone.NEUTRAL,
            )
        }

        // 3. 一键本机 ADB 自引导授权
        VianPrimaryButton(
            text = "一键本机 ADB 自引导授权",
            onClick = onBootstrap,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "通过本机 ADB 一次性授予悬浮窗权限、以追加方式启用无障碍服务（保留厂商原有服务）并注册内置中文输入法，无需手动翻找车机隐藏设置。",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )

        VianRowDivider()

        // 4. ADB 端点与视觉兜底配置
        VianSectionHeader(title = "ADB 连接与识屏策略")

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = hostDraft,
                onValueChange = {
                    hostDraft = it
                    endpointEdited = true
                },
                modifier = Modifier
                    .weight(1.6f)
                    .heightIn(min = VianSizing.fieldHeight),
                label = { Text("ADB 主机地址", style = MaterialTheme.typography.bodySmall) },
                textStyle = VianDataText.standard,
                singleLine = true,
                shape = RoundedCornerShape(VianSizing.controlCorner),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                value = portDraft,
                onValueChange = { raw ->
                    portDraft = raw.filter { it.isDigit() }.take(5)
                    endpointEdited = true
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = VianSizing.fieldHeight),
                label = { Text("端口", style = MaterialTheme.typography.bodySmall) },
                textStyle = VianDataText.standard,
                singleLine = true,
                isError = portDraft.isNotBlank() && parsedPort == null,
                shape = RoundedCornerShape(VianSizing.controlCorner),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        ) {
            VianSecondaryButton(
                text = "保存并重连 ADB",
                onClick = {
                    val port = parsedPort ?: return@VianSecondaryButton
                    if (cleanHost.isNotEmpty()) {
                        endpointEdited = false
                        onUpdateAdbEndpoint(cleanHost, port)
                    }
                },
                enabled = cleanHost.isNotEmpty() && parsedPort != null && !matchesEndpoint,
            )
            if (cleanHost != LocalAdbClient.DEFAULT_HOST || parsedPort != LocalAdbClient.DEFAULT_PORT) {
                VianSecondaryButton(
                    text = "恢复默认 ${LocalAdbClient.DEFAULT_HOST}:${LocalAdbClient.DEFAULT_PORT}",
                    onClick = {
                        hostDraft = LocalAdbClient.DEFAULT_HOST
                        portDraft = LocalAdbClient.DEFAULT_PORT.toString()
                        endpointEdited = false
                        onUpdateAdbEndpoint(LocalAdbClient.DEFAULT_HOST, LocalAdbClient.DEFAULT_PORT)
                    },
                )
            }
        }

        // 视觉 / SoM 截图兜底开关
        val switchShape = RoundedCornerShape(VianSizing.controlCorner)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = VianSizing.touchTarget)
                .clip(switchShape)
                .background(colors.surfaceContainer.copy(alpha = 0.55f))
                .border(VianSizing.hairline, colors.outlineVariant, switchShape)
                .toggleable(value = visionFallback, role = Role.Switch, onValueChange = onToggleVisionFallback)
                .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs),
            ) {
                Text(
                    text = "启用按需视觉 / SoM 截图兜底",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                )
                Text(
                    text = "当导航地图、WebView 或自绘视图的语义节点稀疏或操作卡顿时，自动抓取降采样截图并叠加编号框辅助定位",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Switch(checked = visionFallback, onCheckedChange = null)
        }

        VianRowDivider()

        // 5. 快捷联调与急停控制
        VianSectionHeader(title = "快捷探测与联调测试")

        if (skydiveHudState.phase != SkydivePhase.IDLE) {
            val hudShape = RoundedCornerShape(VianSizing.controlCorner)
            val hudColor = when (skydiveHudState.phase) {
                SkydivePhase.FAILED -> extended.statusError
                SkydivePhase.COMPLETED -> extended.statusSuccess
                SkydivePhase.WAITING_CONFIRMATION -> extended.statusWarning
                else -> colors.primary
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(hudShape)
                    .background(colors.surfaceContainer)
                    .border(VianSizing.hairline, hudColor.copy(alpha = 0.45f), hudShape)
                    .padding(VianSpacing.md),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
            ) {
                Text(
                    text = "当前 Skydive 状态：${skydiveHudSummary(skydiveHudState)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = hudColor,
                )
                val detail = skydiveHudState.statusText.ifBlank { skydiveHudState.lastError.orEmpty() }
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        ) {
            VianSecondaryButton(
                text = "探测当前屏幕元素",
                onClick = onQuickInspect,
                enabled = status.isAvailable,
            )
            VianSecondaryButton(
                text = "快速启动测试：打开天气",
                onClick = { onQuickDemo("打开天气") },
                enabled = status.isAvailable && !skydiveHudState.phase.isActive,
            )
            EmergencyStopButton(
                text = "紧急停止 Skydive",
                enabled = skydiveHudState.phase.isActive,
                onClick = onStopSkydive,
            )
        }

        VianRowDivider()

        // 6. 车机安全红线说明卡
        CarControlSafetyNoticeCard()
    }
}

@Composable
private fun CapabilityStatusRow(
    title: String,
    detail: String,
    badgeText: String,
    tone: VianStatusTone,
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        VianStatusBadge(text = badgeText, tone = tone)
    }
}

@Composable
private fun EmergencyStopButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    Box(
        modifier = Modifier
            .heightIn(min = VianSizing.touchTarget)
            .clip(shape)
            .background(if (enabled) extended.errorSurface else colors.surfaceVariant)
            .border(
                width = if (enabled) 1.5.dp else VianSizing.borderWidth,
                color = if (enabled) extended.statusError else colors.outlineVariant,
                shape = shape,
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = VianSpacing.xl, vertical = VianSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) extended.statusError else extended.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CarControlSafetyNoticeCard() {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(extended.warningSurface)
            .border(VianSizing.hairline, extended.statusWarning.copy(alpha = 0.55f), shape)
            .padding(VianSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        verticalAlignment = Alignment.Top,
    ) {
        CarShieldIcon(tint = extended.statusWarning, size = 24.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
        ) {
            Text(
                text = "行车安全边界与不可逾越红线",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurface,
            )
            Text(
                text = "1. 车辆硬件硬禁令始终锁定：仅允许操控座舱信息娱乐应用界面，禁止任何动力、底盘、ADAS、门窗/总线写入以及 reboot/su/dd 等高危系统指令。\n" +
                    "2. 敏感操作需手动触控确认：拨号、发消息、支付、删除数据或修改关键系统设置仅允许驻车时手动点击屏幕放行，不接受口头“好的”确认；行驶受限状态下自动拦截。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CarShieldIcon(tint: Color, size: Dp) {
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

private fun backendModeMeta(mode: ControlBackendMode): Pair<String, VianStatusTone> = when (mode) {
    ControlBackendMode.ADB_AND_ACCESSIBILITY -> "双引擎就绪（ADB + 无障碍）" to VianStatusTone.SUCCESS
    ControlBackendMode.ADB_ONLY -> "单引擎（仅本机 ADB）" to VianStatusTone.INFO
    ControlBackendMode.ACCESSIBILITY_ONLY -> "降级模式（仅无障碍）" to VianStatusTone.WARNING
    ControlBackendMode.UNAVAILABLE -> "后端不可用" to VianStatusTone.ERROR
}

private fun adbAuthLabel(authMode: AdbAuthMode): String = when (authMode) {
    AdbAuthMode.NO_AUTH -> "免认证直连"
    AdbAuthMode.RSA_SIGNED -> "RSA 签名认证"
    AdbAuthMode.RSA_PUBLIC_KEY_SENT -> "已发送 RSA 公钥"
    AdbAuthMode.UNAUTHORIZED -> "等待车机授权"
}

private fun skydiveHudSummary(state: SkydiveHudState): String {
    val label = when (state.phase) {
        SkydivePhase.IDLE -> "空闲"
        SkydivePhase.PLANNING -> "规划中"
        SkydivePhase.OBSERVING -> "识屏中"
        SkydivePhase.ACTING -> "执行中"
        SkydivePhase.WAITING_CONFIRMATION -> "等待手动确认"
        SkydivePhase.STEERING -> "纠偏中"
        SkydivePhase.COMPLETED -> "已完成"
        SkydivePhase.STOPPED -> "已停止"
        SkydivePhase.FAILED -> "执行失败"
    }
    return if (state.currentStep > 0 && state.maxSteps > 0) {
        "$label（第 ${state.currentStep}/${state.maxSteps} 步）"
    } else {
        label
    }
}
