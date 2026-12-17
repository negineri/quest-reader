package io.github.negineri.questreader.opds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedLinksTest {

    private fun feed(links: String) = """
        <feed xmlns="http://www.w3.org/2005/Atom">
          <title>t</title>
          $links
          <entry><title>e</title><link rel="search" href="/ignored?q={searchTerms}"/></entry>
        </feed>
    """.trimIndent().toByteArray()

    @Test
    fun prefersAtomTemplateAndResolvesRelative() {
        // shoka は OpenSearch 記述文書と Atom テンプレートの両方を出す
        val xml = feed(
            """
            <link rel="search" href="/opds/opensearch.xml?pseQuality=low" type="application/opensearchdescription+xml"/>
            <link rel="search" href="/opds/search?q={searchTerms}&amp;pseQuality=low" type="application/atom+xml;profile=opds-catalog;kind=acquisition"/>
            """,
        )
        assertEquals(
            SearchLink.Template("https://example.com/opds/search?q={searchTerms}&pseQuality=low"),
            FeedLinks.searchLinks(xml, "https://example.com/opds/all"),
        )
    }

    @Test
    fun fallsBackToOpenSearchDescription() {
        val xml = feed("""<link rel="search" href="opensearch.xml" type="application/opensearchdescription+xml"/>""")
        assertEquals(
            SearchLink.OpenSearchDescription("https://example.com/opds/opensearch.xml"),
            FeedLinks.searchLinks(xml, "https://example.com/opds/all"),
        )
    }

    @Test
    fun ignoresEntryLinks() {
        assertNull(FeedLinks.searchLinks(feed(""), "https://example.com/opds"))
    }

    @Test
    fun rejectsDoctype() {
        val xml = """<?xml version="1.0"?><!DOCTYPE feed [<!ENTITY x SYSTEM "file:///etc/passwd">]><feed xmlns="http://www.w3.org/2005/Atom"><title>&x;</title></feed>"""
        assertNull(FeedLinks.searchLinks(xml.toByteArray(), "https://example.com/opds"))
    }
}
