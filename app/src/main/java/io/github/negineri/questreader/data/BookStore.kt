package io.github.negineri.questreader.data

import android.content.Context
import io.github.negineri.questreader.opds.OpdsException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * ダウンロードした本と読書位置を端末内に保存する。
 *
 * 本は `files/books/<server id>/<sha256(book id)>.epub` に置く。
 */
class BookStore(context: Context, private val http: OkHttpClient) {

    private val root = File(context.filesDir, "books")
    private val progress = context.getSharedPreferences("progress", Context.MODE_PRIVATE)
    private val settings = context.getSharedPreferences("reader", Context.MODE_PRIVATE)

    fun key(serverId: String, bookId: String): String = "$serverId/${sha256(bookId)}"

    fun file(key: String): File = File(root, "$key.epub")

    fun isDownloaded(key: String): Boolean = file(key).isFile

    /**
     * [url] からダウンロードする。既にあれば何もしない。
     * [onProgress] には 0.0〜1.0 (サイズ不明なら null) が渡る。
     */
    suspend fun download(key: String, url: String, onProgress: (Float?) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dest = file(key)
            if (dest.isFile) return@withContext dest
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, dest.name + ".part")
            try {
                http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    when {
                        response.code == 401 -> throw OpdsException.Unauthorized()
                        response.code == 429 -> throw OpdsException.RateLimited(response.header("Retry-After"))
                        !response.isSuccessful -> throw OpdsException.Http(response.code)
                    }
                    val total = response.body.contentLength().takeIf { it > 0 }
                    response.body.byteStream().use { input ->
                        tmp.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var read = 0L
                            var lastReported = -1
                            while (true) {
                                ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                read += n
                                if (total == null) {
                                    onProgress(null)
                                } else {
                                    val percent = (read * 100 / total).toInt()
                                    if (percent != lastReported) {
                                        lastReported = percent
                                        onProgress(read.toFloat() / total)
                                    }
                                }
                            }
                        }
                    }
                }
                if (!tmp.renameTo(dest)) throw IOException("ファイルを保存できませんでした")
                dest
            } catch (e: IOException) {
                tmp.delete()
                throw OpdsException.Network(e)
            } catch (e: Throwable) {
                tmp.delete()
                throw e
            }
        }

    fun delete(key: String) {
        file(key).delete()
        progress.edit().remove(key).apply()
    }

    /** 読書位置 (Readium の Locator の JSON)。 */
    fun loadLocator(key: String): String? = progress.getString(key, null)

    fun saveLocator(key: String, json: String) {
        progress.edit().putString(key, json).apply()
    }

    /** ストリーミングで最後に開いていたページ (0 始まり) と保存時刻。 */
    data class StreamProgress(val page: Int, val savedAt: Long)

    fun loadStreamProgress(key: String): StreamProgress? {
        val page = progress.getInt("stream:$key", -1).takeIf { it >= 0 } ?: return null
        return StreamProgress(page, progress.getLong("stream-at:$key", 0))
    }

    fun saveStreamProgress(key: String, page: Int) {
        progress.edit()
            .putInt("stream:$key", page)
            .putLong("stream-at:$key", System.currentTimeMillis())
            .apply()
    }

    /** 読書画面を没入モード (曲面パネル) で開くか。 */
    var immersive: Boolean
        get() = settings.getBoolean("immersive", true)
        set(value) {
            settings.edit().putBoolean("immersive", value).apply()
        }

    /** 没入モードのパネルの横幅 (視野角, 度)。 */
    var immersiveAngle: Float
        get() = settings.getFloat("immersiveAngle", 100f)
        set(value) {
            settings.edit().putFloat("immersiveAngle", value).apply()
        }

    /** 没入モードのパネルまでの距離 (= 円筒の半径, m)。 */
    var immersiveDistance: Float
        get() = settings.getFloat("immersiveDistance", 1.6f)
        set(value) {
            settings.edit().putFloat("immersiveDistance", value).apply()
        }

    /** 音声付きの本 (Media Overlays) の音声を流すか。 */
    var overlayAudio: Boolean
        get() = settings.getBoolean("overlayAudio", true)
        set(value) {
            settings.edit().putBoolean("overlayAudio", value).apply()
        }

    /** 音声を流し終えたら自動でページを送るか。 */
    var overlayAutoAdvance: Boolean
        get() = settings.getBoolean("overlayAutoAdvance", true)
        set(value) {
            settings.edit().putBoolean("overlayAutoAdvance", value).apply()
        }

    /** 横長のパネルで縦長のページを 2 枚並べるか。 */
    var spreads: Boolean
        get() = settings.getBoolean("spreads", true)
        set(value) {
            settings.edit().putBoolean("spreads", value).apply()
        }

    /** ストリーミングで右から左に読むか (本ごと)。既定は日本のコミックに合わせて右開き。 */
    fun isRtl(key: String): Boolean = settings.getBoolean("rtl:$key", true)

    fun setRtl(key: String, rtl: Boolean) {
        settings.edit().putBoolean("rtl:$key", rtl).apply()
    }

    var fontSize: Double
        get() = settings.getFloat("fontSize", 1.0f).toDouble()
        set(value) {
            settings.edit().putFloat("fontSize", value.toFloat()).apply()
        }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
