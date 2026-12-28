package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.text.contextmenu.data.ProcessTextKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ChatTextContextMenuTest {

    @Test
    fun resolveChatTextMenuItemsFiltersProcessTextAndOrdersCoreActionsFirst() {
        val processA = TextContextMenuItem(key = newProcessTextKey(0), label = "询问 ChatGPT") {}
        val processB = TextContextMenuItem(key = newProcessTextKey(1), label = "小布助手") {}
        val selectAll = TextContextMenuItem(key = TextContextMenuKeys.SelectAllKey, label = "全选") {}
        val more = TextContextMenuItem(key = EtaMoreSelectionMenuKey, label = "更多") {}
        val quote = TextContextMenuItem(key = EtaQuoteSelectionMenuKey, label = "引用追问") {}
        val copy = TextContextMenuItem(key = TextContextMenuKeys.CopyKey, label = "复制") {}
        val duplicateCopy = TextContextMenuItem(key = TextContextMenuKeys.CopyKey, label = "重复复制") {}

        val resolved = resolveChatTextMenuItems(
            listOf(processA, selectAll, more, quote, processB, copy, duplicateCopy),
        )

        assertEquals(listOf("复制", "引用追问", "全选", "更多"), resolved.map { it.label })
        assertFalse(resolved.any { it.key is ProcessTextKey })
    }

    @Test
    fun calculateChatTextToolbarOffsetPrefersAboveAndFlipsBelowWhenTopConstrained() {
        val toolbar = IntSize(260, 44)
        val viewport = IntSize(1080, 1800)

        val above = calculateChatTextToolbarOffset(
            selectionBounds = Rect(left = 300f, top = 500f, right = 700f, bottom = 580f),
            toolbarSize = toolbar,
            viewportSize = viewport,
            safeTopPx = 100,
            safeBottomPx = 1600,
            safeStartPx = 24,
            safeEndPx = 1056,
            aboveGapPx = 24,
            belowGapPx = 72,
        )
        assertEquals(IntOffset(370, 432), above)

        val below = calculateChatTextToolbarOffset(
            selectionBounds = Rect(left = 10f, top = 110f, right = 140f, bottom = 190f),
            toolbarSize = toolbar,
            viewportSize = viewport,
            safeTopPx = 100,
            safeBottomPx = 1600,
            safeStartPx = 24,
            safeEndPx = 1056,
            aboveGapPx = 24,
            belowGapPx = 72,
        )
        assertEquals(IntOffset(24, 262), below)

        val invalid = calculateChatTextToolbarOffset(
            selectionBounds = Rect.Zero,
            toolbarSize = toolbar,
            viewportSize = viewport,
            safeTopPx = 100,
            safeBottomPx = 1600,
            safeStartPx = 24,
            safeEndPx = 1056,
            aboveGapPx = 24,
            belowGapPx = 72,
        )
        assertNull(invalid)
    }

    private fun newProcessTextKey(id: Int): ProcessTextKey =
        ProcessTextKey::class.java
            .getDeclaredConstructor(Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .newInstance(id)
}
