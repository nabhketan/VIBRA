package com.vibra.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun EqualizerDialog(
    initialBandsDb: List<Float>,
    initialCrossfadeMs: Int,
    initialNormalization: Boolean,
    onApplyBands: (List<Float>) -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onNormalizationChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var bands by remember { mutableStateOf(initialBandsDb) }
    var crossfadeMs by remember { mutableStateOf(initialCrossfadeMs) }
    var normalization by remember { mutableStateOf(initialNormalization) }

    val labels = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
    val presets = mapOf(
        "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
        "Bass Boost" to listOf(6f, 4f, 0f, 0f, 1f),
        "Vocal" to listOf(-2f, 0f, 4f, 4f, 1f),
        "Rock" to listOf(4f, 2f, -1f, 3f, 5f),
        "Electronic" to listOf(5f, 3f, 0f, 2f, 5f)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Equalizer & Audio Effects") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(presets.keys.toList()) { presetName ->
                        AssistChip(
                            onClick = {
                                val values = presets[presetName] ?: return@AssistChip
                                bands = values
                                onApplyBands(values)
                            },
                            label = { Text(presetName) }
                        )
                    }
                }

                labels.forEachIndexed { index, label ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, modifier = Modifier.width(56.dp), style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = bands.getOrElse(index) { 0f },
                            onValueChange = { v ->
                                val updated = bands.toMutableList().apply { this[index] = v }
                                bands = updated
                                onApplyBands(updated)
                            },
                            valueRange = -12f..12f,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${bands.getOrElse(index) { 0f }.toInt()}dB",
                            modifier = Modifier.width(42.dp),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                Text("Crossfade: ${crossfadeMs / 1000}s", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = crossfadeMs.toFloat(),
                    onValueChange = {
                        crossfadeMs = it.toInt()
                        onCrossfadeChange(crossfadeMs)
                    },
                    valueRange = 0f..8000f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Audio Normalization")
                    Switch(
                        checked = normalization,
                        onCheckedChange = {
                            normalization = it
                            onNormalizationChange(it)
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
