package com.vian.agent.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.voice.WakeVariant
import com.vian.agent.data.store.VoiceSettings
import com.vian.agent.system.voice.WakeModelState
import com.vian.agent.ui.browser.BrowserIcons
import com.vian.agent.ui.components.VianPrimaryButton
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoicePreferences(
    draft: SettingsDraft,
    settings: VoiceSettings,
    model: WakeModelState,
    input: Boolean,
    output: Boolean,
    onToggleTts: (Boolean) -> Unit,
    onToggleContinuous: (Boolean) -> Unit,
    onToggleBargeIn: (Boolean) -> Unit,
    onToggleWake: (Boolean) -> Unit,
    onSaveAgentName: (String) -> Unit,
    onToggleWakeVariant: (WakeVariant, Boolean) -> Unit,
    onDownloadWakeModel: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (!input) Note(stringResource(R.string.voice_err_no_service), VianTheme.statusWarning)
    if (!output) Note(stringResource(R.string.settings_tts_unavailable), VianTheme.statusWarning)
    VoiceSwitch(stringResource(R.string.settings_voice_tts), settings.ttsEnabled, output, onToggleTts)
    VoiceSwitch(stringResource(R.string.settings_voice_continuous), settings.continuous, input, onToggleContinuous)
    VoiceSwitch(stringResource(R.string.settings_voice_barge_in), settings.bargeInEnabled, input && output, onToggleBargeIn)
    if (input && output) Note(stringResource(R.string.settings_echo_hint))
    Note(stringResource(R.string.settings_voice_privacy))
    VianRowDivider()
    VoiceSwitch(
        stringResource(R.string.settings_wake_label), settings.wakeWordEnabled,
        input && model is WakeModelState.Ready, onToggleWake,
    )
    Note(stringResource(R.string.settings_wake_notice))
    when (model) {
        is WakeModelState.Downloading -> Note(
            if (model.percent >= 0) stringResource(R.string.wake_model_downloading, model.percent)
            else stringResource(R.string.wake_model_downloading_unknown),
            colors.primary,
        )
        WakeModelState.Missing, is WakeModelState.Failed -> {
            if (model is WakeModelState.Failed) Note(stringResource(model.reasonRes), VianTheme.statusError)
            VianSecondaryButton(
                text = stringResource(
                    if (model is WakeModelState.Failed) R.string.wake_model_retry else R.string.settings_wake_install,
                ),
                onClick = onDownloadWakeModel,
            )
        }
        WakeModelState.Ready -> Unit
    }
    VianRowDivider()
    var submitted by remember { mutableStateOf(false) }
    LaunchedEffect(settings.agentName) {
        if (!draft.agentNameEdited || draft.agentNameDraft.trim() == settings.agentName) {
            draft.agentNameDraft = settings.agentName
            draft.agentNameEdited = false
        }
    }
    Field(
        label = R.string.settings_agent_name,
        value = draft.agentNameDraft,
        onValueChange = {
            submitted = false
            draft.agentNameEdited = true
            draft.agentNameDraft = it
        },
        keyboardType = KeyboardType.Text,
        imeAction = ImeAction.Done,
    )
    Note(stringResource(R.string.settings_name_note))
    if (draft.agentNameDraft.trim() != settings.agentName) {
        VianPrimaryButton(
            stringResource(R.string.settings_agent_name_save),
            onClick = { submitted = true; onSaveAgentName(draft.agentNameDraft.trim()) },
            enabled = draft.agentNameDraft.isNotBlank(),
        )
    } else if (submitted) {
        Note(stringResource(R.string.settings_saved), VianTheme.statusSuccess)
    }
    Note(stringResource(R.string.settings_wake_variants))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        val chipShape = RoundedCornerShape(VianSizing.controlCorner)
        WakeVariant.entries.forEach { variant ->
            val label = when (variant) {
                WakeVariant.HELLO -> R.string.settings_wake_variant_hello
                WakeVariant.HI -> R.string.settings_wake_variant_hi
                WakeVariant.BARE -> R.string.settings_wake_variant_bare
            }
            val checked = variant in settings.wakeVariants
            Row(
                modifier = Modifier
                    .heightIn(min = VianSizing.touchTarget)
                    .clip(chipShape)
                    .background(if (checked) colors.primaryContainer else colors.surfaceContainer)
                    .border(
                        width = VianSizing.hairline,
                        color = if (checked) colors.primary else colors.outlineVariant,
                        shape = chipShape,
                    )
                    .toggleable(value = checked, role = Role.Checkbox) { onToggleWakeVariant(variant, it) }
                    .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (checked) colors.primary else Color.Transparent)
                        .border(
                            width = VianSizing.hairline,
                            color = if (checked) colors.primary else colors.outline,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        BrowserIcons.Check(tint = colors.onPrimary, size = 14.dp)
                    }
                }
                Text(
                    text = stringResource(label, settings.agentName),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (checked) colors.onPrimaryContainer else colors.onSurface,
                )
            }
        }
    }
    if (WakeVariant.BARE in settings.wakeVariants) {
        Note(stringResource(R.string.settings_bare_note), VianTheme.statusWarning)
    }
}

@Composable
private fun VoiceSwitch(label: String, checked: Boolean, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VianSizing.touchTarget)
            .clip(shape)
            .background(colors.surfaceContainer.copy(alpha = if (enabled) 0.55f else 0.30f))
            .border(VianSizing.hairline, colors.outlineVariant, shape)
            .toggleable(value = enabled && checked, enabled = enabled, role = Role.Switch, onValueChange = onToggle)
            .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
        )
        Switch(checked = enabled && checked, onCheckedChange = null, enabled = enabled)
    }
}
