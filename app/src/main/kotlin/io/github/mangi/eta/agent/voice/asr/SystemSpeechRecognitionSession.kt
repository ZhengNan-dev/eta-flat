package io.github.mangi.eta.agent.voice.asr

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.voice.audio.SpeechErrorCode
import io.github.mangi.eta.agent.voice.audio.SpeechFailure
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.data.model.SpeechSettings
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** 销毁识别器后等服务解绑的间隔；太短立刻重绑同一服务会报错误码 11。 */
private const val REBIND_SETTLE_MS = 800L

internal interface SystemSpeechControl {
    fun stopListening()
    fun cancel()
}

internal suspend fun recognizeSystemSpeech(
    context: Context,
    settings: SpeechSettings,
    endpointSilenceMs: Int,
    onControl: (SystemSpeechControl) -> Unit,
    onReady: () -> Unit,
    onLevel: (Float) -> Unit,
    onPreview: (String) -> Unit,
    onRecognizing: () -> Unit,
): String = withTimeout(90_000L) {
    withContext(Dispatchers.Main.immediate) {
        // 首选（系统默认）识别服务所属应用若未获麦克风权限，会返回
        // ERROR_INSUFFICIENT_PERMISSIONS，即使 Eta 自身已授权。依次回退到
        // 其他外部服务，最后端侧识别，避免被单个无权限服务卡死。
        val candidates: List<ComponentName?> =
            SystemSpeechRecognizer.candidateComponents(context) +
                if (SystemSpeechRecognizer.isOnDeviceAvailable(context)) listOf(null) else emptyList()
        if (candidates.isEmpty()) {
            throw SpeechFailure(
                SpeechErrorCode.CONFIGURATION,
                AppStrings.get(
                    R.string.voice_i18n_system_asr_unavailable,
                    "当前手机未检测到可用的系统语音识别服务，请在系统设置中启用语音输入服务或切换云端服务",
                ),
            )
        }
        // 错误码 11（ERROR_SERVER_DISCONNECTED）：识别服务被快速销毁/重绑时
        // 常见竞态——上一尝试 destroy 后立刻新建同一服务，服务进程还没解绑
        // 完成就被再次绑定，直接断开。切换模式/候选前留解绑间隔，断开时
        // 隔一会儿用全新识别器自动重试一次，而不是把 11 抛给用户。
        suspend fun attempt(component: ComponentName?, useAudioSource: Boolean): String {
            var retried = false
            while (true) {
                try {
                    return recognizeWith(
                        context, component, settings, endpointSilenceMs,
                        onControl, onReady, onLevel, onPreview, onRecognizing,
                        useAudioSource = useAudioSource,
                    )
                } catch (e: SpeechFailure) {
                    val disconnected =
                        e.systemErrorCode == SpeechRecognizer.ERROR_SERVER_DISCONNECTED
                    if (!disconnected || retried) throw e
                    retried = true
                    delay(REBIND_SETTLE_MS)
                }
            }
        }
        var lastFailure: SpeechFailure? = null
        for ((index, component) in candidates.withIndex()) {
            try {
                return@withContext attempt(component, useAudioSource = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SpeechFailure) {
                lastFailure = e
                if (e.code != SpeechErrorCode.PERMISSION) throw e
                // 两边都已授权仍报权限错误：识别服务进程没拿到麦克风能力
                // （while-in-use 授权 + 后台绑定，Android 15+ 进程能力限制）。
                // 改由 Eta 自己录音、经 EXTRA_AUDIO_SOURCE 管道喂给同一服务：
                // 框架对带音频源的会话免除权限预检，服务无需自己开麦。
                // 先等上一识别器解绑完成，否则立刻重绑同一服务会报错误码 11。
                delay(REBIND_SETTLE_MS)
                val startedAt = System.currentTimeMillis()
                try {
                    return@withContext attempt(component, useAudioSource = true)
                } catch (e2: CancellationException) {
                    throw e2
                } catch (e2: SpeechFailure) {
                    lastFailure = e2
                    // 音频源模式被服务快速拒绝（不支持管道）或重试后仍断开时
                    // 换下一个候选；已正常聆听后报的错（如没听清）直接抛出，
                    // 不让用户重说。断开且无部分结果时已在 attempt 内重试过。
                    val disconnected =
                        e2.systemErrorCode == SpeechRecognizer.ERROR_SERVER_DISCONNECTED
                    val quickReject = System.currentTimeMillis() - startedAt < 2_000L &&
                        e2.code in setOf(
                            SpeechErrorCode.PERMISSION,
                            SpeechErrorCode.AUDIO,
                            SpeechErrorCode.SERVER,
                        )
                    if ((!quickReject && !disconnected) || index == candidates.lastIndex) throw e2
                    delay(REBIND_SETTLE_MS)
                }
            }
        }
        throw lastFailure ?: SpeechFailure(
            SpeechErrorCode.CONFIGURATION,
            AppStrings.get(
                R.string.voice_i18n_system_asr_unavailable,
                "当前手机未检测到可用的系统语音识别服务，请在系统设置中启用语音输入服务或切换云端服务",
            ),
        )
    }
}

private suspend fun recognizeWith(
    context: Context,
    component: ComponentName?,
    settings: SpeechSettings,
    endpointSilenceMs: Int,
    onControl: (SystemSpeechControl) -> Unit,
    onReady: () -> Unit,
    onLevel: (Float) -> Unit,
    onPreview: (String) -> Unit,
    onRecognizing: () -> Unit,
    useAudioSource: Boolean,
): String {
    val recognizer = runCatching { SystemSpeechRecognizer.create(context, component) }.getOrNull()
        ?: throw SpeechFailure(
            SpeechErrorCode.CONFIGURATION,
            AppStrings.get(
                R.string.voice_i18n_system_asr_unavailable,
                "当前手机未检测到可用的系统语音识别服务，请在系统设置中启用语音输入服务或切换云端服务",
            ),
        )
    val outcome = CompletableDeferred<String>()
    var lastPartial = ""
    var destroyed = false
    val feeder = if (useAudioSource) {
        runCatching {
            AudioSourceFeeder(
                onLevel = onLevel,
                onError = { failure ->
                    if (outcome.isActive) outcome.completeExceptionally(failure)
                },
            )
        }.getOrElse {
            runCatching { recognizer.destroy() }
            throw SpeechFailure(
                SpeechErrorCode.AUDIO,
                AppStrings.get(R.string.voice_i18n_recorder_init_failed, "无法初始化麦克风"),
            )
        }
    } else {
        null
    }

    fun destroyRecognizer() {
        if (destroyed) return
        destroyed = true
        feeder?.stop()
        runCatching { recognizer.cancel() }
        runCatching { recognizer.destroy() }
        feeder?.close()
    }

    val control = object : SystemSpeechControl {
        override fun stopListening() {
            if (destroyed) return
            if (feeder != null) {
                // 音频源模式只关管道（EOF 即说完信号）并等结果；再叠加
                // stopListening 会让部分 OEM 引擎直接断开（错误码 11）。
                feeder.stop()
            } else {
                runCatching { recognizer.stopListening() }
            }
        }

        override fun cancel() {
            outcome.cancel()
            destroyRecognizer()
        }
    }
    onControl(control)

    recognizer.setRecognitionListener(object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!outcome.isActive) return
            onReady()
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            if (!outcome.isActive) return
            onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (!outcome.isActive) return
            onRecognizing()
        }

        override fun onError(error: Int) {
            if (!outcome.isActive) return
            val recoverableNoSpeech = error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED
            if (recoverableNoSpeech && lastPartial.isNotBlank()) {
                outcome.complete(lastPartial)
                return
            }
            outcome.completeExceptionally(mapSystemAsrError(context, error))
        }

        override fun onResults(results: Bundle?) {
            if (!outcome.isActive) return
            val best = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                .orEmpty()
            outcome.complete(best.ifBlank { lastPartial })
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!outcome.isActive) return
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                .orEmpty()
            if (partial.isNotEmpty()) {
                lastPartial = partial
                onPreview(partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    })

    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        val langTag = settings.language.trim().ifEmpty { Locale.getDefault().toLanguageTag() }
        if (langTag.isNotEmpty()) {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
        }
        if (endpointSilenceMs > 0) {
            val silence = endpointSilenceMs.toLong()
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silence)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silence)
        }
        feeder?.let {
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, it.readDescriptor)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, AudioSourceFeeder.RATE)
        }
    }

    try {
        if (feeder != null) {
            feeder.start()
            // 服务在音频源模式下可能不回调 onReadyForSpeech，录音已开始即视为就绪。
            onReady()
        }
        recognizer.startListening(intent)
        return outcome.await()
    } catch (e: SecurityException) {
        throw mapSystemAsrError(context, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
    } finally {
        destroyRecognizer()
    }
}

