package com.chethan616.clearpdf.speech

import android.content.Context
import android.os.StatFs
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.coroutineContext

enum class SpeechModelId { TINY_VOCA, KOKORO_82M, VOICE_FOLLOW }
enum class SpeechModelPhase { DOWNLOADING, EXTRACTING, INSTALLED, FAILED }

data class SpeechModelProgress(
    val phase: SpeechModelPhase,
    val fileName: String = "",
    val bytesRead: Long = 0,
    val totalBytes: Long = -1,
    val step: Int = 0,
    val stepCount: Int = 1,
    val error: String? = null,
)

/** Downloads on demand to app-private storage and reports transfer state to the Compose settings screen. */
object SpeechModelStore {
    private const val PREFS = "speechModels"
    private const val TINY_REVISION = "a46fbe0c8514cb32f5e80be987e6c96ef0540f8d"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<SpeechModelId, Job>()
    private val mutableProgress = MutableStateFlow<Map<SpeechModelId, SpeechModelProgress>>(emptyMap())
    val progress = mutableProgress.asStateFlow()

    fun root(context: Context) = File(context.applicationContext.filesDir, "speech-models")
    fun directory(context: Context, id: SpeechModelId): File {
        val name = when (id) {
            SpeechModelId.TINY_VOCA -> "tiny-voca"
            SpeechModelId.KOKORO_82M -> "kokoro-82m"
            SpeechModelId.VOICE_FOLLOW -> "voice-follow-en"
        }
        return File(root(context), name)
    }

    fun selectedTts(context: Context): String =
        context.getSharedPreferences("readAloud", Context.MODE_PRIVATE).getString("engine", "system") ?: "system"

    fun selectTts(context: Context, engine: String) {
        require(engine == "system" ||
            (engine == "tiny-voca" && isInstalled(context, SpeechModelId.TINY_VOCA)) ||
            (engine == "kokoro" && isInstalled(context, SpeechModelId.KOKORO_82M)))
        context.getSharedPreferences("readAloud", Context.MODE_PRIVATE).edit().putString("engine", engine).apply()
    }

    fun voiceFollowEnabled(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("voiceFollowEnabled", false)

    fun setVoiceFollowEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("voiceFollowEnabled", enabled).apply()
    }

    fun isInstalled(context: Context, id: SpeechModelId): Boolean = complete(directory(context, id), id)

    fun startDownload(context: Context, id: SpeechModelId) {
        val app = context.applicationContext
        synchronized(jobs) {
            if (jobs[id]?.isActive == true || isInstalled(app, id)) return
            jobs[id] = scope.launch {
                val key = id.name.lowercase()
                val staging = File(root(app), ".$key-" + UUID.randomUUID())
                try {
                    root(app).mkdirs()
                    staging.mkdirs()
                    when (id) {
                        SpeechModelId.TINY_VOCA -> installTiny(app, staging)
                        SpeechModelId.KOKORO_82M -> installArchive(
                            app, id, staging,
                            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-multi-lang-v1_0.tar.bz2",
                            "kokoro-multi-lang-v1_0", 760L * 1024 * 1024,
                        ) { path ->
                            path == "model.onnx" || path == "voices.bin" || path == "tokens.txt" ||
                                path == "lexicon-us-en.txt" || path == "LICENSE" || path.startsWith("espeak-ng-data/")
                        }
                        SpeechModelId.VOICE_FOLLOW -> installArchive(
                            app, id, staging,
                            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-en-2023-06-26.tar.bz2",
                            "sherpa-onnx-streaming-zipformer-en-2023-06-26", 90L * 1024 * 1024,
                        ) { path ->
                            path.substringAfterLast('/') == "tokens.txt" ||
                                path.substringAfterLast('/') == "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx" ||
                                path.substringAfterLast('/') == "decoder-epoch-99-avg-1-chunk-16-left-128.onnx" ||
                                path.substringAfterLast('/') == "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx"
                        }
                    }
                    check(complete(staging, id)) { "The downloaded model pack is incomplete." }
                    val target = directory(app, id)
                    target.deleteRecursively()
                    check(staging.renameTo(target)) { "Couldn't finish installing the model pack." }
                    post(id, SpeechModelProgress(SpeechModelPhase.INSTALLED))
                } catch (cancelled: CancellationException) {
                    post(id, null)
                    throw cancelled
                } catch (failure: Throwable) {
                    post(id, SpeechModelProgress(SpeechModelPhase.FAILED, error = failure.message ?: "Download failed. Check your connection and try again."))
                } finally {
                    staging.deleteRecursively()
                    synchronized(jobs) { jobs.remove(id) }
                }
            }
        }
    }

    fun cancel(id: SpeechModelId) { synchronized(jobs) { jobs[id]?.cancel() } }

    fun delete(context: Context, id: SpeechModelId) {
        cancel(id)
        directory(context, id).deleteRecursively()
        if ((id == SpeechModelId.TINY_VOCA && selectedTts(context) == "tiny-voca") ||
            (id == SpeechModelId.KOKORO_82M && selectedTts(context) == "kokoro")) selectTts(context, "system")
        post(id, null)
    }

