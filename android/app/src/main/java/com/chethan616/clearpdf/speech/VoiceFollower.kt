package com.chethan616.clearpdf.speech

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.chethan616.clearpdf.R
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** On-device, streaming English recognition for following text while the reader speaks aloud. */
class VoiceFollower(private val context: Context) {
    var active by mutableStateOf(false)
        private set
    var transcript by mutableStateOf("")
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    private var worker: Job? = null
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var running = false

    fun start(scope: CoroutineScope, onTranscript: suspend (String) -> Unit) {
        if (active) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            problem = context.getString(R.string.speech_model_voice_follow_mic_permission)
            return
        }
        active = true
        running = true
        transcript = ""
        problem = null
        worker = scope.launch(Dispatchers.IO) {
            var recognizer: OnlineRecognizer? = null
            var stream: com.k2fsa.sherpa.onnx.OnlineStream? = null
            try {
                val dir = SpeechModelStore.directory(context, SpeechModelId.VOICE_FOLLOW)
                check(SpeechModelStore.isInstalled(context, SpeechModelId.VOICE_FOLLOW)) { context.getString(R.string.speech_model_voice_follow_download_first) }
                val encoder = File(dir, "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx").absolutePath
                val decoder = File(dir, "decoder-epoch-99-avg-1-chunk-16-left-128.onnx").absolutePath
                val joiner = File(dir, "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx").absolutePath
                val tokens = File(dir, "tokens.txt").absolutePath
                val rec = OnlineRecognizer(
                    config = OnlineRecognizerConfig(
                        modelConfig = OnlineModelConfig(
                            transducer = OnlineTransducerModelConfig(encoder = encoder, decoder = decoder, joiner = joiner),
                            tokens = tokens,
                            modelType = "zipformer2",
                            numThreads = 2,
                            provider = "cpu",
                        ),
                        enableEndpoint = true,
                    ),
                )
                recognizer = rec
                val input = rec.createStream()
                stream = input
                val min = AudioRecord.getMinBufferSize(16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                check(min > 0) { context.getString(R.string.speech_model_voice_follow_mic_unsupported) }
                val mic = AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(16_000)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build(),
                    )
                    .setBufferSizeInBytes(maxOf(min * 2, 32_000))
                    .build()
                check(mic.state == AudioRecord.STATE_INITIALIZED) { context.getString(R.string.speech_model_voice_follow_mic_failed) }
                recorder = mic
                mic.startRecording()
                val pcm = ShortArray(3200)
                var lastPublished = ""
                var lastCallback = 0L
                while (isActive && running) {
                    val count = mic.read(pcm, 0, pcm.size, AudioRecord.READ_BLOCKING)
                    if (count < 0) error(context.getString(R.string.speech_model_voice_follow_mic_read_error, count))
                    if (count == 0) continue
                    val floats = FloatArray(count) { pcm[it] / 32768f }
                    input.acceptWaveform(floats, 16_000)
                    while (rec.isReady(input)) rec.decode(input)
                    val result = rec.getResult(input).text.trim()
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (result.isNotEmpty()) {
                        withContext(Dispatchers.Main) { transcript = result }
                        if (result != lastPublished && now - lastCallback >= 250) {
                            lastPublished = result
                            lastCallback = now
                            onTranscript(result)
                        }
                    }
                    if (rec.isEndpoint(input)) {
                        val finalText = rec.getResult(input).text.trim()
                        if (finalText.isNotEmpty()) onTranscript(finalText)
                        rec.reset(input)
                        lastPublished = ""
                    }
                }
            } catch (failure: Throwable) {
                if (running) withContext(Dispatchers.Main) {
                    problem = context.getString(R.string.speech_model_voice_follow_failed)
                    active = false
                }
            } finally {
                running = false
                recorder?.let { runCatching { if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop() }; runCatching { it.release() } }
                recorder = null
                runCatching { stream?.release() }
                runCatching { recognizer?.release() }
                withContext(Dispatchers.Main) { active = false }
            }
        }
    }

    fun stop() {
        running = false
        active = false
        runCatching { recorder?.stop() }
        worker?.cancel()
        worker = null
    }
}
