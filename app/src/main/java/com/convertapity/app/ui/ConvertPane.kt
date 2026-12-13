package com.convertapity.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.convertapity.app.AppViewModel
import com.convertapity.app.CommandBuilder
import com.convertapity.app.Kind
import com.convertapity.app.OutputFormat
import com.convertapity.app.UiState
import com.convertapity.app.allows
import com.convertapity.app.formatSize
import com.convertapity.app.isLossy
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.OutlinedTextField
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun ConvertPane(s: UiState, vm: AppViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        FormatPicker(s, vm::setFormat)
        OptionsSection(s, vm)
        SqueezeSection(s, vm)
        AdvancedSection(s, vm)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatPicker(s: UiState, onSelect: (OutputFormat) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val groups = listOf(
        "Video" to OutputFormat.entries.filter { it.kind == Kind.VIDEO || it.kind == Kind.GIF },
        "Audio" to OutputFormat.entries.filter { it.kind == Kind.AUDIO },
        "Image" to OutputFormat.images,
    )
    Section("Convert to") {
        groups.forEach { (title, formats) ->
            val anyAllowed = formats.any { s.media.allows(it) }
            AnimatedVisibility(anyAllowed, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        formats.forEach { f ->
                            val selected = s.format == f
                            FilterChip(
                                selected = selected,
                                onClick = { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); onSelect(f) },
                                enabled = s.media.allows(f),
                                label = { Text(f.label) },
                                leadingIcon = {
                                    AnimatedVisibility(selected) { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionsSection(s: UiState, vm: AppViewModel) {
    val o = s.options
    val kind = s.format.kind
    val set = vm::setOptions
    val reencodedAudio = (kind == Kind.VIDEO && o.includeAudio && !o.fastCopy) || kind == Kind.AUDIO

    Section("Options") {
        Reveal(kind == Kind.VIDEO) {
            Column {
                SwitchRow(Icons.Rounded.VolumeUp, "Include audio track", "Turn off for a silent video", o.includeAudio) { set(o.copy(includeAudio = it)) }
                SwitchRow(Icons.Rounded.Videocam, "Include video track", "Turn off to keep only the sound", o.includeVideo) { set(o.copy(includeVideo = it)) }
                Reveal(!o.targetSize) {
                    SwitchRow(Icons.Rounded.Bolt, "Fast copy", "No re-encoding. Instant, but the codecs must fit the container", o.fastCopy) { set(o.copy(fastCopy = it)) }
                }
            }
        }
        Reveal(kind == Kind.VIDEO && !o.fastCopy && o.includeVideo) {
            Column {
                SwitchRow(Icons.Rounded.AspectRatio, "Limit resolution", "Scale down to at most ${o.maxHeight}p", o.scaleDown) { set(o.copy(scaleDown = it)) }
                Reveal(o.scaleDown) {
                    SliderRow(Icons.Rounded.Height, "Max height", "${o.maxHeight}p", o.maxHeight.toFloat(), 240f..2160f, 15) {
                        set(o.copy(maxHeight = (it / 120).roundToInt() * 120))
                    }
                }
                Reveal(!o.targetSize) {
                    SliderRow(Icons.Rounded.HighQuality, "Quality", qualityLabel(o.quality), (58 - o.quality).toFloat(), 18f..40f, 21) {
                        set(o.copy(quality = 58 - it.roundToInt()))
                    }
                }
            }
        }
        Reveal(reencodedAudio && !o.targetSize) {
            Column {
                SwitchRow(Icons.Rounded.SpeakerGroup, "Mono", "Mix down to one channel", o.mono) { set(o.copy(mono = it)) }
                SwitchRow(Icons.Rounded.GraphicEq, "Normalize volume", "Even out loudness (EBU R128)", o.normalizeVolume) { set(o.copy(normalizeVolume = it)) }
            }
        }
        Reveal(!o.targetSize && ((kind == Kind.AUDIO && s.format.isLossy) || (kind == Kind.VIDEO && o.includeAudio && !o.fastCopy))) {
            SliderRow(Icons.Rounded.MusicNote, "Audio bitrate", "${o.bitrateKbps} kbps", o.bitrateKbps.toFloat(), 64f..320f, 7) {
                set(o.copy(bitrateKbps = (it / 32).roundToInt() * 32))
            }
        }
        Reveal(kind == Kind.GIF) {
            Column {
                SwitchRow(Icons.Rounded.Loop, "Loop forever", null, o.gifLoop) { set(o.copy(gifLoop = it)) }
                Reveal(!o.targetSize) {
                    Column {
                        SliderRow(Icons.Rounded.SlowMotionVideo, "Frame rate", "${o.gifFps} fps", o.gifFps.toFloat(), 5f..30f, 24) { set(o.copy(gifFps = it.roundToInt())) }
                        SliderRow(Icons.Rounded.PhotoSizeSelectLarge, "Width", "${o.gifWidth} px", o.gifWidth.toFloat(), 120f..960f, 6) {
                            set(o.copy(gifWidth = (it / 120).roundToInt() * 120))
                        }
                    }
                }
            }
        }
        SwitchRow(Icons.Rounded.LayersClear, "Strip metadata", "Remove tags, location and other info", o.stripMetadata) { set(o.copy(stripMetadata = it)) }
    }
}

private fun qualityLabel(crf: Int) = when {
    crf <= 20 -> "Best"
    crf <= 24 -> "High"
    crf <= 29 -> "Medium"
    crf <= 34 -> "Low"
    else -> "Tiny"
} + " · CRF $crf"

@Composable
private fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) { content() }
}

/** "Make it this small, whatever it takes": picks bitrates, resolution, frame rate and sample rate, retrying until it fits. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SqueezeSection(s: UiState, vm: AppViewModel) {
    val o = s.options
    val haptics = LocalHapticFeedback.current
    Section("Squeeze") {
        SwitchRow(Icons.Rounded.Compress, "Target file size", "Shrink until it fits, whatever it takes", o.targetSize) {
            vm.setOptions(o.copy(targetSize = it, fastCopy = if (it) false else o.fastCopy))
        }
        Reveal(o.targetSize) {
            Column {
                // Log scale: 1 KB .. 512 MB
                SliderRow(Icons.Rounded.Straighten, "At most", formatSize(o.targetKb * 1024L), log2(o.targetKb.toFloat()) / 19f, 0f..1f, 0) {
                    vm.setOptions(o.copy(targetKb = sizeStep(2f.pow(it * 19f))))
                }
                FlowRow(Modifier.padding(start = 76.dp, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 100, 1024, 8 * 1024, 25 * 1024, 50 * 1024).forEach { kb ->
                        FilterChip(
                            selected = o.targetKb == kb,
                            onClick = { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); vm.setOptions(o.copy(targetKb = kb)) },
                            label = { Text(formatSize(kb * 1024L)) },
                        )
                    }
                }
                Text(
                    squeezeHint(s),
                    Modifier.padding(start = 76.dp, end = 20.dp, top = 4.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Rounds a size in KB to a tidy number: 1-10 KB exact, then 2 significant figures. */
private fun sizeStep(kb: Float): Int {
    val v = kb.coerceIn(1f, 512f * 1024)
    if (v < 10) return v.roundToInt()
    val mag = 10f.pow(kotlin.math.floor(kotlin.math.log10(v)) - 1)
    return ((v / mag).roundToInt() * mag).roundToInt()
}

private fun squeezeHint(s: UiState): String {
    val kb = s.options.targetKb
    val media = s.media
    val perSecond = if (media != null && media.durationMs > 0) kb * 8f / (media.durationMs / 1000f) else null
    return when {
        s.format == OutputFormat.FLAC || s.format == OutputFormat.WAV ->
            "Lossless formats can only shrink by lowering the sample rate. MP3 or OGG get much smaller."
        perSecond != null && s.format.kind == Kind.VIDEO && perSecond < 30 ->
            "Very tight: expect a tiny, choppy, silent picture. If it can't fit, you get the smallest version possible."
        perSecond != null && perSecond < 8 ->
            "Very tight: quality will be rough. If it can't fit, you get the smallest version possible."
        else -> "Resolution, frame rate and bitrates are picked for you, and it re-encodes until it fits."
    }
}

@Composable
private fun AdvancedSection(s: UiState, vm: AppViewModel) {
    Section("Advanced") {
        OutlinedTextField(
            value = s.options.extraArgs,
            onValueChange = { vm.setOptions(s.options.copy(extraArgs = it)) },
            label = { Text("Extra ffmpeg flags") },
            placeholder = { Text("e.g. -ss 5 -t 10 -af volume=2", fontFamily = FontFamily.Monospace) },
            leadingIcon = { Icon(Icons.Rounded.Terminal, null) },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
        CommandPreview(s)
    }
}

/** Collapsible view of the exact ffmpeg arguments, for the curious. */
@Composable
private fun CommandPreview(s: UiState) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        SwitchRow(Icons.Rounded.Code, "Show ffmpeg command", null, open) { open = it }
        Reveal(open) {
            val name = s.media?.name ?: "input"
            val cmd = (listOf("ffmpeg") + CommandBuilder.build(name, "output.${s.format.ext}", s.format, s.options))
                .joinToString(" ") { if (it.any { c -> c == ' ' || c == '\'' || c == ';' || c == '[' }) "\"$it\"" else it }
            Surface(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                SelectionContainer {
                    Text(
                        cmd,
                        Modifier.horizontalScroll(rememberScrollState()).padding(14.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

