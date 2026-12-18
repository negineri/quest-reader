package io.github.negineri.questreader.opds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenSearchTest {

    @Test
    fun picksAtomTemplate() {
        val xml = """
            <OpenSearchDescription xmlns="http://a9.com/-/spec/opensearch/1.1/">
              <ShortName>shoka</ShortName>
              <Url type="text/html" template="https://example.com/html?q={searchTerms}"/>
              <Url type="application/atom+xml;profile=opds-catalog;kind=acquisition"
                   template="https://example.com/opds/search?q={searchTerms}"/>
            </OpenSearchDescription>
        """.trimIndent()
        assertEquals(
            "https://example.com/opds/search?q={searchTerms}",
            OpenSearch.parseTemplate(xml.byteInputStream()),
        )
    }

    @Test
    fun noUrlReturnsNull() {
        val xml = """<OpenSearchDescription xmlns="http://a9.com/-/spec/opensearch/1.1/"/>"""
        assertNull(OpenSearch.parseTemplate(xml.byteInputStream()))
    }

    @Test
    fun expandEncodesQueryAndDropsOptionalParams() {
        assertEquals(
            "https://example.com/s?q=%E5%A4%8F%E7%9B%AE%20%E6%BC%B1%E7%9F%B3&p=",
            OpenSearch.expand("https://example.com/s?q={searchTerms}&p={startPage?}", "夏目 漱石"),
        )
    }
}
