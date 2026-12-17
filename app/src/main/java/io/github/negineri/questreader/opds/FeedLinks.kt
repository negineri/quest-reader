package io.github.negineri.questreader.opds

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/**
 * フィード直下の `<link rel="search">` を取り出す。
 *
 * `{searchTerms}` を含む href は URL として不正なため、Readium のパーサーでは失われることがある。
 * そのため元の XML から直接読む。Atom 用のテンプレートがあればそれを、なければ OpenSearch 記述文書を使う。
 */
object FeedLinks {
    private const val ATOM = "http://www.w3.org/2005/Atom"

    fun searchLinks(xml: ByteArray, baseUrl: String): SearchLink? {
        val doc = runCatching {
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }.newDocumentBuilder().parse(xml.inputStream())
        }.getOrNull() ?: return null

        val root = doc.documentElement
        val links = (0 until root.childNodes.length)
            .mapNotNull { root.childNodes.item(it) as? Element }
            .filter { it.namespaceURI == ATOM && it.localName == "link" && it.getAttribute("rel") == "search" }

        val base = baseUrl.toHttpUrlOrNull()
        fun resolve(href: String) = base?.resolve(href.replace("{searchTerms}", PLACEHOLDER))
            ?.toString()?.replace(PLACEHOLDER, "{searchTerms}")

        links.firstOrNull { it.getAttribute("href").contains("{searchTerms}") }
            ?.let { el -> resolve(el.getAttribute("href"))?.let { return SearchLink.Template(it) } }
        links.firstOrNull { it.getAttribute("type").startsWith("application/opensearchdescription+xml") }
            ?.let { el -> resolve(el.getAttribute("href"))?.let { return SearchLink.OpenSearchDescription(it) } }
        return null
    }

    private const val PLACEHOLDER = "__SEARCH_TERMS__"
}
