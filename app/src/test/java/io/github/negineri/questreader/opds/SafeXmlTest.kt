package io.github.negineri.questreader.opds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeXmlTest {

    @Test
    fun parsesPlainXml() {
        val doc = SafeXml.parse("""<?xml version="1.0"?><feed xmlns="http://www.w3.org/2005/Atom"/>""".toByteArray())
        assertEquals("feed", doc?.documentElement?.localName)
    }

    @Test
    fun rejectsDoctype() {
        val xml = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><x>&e;</x>"""
        assertNull(SafeXml.parse(xml.toByteArray()))
    }

    @Test
    fun detectsDoctypeInUtf8AndUtf16() {
        assertTrue(SafeXml.hasDoctype("<!doctype x><x/>".toByteArray()))
        assertTrue(SafeXml.hasDoctype("<!DOCTYPE x><x/>".toByteArray(Charsets.UTF_16)))
        assertFalse(SafeXml.hasDoctype("<x>DOCTYPE</x>".toByteArray()))
    }
}
