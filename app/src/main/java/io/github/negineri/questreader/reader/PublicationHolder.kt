package io.github.negineri.questreader.reader

import android.content.Context
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

/**
 * Readium で本を開き、ReaderActivity に渡すまで保持する。
 *
 * Publication は Parcelable にできないため、Activity 間ではこのオブジェクト経由で渡す。
 * プロセスが破棄されると中身は消えるので、ReaderActivity はその場合に閉じる。
 */
class PublicationHolder(context: Context) {

    private val httpClient = DefaultHttpClient()
    private val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
    private val opener = PublicationOpener(
        publicationParser = DefaultPublicationParser(
            context,
            httpClient = httpClient,
            assetRetriever = assetRetriever,
            pdfFactory = null,
        ),
    )

    data class Opened(val key: String, val title: String, val publication: Publication)

    var current: Opened? = null
        private set

    suspend fun open(key: String, file: File): Result<Opened> {
        close()
        val asset = assetRetriever.retrieve(file).getOrElse {
            return Result.failure(Exception("ファイルを読み込めませんでした: ${it.message}"))
        }
        val publication = opener.open(asset, allowUserInteraction = false).getOrElse {
            asset.close()
            return Result.failure(Exception("本を開けませんでした: ${it.message}"))
        }
        if (!publication.conformsTo(Publication.Profile.EPUB)) {
            publication.close()
            return Result.failure(Exception("EPUB 以外の形式にはまだ対応していません"))
        }
        val opened = Opened(key, publication.metadata.title.orEmpty(), publication)
        current = opened
        return Result.success(opened)
    }

    fun close() {
        current?.publication?.close()
        current = null
    }
}