/**
 * Eta 自行录音并经管道喂给识别服务（EXTRA_AUDIO_SOURCE）。
 * 识别服务进程拿不到麦克风能力时（两边都授权仍报 ERROR_INSUFFICIENT_PERMISSIONS），
 * 这是框架支持的绕行：带音频源的会话免除权限预检，服务只读 PCM 流。
 */
private class AudioSourceFeeder(
    private val onLevel: (Float) -> Unit,
    private val onError: (SpeechFailure) -> Unit,
) {
    private val pipe = ParcelFileDescriptor.createPipe()
    val readDescriptor: ParcelFileDescriptor = pipe[0]
    private val writeDescriptor: ParcelFileDescriptor = pipe[1]
    private val running = AtomicBoolean(false)
    @Volatile private var recorder: AudioRecord? = null
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (!running.compareAndSet(false, true)) return
        thread = Thread({
            val minimum = AudioRecord.getMinBufferSize(
                RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            )
            val audio = if (minimum > 0) {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minimum, FRAME_BYTES * 2),
                )
            } else {
                null
            }
            if (audio == null || audio.state != AudioRecord.STATE_INITIALIZED) {
                audio?.release()
                onError(
                    SpeechFailure(
                        SpeechErrorCode.AUDIO,
                        AppStrings.get(R.string.voice_i18n_recorder_init_failed, "无法初始化麦克风"),
                    ),
                )
                closeWrite()
                return@Thread
            }
            recorder = audio
            val output = ParcelFileDescriptor.AutoCloseOutputStream(writeDescriptor)
            try {
                audio.startRecording()
                if (audio.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    onError(
                        SpeechFailure(
                            SpeechErrorCode.AUDIO,
                            AppStrings.get(
                                R.string.voice_i18n_recorder_mic_busy,
                                "麦克风不可用，可能正被其他应用占用",
                            ),
                        ),
                    )
                    return@Thread
                }
                val frame = ByteArray(FRAME_BYTES)
                while (running.get()) {
                    val count = audio.read(frame, 0, frame.size)
                    if (count <= 0) {
                        if (running.get()) {
                            onError(
                                SpeechFailure(
                                    SpeechErrorCode.AUDIO,
                                    AppStrings.get(
                                        R.string.voice_i18n_recorder_read_failed,
                                        "麦克风读取失败",
                                    ),
                                ),
                            )
                        }
                        break
                    }
                    try {
                        output.write(frame, 0, count)
                        output.flush()
                    } catch (_: Exception) {
                        // 服务已结束/不读管道：停喂即可，结果由识别回调决定。
                        break
                    }
                    var energy = 0.0
                    var index = 0
                    while (index + 1 < count) {
                        val sample = ((frame[index].toInt() and 255) or
                            (frame[index + 1].toInt() shl 8)).toShort().toDouble()
                        energy += sample * sample
                        index += 2
                    }
                    if (count >= 2) {
                        onLevel((sqrt(energy / (count / 2)) / 4000).toFloat().coerceIn(0f, 1f))
                    }
                }
            } catch (_: Exception) {
                // 停止/释放竞态下统一走 finally 清理，不再上报。
            } finally {
                running.set(false)
                runCatching { audio.stop() }
                audio.release()
                if (recorder === audio) recorder = null
                runCatching { output.close() }
            }
        }, "eta-asr-audio-source").apply {
            isDaemon = true
            start()
        }
    }

    /** 停录音并关闭写端（EOF）；读端留到 [close]，避免服务绑定前描述符失效。 */
    fun stop() {
        running.set(false)
        try {
            recorder?.stop()
        } catch (_: IllegalStateException) {
            // 初始化尚未完成或已经停止。
        }
        closeWrite()
    }

    fun close() {
        stop()
        runCatching { readDescriptor.close() }
    }

    private fun closeWrite() {
        runCatching { writeDescriptor.close() }
    }

    companion object {
        const val RATE = 16_000
        private const val FRAME_BYTES = 3_200
    }
}

