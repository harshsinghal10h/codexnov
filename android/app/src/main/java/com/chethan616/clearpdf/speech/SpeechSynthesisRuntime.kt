package com.chethan616.clearpdf.speech

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.Locale

data class SpeechAudio(val samples: FloatArray, val sampleRate: Int)

/** Small per-read session; the large native model is closed when the reader stops. */
class SpeechSynthesisRuntime(context: Context, private val kind: String) : AutoCloseable {
    private val appContext = context.applicationContext
    private val modelDir = SpeechModelStore.directory(context, if (kind == "kokoro") SpeechModelId.KOKORO_82M else SpeechModelId.TINY_VOCA)
    private val kokoro: OfflineTts?
    private val tinyEnv: OrtEnvironment?
    private val tinySession: OrtSession?
    private val tinyVocab: Map<String, Int>
    private val lexicon: Map<String, String>
    private val letters: Map<String, String>

    init {
        check(SpeechModelStore.isInstalled(context, if (kind == "kokoro") SpeechModelId.KOKORO_82M else SpeechModelId.TINY_VOCA)) {
            context.getString(com.chethan616.clearpdf.R.string.speech_model_download_before_use)
        }
        if (kind == "kokoro") {
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = File(modelDir, "model.onnx").absolutePath,
                        voices = File(modelDir, "voices.bin").absolutePath,
                        tokens = File(modelDir, "tokens.txt").absolutePath,
                        dataDir = File(modelDir, "espeak-ng-data").absolutePath,
                        lexicon = File(modelDir, "lexicon-us-en.txt").absolutePath,
                        lang = "en-us",
                    ),
                    numThreads = 2,
                    provider = "cpu",
                ),
                maxNumSentences = 1,
            )
            kokoro = OfflineTts(config = config)
            tinyEnv = null
            tinySession = null
            tinyVocab = emptyMap()
            lexicon = emptyMap()
            letters = emptyMap()
        } else {
            kokoro = null
            val config = JSONObject(File(modelDir, "config.json").readText())
            tinyVocab = config.getJSONObject("vocab").keys().asSequence().associateWith { config.getJSONObject("vocab").getInt(it) }
            lexicon = readMapping(File(modelDir, "phonemizer/lexicon.tsv"))
            letters = readMapping(File(modelDir, "phonemizer/letters.txt"))
            tinyEnv = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
            tinySession = tinyEnv.createSession(File(modelDir, "model.onnx").absolutePath, options)
        }
    }

    fun synthesize(text: String, speed: Float): SpeechAudio {
        kokoro?.let {
            val output = it.generate(text, sid = 0, speed = speed)
            return SpeechAudio(output.samples, output.sampleRate)
        }
        val env = requireNotNull(tinyEnv)
        val session = requireNotNull(tinySession)
        val (ids, stresses) = tokenize(text)
        require(ids.size <= 512) { appContext.getString(com.chethan616.clearpdf.R.string.speech_model_tiny_chunk_error) }
        val tensors = linkedMapOf<String, OnnxTensor>()
        try {
            tensors["tokens"] = OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong()))
            tensors["stress"] = OnnxTensor.createTensor(env, LongBuffer.wrap(stresses), longArrayOf(1, stresses.size.toLong()))
            tensors["voice"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(0)), longArrayOf(1))
            tensors["speed"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(speed.coerceIn(0.5f, 2f))), longArrayOf(1))
            tensors["pitch_shift"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(0f)), longArrayOf(1))
            tensors["pitch_range"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(1f)), longArrayOf(1))
            session.run(tensors).use { result ->
                val samples = flatten(result[0].value)
                require(samples.isNotEmpty()) { "Tiny Voca returned no audio." }
                return SpeechAudio(samples, 24_000)
            }
        } finally {
            tensors.values.forEach { runCatching { it.close() } }
        }
    }

    private fun tokenize(text: String): Pair<LongArray, LongArray> {
        val ids = ArrayList<Long>()
        val stress = ArrayList<Long>()
        fun add(token: String, level: Int = 0) {
            val id = tinyVocab[token] ?: tinyVocab["<unk>"] ?: 4
            ids += id.toLong(); stress += level.toLong()
        }
        add("<bos>")
        val words = Regex("""[\p{L}\p{N}]+(?:['’][\p{L}\p{N}]+)*|[,.;:!?—…"()]""")
        var priorEnd = 0
        for (match in words.findAll(text)) {
            if (ids.size > 1) add("<sp>")
            val raw = match.value
            val word = raw.lowercase(Locale.US).replace('’', '\'')
            val pronunciation = lexicon[word] ?: if (word.length == 1) letters[word] else null
            if (pronunciation == null && tinyVocab.containsKey(raw)) add(raw)
            else if (pronunciation != null) {
                for (phone in pronunciation.trim().split(Regex("\\s+"))) {
                    if (phone.isEmpty()) continue
                    val level = when {
                        phone.startsWith("ˈ") -> 1
                        phone.startsWith("ˌ") -> 2
                        else -> 0
                    }
                    val bare = phone.removePrefix("ˈ").removePrefix("ˌ")
                    if (bare in tinyVocab) add(bare, level) else add("<unk>")
                }
            } else {
                raw.lowercase(Locale.US).forEach { ch ->
                    letters[ch.toString()]?.split(Regex("\\s+"))?.forEach { phone ->
                        val level = if (phone.startsWith("ˈ")) 1 else if (phone.startsWith("ˌ")) 2 else 0
                        val bare = phone.removePrefix("ˈ").removePrefix("ˌ")
                        if (bare in tinyVocab) add(bare, level)
                    }
                }
            }
            priorEnd = match.range.last + 1
        }
        if (priorEnd == 0) add("<sp>")
        add("<eos>")
        return ids.toLongArray() to stress.toLongArray()
    }

    override fun close() {
        runCatching { kokoro?.release() }
        runCatching { tinySession?.close() }
    }

    private fun readMapping(file: File): Map<String, String> = file.useLines { lines ->
        lines.mapNotNull { line ->
            val split = line.split('\t', limit = 2)
            if (split.size == 2 && !split[0].startsWith("#")) split[0].lowercase(Locale.US) to split[1].trim() else null
        }.toMap()
    }

    private fun flatten(value: Any?): FloatArray {
        val out = ArrayList<Float>()
        fun walk(v: Any?) {
            when (v) {
                is FloatArray -> v.forEach { out += it }
                is DoubleArray -> v.forEach { out += it.toFloat() }
                is Array<*> -> v.forEach(::walk)
                is Number -> out += v.toFloat()
            }
        }
        walk(value)
        return out.toFloatArray()
    }
}
