package com.vian.agent.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.carplay.CapabilitySupport
import com.vian.agent.core.carplay.CarPlayConnectionState
import com.vian.agent.core.carplay.CarPlayUiSnapshot
import com.vian.agent.core.carplay.ReceiverInstallState
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.CockpitPanel
import com.vian.agent.ui.components.CockpitSurfaceTone
import com.vian.agent.ui.components.CockpitWell
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

/**
 * 轻量版 CarPlay（DiPlay 参考）设置面板（Mira 蓝白 4 面板工作台，纯回调无副作用）。
 *
 * 诚实表达硬件只读探测、已知/自定义接收端安装态与启动态，绝不在未收到可靠流信号时伪造“已连接”。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarPlayForm(
    snapshot: CarPlayUiSnapshot,
    onLaunchCarPlay: () -> Unit,
    onRefreshCarPlay: () -> Unit,
    onSelectReceiver: (String?) -> Unit,
    onSaveCustomPackage: (String) -> Unit,
    onToggleObserveDiPlayStatus: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme

    var customEdited by remember { mutableStateOf(false) }
    var customDraft by remember { mutableStateOf(snapshot.customPackage) }
    val cleanCustomDraft = customDraft.trim()
    val matchesCustom = cleanCustomDraft == snapshot.customPackage.trim()

    LaunchedEffect(snapshot.customPackage, matchesCustom) {
        if (matchesCustom) {
            customEdited = false
        }
        if (!customEdited) {
            customDraft = snapshot.customPackage
        }
    }

    val (overviewBadgeText, overviewBadgeTone) = when (snapshot.connectionState) {
        CarPlayConnectionState.STREAM_ACTIVE ->
            stringResource(R.string.carplay_badge_stream_active) to VianStatusTone.SUCCESS
        CarPlayConnectionState.APP_LAUNCHED ->
            stringResource(R.string.carplay_badge_app_launched) to VianStatusTone.INFO
        CarPlayConnectionState.READY ->
            stringResource(R.string.carplay_badge_ready) to VianStatusTone.INFO
        CarPlayConnectionState.NO_RECEIVER ->
            stringResource(R.string.carplay_badge_no_receiver) to VianStatusTone.NEUTRAL
    }

    val active = snapshot.activeReceiver
    val canLaunch = active?.isReady == true

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // 面板 1：接收端总览与一键启动（Mira 蓝调 ACCENT 主卡）
        CockpitPanel(
            eyebrow = stringResource(R.string.carplay_panel_overview_eyebrow),
            title = stringResource(R.string.carplay_panel_overview_title),
            tone = CockpitSurfaceTone.ACCENT,
            headerTrailing = {
                VianStatusBadge(text = overviewBadgeText, tone = overviewBadgeTone)
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                CockpitWell(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = if (canLaunch) colors.primary.copy(alpha = 0.28f) else null,
                    contentPadding = PaddingValues(18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    ) {
                        val iconShape = RoundedCornerShape(14.dp)
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(iconShape)
                                .background(if (canLaunch) colors.primaryContainer else extended.panelBackground)
                                .border(
                                    VianSizing.hairline,
                                    if (canLaunch) colors.primary.copy(alpha = 0.30f) else colors.outlineVariant,
                                    iconShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            CarPlayProjectionIcon(
                                tint = if (canLaunch) colors.primary else colors.onSurfaceVariant,
                                size = 26.dp,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = active?.spec?.displayName ?: stringResource(R.string.carplay_no_receiver_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = active?.spec?.packageName ?: stringResource(R.string.carplay_no_receiver_hint),
                                style = if (active != null) VianDataText.standard else MaterialTheme.typography.bodySmall,
                                color = if (active != null) colors.primary else colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                when {
                    snapshot.connectionState == CarPlayConnectionState.STREAM_ACTIVE -> {
                        Note(stringResource(R.string.carplay_stream_active_note), extended.statusSuccess)
                    }
                    snapshot.connectionState == CarPlayConnectionState.APP_LAUNCHED -> {
                        Note(stringResource(R.string.carplay_launched_honest_note), colors.primary)
                    }
                    active != null && !active.isReady -> {
                        Note(
                            text = stringResource(
                                R.string.carplay_receiver_unavailable_note,
                                receiverStateLabel(active.state),
                            ),
                            color = extended.amberAccent,
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    CockpitActionButton(
                        text = stringResource(R.string.carplay_action_open),
                        style = CockpitButtonStyle.PRIMARY,
                        enabled = canLaunch,
                        onClick = onLaunchCarPlay,
                    )
                    CockpitActionButton(
                        text = stringResource(R.string.carplay_action_refresh),
                        style = CockpitButtonStyle.SECONDARY,
                        onClick = onRefreshCarPlay,
                    )
                }
            }
        }

        // 面板 2：接收端选择、自定义包名与 EMBED_MAP 检测开关
        CockpitPanel(
            eyebrow = stringResource(R.string.carplay_panel_routing_eyebrow),
            title = stringResource(R.string.carplay_panel_routing_title),
            tone = CockpitSurfaceTone.PANEL,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                CockpitChoiceTile(
                    label = stringResource(R.string.carplay_auto_select_title),
                    subtitle = stringResource(R.string.carplay_auto_select_subtitle),
                    selected = snapshot.preferredPackage == null,
                    onClick = { onSelectReceiver(null) },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (snapshot.receivers.isNotEmpty()) {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val useTwoColumns = maxWidth >= 700.dp
                        if (useTwoColumns) {
                            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
                                snapshot.receivers.chunked(2).forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                                    ) {
                                        rowItems.forEach { info ->
                                            val label = if (info.spec.supportsEmbedMap) {
                                                "${info.spec.displayName} · EMBED_MAP"
                                            } else {
                                                info.spec.displayName
                                            }
                                            val subtitle = "${info.spec.packageName} · ${receiverStateLabel(info.state)}"
                                            CockpitChoiceTile(
                                                label = label,
                                                subtitle = subtitle,
                                                selected = snapshot.preferredPackage == info.spec.packageName,
                                                onClick = { onSelectReceiver(info.spec.packageName) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        if (rowItems.size == 1) {
                                            Box(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
                                snapshot.receivers.forEach { info ->
                                    val label = if (info.spec.supportsEmbedMap) {
                                        "${info.spec.displayName} · EMBED_MAP"
                                    } else {
                                        info.spec.displayName
                                    }
                                    val subtitle = "${info.spec.packageName} · ${receiverStateLabel(info.state)}"
                                    CockpitChoiceTile(
                                        label = label,
                                        subtitle = subtitle,
                                        selected = snapshot.preferredPackage == info.spec.packageName,
                                        onClick = { onSelectReceiver(info.spec.packageName) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }

                CockpitTextField(
                    label = stringResource(R.string.carplay_custom_pkg_label),
                    value = customDraft,
                    onValueChange = {
                        customDraft = it
                        customEdited = true
                    },
                    textStyle = VianDataText.standard,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    CockpitActionButton(
                        text = stringResource(R.string.carplay_custom_pkg_save),
                        style = CockpitButtonStyle.SECONDARY,
                        enabled = !matchesCustom,
                        onClick = {
                            customEdited = false
                            onSaveCustomPackage(cleanCustomDraft)
                        },
                    )
                    if (customDraft.isNotBlank() || snapshot.customPackage.isNotBlank()) {
                        CockpitActionButton(
                            text = stringResource(R.string.carplay_custom_pkg_clear),
                            style = CockpitButtonStyle.SUBTLE,
                            onClick = {
                                customDraft = ""
                                customEdited = false
                                onSaveCustomPackage("")
                            },
                        )
                    }
                }

                val observeSubtitle = when {
                    !snapshot.capabilities.embedMapSupported ->
                        stringResource(R.string.carplay_embed_observe_unsupported)
                    snapshot.embedMapServiceAvailable ->
                        stringResource(R.string.carplay_embed_observe_detected)
                    else ->
                        stringResource(R.string.carplay_embed_observe_not_detected)
                }
                CockpitSwitchRow(
                    title = stringResource(R.string.carplay_embed_observe_title),
                    subtitle = observeSubtitle,
                    checked = snapshot.observeDiPlayStatus,
                    onCheckedChange = onToggleObserveDiPlayStatus,
                )
            }
        }

        // 面板 3：车机硬件能力探测（只读 2×2 矩阵 + API 30+ 地图嵌入服务行）
        CockpitPanel(
            eyebrow = stringResource(R.string.carplay_panel_hardware_eyebrow),
            title = stringResource(R.string.carplay_panel_hardware_title),
            tone = CockpitSurfaceTone.PANEL,
        ) {
            val caps = snapshot.capabilities
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val usbTile: @Composable (Modifier) -> Unit = { m ->
                        HardwareCapabilityTile(
                            modifier = m,
                            title = stringResource(R.string.carplay_cap_usb_host),
                            description = stringResource(R.string.carplay_cap_usb_host_desc),
                            support = caps.usbHost,
                        )
                    }
                    val btTile: @Composable (Modifier) -> Unit = { m ->
                        HardwareCapabilityTile(
                            modifier = m,
                            title = stringResource(R.string.carplay_cap_bluetooth),
                            description = stringResource(R.string.carplay_cap_bluetooth_desc),
                            support = caps.bluetooth,
                        )
                    }
                    val wifiTile: @Composable (Modifier) -> Unit = { m ->
                        HardwareCapabilityTile(
                            modifier = m,
                            title = stringResource(R.string.carplay_cap_wifi),
                            description = stringResource(R.string.carplay_cap_wifi_desc),
                            support = caps.wifi,
                        )
                    }
                    val wifi5Tile: @Composable (Modifier) -> Unit = { m ->
                        HardwareCapabilityTile(
                            modifier = m,
                            title = stringResource(R.string.carplay_cap_wifi_5ghz),
                            description = stringResource(R.string.carplay_cap_wifi_5ghz_desc),
                            support = caps.wifi5Ghz,
                        )
                    }

                    if (maxWidth >= 680.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                            ) {
                                usbTile(Modifier.weight(1f))
                                btTile(Modifier.weight(1f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                            ) {
                                wifiTile(Modifier.weight(1f))
                                wifi5Tile(Modifier.weight(1f))
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
                            usbTile(Modifier.fillMaxWidth())
                            btTile(Modifier.fillMaxWidth())
                            wifiTile(Modifier.fillMaxWidth())
                            wifi5Tile(Modifier.fillMaxWidth())
                        }
                    }
                }

                // Android 11+ EMBED_MAP 平台与服务状态
                val embedSupport = if (caps.embedMapSupported) {
                    CapabilitySupport.SUPPORTED
                } else {
                    CapabilitySupport.UNSUPPORTED
                }
                val embedDesc = when {
                    !caps.embedMapSupported -> stringResource(R.string.carplay_cap_embed_map_unsupported)
                    snapshot.embedMapServiceAvailable -> stringResource(R.string.carplay_cap_embed_map_ready)
                    else -> stringResource(R.string.carplay_cap_embed_map_platform_only)
                }
                HardwareCapabilityTile(
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(R.string.carplay_cap_embed_map),
                    description = embedDesc,
                    support = embedSupport,
                )
            }
        }

        // 面板 4：轻量版说明与边界
        CockpitPanel(
            eyebrow = stringResource(R.string.carplay_panel_about_eyebrow),
            title = stringResource(R.string.carplay_panel_about_title),
            tone = CockpitSurfaceTone.PANEL,
        ) {
            CockpitWell(
                modifier = Modifier.fillMaxWidth(),
                borderColor = colors.primary.copy(alpha = 0.22f),
                contentPadding = PaddingValues(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    verticalAlignment = Alignment.Top,
                ) {
                    val infoBadgeShape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(infoBadgeShape)
                            .background(colors.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        CarPlayInfoGlyph(tint = colors.primary, size = 18.dp)
                    }
                    Text(
                        text = stringResource(R.string.carplay_about_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HardwareCapabilityTile(
    title: String,
    description: String,
    support: CapabilitySupport,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val (badgeText, tone) = when (support) {
        CapabilitySupport.SUPPORTED -> stringResource(R.string.carplay_support_yes) to VianStatusTone.SUCCESS
        CapabilitySupport.UNSUPPORTED -> stringResource(R.string.carplay_support_no) to VianStatusTone.WARNING
        CapabilitySupport.UNKNOWN -> stringResource(R.string.carplay_support_unknown) to VianStatusTone.NEUTRAL
    }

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
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                VianStatusBadge(text = badgeText, tone = tone)
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun receiverStateLabel(state: ReceiverInstallState): String = when (state) {
    ReceiverInstallState.READY -> stringResource(R.string.carplay_receiver_state_ready)
    ReceiverInstallState.DISABLED -> stringResource(R.string.carplay_receiver_state_disabled)
    ReceiverInstallState.LAUNCH_UNAVAILABLE -> stringResource(R.string.carplay_receiver_state_launch_unavailable)
    ReceiverInstallState.NOT_INSTALLED -> stringResource(R.string.carplay_receiver_state_not_installed)
}

@Composable
internal fun CarPlayProjectionIcon(tint: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val s = this.size.minDimension
        val sw = s * 0.095f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(s * 0.12f, s * 0.16f),
            size = Size(s * 0.76f, s * 0.54f),
            cornerRadius = CornerRadius(s * 0.12f, s * 0.12f),
            style = stroke,
        )
        val play = Path().apply {
            moveTo(s * 0.43f, s * 0.32f)
            lineTo(s * 0.62f, s * 0.43f)
            lineTo(s * 0.43f, s * 0.54f)
            close()
        }
        drawPath(path = play, color = tint)
        drawLine(
            color = tint,
            start = Offset(s * 0.28f, s * 0.84f),
            end = Offset(s * 0.72f, s * 0.84f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun CarPlayInfoGlyph(tint: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val s = this.size.minDimension
        val sw = s * 0.11f
        drawCircle(
            color = tint,
            radius = s * 0.42f,
            center = Offset(s * 0.50f, s * 0.50f),
            style = Stroke(width = sw),
        )
        drawCircle(color = tint, radius = sw * 0.58f, center = Offset(s * 0.50f, s * 0.30f))
        drawLine(
            color = tint,
            start = Offset(s * 0.50f, s * 0.46f),
            end = Offset(s * 0.50f, s * 0.72f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}