private fun mapSystemAsrError(context: Context, error: Int): SpeechFailure = when (error) {
    SpeechRecognizer.ERROR_AUDIO -> SpeechFailure(
        SpeechErrorCode.AUDIO,
        AppStrings.get(R.string.voice_i18n_system_asr_audio_error, "系统录音异常，请检查麦克风是否被占用"),
    )
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechFailure(
        SpeechErrorCode.PERMISSION,
        // Eta 已授权时该错误来自识别服务所属应用未获麦克风权限，不要误导用户重复给 Eta 授权。
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            AppStrings.get(
                R.string.voice_i18n_system_asr_service_permission,
                "Eta 已有麦克风权限，但当前语音识别服务所属应用未获麦克风权限，请给该应用授权，或在系统设置中切换语音识别服务",
            )
        } else {
            AppStrings.get(R.string.voice_i18n_system_asr_permission, "缺少麦克风权限，无法启动系统语音识别")
        },
    )
    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> SpeechFailure(
        SpeechErrorCode.NETWORK,
        AppStrings.get(R.string.voice_i18n_system_asr_network, "系统语音服务网络连接失败，请稍后重试"),
    )
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> SpeechFailure(
        SpeechErrorCode.SERVER,
        AppStrings.get(R.string.voice_i18n_system_asr_busy, "系统语音识别正忙，请稍后再试"),
    )
    SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> SpeechFailure(
        SpeechErrorCode.SERVER,
        AppStrings.get(
            R.string.voice_i18n_system_asr_disconnected,
            "系统语音识别服务已断开，请重试",
        ),
        systemErrorCode = error,
    )
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> SpeechFailure(
        SpeechErrorCode.CONFIGURATION,
        AppStrings.get(R.string.voice_i18n_system_asr_language, "系统语音服务暂不支持当前语言，请检查系统语音包"),
    )
    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechFailure(
        SpeechErrorCode.NO_SPEECH,
        AppStrings.get(R.string.voice_i18n_no_speech_recognized, "没有识别到语音，请重试"),
    )
    else -> SpeechFailure(
        SpeechErrorCode.SERVER,
        AppStrings.get(R.string.voice_i18n_system_asr_failed_code, "系统语音识别失败（错误码 %1\$d）", error),
    )
}
