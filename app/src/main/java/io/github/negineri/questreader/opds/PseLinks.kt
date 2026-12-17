package io.github.negineri.questreader.opds

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/**
 * OPDS Page Streaming Extension (OPDS-PSE 1.x) のストリーミング用リンク。
 *
 * [template] は `{pageNumber}` (0 始まり) を含む絶対 URL。
 */
data class PseStream(
    val template: String,
    val count: Int,
    /** サーバーが覚えている最後に読んだページ (1 始まり)。なければ null。 */
    val lastRead: Int?,
    /** [lastRead] の更新日時 (RFC 3339)。 */
    val lastReadDate: String?,
) {
    fun pageUrl(index: Int): String = template.replace(PAGE_NUMBER, index.toString())

    /** 配信形式の希望 (`pseFormats`) をテンプレートに足す。既に指定されていれば変えない。 */
    fun withFormats(formats: String): PseStream {
        if (formats.isEmpty() || "pseFormats=" in template) return this
        val sep = if ('?' in template) '&' else '?'
        return copy(template = "$template${sep}pseFormats=$formats")
    }

    companion object {
        const val PAGE_NUMBER = "{pageNumber}"
    }
}

/**
 * フィードの各 entry から PSE の stream リンクを取り出す。
 *
 * `{pageNumber}` を含む href は URL として不正で、PSE の属性も Readium のパーサーは読まないため、
 * 元の XML から直接読む。戻り値のキーは entry の識別子で、Readium と同じく
 * `dc:identifier` があればそれ、なければ Atom の `id`。
 */
object PseLinks {
    private const val ATOM = "http://www.w3.org/2005/Atom"
    private const val PSE = "http://vaemendis.net/opds-pse/ns"
    private const val REL_STREAM = "http://vaemendis.net/opds-pse/stream"
    private const val PLACEHOLDER = "__PSE_PAGE_NUMBER__"

    fun parse(xml: ByteArray, baseUrl: String): Map<String, PseStream> {
        val doc = runCatching {
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }.newDocumentBuilder().parse(xml.inputStream())
        }.getOrNull() ?: return emptyMap()
        val base = baseUrl.toHttpUrlOrNull() ?: return emptyMap()

        val result = mutableMapOf<String, PseStream>()
        for (entry in doc.documentElement.children().filter { it.isAtom("entry") }) {
            val children = entry.children()
            val id = children.firstOrNull { it.localName == "identifier" }?.textContent?.trim()?.takeIf { it.isNotEmpty() }
                ?: children.firstOrNull { it.isAtom("id") }?.textContent?.trim()?.takeIf { it.isNotEmpty() }
                ?: continue
            val link = children.firstOrNull { it.isAtom("link") && it.getAttribute("rel") == REL_STREAM } ?: continue
            val href = link.getAttribute("href")
            if (PseStream.PAGE_NUMBER !in href) continue
            val count = link.getAttributeNS(PSE, "count").toIntOrNull()?.takeIf { it > 0 } ?: continue
            val template = base.resolve(href.replace(PseStream.PAGE_NUMBER, PLACEHOLDER))
                ?.toString()?.replace(PLACEHOLDER, PseStream.PAGE_NUMBER) ?: continue
            result[id] = PseStream(
                template = template,
                count = count,
                lastRead = link.getAttributeNS(PSE, "lastRead").toIntOrNull()?.takeIf { it > 0 },
                lastReadDate = link.getAttributeNS(PSE, "lastReadDate").takeIf { it.isNotEmpty() },
            )
        }
        return result
    }

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun Element.isAtom(name: String) = namespaceURI == ATOM && localName == name
}
