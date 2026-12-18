package io.github.negineri.questreader.opds

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.readium.r2.opds.OPDS1Parser
import org.readium.r2.shared.opds.Feed
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl
import java.io.IOException

/** OPDS の取得に失敗した理由。UI でそのまま表示できる文言を持つ。 */
sealed class OpdsException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Unauthorized : OpdsException("ユーザー名またはアプリパスワードが正しくありません")
    class RateLimited(retryAfter: String?) :
        OpdsException("認証の失敗が続いたため一時的に拒否されています" + (retryAfter?.let { " (${it} 秒後に再試行できます)" } ?: ""))
    class Http(code: Int) : OpdsException("サーバーがエラーを返しました (HTTP $code)")
    class Network(cause: IOException) : OpdsException("サーバーに接続できません: ${cause.message}", cause)
    class NotOpds(cause: Throwable?) : OpdsException("OPDS カタログとして読めませんでした", cause)
}

/**
 * OPDS 1.x カタログを取得してアプリ用のモデルに変換する。
 * 認証は [AuthInterceptor] を組み込んだ [http] が行う。
 */
class OpdsClient(private val http: OkHttpClient) {

    suspend fun fetch(url: String): CatalogPage = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/atom+xml, application/xml;q=0.9, */*;q=0.1")
            .build()
        val (finalUrl, body) = try {
            http.newCall(request).execute().use { response ->
                checkStatus(response)
                response.request.url.toString() to response.body.bytes()
            }
        } catch (e: IOException) {
            throw OpdsException.Network(e)
        }
        val feed = try {
            val readiumUrl = AbsoluteUrl(finalUrl) ?: throw IllegalArgumentException("invalid url: $finalUrl")
            OPDS1Parser.parse(body, readiumUrl).feed
        } catch (e: Exception) {
            throw OpdsException.NotOpds(e)
        } ?: throw OpdsException.NotOpds(null)

        toCatalogPage(feed, finalUrl, FeedLinks.searchLinks(body, finalUrl), PseLinks.parse(body, finalUrl))
    }

    /** 検索リンクから検索結果の URL を作る。OpenSearch 記述文書なら取得してテンプレートを得る。 */
    suspend fun searchUrl(link: SearchLink, query: String): String = withContext(Dispatchers.IO) {
        val template = when (link) {
            is SearchLink.Template -> link.template
            is SearchLink.OpenSearchDescription -> try {
                http.newCall(Request.Builder().url(link.url).build()).execute().use { response ->
                    checkStatus(response)
                    OpenSearch.parseTemplate(response.body.byteStream())
                }
            } catch (e: IOException) {
                throw OpdsException.Network(e)
            } ?: throw OpdsException.NotOpds(null)
        }
        // テンプレートは相対 URL のこともある
        val base = (link as? SearchLink.OpenSearchDescription)?.url
        val expanded = OpenSearch.expand(template, query)
        base?.toHttpUrl()?.resolve(expanded)?.toString() ?: expanded
    }

    private fun checkStatus(response: Response) {
        when {
            response.isSuccessful -> Unit
            response.code == 401 -> throw OpdsException.Unauthorized()
            response.code == 429 -> throw OpdsException.RateLimited(response.header("Retry-After"))
            else -> throw OpdsException.Http(response.code)
        }
    }

    private fun toCatalogPage(
        feed: Feed,
        url: String,
        search: SearchLink?,
        streams: Map<String, PseStream>,
    ): CatalogPage {
        val navigation = feed.navigation.map { link ->
            NavigationItem(
                title = link.title ?: link.href.toString(),
                url = link.href.resolve().toString(),
                count = (link.properties.otherProperties["numberOfItems"] as? Number)?.toInt(),
            )
        } + feed.groups.flatMap { it.navigation }.map { link ->
            NavigationItem(link.title ?: link.href.toString(), link.href.resolve().toString(), null)
        }
        val publications = feed.publications + feed.groups.flatMap { it.publications }
        return CatalogPage(
            title = feed.title,
            url = url,
            navigation = navigation,
            books = publications.map { it.toBookItem(streams) },
            nextUrl = feed.links.firstOrNull { "next" in it.rels }?.href?.resolve()?.toString(),
            search = search,
        )
    }

    private fun Publication.toBookItem(streams: Map<String, PseStream>): BookItem {
        val allLinks: List<Link> = links + (subcollections["images"]?.flatMap { it.links } ?: emptyList())
        fun firstWithRel(rel: String) = allLinks.firstOrNull { rel in it.rels }?.href?.resolve()?.toString()

        val acquisitions = allLinks
            .filter { link -> link.rels.any { it.startsWith(REL_ACQUISITION) } }
            .map { link ->
                Acquisition(
                    url = link.href.resolve().toString(),
                    type = link.mediaType?.let { "${it.type}/${it.subtype}" },
                )
            }
        return BookItem(
            id = metadata.identifier ?: acquisitions.firstOrNull()?.url ?: metadata.title.orEmpty(),
            title = metadata.title.orEmpty(),
            authors = metadata.authors.map { it.name },
            summary = metadata.description,
            thumbnailUrl = firstWithRel(REL_THUMBNAIL) ?: firstWithRel(REL_IMAGE),
            coverUrl = firstWithRel(REL_IMAGE) ?: firstWithRel(REL_THUMBNAIL),
            acquisitions = acquisitions,
            stream = metadata.identifier?.let { streams[it] },
        )
    }

    private companion object {
        const val REL_ACQUISITION = "http://opds-spec.org/acquisition"
        const val REL_IMAGE = "http://opds-spec.org/image"
        const val REL_THUMBNAIL = "http://opds-spec.org/image/thumbnail"
    }
}
