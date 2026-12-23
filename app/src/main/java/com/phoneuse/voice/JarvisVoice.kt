package com.phoneuse.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.phoneuse.app.AppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Jarvis's own voice: "Alan", a British voice that runs on the phone itself. It is fetched once, when the user asks
 * for it, and needs no connection after that. While he speaks, [level] follows the loudness, so his eye can too.
 */
object JarvisVoice {
    sealed interface State {
        data object Missing : State
        /** [part] 0..1 of the download; 1 while the files are unpacked. */
        data class Fetching(val part: Float) : State
        data object Ready : State
        data class Failed(val reason: String) : State
    }

    private const val TAG = "JarvisVoice"
    /** "alan-1" was the half-precision file, which ARM processors cannot run. */
    private const val NAME = "alan-2"
    private const val OLD_NAME = "alan-1"
    private const val URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_GB-alan-medium.tar.bz2"
    private const val SHA256 = "a48d4017da0f77668b27bed63fe6e04dd64c6397e1fadad4f460efb0ef7c9012"
    const val SIZE_MB = 64
    private const val MODEL = "en_GB-alan-medium.onnx"

    /** A little slower than he comes, which suits a calm assistant. */
    private const val SPEED = 0.96f
    private const val STEP = 512
    private const val KEEP_LOADED_MS = 4 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The engine is used by one thread at a time. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val engineThread = Dispatchers.Default.limitedParallelism(1)
    private var engine: OfflineTts? = null
    private var release: Job? = null

    private val _state = MutableStateFlow<State?>(null)

    /** Null until [check] has looked on the disk. */
    val state: StateFlow<State?> = _state.asStateFlow()

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    @Volatile private var talk: Job? = null
    private var fetch: Job? = null

    private fun home(context: Context) = File(context.applicationContext.filesDir, "voice/$NAME")

    /** Whether his voice is on this phone. Cheap enough to ask before each reply. */
    fun ready(context: Context): Boolean {
        if (_state.value == null) check(context)
        return _state.value == State.Ready
    }

    fun check(context: Context) {
        if (_state.value is State.Fetching) return
        _state.value = if (File(home(context), MODEL).isFile) State.Ready else State.Missing
        // Whoever fetched the voice that could not speak gets the one that can, once there is Wi-Fi.
        val old = File(home(context).parentFile, OLD_NAME)
        if (old.exists() && _state.value == State.Missing) {
            val net = context.applicationContext.getSystemService(android.net.ConnectivityManager::class.java)
            if (net?.isActiveNetworkMetered == false) download(context)
        }
    }

    // ---- getting the voice --------------------------------------------------------------------------------------

