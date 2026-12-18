package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.model.FortniteSetting
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln

@Composable
internal fun NumberSettingDialog(
    setting: FortniteSetting,
    onApply: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(setting.id, setting.value) { mutableStateOf(setting.value) }
    // The game's own range for this number, as FA11y keeps it: mouse sensitivity runs from
    // 0.01 to 1000 percent in steps of 0.1, a volume from 0 to 100 in steps of 1. Numbers
    // with no real range (most of them) keep the plain box.
    val span = setting.max - setting.min
    val hasSlider = setting.min.isFinite() && setting.max.isFinite() &&
        span > 0 && span <= 1_000_000 && setting.step > 0
    // A range that wide is unreadable on a straight line, so it gets a curve: each equal
    // move of the slider changes the value by the same factor, and the low values keep room.
    val curved = hasSlider && setting.min > 0 && setting.max / setting.min >= 100
    fun format(value: Double): String =
        String.format(Locale.US, "%.${setting.decimals.coerceIn(0, 6)}f", value)
    fun snap(value: Double): Double {
        val stepped = setting.min + Math.round((value - setting.min) / setting.step) * setting.step
        return stepped.coerceIn(setting.min, setting.max)
    }
    fun position(value: Double): Float {
        val held = value.coerceIn(setting.min, setting.max)
        return if (curved) {
            (ln(held / setting.min) / ln(setting.max / setting.min)).toFloat()
        } else {
            ((held - setting.min) / span).toFloat()
        }
    }
    fun valueAt(at: Float): Double {
        val share = at.coerceIn(0f, 1f).toDouble()
        return if (curved) {
            setting.min * exp(share * ln(setting.max / setting.min))
        } else {
            setting.min + share * span
        }
    }
    var current by remember(setting.id, setting.value) {
        mutableStateOf(
            text.trim().toDoubleOrNull()
                ?: setting.gameDefault?.trim()?.toDoubleOrNull()
                ?: setting.min
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(setting.label) },
        text = {
            Column {
                if (setting.showDescription && setting.description.isNotBlank()) {
                    Text(
                        text = setting.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (hasSlider) {
                    // Straight ranges step evenly; a curved one moves freely and then lands
                    // on the game's own steps.
                    val stops = if (!curved) (span / setting.step).toInt() - 1 else 0
                    Slider(
                        value = position(current),
                        onValueChange = { at ->
                            current = snap(valueAt(at))
                            text = format(current)
                        },
                        valueRange = 0f..1f,
                        steps = stops.coerceIn(0, 1000),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription =
                                    "${setting.label}. Slider from ${format(setting.min)} to " +
                                        "${format(setting.max)}."
                                stateDescription = "Now ${format(current)}."
                            }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = format(setting.min),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = format(setting.max),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { typed ->
                        text = typed
                        if (hasSlider) {
                            typed.trim().toDoubleOrNull()?.let { current = it.coerceIn(setting.min, setting.max) }
                        }
                    },
                    label = {
                        Text(
                            if (hasSlider) {
                                "Value, from ${format(setting.min)} to ${format(setting.max)}"
                            } else {
                                "Value"
                            }
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (setting.decimals > 0) KeyboardType.Decimal else KeyboardType.Number
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = if (hasSlider) {
                                "${setting.label}. Value, from ${format(setting.min)} to " +
                                    "${format(setting.max)}."
                            } else {
                                "${setting.label}. Value."
                            }
                        }
                )
                if (setting.gameDefault != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Game default. ${setting.gameDefault}.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (setting.gameDefault != null) {
                    TextButton(
                        onClick = {
                            onApply(setting.id, "default")
                            onDismiss()
                        },
                        modifier = Modifier.semantics {
                            contentDescription =
                                "Use the game default. This setting returns to the value Fortnite shipped."
                        }
                    ) { Text("Use the game default") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val fallback = if (setting.gameDefault != null) "default" else ""
                    onApply(setting.id, text.trim().ifBlank { fallback })
                    onDismiss()
                },
                modifier = Modifier.semantics {
                    contentDescription =
                        "Set this value. The change stays a draft until you save it to Epic."
                }
            ) { Text("Set this value") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.semantics {
                    contentDescription = "Cancel and keep the old value. Nothing changes."
                }
            ) { Text("Cancel and keep the old value") }
        }
    )
}
