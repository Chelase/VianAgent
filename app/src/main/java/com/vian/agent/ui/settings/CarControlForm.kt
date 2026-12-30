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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.core.control.AdbAuthMode
import com.vian.agent.core.control.ControlBackendMode
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.control.LocalAdbClient
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.skydive.SkydivePhase
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.CockpitPanel
import com.vian.agent.ui.components.CockpitSurfaceTone
import com.vian.agent.ui.components.CockpitWell
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

/**
 * 车机跨应用操控（Car Skydive）设置与自检表单（Vian Precision Cockpit 多面板布局，纯回调无副作用）。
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

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // 面板 1：四项实时能力状态矩阵与一键本机 ADB 自引导授权（Mira 蓝调 ACCENT 顶卡）
        CockpitPanel(
            eyebrow = "CAPABILITY MATRIX",
            title = "车机操控通道状态",
            tone = CockpitSurfaceTone.ACCENT,
            headerTrailing = {
                VianStatusBadge(text = modeLabel, tone = modeTone)
                CockpitActionButton(
                    text = "刷新状态",
                    style = CockpitButtonStyle.SECONDARY,
                    onClick = onRefreshStatus,
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                if (status.detail.isNotBlank()) {
                    Note(status.detail)
                }

                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val adbTile: @Composable (Modifier) -> Unit = { m ->
                        CapabilityTile(
                            modifier = m,
                            title = "本机回环 ADB",
                            detail = adbDetail,
                            badgeText = if (status.adbConnected) "已连通" else "未连通",
                            tone = if (status.adbConnected) VianStatusTone.SUCCESS else VianStatusTone.ERROR,
                        )
                    }
                    val a11yTile: @Composable (Modifier) -> Unit = { m ->
                        CapabilityTile(
                            modifier = m,
                            title = "无障碍语义服务",
                            detail = if (status.accessibilityConnected) {
                                "约 10ms 实时界面语义树、原生手势与中文直注已就绪"
                            } else {
                                "未启用；可通过下方自引导追加启用（保留原厂语音服务）"
                            },
                            badgeText = if (status.accessibilityConnected) "运行中" else "未开启",
                            tone = if (status.accessibilityConnected) VianStatusTone.SUCCESS else VianStatusTone.WARNING,
                        )
                    }
                    val overlayTile: @Composable (Modifier) -> Unit = { m ->
                        CapabilityTile(
                            modifier = m,
                            title = "玻璃悬浮层",
                            detail = if (overlayActive) {
                                "跨应用实时显示操作标注、一键急停胶囊与敏感确认卡片"
                            } else {
                                "未授权；任务期间自动降级为应用内横幅展示"
                            },
                            badgeText = if (overlayActive) "已授权" else "未授权",
                            tone = if (overlayActive) VianStatusTone.SUCCESS else VianStatusTone.WARNING,
                        )
                    }
                    val imeTile: @Composable (Modifier) -> Unit = { m ->
                        CapabilityTile(
                            modifier = m,
                            title = "内置中文输入法",
                            detail = if (status.imeEnabled) {
                                "已就绪；仅在无障碍无法直写中文时临时切入，结束后立即恢复"
                            } else {
                                "待启用；自引导仅注册启用，不会修改当前默认输入法"
                            },
                            badgeText = if (status.imeEnabled) "已启用" else "待启用",
                            tone = if (status.imeEnabled) VianStatusTone.SUCCESS else VianStatusTone.NEUTRAL,
                        )
                    }

                    if (maxWidth >= 720.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                            ) {
                                adbTile(Modifier.weight(1f))
                                a11yTile(Modifier.weight(1f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                            ) {
                                overlayTile(Modifier.weight(1f))
                                imeTile(Modifier.weight(1f))
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
                            adbTile(Modifier.fillMaxWidth())
                            a11yTile(Modifier.fillMaxWidth())
                            overlayTile(Modifier.fillMaxWidth())
                            imeTile(Modifier.fillMaxWidth())
                        }
                    }
                }

                CockpitActionButton(
                    text = "一键本机 ADB 自引导授权",
                    style = CockpitButtonStyle.PRIMARY,
                    onClick = onBootstrap,
                    modifier = Modifier.fillMaxWidth(),
                )
                Note(
                    "通过本机 ADB 一次性授予悬浮窗权限、以追加方式启用无障碍服务（保留厂商原有服务）并注册内置中文输入法，无需手动翻找车机隐藏设置。",
                )
            }
        }

        // 面板 2：ADB 端点与识屏策略
        CockpitPanel(
            eyebrow = "TRANSPORT & PERCEPTION",
            title = "ADB 端点与视觉兜底",
            tone = CockpitSurfaceTone.PANEL,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CockpitTextField(
                        label = "ADB 主机地址",
                        value = hostDraft,
                        onValueChange = {
                            hostDraft = it
                            endpointEdited = true
                        },
                        modifier = Modifier.weight(1.6f),
                        textStyle = VianDataText.standard,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    )
                    CockpitTextField(
                        label = "端口",
                        value = portDraft,
                        onValueChange = { raw ->
                            portDraft = raw.filter { it.isDigit() }.take(5)
                            endpointEdited = true
                        },
                        modifier = Modifier.weight(1f),
                        textStyle = VianDataText.standard,
                        isError = portDraft.isNotBlank() && parsedPort == null,
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    CockpitActionButton(
                        text = "保存并重连 ADB",
                        style = CockpitButtonStyle.SECONDARY,
                        onClick = {
                            val port = parsedPort ?: return@CockpitActionButton
                            if (cleanHost.isNotEmpty()) {
                                endpointEdited = false
                                onUpdateAdbEndpoint(cleanHost, port)
                            }
                        },
                        enabled = cleanHost.isNotEmpty() && parsedPort != null && !matchesEndpoint,
                    )
                    if (cleanHost != LocalAdbClient.DEFAULT_HOST || parsedPort != LocalAdbClient.DEFAULT_PORT) {
                        CockpitActionButton(
                            text = "恢复默认 ${LocalAdbClient.DEFAULT_HOST}:${LocalAdbClient.DEFAULT_PORT}",
                            style = CockpitButtonStyle.SUBTLE,
                            onClick = {
                                hostDraft = LocalAdbClient.DEFAULT_HOST
                                portDraft = LocalAdbClient.DEFAULT_PORT.toString()
                                endpointEdited = false
                                onUpdateAdbEndpoint(LocalAdbClient.DEFAULT_HOST, LocalAdbClient.DEFAULT_PORT)
                            },
                        )
                    }
                }

                CockpitSwitchRow(
                    title = "启用按需视觉 / SoM 截图兜底",
                    subtitle = "开启后，部分操作会将屏幕截图发送给配置的模型服务，可能包含私人信息。应用进程重启后自动关闭。",
                    checked = visionFallback,
                    onCheckedChange = onToggleVisionFallback,
                )
            }
        }

        // 面板 3：快捷探测与联调测试
        CockpitPanel(
            eyebrow = "DIAGNOSTICS & DEMO",
            title = "快捷探测与联调测试",
            tone = when {
                skydiveHudState.pendingConfirm != null ||
                    skydiveHudState.phase == SkydivePhase.WAITING_CONFIRMATION -> CockpitSurfaceTone.AMBER
                skydiveHudState.phase.isActive -> CockpitSurfaceTone.ACCENT
                else -> CockpitSurfaceTone.PANEL
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                if (skydiveHudState.phase != SkydivePhase.IDLE) {
                    val hudColor = when (skydiveHudState.phase) {
                        SkydivePhase.FAILED -> extended.statusError
                        SkydivePhase.COMPLETED -> extended.statusSuccess
                        SkydivePhase.WAITING_CONFIRMATION -> extended.amberAccent
                        else -> colors.primary
                    }
                    CockpitWell(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = hudColor.copy(alpha = 0.50f),
                        contentPadding = PaddingValues(VianSpacing.md),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.xs)) {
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
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    CockpitActionButton(
                        text = "探测当前屏幕元素",
                        style = CockpitButtonStyle.SECONDARY,
                        onClick = onQuickInspect,
                        enabled = status.isAvailable,
                    )
                    CockpitActionButton(
                        text = "快速启动测试：打开天气",
                        style = CockpitButtonStyle.SECONDARY,
                        onClick = { onQuickDemo("打开天气") },
                        enabled = status.isAvailable && !skydiveHudState.phase.isActive,
                    )
                    CockpitActionButton(
                        text = "紧急停止 Skydive",
                        style = CockpitButtonStyle.DANGER,
                        enabled = skydiveHudState.phase.isActive,
                        onClick = onStopSkydive,
                    )
                }
            }
        }

        // 面板 4：行车安全边界与不可逾越红线
        CockpitPanel(
            eyebrow = "SAFETY GUARDRAILS",
            title = "行车安全边界与不可逾越红线",
            tone = CockpitSurfaceTone.AMBER,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                verticalAlignment = Alignment.Top,
            ) {
                CarShieldIcon(tint = extended.amberAccent, size = 24.dp)
                Text(
                    text = "1. 车辆硬件硬禁令始终锁定：仅允许操控座舱信息娱乐应用界面，禁止任何动力、底盘、ADAS、门窗/总线写入以及 reboot/su/dd 等高危系统指令。\n" +
                        "2. 敏感操作需手动触控确认：拨号、发消息、支付、删除数据或修改关键系统设置仅允许驻车时手动点击屏幕放行，不接受口头“好的”确认；行驶受限状态下自动拦截。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CapabilityTile(
    title: String,
    detail: String,
    badgeText: String,
    tone: VianStatusTone,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    CockpitWell(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                VianStatusDot(tone = tone)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                VianStatusBadge(text = badgeText, tone = tone)
            }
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