    /** Fetches and unpacks the voice. A download that stops half way goes on from there next time. */
    @Synchronized
    fun download(context: Context) {
        if (fetch?.isActive == true || _state.value == State.Ready) return
        val app = context.applicationContext
        _state.value = State.Fetching(0f)
        fetch = scope.launch(Dispatchers.IO) {
            _state.value = try {
                val file = File(app.cacheDir, "voice-$NAME.part")
                fetchTo(file)
                if (sha256(file) != SHA256) {
                    file.delete()
                    throw IOException("the voice file arrived damaged")
                }
                _state.value = State.Fetching(1f)
                unpack(file, home(app))
                file.delete()
                File(home(app).parentFile, OLD_NAME).deleteRecursively()
                State.Ready
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "fetching the voice failed", e)
                State.Failed(e.message ?: "download failed")
            }
        }
    }

    private suspend fun fetchTo(file: File) {
        val http = AppGraph.http.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        val have = if (file.isFile) file.length() else 0L
        val request = Request.Builder().url(URL).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        http.newCall(request).execute().use { r ->
            if (r.code == 416) return // Already whole; the checksum decides.
            if (!r.isSuccessful) throw IOException("the server answered ${r.code}")
            val body = r.body ?: throw IOException("empty answer")
            val resumed = r.code == 206
            var done = if (resumed) have else 0L
            val total = done + body.contentLength().coerceAtLeast(1L)
            java.io.FileOutputStream(file, resumed).use { out ->
                val buf = ByteArray(64 * 1024)
                val input = body.byteStream()
                while (true) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    _state.value = State.Fetching((done.toFloat() / total).coerceIn(0f, 0.99f))
                }
            }
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { s ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Unpacks into a side folder that takes the real name only when complete, so a voice is whole or absent. */
    private fun unpack(archive: File, target: File) {
        val side = File(target.path + ".new")
        side.deleteRecursively()
        val root = side.canonicalFile
        TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered())).use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                val path = e.name.substringAfter('/', "")
                if (path.isEmpty() || e.isDirectory) continue
                // He only needs English; the other languages' word lists are most of the archive.
                if (path.endsWith("_dict") && !path.endsWith("/en_dict")) continue
                val file = File(side, path).canonicalFile
                if (!file.path.startsWith(root.path + File.separator)) throw IOException("bad path in the voice file")
                file.parentFile?.mkdirs()
                file.outputStream().use { tar.copyTo(it) }
            }
        }
        if (!File(side, MODEL).isFile) throw IOException("the voice file is incomplete")
        target.deleteRecursively()
        if (!side.renameTo(target)) throw IOException("couldn't store the voice")
    }

    /** Takes the voice off the phone; the phone's own voice is used again. */
    fun remove(context: Context) {
        stop()
        val dir = home(context)
        scope.launch(engineThread) {
            free()
            dir.deleteRecursively()
            _state.value = State.Missing
        }
    }

    // ---- speaking -----------------------------------------------------------------------------------------------

    /** Loads the voice ahead of time, so the first word comes sooner. */
    fun warm(context: Context) {
        if (!ready(context)) return
        val app = context.applicationContext
        scope.launch(engineThread) {
            runCatching { load(app) }.onFailure {
                Log.w(TAG, "loading the voice failed", it)
                _state.value = State.Failed(it.message?.take(120) ?: it.javaClass.simpleName)
            }
            scheduleRelease()
        }
    }

    private fun load(context: Context): OfflineTts = engine ?: run {
        val dir = home(context)
        val vits = OfflineTtsVitsModelConfig(
            model = File(dir, MODEL).path, tokens = File(dir, "tokens.txt").path, dataDir = File(dir, "espeak-ng-data").path,
        )
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        OfflineTts(config = OfflineTtsConfig(model = OfflineTtsModelConfig(vits = vits, numThreads = threads))).also { engine = it }
    }

    private fun free() {
        engine?.let { runCatching { it.release() } }
        engine = null
    }

    @Synchronized
    private fun scheduleRelease() {
        release?.cancel()
        release = scope.launch {
            delay(KEEP_LOADED_MS)
            withContext(engineThread) { if (!_speaking.value) free() }
        }
    }

    /** Says [text], replacing what was being said. [onFailed] runs when the voice cannot be used after all. */
    @Synchronized
    fun speak(context: Context, text: String, onFailed: () -> Unit = {}) {
        val pieces = SpokenText.pieces(text)
        if (pieces.isEmpty()) return
        val before = talk
        val app = context.applicationContext
        _speaking.value = true
        talk = scope.launch {
            before?.cancel()
            before?.join()
            val me = kotlin.coroutines.coroutineContext[Job]
            try {
                release?.cancel()
                say(app, pieces)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Also an UnsatisfiedLinkError on a phone the engine was not built for.
                Log.w(TAG, "speaking failed", e)
                // Said where it can be seen (the room and Settings), not hidden behind the phone's own voice.
                _state.value = State.Failed(e.message?.take(120) ?: e.javaClass.simpleName)
                onFailed()
            } finally {
                if (talk === me || talk == null) {
                    _speaking.value = false
                    _level.value = 0f
                }
                scheduleRelease()
            }
        }
    }

    @Synchronized
    fun stop() {
        talk?.cancel()
        talk = null
        _speaking.value = false
        _level.value = 0f
    }

    private suspend fun say(context: Context, pieces: List<String>) = coroutineScope {
        val rate = withContext(engineThread) { load(context).sampleRate() }
        // One sentence plays while the next is made.
        val ready = Channel<FloatArray>(2)
        launch(engineThread) {
            try {
                for (p in pieces) {
                    if (!isActive) break
                    ready.send(load(context).generate(p, 0, SPEED).samples)
                }
            } finally {
                ready.close()
            }
        }
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val audio = context.getSystemService(AudioManager::class.java)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(min, rate * 4 / 3)).setTransferMode(AudioTrack.MODE_STREAM).build()
        val loud = java.util.concurrent.CopyOnWriteArrayList<FloatArray>()
        val lamp = launch {
            while (isActive) {
                // The loudness of what is coming out of the speaker now, not of what was just written.
                var at = (track.playbackHeadPosition.toLong() and 0xffffffffL).toInt() / STEP
                var now = 0f
                for (e in loud) {
                    if (at < e.size) { now = e[at]; break }
                    at -= e.size
                }
                _level.value = now
                delay(28)
            }
        }
        try {
            audio?.requestAudioFocus(focus)
            track.play()
            var written = 0L
            withContext(Dispatchers.IO) {
                for (samples in ready) {
                    // Whole steps, plus a breath between sentences, keep the loudness in line with the sound.
                    val gap = rate / 6
                    val padded = samples.copyOf((samples.size + gap + STEP - 1) / STEP * STEP)
                    loud += SpokenText.envelope(padded, STEP)
                    var from = 0
                    while (from < padded.size) {
                        ensureActive()
                        val n = track.write(padded, from, minOf(STEP * 4, padded.size - from), AudioTrack.WRITE_BLOCKING)
                        if (n < 0) throw IOException("audio write $n")
                        from += n
                        written += n
                    }
                }
            }
            // Let the last words out before the track goes.
            track.stop()
            var waited = 0
            while ((track.playbackHeadPosition.toLong() and 0xffffffffL) < written && track.playState == AudioTrack.PLAYSTATE_STOPPED && waited < 1500) {
                delay(40)
                waited += 40
            }
        } finally {
            lamp.cancel()
            runCatching { track.pause(); track.flush() }
            track.release()
            audio?.abandonAudioFocusRequest(focus)
        }
    }
}
