package io.github.negineri.questreader.reader

import io.github.negineri.questreader.opds.SafeXml
import org.w3c.dom.Element
import java.net.URI

/** Media Overlays (EPUB 3) の音声の 1 区間。[audio] は出版物の中のパス。 */
data class OverlayClip(val audio: String, val begin: Double, val end: Double?)

/**
 * EPUB 3 の Media Overlays (SMIL) を読む。
 *
 * Readium の Kotlin 版のリーダーは Media Overlays を再生しないので、ページごとの音声の区間を自分で
 * 取り出して再生する。ボイスコミックではページ全体に音声を 1 区間対応させたものが多いが、
 * 区間が複数あっても文書の順に並べて返す。
 */
object MediaOverlayParser {
    private const val SMIL = "http://www.w3.org/ns/SMIL"

    /**
     * [xml] の SMIL から、ページ (本文の XHTML のパス、フラグメントなし) ごとの音声の区間を返す。
     * パスは [smilPath] (出版物の中での SMIL のパス) を基準に解決する。
     */
    fun parse(xml: ByteArray, smilPath: String): Map<String, List<OverlayClip>> {
        val doc = SafeXml.parse(xml) ?: return emptyMap()
        val result = LinkedHashMap<String, MutableList<OverlayClip>>()
        val pars = doc.getElementsByTagNameNS(SMIL, "par")
        for (i in 0 until pars.length) {
            val par = pars.item(i) as Element
            val text = par.firstChild(SMIL, "text")?.getAttribute("src")?.takeIf { it.isNotEmpty() } ?: continue
            val audio = par.firstChild(SMIL, "audio") ?: continue
            val src = audio.getAttribute("src").takeIf { it.isNotEmpty() } ?: continue
            val clip = OverlayClip(
                audio = resolve(smilPath, src),
                begin = clockValue(audio.getAttribute("clipBegin")) ?: 0.0,
                end = clockValue(audio.getAttribute("clipEnd")),
            )
            result.getOrPut(resolve(smilPath, text.substringBefore('#'))) { mutableListOf() } += clip
        }
        return result
    }

    /** SMIL の時刻 (`0:00:36.934`, `1:02.5`, `12.5s`, `250ms`, `1.5min`, `2h`) を秒にする。 */
    fun clockValue(value: String?): Double? {
        val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (':' in v) {
            val parts = v.split(':')
            if (parts.size !in 2..3) return null
            val numbers = parts.map { it.toDoubleOrNull() ?: return null }
            return numbers.fold(0.0) { acc, n -> acc * 60 + n }
        }
        val units = listOf("ms" to 0.001, "min" to 60.0, "h" to 3600.0, "s" to 1.0)
        for ((suffix, factor) in units) {
            if (v.endsWith(suffix)) return v.removeSuffix(suffix).toDoubleOrNull()?.times(factor)
        }
        return v.toDoubleOrNull()
    }

    /** [base] の位置から見た相対パス [href] を、出版物の中のパスにする。 */
    fun resolve(base: String, href: String): String =
        runCatching { URI(null, null, base, null).resolve(URI(null, null, href, null)).path }
            .getOrNull()?.removePrefix("/") ?: href

    private fun Element.firstChild(ns: String, name: String): Element? =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
            .firstOrNull { it.namespaceURI == ns && it.localName == name }
}
