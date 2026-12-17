package io.github.negineri.questreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaOverlayTest {

    @Test
    fun parsesPageLevelClips() {
        val smil = """
            <?xml version="1.0" encoding="UTF-8"?>
            <smil xmlns="http://www.w3.org/ns/SMIL" xmlns:epub="http://www.idpf.org/2007/ops" version="3.0">
              <body>
                <seq epub:textref="../xhtml/p002.xhtml">
                  <par id="par1">
                    <text src="../xhtml/p002.xhtml#p002"/>
                    <audio src="../audio/p002.m4a" clipBegin="0:00:00.000" clipEnd="0:00:36.934"/>
                  </par>
                  <par id="par2">
                    <text src="../xhtml/p002.xhtml#b"/>
                    <audio src="../audio/p002.m4a" clipBegin="36.934s"/>
                  </par>
                </seq>
              </body>
            </smil>
        """.trimIndent().toByteArray()
        val clips = MediaOverlayParser.parse(smil, "OEBPS/overlays/p002.smil")
        assertEquals(
            mapOf(
                "OEBPS/xhtml/p002.xhtml" to listOf(
                    OverlayClip("OEBPS/audio/p002.m4a", 0.0, 36.934),
                    OverlayClip("OEBPS/audio/p002.m4a", 36.934, null),
                ),
            ),
            clips,
        )
    }

    @Test
    fun clockValues() {
        assertEquals(36.934, MediaOverlayParser.clockValue("0:00:36.934")!!, 1e-9)
        assertEquals(62.5, MediaOverlayParser.clockValue("1:02.5")!!, 1e-9)
        assertEquals(0.25, MediaOverlayParser.clockValue("250ms")!!, 1e-9)
        assertEquals(90.0, MediaOverlayParser.clockValue("1.5min")!!, 1e-9)
        assertEquals(7200.0, MediaOverlayParser.clockValue("2h")!!, 1e-9)
        assertEquals(3.0, MediaOverlayParser.clockValue("3")!!, 1e-9)
        assertNull(MediaOverlayParser.clockValue(""))
        assertNull(MediaOverlayParser.clockValue("abc"))
    }

    @Test
    fun resolvesRelativePaths() {
        assertEquals("OEBPS/audio/a.m4a", MediaOverlayParser.resolve("OEBPS/overlays/p.smil", "../audio/a.m4a"))
        assertEquals("audio/a b.m4a", MediaOverlayParser.resolve("p.smil", "audio/a b.m4a"))
    }

    @Test
    fun spreadsFollowReadiumRules() {
        // 表紙は center、以降はヒントなしで 2 枚ずつ
        assertEquals(
            listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)),
            FixedSpreads.layout(listOf("center", null, null, null, null, null), enabled = true, rtl = true),
        )
        // 右綴じで right/left のヒント: right が先
        assertEquals(
            listOf(listOf(0, 1), listOf(2)),
            FixedSpreads.layout(listOf("right", "left", "right"), enabled = true, rtl = true),
        )
        assertEquals(listOf(listOf(0), listOf(1)), FixedSpreads.layout(listOf(null, null), enabled = false, rtl = false))
    }
}
