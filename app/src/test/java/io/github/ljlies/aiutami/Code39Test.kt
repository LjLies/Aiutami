// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import io.github.ljlies.aiutami.medical.Code39
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Code39Test {
    private val taxCode = "RSSNNA80A41F205X"

    /** "*A*", as the standard draws it: a dot for each narrow part, 1 pixel, a dash for each wide one, 3 pixels */
    @Test
    fun drawsTheStandardsBars() {
        val star = ".-..-.-.."
        val expected = "$star.-....-..-.$star"
        // 20 of blank, 20 narrow parts and 9 wide ones
        val bars = Code39.bars("A", 20 + 20 + 9 * 3)
        val drawn = StringBuilder()
        for ((i, bar) in bars.withIndex()) {
            if (i > 0) drawn.append(if (bar.first - bars[i - 1].last - 1 == 1) '.' else '-')
            drawn.append(if (bar.count() == 1) '.' else '-')
        }
        assertEquals(expected, drawn.toString())
    }

    @Test
    fun fitsWithBlankSides() {
        for (width in 253..1500) {
            val bars = Code39.bars(taxCode, width)
            assertEquals("$width", 18 * 5, bars.size)
            val sizes = bars.map { it.count() }.distinct().sorted()
            assertEquals("$width", 2, sizes.size)
            assertTrue("$width", sizes[1] in 2 * sizes[0]..3 * sizes[0])
            assertTrue("$width", bars.first().first >= 10 * sizes[0] && width - 1 - bars.last().last >= 10 * sizes[0])
        }
    }

    @Test
    fun nothingWithoutRoomOrForOtherCharacters() {
        assertTrue(Code39.bars(taxCode, 252).isEmpty())
        assertTrue(Code39.bars("", 1000).isEmpty())
        for (text in listOf("A*B", "à", "rss")) assertTrue(text, Code39.bars(text, 1000).isEmpty())
    }
}
