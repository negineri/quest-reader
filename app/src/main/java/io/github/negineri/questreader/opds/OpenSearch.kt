package io.github.negineri.questreader.opds

import org.w3c.dom.Element
import java.io.InputStream
import java.net.URLEncoder
import javax.xml.parsers.DocumentBuilderFactory

object OpenSearch {
    private const val NS = "http://a9.com/-/spec/opensearch/1.1/"

    /**
     * OpenSearch 記述文書から Atom (OPDS) 用の URL テンプレートを取り出す。
     * Atom のものがなければ最初の Url を使う。
     */
    fun parseTemplate(input: InputStream): String? {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            // 外部実体を読まない (XXE 対策)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val doc = factory.newDocumentBuilder().parse(input)
        val nodes = doc.getElementsByTagNameNS(NS, "Url")
        val urls = (0 until nodes.length).map { nodes.item(it) as Element }
        val chosen = urls.firstOrNull { it.getAttribute("type").startsWith("application/atom+xml") }
            ?: urls.firstOrNull()
        return chosen?.getAttribute("template")?.takeIf { it.isNotBlank() }
    }

    /** テンプレートに検索語を入れる。未対応のオプション引数 (`{foo?}`) は空にする。 */
    fun expand(template: String, query: String): String {
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        return template
            .replace("{searchTerms}", encoded)
            .replace(Regex("\\{[^}]+\\?}"), "")
    }
}
