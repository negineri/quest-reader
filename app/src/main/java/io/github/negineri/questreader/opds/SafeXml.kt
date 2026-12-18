package io.github.negineri.questreader.opds

import org.w3c.dom.Document
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 外部から受け取った XML を DOM にする。DOCTYPE を含む文書は読まない (XXE / 実体展開対策)。
 *
 * JVM の Xerces は `disallow-doctype-decl` で拒否できるが、Android の DocumentBuilderFactory は
 * この feature を知らず setFeature が例外になる。そのため feature が使えないときは
 * 自前で DOCTYPE の有無を確かめてから解析する。
 */
object SafeXml {
    private const val DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl"

    fun parse(bytes: ByteArray): Document? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val featureSet = runCatching { factory.setFeature(DISALLOW_DOCTYPE, true) }.isSuccess
        if (!featureSet && hasDoctype(bytes)) return null
        factory.newDocumentBuilder().parse(bytes.inputStream())
    }.getOrNull()

    /** UTF-8 / UTF-16 のどちらでも見つかるよう、NUL を除いた ASCII として探す。 */
    internal fun hasDoctype(bytes: ByteArray): Boolean {
        val ascii = String(bytes.filter { it != 0.toByte() }.toByteArray(), Charsets.ISO_8859_1)
        return ascii.contains("<!DOCTYPE", ignoreCase = true)
    }
}
