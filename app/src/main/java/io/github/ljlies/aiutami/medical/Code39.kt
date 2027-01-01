// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

/**
 * The barcode on the back of health cards: the codice fiscale in Code 39, without a check character
 * (decree of 11 March 2004 on the health card, as amended on 14 March 2022, annex, "Descrizione del bar code").
 */
object Code39 {
    /** What has a barcode here, from the first of [PATTERNS] on */
    private const val CHARACTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ*"

    /** For each character five bars and the four spaces between them, from the highest bit; 1 is a wide one */
    private val PATTERNS = intArrayOf(
        0x034, 0x121, 0x061, 0x160, 0x031, 0x130, 0x070, 0x025, 0x124, 0x064,
        0x109, 0x049, 0x148, 0x019, 0x118, 0x058, 0x00D, 0x10C, 0x04C, 0x01C, 0x103, 0x043, 0x142,
        0x013, 0x112, 0x052, 0x007, 0x106, 0x046, 0x016, 0x181, 0x0C1, 0x1C0, 0x091, 0x190, 0x0D0,
        0x094,
    )

    /** The blank that scanners need on each side, in narrow bars */
    private const val QUIET = 10

    /**
     * Where the bars of [text] go in [width] pixels, in the middle. They're whole pixels, as blurred edges
     * are harder to scan. Empty if there's no room, or if [text] has other characters.
     */
    fun bars(text: String, width: Int): List<IntRange> {
        if (text.isEmpty() || text.any { it !in CHARACTERS || it == '*' }) return emptyList()
        val all = "*$text*"
        // Each character has 6 narrow parts and 3 wide ones; a narrow space separates them
        val narrows = all.length * 6 + all.length - 1 + 2 * QUIET
        val wides = all.length * 3
        // The standard wants wide ones from 2 to 3 times the narrow ones, and at least 2.2 if they're small
        fun widest(narrow: Int) = minOf(3 * narrow, (width - narrows * narrow) / wides)
        val narrow = (width / narrows downTo 1).firstOrNull { widest(it) * 10 >= it * 22 } ?: 1
        val wide = widest(narrow)
        if (wide < 2 * narrow) return emptyList()
        var x = (width - narrows * narrow - wides * wide) / 2 + QUIET * narrow
        return buildList {
            for (c in all) {
                val pattern = PATTERNS[CHARACTERS.indexOf(c)]
                for (i in 0 until 9) {
                    val size = if (pattern shr (8 - i) and 1 == 1) wide else narrow
                    if (i % 2 == 0) add(x until x + size)
                    x += size
                }
                x += narrow
            }
        }
    }
}
