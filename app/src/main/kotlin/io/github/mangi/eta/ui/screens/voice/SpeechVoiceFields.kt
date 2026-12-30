package io.github.mangi.eta.ui.screens.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.TtsProvider
import io.github.mangi.eta.data.model.isDoubaoTtsV3
import io.github.mangi.eta.data.model.resolvedTtsModelId
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference

@Composable
internal fun SpeechVoiceSection(store: SpeechSettingsStore) {
    val settings = store.settings
    if (settings.tts == TtsProvider.SYSTEM) {
        Column {
            SpeechGroupCard(title = stringResource(R.string.speech_group_voice)) {
                SpeechDeliveryFields(store)
            }
            SpeechNote(stringResource(R.string.speech_system_voice_note))
        }
        return
    }
    val voice = when (settings.tts) {
        TtsProvider.NONE, TtsProvider.SYSTEM -> return
        TtsProvider.QWEN -> settings.qwenVoice
        TtsProvider.DOUBAO -> settings.doubaoVoice
        TtsProvider.GEMINI -> settings.geminiTts.voice
        TtsProvider.MINIMAX -> settings.minimaxTts.voice
        TtsProvider.MIMO -> settings.mimoTts.voice
        TtsProvider.DEEPSEEK -> settings.deepseekTts.voice
    }
    val doubaoV3 = settings.tts == TtsProvider.DOUBAO && settings.doubaoTts.isDoubaoTtsV3()
    val presets = SpeechVoicePresets.forProvider(settings.tts, doubaoV3 = doubaoV3)
    val presetIndex = presets.indexOfFirst { it.id == voice }
    var editingCustom by rememberSaveable(settings.tts) { mutableStateOf(false) }
    val custom = editingCustom || presetIndex < 0
    val change: (String) -> Unit = {
        store.edit(
            when (settings.tts) {
                TtsProvider.NONE, TtsProvider.SYSTEM -> settings
                TtsProvider.QWEN -> settings.copy(qwenVoice = it)
                TtsProvider.DOUBAO -> settings.copy(doubaoVoice = it)
                TtsProvider.GEMINI -> settings.copy(geminiTts = settings.geminiTts.copy(voice = it))
                TtsProvider.MINIMAX -> settings.copy(minimaxTts = settings.minimaxTts.copy(voice = it))
                TtsProvider.MIMO -> settings.copy(mimoTts = settings.mimoTts.copy(voice = it))
                TtsProvider.DEEPSEEK -> settings.copy(deepseekTts = settings.deepseekTts.copy(voice = it))
            },
        )
    }
    val customLabel = stringResource(
        if (settings.tts == TtsProvider.MIMO) R.string.speech_voice_manual else R.string.speech_voice_custom,
    )

    Column {
        SpeechGroupCard(title = stringResource(R.string.speech_group_voice)) {
            if (presets.isNotEmpty()) {
                GlassDropdownPreference(
                    title = stringResource(R.string.speech_voice),
                    backdrop = currentGlassOverlayBackdrop(),
                    entry = DropdownEntry(
                        presets.mapIndexed { index, preset ->
                            DropdownItem(
                                text = stringResource(preset.name),
                                summary = preset.summary?.let { stringResource(it) },
                                selected = !custom && index == presetIndex,
                                onClick = {
                                    editingCustom = false
                                    change(preset.id)
                                },
                            )
                        } + DropdownItem(
                            text = customLabel,
                            selected = custom,
                            onClick = {
                                editingCustom = true
                                if (!custom) change("")
                            },
                        ),
                    ),
                )
            }
            AnimatedVisibility(visible = custom) {
                SpeechFieldColumn {
                    SettingsTextField(
                        label = stringResource(R.string.speech_voice_id),
                        value = voice,
                        onChange = { change(it.trim()) },
                    )
                }
            }
            SpeechDeliveryFields(store)
        }
        SpeechNote(
            if (doubaoV3) {
                stringResource(R.string.speech_doubao_v3_voice_note, settings.doubaoTts.resolvedTtsModelId())
            } else {
                stringResource(
                    when (settings.tts) {
                        TtsProvider.QWEN -> R.string.speech_qwen_voice_note
                        TtsProvider.DOUBAO -> R.string.speech_doubao_voice_note
                        TtsProvider.GEMINI -> R.string.speech_gemini_voice_note
                        TtsProvider.MINIMAX -> R.string.speech_minimax_voice_note
                        TtsProvider.MIMO -> R.string.speech_mimo_voice_note
                        TtsProvider.DEEPSEEK -> R.string.speech_deepseek_voice_note
                        TtsProvider.NONE, TtsProvider.SYSTEM -> error("No synthesis provider")
                    },
                )
            },
        )
    }
}