    private fun complete(dir: File, id: SpeechModelId): Boolean = when (id) {
        SpeechModelId.TINY_VOCA ->
            File(dir, "model.onnx").length() > 1_000_000 && File(dir, "config.json").isFile &&
                File(dir, "phonemizer/lexicon.tsv").length() > 1_000_000 && File(dir, "phonemizer/letters.txt").isFile
        SpeechModelId.KOKORO_82M ->
            File(dir, "model.onnx").length() > 100_000_000 && File(dir, "voices.bin").isFile &&
                File(dir, "tokens.txt").isFile && File(dir, "lexicon-us-en.txt").isFile &&
                File(dir, "espeak-ng-data").isDirectory
        SpeechModelId.VOICE_FOLLOW ->
            File(dir, "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx").length() > 10_000_000 &&
                File(dir, "decoder-epoch-99-avg-1-chunk-16-left-128.onnx").isFile &&
                File(dir, "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx").isFile && File(dir, "tokens.txt").isFile
    }

    private suspend fun installTiny(context: Context, staging: File) {
        val files = listOf(
            "onnx/model.onnx" to "model.onnx",
            "config.json" to "config.json",
            "phonemizer/lexicon.tsv" to "phonemizer/lexicon.tsv",
        )
        files.forEachIndexed { index, (remote, local) ->
            val url = "https://huggingface.co/n4ze3m/tiny-voca/resolve/$TINY_REVISION/$remote?download=true"
            download(url, File(staging, local), SpeechModelId.TINY_VOCA, index + 1, files.size)
        }
        val data = File(staging, "phonemizer").apply { mkdirs() }
        context.assets.open("tts/tiny-voca/letters.txt").use { input ->
            File(data, "letters.txt").outputStream().use { output -> input.copyTo(output) }
        }
        check(sha256(File(staging, "model.onnx")) == "fe6d918791a15b82e37465981d7f27a070e46b46635e5a3482fc8dff87a1ae46") {
            "Tiny Voca model checksum didn't match."
        }
    }

    private suspend fun installArchive(
        context: Context,
        id: SpeechModelId,
        staging: File,
        url: String,
        archiveRoot: String,
        reserveBytes: Long,
        allow: (String) -> Boolean,
    ) {
        val archive = File(root(context), "." + id.name.lowercase() + ".tar.bz2.part")
        try {
            archive.delete()
            download(url, archive, id, 1, 2, reserveBytes)
            post(id, SpeechModelProgress(SpeechModelPhase.EXTRACTING, fileName = "Installing model files…", step = 2, stepCount = 2))
            unpack(archive, staging, archiveRoot, allow)
        } finally {
            archive.delete()
        }
    }

    private suspend fun download(
        url: String,
        target: File,
        id: SpeechModelId,
        step: Int,
        count: Int,
        reserveBytes: Long = 16L * 1024 * 1024,
    ) {
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        part.delete()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Artefact-Android/3")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Server returned HTTP " + connection.responseCode + "." }
            val total = connection.contentLengthLong
            val free = StatFs(target.parentFile!!.absolutePath).availableBytes
            if (total > 0 && free < total + reserveBytes) throw IllegalStateException("Not enough free phone storage for this model.")
            var read = 0L
            var lastUpdate = 0L
            connection.inputStream.buffered().use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        read += n
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastUpdate >= 200 || (total > 0 && read == total)) {
                            post(id, SpeechModelProgress(SpeechModelPhase.DOWNLOADING, target.name, read, total, step, count))
                            lastUpdate = now
                        }
                    }
                    output.fd.sync()
                }
            }
            check(part.length() > 0 && (total < 0 || part.length() == total)) { "The download ended early. Try again." }
            check(part.renameTo(target)) { "Couldn't save the downloaded model file." }
        } finally {
            connection.disconnect()
            part.delete()
        }
    }

    private suspend fun unpack(archive: File, destination: File, archiveRoot: String, allow: (String) -> Boolean) {
        val base = destination.canonicalFile
        var expanded = 0L
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)), true)).use { tar ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = tar.nextTarEntry ?: break
                if (!entry.isFile || entry.isSymbolicLink || entry.isLink) continue
                val name = entry.name.replace('\\', '/')
                val prefix = archiveRoot + "/"
                if (!name.startsWith(prefix)) continue
                val relative = name.removePrefix(prefix)
                if (relative.isBlank() || !allow(relative)) continue
                val outputRelative = if (relative.startsWith("espeak-ng-data/")) relative else relative.substringAfterLast('/')
                val output = File(base, outputRelative).canonicalFile
                check(output.path.startsWith(base.path + File.separator)) { "The archive contains an unsafe path." }
                output.parentFile?.mkdirs()
                FileOutputStream(output).buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = tar.read(buffer)
                        if (n < 0) break
                        expanded += n
                        check(expanded <= 1_500L * 1024 * 1024) { "The model archive is larger than expected." }
                        out.write(buffer, 0, n)
                    }
                }
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun post(id: SpeechModelId, value: SpeechModelProgress?) {
        mutableProgress.value = if (value == null) mutableProgress.value - id else mutableProgress.value + (id to value)
    }
}
