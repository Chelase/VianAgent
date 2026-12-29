package com.vian.agent.ui.engineer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.vian.agent.R
import com.vian.agent.system.vehicle.AdaptationReport
import com.vian.agent.system.vehicle.AdaptationRow
import com.vian.agent.system.vehicle.AdaptiveVehicleReader
import com.vian.agent.system.vehicle.AdaptiveVehicleReader.Edit
import com.vian.agent.system.vehicle.VehicleCandidate
import com.vian.agent.system.vehicle.InstrumentReference
import com.vian.agent.ui.components.*
import com.vian.agent.ui.theme.VianSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun VehicleAdaptationCard(
    reader: AdaptiveVehicleReader,
    canEdit: Boolean,
    stillAllowed: () -> Boolean,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val currentGuard by rememberUpdatedState(stillAllowed)
    var report by remember(reader) { mutableStateOf<AdaptationReport?>(null) }
    var loaded by remember(reader) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var selected by remember(report?.catalog?.fingerprint, canEdit) { mutableStateOf<VehicleCandidate?>(null) }
    var reference by remember(selected) { mutableStateOf("") }
    var feedback by remember(selected) { mutableStateOf("") }
    LaunchedEffect(reader, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (!busy) {
                    val snapshot = reader.report()
                    if (!busy) report = snapshot
                    loaded = true
                }
                delay(5_000)
            }
        }
    }
    VianCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
            VianSectionHeader(title = stringResource(R.string.adapt_title))
            val state = report
            if (state == null) {
                Text(stringResource(if (loaded) R.string.adapt_unavailable else R.string.adapt_loading))
            } else {
                Text(stringResource(
                    R.string.adapt_summary, state.catalog.visibleCount, state.catalog.standardNames.size, state.rows.size,
                ))
                if (state.catalog.isDemo) Text(stringResource(R.string.adapt_demo))
                state.bundled?.let { Text(stringResource(R.string.adapt_profile, it)) }
                if (state.rows.isEmpty()) {
                    Text(stringResource(R.string.adapt_empty), style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(stringResource(if (canEdit) R.string.adapt_instructions else R.string.adapt_park))
                }
                state.rows.forEach { row ->
                    val c = row.candidate
                    val unit = AdaptiveVehicleReader.unit(c.field)
                    VianRowDivider()
                    val name = stringResource(when (c.field) {
                        "BATTERY_PERCENT" -> R.string.label_battery_level
                        "FUEL_PERCENT", "FUEL_LITERS" -> R.string.vehicle_fuel
                        "PERF_ODOMETER" -> R.string.vehicle_odometer
                        "EV_RANGE_KM" -> R.string.vehicle_ev_range
                        "FUEL_RANGE_KM" -> R.string.vehicle_fuel_range
                        else -> R.string.vehicle_range
                    })
                    VianDataRow("$name ($unit)", if (row.active) stringResource(R.string.adapt_active)
                        else stringResource(R.string.adapt_checks, row.checks))
                    Text(c.name, style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(when (row.comparison) {
                        AdaptationRow.Comparison.NOT_CHECKED -> R.string.adapt_pending
                        AdaptationRow.Comparison.UNAVAILABLE -> R.string.adapt_no_signal
                        AdaptationRow.Comparison.NO_REFERENCE -> R.string.adapt_no_reference
                        AdaptationRow.Comparison.MATCH -> R.string.adapt_match
                        AdaptationRow.Comparison.CHANGED_MATCH -> R.string.adapt_changed_match
                        AdaptationRow.Comparison.CONFLICT -> R.string.adapt_conflict
                    }), style = MaterialTheme.typography.bodyMedium)
                    if (canEdit && selected != c) {
                        VianSecondaryButton(
                            text = stringResource(R.string.adapt_review),
                            enabled = !busy, onClick = { selected = c },
                        )
                    } else if (canEdit) {
                        fun applyEdit(action: Edit) {
                            if (busy) return
                            busy = true
                            val entered = reference.replace(',', '.').toDoubleOrNull()
                            scope.launch {
                                try {
                                    val message = reader.edit(state.catalog.fingerprint, c, action, entered) {
                                        currentGuard() && lifecycle.currentStateFlow.value.isAtLeast(Lifecycle.State.RESUMED)
                                    }
                                    report = reader.report()
                                    if (selected == c) {
                                        feedback = message
                                        reference = ""
                                    }
                                } finally {
                                    busy = false
                                }
                            }
                        }
                        if (row.checks < 2) {
                            val noReference = stringResource(R.string.adapt_read_failed)
                            val found = stringResource(R.string.adapt_read_found)
                            Text(stringResource(R.string.adapt_screen_hint), style = MaterialTheme.typography.bodySmall)
                            VianSecondaryButton(
                                text = stringResource(R.string.adapt_read), enabled = !busy,
                                onClick = {
                                    if (currentGuard()) {
                                        busy = true
                                        scope.launch {
                                            try {
                                                val value = InstrumentReference.visible(c.field)
                                                if (currentGuard() && selected == c) {
                                                    reference = value?.toString().orEmpty()
                                                    feedback = if (value == null) noReference else found
                                                }
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                },
                            )
                            OutlinedTextField(
                                value = reference,
                                onValueChange = { if (it.length <= 12) reference = it },
                                singleLine = true, enabled = !busy,
                                label = { Text(stringResource(R.string.adapt_reference, unit)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            VianPrimaryButton(
                                text = stringResource(R.string.adapt_check),
                                enabled = !busy && reference.isNotBlank(),
                                onClick = { applyEdit(Edit.OBSERVE) },
                            )
                        } else if (!row.active) {
                            VianPrimaryButton(
                                text = stringResource(R.string.adapt_activate),
                                enabled = !busy, onClick = { applyEdit(Edit.ACTIVATE) },
                            )
                        }
                        if (row.active) {
                            VianSecondaryButton(
                                text = stringResource(R.string.adapt_rollback),
                                enabled = !busy, onClick = { applyEdit(Edit.ROLLBACK) },
                            )
                        }
                        if (feedback.isNotBlank()) Text(feedback)
                    }
                }
            }
            VianSecondaryButton(
                text = stringResource(R.string.adapt_refresh), enabled = !busy,
                onClick = {
                    busy = true
                    selected = null
                    scope.launch {
                        try {
                            report = reader.report(refresh = true)
                            loaded = true
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }
    }
}
