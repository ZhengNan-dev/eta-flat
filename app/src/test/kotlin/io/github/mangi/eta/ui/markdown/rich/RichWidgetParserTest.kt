package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RichWidgetParserTest {

    @Test
    fun fenceAndPlaceholder() {
        assertTrue(RichBlockParser.isRichJsonFence("eta-widget"))
        assertTrue(RichBlockParser.isRichJsonFence("widget"))
        assertEquals("Widget", RichBlockParser.placeholderLabelFor("eta-widget"))
    }

    @Test
    fun parseTitleAndFragment() {
        val spec = RichBlockParser.parseWidget(
            "<!-- title: 抛物线 -->\n<div class=\"card\">x</div>",
        )
        assertEquals("抛物线", spec?.title)
        assertEquals("<div class=\"card\">x</div>", spec?.html)
    }

    @Test
    fun parseExtractsBodyFromFullDocument() {
        val spec = RichBlockParser.parseWidget(
            "<html><head><title>t</title></head><body><p>hi</p></body></html>",
        )
        assertEquals("<p>hi</p>", spec?.html)
    }

    @Test
    fun parseRejectsEmptyAndOversized() {
        assertNull(RichBlockParser.parseWidget("   "))
        assertNull(RichBlockParser.parseWidget("x".repeat(RichBlockParser.MAX_WIDGET_HTML_CHARS + 1)))
    }

    @Test
    fun cssColorFormatsOpaqueAndTranslucent() {
        assertEquals("#FF8800", EtaWidgetShell.cssColor(Color(0xFFFF8800)))
        assertTrue(EtaWidgetShell.cssColor(Color(0x80FF8800)).startsWith("rgba(255,136,0,"))
    }
}
