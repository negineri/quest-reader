package io.github.negineri.questreader.reader

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.DebugError
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.http.HttpStatus
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.mediaType
import java.io.IOException

/**
 * サーバー上のファイルを、HTTP の Range リクエストでブロック単位に取ってきて読む Readium の [Resource]。
 *
 * Readium 標準の HttpResource は「指定位置から最後まで」のリクエストを出し、離れた位置を読むたびに
 * 接続を切って張り直す。EPUB の ZIP ではページ・画像・音声のエントリーが離れて並ぶので、それだと遅い。
 * ここでは範囲を区切って取り (接続を使い回せる)、取ったブロックはメモリに残して使い回す。
 */
class RangeResource(
    private val url: AbsoluteUrl,
    private val http: OkHttpClient,
    private val mediaType: MediaType? = null,
) : Resource {

    override val sourceUrl: AbsoluteUrl get() = url

    private val mutex = Mutex()
    private var length: Long? = null

    /** ブロック番号 → 中身。古いものから捨てる。 */
    private val blocks = object : LinkedHashMap<Long, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean =
            size > MAX_BLOCKS
    }

    override suspend fun properties(): Try<Resource.Properties, ReadError> =
        Try.success(Resource.Properties { mediaType = this@RangeResource.mediaType })

    override suspend fun length(): Try<Long, ReadError> = mutex.withLock { lengthLocked() }

    override suspend fun read(range: LongRange?): Try<ByteArray, ReadError> = mutex.withLock {
        val total = lengthLocked().getOrElse { return@withLock Try.failure(it) }
        val first = (range?.first ?: 0L).coerceAtLeast(0L)
        val last = (range?.last ?: (total - 1)).coerceAtMost(total - 1)
        if (total == 0L || first > last) return@withLock Try.success(ByteArray(0))

        val firstBlock = first / BLOCK_SIZE
        val lastBlock = last / BLOCK_SIZE
        try {
            fetchMissing(firstBlock, lastBlock, total)
        } catch (e: ReadException) {
            return@withLock Try.failure(e.error)
        }

        val out = ByteArray((last - first + 1).toInt())
        var written = 0
        for (b in firstBlock..lastBlock) {
            val block = blocks[b] ?: return@withLock Try.failure(
                ReadError.Decoding(DebugError("Block $b was evicted while reading")),
            )
            val blockStart = b * BLOCK_SIZE
            val from = (maxOf(first, blockStart) - blockStart).toInt()
            val to = (minOf(last, blockStart + block.size - 1) - blockStart).toInt()
            System.arraycopy(block, from, out, written, to - from + 1)
            written += to - from + 1
        }
        Try.success(out)
    }

    override fun close() {
        blocks.clear()
    }

    /** 足りないブロックを、続いている所はまとめて 1 回のリクエストで取る。少し先まで読んでおく。 */
    private suspend fun fetchMissing(firstBlock: Long, lastBlock: Long, total: Long) {
        val lastBlockOfFile = (total - 1) / BLOCK_SIZE
        var b = firstBlock
        while (b <= lastBlock) {
            if (blocks.containsKey(b)) {
                b++
                continue
            }
            var end = b
            while (end + 1 <= lastBlock && !blocks.containsKey(end + 1)) end++
            // 続けて読まれることが多いので、足りない分の後ろも少し先読みする
            var ahead = 0
            while (ahead < READ_AHEAD_BLOCKS && end + 1 <= lastBlockOfFile && !blocks.containsKey(end + 1)) {
                end++
                ahead++
            }
            fetch(b, end, total)
            b = end + 1
        }
    }

    private suspend fun fetch(fromBlock: Long, toBlock: Long, total: Long) = withContext(Dispatchers.IO) {
        val start = fromBlock * BLOCK_SIZE
        val end = minOf((toBlock + 1) * BLOCK_SIZE, total) - 1
        val request = Request.Builder().url(url.toString()).header("Range", "bytes=$start-$end").build()
        val body = try {
            http.newCall(request).execute().use { response ->
                Log.d(TAG, "GET ${response.request.url.encodedPath} bytes=$start-$end -> ${response.code}")
                when {
                    response.code == 206 -> response.body.bytes()
                    response.code == 200 && start == 0L && end == total - 1 -> response.body.bytes()
                    response.code == 200 -> throw ReadException(
                        ReadError.UnsupportedOperation(DebugError("Server does not support range requests")),
                    )
                    else -> throw ReadException(
                        ReadError.Access(HttpError.ErrorResponse(HttpStatus(response.code))),
                    )
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "GET bytes=$start-$end failed", e)
            throw ReadException(ReadError.Access(HttpError.IO(e)))
        }
        if (body.size.toLong() != end - start + 1) {
            throw ReadException(
                ReadError.Decoding(DebugError("Expected ${end - start + 1} bytes, got ${body.size}")),
            )
        }
        for (b in fromBlock..toBlock) {
            val from = ((b - fromBlock) * BLOCK_SIZE).toInt()
            val to = minOf(from + BLOCK_SIZE.toInt(), body.size)
            blocks[b] = body.copyOfRange(from, to)
        }
    }

    private suspend fun lengthLocked(): Try<Long, ReadError> {
        length?.let { return Try.success(it) }
        return withContext(Dispatchers.IO) {
            try {
                // HEAD ではなく先頭 1 バイトの Range で全体の長さを知る (Range に対応しているかも同時に分かる)
                val request = Request.Builder().url(url.toString()).header("Range", "bytes=0-0").build()
                http.newCall(request).execute().use { response ->
                    Log.d(TAG, "GET ${response.request.url.encodedPath} bytes=0-0 -> ${response.code} ${response.header("Content-Range")}")
                    if (response.code != 206) {
                        val error = if (response.isSuccessful) {
                            ReadError.UnsupportedOperation(DebugError("Server does not support range requests"))
                        } else {
                            ReadError.Access(HttpError.ErrorResponse(HttpStatus(response.code)))
                        }
                        return@withContext Try.failure(error)
                    }
                    val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                        ?: return@withContext Try.failure(
                            ReadError.UnsupportedOperation(DebugError("Missing total length in Content-Range")),
                        )
                    length = total
                    Try.success(total)
                }
            } catch (e: IOException) {
                Log.w(TAG, "GET bytes=0-0 failed", e)
                Try.failure(ReadError.Access(HttpError.IO(e)))
            }
        }
    }

    private class ReadException(val error: ReadError) : Exception(error.message)

    private companion object {
        const val TAG = "QuestReaderRange"
        const val BLOCK_SIZE = 512L * 1024
        const val READ_AHEAD_BLOCKS = 2

        /** 512 KiB × 96 = 48 MiB まで手元に残す。 */
        const val MAX_BLOCKS = 96
    }
}
