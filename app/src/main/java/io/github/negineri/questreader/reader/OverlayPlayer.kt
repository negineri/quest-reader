package io.github.negineri.questreader.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Media Overlays の音声の区間を順に再生する。
 *
 * 音声は EPUB の中にあるので、[load] で取り出して一時ファイルに書き、[MediaPlayer] で
 * clipBegin から clipEnd まで流す。全部流し終えると [onFinished] を呼ぶ (自動ページ送りに使う)。
 */
class OverlayPlayer(
    context: Context,
    private val scope: CoroutineScope,
    private val load: suspend (path: String) -> ByteArray?,
    private val onFinished: () -> Unit,
) {
    private val cacheDir = File(context.cacheDir, "overlay-audio").apply { mkdirs() }
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var queue: List<OverlayClip> = emptyList()
    private var index = 0
    private var job: Job? = null

    /** 再生中 (一時停止中でない) か。 */
    var playing by mutableStateOf(false)
        private set

    /** 再生するものがあるか。 */
    var hasClips by mutableStateOf(false)
        private set

    /** [clips] を最初から再生する。空なら止めるだけ。 */
    fun play(clips: List<OverlayClip>) {
        stop()
        queue = clips
        index = 0
        hasClips = clips.isNotEmpty()
        if (clips.isNotEmpty()) startCurrent()
    }

    fun togglePause() {
        val p = player
        when {
            p == null && hasClips -> { index = 0; startCurrent() }
            p == null -> Unit
            p.isPlaying -> { p.pause(); playing = false }
            else -> { p.start(); playing = true; watchEnd() }
        }
    }

    fun stop() {
        job?.cancel()
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        playing = false
    }

    fun release() {
        stop()
        queue = emptyList()
        hasClips = false
    }

    private fun startCurrent() {
        val clip = queue.getOrNull(index) ?: run { finishAll(); return }
        job?.cancel()
        job = scope.launch {
            val file = withContext(Dispatchers.IO) { cachedFile(clip.audio) } ?: run { next(); return@launch }
            val p = MediaPlayer()
            try {
                p.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                p.setDataSource(file.path)
                withContext(Dispatchers.IO) { p.prepare() }
            } catch (e: Exception) {
                p.release()
                next()
                return@launch
            }
            player?.release()
            player = p
            p.setOnCompletionListener { next() }
            p.seekTo((clip.begin * 1000).toInt())
            p.start()
            playing = true
            watchEnd()
        }
    }

    /** clipEnd があるときは、その位置で次の区間に移る。 */
    private fun watchEnd() {
        handler.removeCallbacksAndMessages(null)
        val end = queue.getOrNull(index)?.end ?: return
        val check = object : Runnable {
            override fun run() {
                val p = player ?: return
                if (!p.isPlaying) return
                if (p.currentPosition >= end * 1000 - 20) next() else handler.postDelayed(this, 50)
            }
        }
        handler.post(check)
    }

    private fun next() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        index++
        if (index < queue.size) startCurrent() else finishAll()
    }

    private fun finishAll() {
        playing = false
        onFinished()
    }

    private suspend fun cachedFile(path: String): File? {
        val name = MessageDigest.getInstance("SHA-1").digest(path.toByteArray())
            .joinToString("") { "%02x".format(it) } + "." + path.substringAfterLast('.', "bin")
        val file = File(cacheDir, name)
        if (file.isFile) return file
        val bytes = load(path) ?: return null
        val tmp = File(cacheDir, "$name.part")
        tmp.writeBytes(bytes)
        return if (tmp.renameTo(file)) file else null
    }

    /** 本を閉じたら一時ファイルを消す (別の本の同じパスと混ざらないように)。 */
    fun clearCache() {
        cacheDir.listFiles()?.forEach { it.delete() }
    }
}
