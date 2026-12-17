package io.github.negineri.questreader.reader

import android.content.Context
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.ReadingProgression
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import okhttp3.OkHttpClient
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.asset.Asset
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

/**
 * Readium で本を開き、ReaderActivity に渡すまで保持する。
 *
 * Publication は Parcelable にできないため、Activity 間ではこのオブジェクト経由で渡す。
 * プロセスが破棄されると中身は消えるので、ReaderActivity はその場合に閉じる。
 */
class PublicationHolder(context: Context, private val http: OkHttpClient) {

    private val httpClient = OkHttpReadiumClient(http)
    private val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
    private val opener = PublicationOpener(
        publicationParser = DefaultPublicationParser(
            context,
            httpClient = httpClient,
            assetRetriever = assetRetriever,
            pdfFactory = null,
        ),
    )

    data class Opened(val key: String, val title: String, val publication: Publication) {
        /** 固定レイアウト (コミックなど) か。表示に使うナビゲーターが変わる。 */
        val isFixedLayout: Boolean get() = publication.metadata.layout == Layout.FIXED

        /** 右から左に読む本 (縦書き、日本のコミック) か。ページ送りボタンの左右を入れ替える。 */
        val isRtl: Boolean get() = publication.metadata.readingProgression == ReadingProgression.RTL
    }

    var current: Opened? = null
        private set

    suspend fun open(key: String, file: File): Result<Opened> {
        close()
        val asset = assetRetriever.retrieve(file).getOrElse {
            return Result.failure(Exception("ファイルを読み込めませんでした: ${it.message}"))
        }
        return open(key, asset)
    }

    /**
     * サーバー上の EPUB をダウンロードせずに開く。
     *
     * ZIP の目次と、表示するページ・音声のエントリーだけを HTTP の Range リクエストで取ってくる。
     * サーバーが Range に対応していないと開けない。
     */
    suspend fun openRemote(key: String, url: String): Result<Opened> {
        close()
        val absolute = AbsoluteUrl(url)
            ?: return Result.failure(Exception("本の URL が正しくありません"))
        return try {
            val resource = RangeResource(absolute, http, MediaType.EPUB)
            val asset = assetRetriever.retrieve(resource, MediaType.EPUB).getOrElse {
                return Result.failure(Exception("サーバーの本を読み込めませんでした: ${describe(it)}"))
            }
            open(key, asset)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.failure(e)
        }
    }

    private suspend fun open(key: String, asset: Asset): Result<Opened> {
        val publication = opener.open(asset, allowUserInteraction = false).getOrElse {
            asset.close()
            return Result.failure(Exception("本を開けませんでした: ${describe(it)}"))
        }
        if (!publication.conformsTo(Publication.Profile.EPUB)) {
            publication.close()
            return Result.failure(Exception("EPUB 以外の形式にはまだ対応していません"))
        }
        val opened = Opened(key, publication.metadata.title.orEmpty(), publication)
        current = opened
        return Result.success(opened)
    }

    /** Readium のエラーは原因が cause に入れ子になっているので、ログで追えるようにたどって並べる。 */
    private fun describe(error: org.readium.r2.shared.util.Error): String =
        generateSequence(error) { it.cause }.take(6).joinToString(" <- ") { "${it::class.simpleName}: ${it.message}" }

    fun close() {
        current?.publication?.close()
        current = null
    }
}
