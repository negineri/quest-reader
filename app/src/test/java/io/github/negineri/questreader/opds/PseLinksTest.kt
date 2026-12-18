package io.github.negineri.questreader.opds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PseLinksTest {

    private val xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom" xmlns:dc="http://purl.org/dc/terms/"
              xmlns:pse="http://vaemendis.net/opds-pse/ns">
          <title>t</title>
          <entry>
            <id>urn:shoka:book:abc</id>
            <title>Comic</title>
            <link rel="http://opds-spec.org/acquisition" href="/opds/books/abc/file" type="application/epub+zip"/>
            <link rel="http://vaemendis.net/opds-pse/stream" href="/opds/books/abc/pages/{pageNumber}?pseQuality=low"
                  type="image/jpeg" pse:count="120" pse:lastRead="15" pse:lastReadDate="2026-12-17T01:02:03Z"/>
          </entry>
          <entry>
            <id>urn:shoka:book:def</id>
            <dc:identifier>urn:isbn:123</dc:identifier>
            <link rel="http://vaemendis.net/opds-pse/stream" href="https://cdn.example.com/p/{pageNumber}" pse:count="3"/>
          </entry>
          <entry>
            <id>urn:shoka:book:nopse</id>
            <link rel="http://opds-spec.org/acquisition" href="/x.epub"/>
          </entry>
        </feed>
    """.trimIndent().toByteArray()

    @Test
    fun parsesStreamLinksPerEntry() {
        val links = PseLinks.parse(xml, "https://example.com/opds/all")
        assertEquals(setOf("urn:shoka:book:abc", "urn:isbn:123"), links.keys)

        val abc = links.getValue("urn:shoka:book:abc")
        assertEquals("https://example.com/opds/books/abc/pages/{pageNumber}?pseQuality=low", abc.template)
        assertEquals(120, abc.count)
        assertEquals(15, abc.lastRead)
        assertEquals("2026-12-17T01:02:03Z", abc.lastReadDate)
        assertEquals("https://example.com/opds/books/abc/pages/7?pseQuality=low", abc.pageUrl(7))

        val def = links.getValue("urn:isbn:123")
        assertEquals("https://cdn.example.com/p/0", def.pageUrl(0))
        assertEquals(null, def.lastRead)
    }

    @Test
    fun withFormatsAppendsOnlyWhenMissing() {
        val s = PseStream("https://e.com/p/{pageNumber}?pseQuality=low", 1, null, null)
        assertEquals("https://e.com/p/{pageNumber}?pseQuality=low&pseFormats=webp", s.withFormats("webp").template)
        val t = PseStream("https://e.com/p/{pageNumber}", 1, null, null)
        assertEquals("https://e.com/p/3?pseFormats=webp", t.withFormats("webp").pageUrl(3))
        val u = PseStream("https://e.com/p/{pageNumber}?pseFormats=jxl", 1, null, null)
        assertEquals(u, u.withFormats("webp"))
    }

    @Test
    fun brokenXmlGivesEmptyMap() {
        assertTrue(PseLinks.parse("<feed".toByteArray(), "https://e.com/").isEmpty())
    }
}
