package io.github.negineri.questreader.reader

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.ThrowableError
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.http.HttpClient
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.http.HttpRequest
import org.readium.r2.shared.util.http.HttpResponse
import org.readium.r2.shared.util.http.HttpStatus
import org.readium.r2.shared.util.http.HttpStreamResponse
import org.readium.r2.shared.util.http.HttpTry
import org.readium.r2.shared.util.mediatype.MediaType
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Readium の HTTP 取得をアプリの OkHttpClient で行う。
 *
 * カタログと同じクライアントを使うので、Basic 認証は閲覧中のサーバーへのリクエストにだけ付く
 * ([io.github.negineri.questreader.opds.AuthInterceptor])。
 * サーバー上の EPUB を Range リクエストで少しずつ読むときに使う。
 */
class OkHttpReadiumClient(private val http: OkHttpClient) : HttpClient {

    override suspend fun stream(request: HttpRequest): HttpTry<HttpStreamResponse> {
        val method = when (request.method) {
            HttpRequest.Method.GET -> "GET"
            HttpRequest.Method.HEAD -> "HEAD"
            else -> return Try.failure(HttpError.IO(IOException("Unsupported method ${request.method}")))
        }
        val builder = Request.Builder().url(request.url.toString()).method(method, null)
        for ((name, values) in request.headers) {
            values.forEach { builder.addHeader(name, it) }
        }
        val client = if (request.connectTimeout != null || request.readTimeout != null) {
            http.newBuilder().apply {
                request.connectTimeout?.let { connectTimeout(it.inWholeMilliseconds, TimeUnit.MILLISECONDS) }
                request.readTimeout?.let { readTimeout(it.inWholeMilliseconds, TimeUnit.MILLISECONDS) }
            }.build()
        } else {
            http
        }

        val response = try {
            client.newCall(builder.build()).await()
        } catch (e: UnknownHostException) {
            return Try.failure(HttpError.Unreachable(ThrowableError(e)))
        } catch (e: SSLException) {
            return Try.failure(HttpError.SslHandshake(ThrowableError(e)))
        } catch (e: InterruptedIOException) {
            return Try.failure(HttpError.Timeout(ThrowableError(e)))
        } catch (e: IOException) {
            Log.w(TAG, "$method ${request.url} failed", e)
            return Try.failure(HttpError.IO(e))
        }
        Log.d(
            TAG,
            "$method ${response.request.url.encodedPath} range=${request.headers["Range"] ?: request.headers["range"]} " +
                "-> ${response.code} len=${response.header("Content-Length")} cr=${response.header("Content-Range")}",
        )

        val mediaType = response.header("Content-Type")?.let { MediaType(it) }
        if (!response.isSuccessful) {
            val body = withContext(Dispatchers.IO) {
                runCatching { response.body.bytes() }.getOrNull()
            }
            response.close()
            return Try.failure(HttpError.ErrorResponse(HttpStatus(response.code), mediaType, body))
        }

        val readiumResponse = HttpResponse(
            request = request,
            url = AbsoluteUrl(response.request.url.toString()) ?: request.url,
            statusCode = HttpStatus(response.code),
            headers = response.headers.toMultimap(),
            mediaType = mediaType,
        )
        return Try.success(HttpStreamResponse(readiumResponse, response.body.byteStream()))
    }

    private companion object {
        const val TAG = "QuestReaderHttp"
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                cont.resume(response)
            }

            override fun onFailure(call: Call, e: IOException) {
                cont.resumeWithException(e)
            }
        })
    }
}
