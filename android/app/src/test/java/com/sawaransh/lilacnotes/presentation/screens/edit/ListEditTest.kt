package com.sawaransh.lilacnotes.presentation.screens.edit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class ListEditTest {

    @Test
    fun enterContinuesNumberedAndChecklistItems() {
        val old = TextFieldValue("09. nine", TextRange(8))
        val next = TextFieldValue("09. nine\n", TextRange(9))
        val result = continueList(old, next)
        assertEquals("09. nine\n10. ", result.text)
        assertEquals(TextRange(13), result.selection)
    }

    @Test
    fun removesMiddleLineAndRenumbersFollowingItems() {
        val old = TextFieldValue("1. Apples\n2. Bananas\n3. Carrots\n4. Dates", TextRange(21))
        val next = TextFieldValue("1. Apples\n3. Carrots\n4. Dates", TextRange(10))
        val result = continueList(old, next)
        assertEquals("1. Apples\n2. Carrots\n3. Dates", result.text)
        assertEquals(TextRange(10), result.selection)
    }

    @Test
    fun removesBlankLineLeftAfterBackspacingItem() {
        val old = TextFieldValue("1. Apples\n\n3. Carrots\n4. Dates", TextRange(10))
        val next = TextFieldValue("1. Apples\n3. Carrots\n4. Dates", TextRange(9))
        val result = continueList(old, next)
        assertEquals("1. Apples\n2. Carrots\n3. Dates", result.text)
        assertEquals(TextRange(9), result.selection)
    }

    @Test
    fun removesFirstItemAndRenumbersFromOne() {
        val old = TextFieldValue("1. Apples\n2. Bananas\n3. Carrots", TextRange(10))
        val next = TextFieldValue("2. Bananas\n3. Carrots", TextRange(0))
        val result = continueList(old, next)
        assertEquals("1. Bananas\n2. Carrots", result.text)
        assertEquals(TextRange(0), result.selection)
    }

    @Test
    fun preservesSeparatorsZeroPaddingAndNestedLists() {
        assertEquals(
            "1) A\n2) C",
            continueList(TextFieldValue("1) A\n2) B\n3) C", TextRange(9)), TextFieldValue("1) A\n3) C", TextRange(5))).text
        )
        assertEquals(
            "01. A\n02. C",
            continueList(TextFieldValue("01. A\n02. B\n03. C", TextRange(11)), TextFieldValue("01. A\n03. C", TextRange(6))).text
        )
        assertEquals(
            "9. B\n10. C",
            continueList(TextFieldValue("9. A\n10. B\n11. C", TextRange(5)), TextFieldValue("10. B\n11. C", TextRange(0))).text
        )
        assertEquals(
            "1. Parent 1\n   1. Child A\n   2. Child C\n2. Parent 2",
            continueList(
                TextFieldValue("1. Parent 1\n   1. Child A\n   2. Child B\n   3. Child C\n2. Parent 2", TextRange(38)),
                TextFieldValue("1. Parent 1\n   1. Child A\n   3. Child C\n2. Parent 2", TextRange(26))
            ).text
        )
    }

    @Test
    fun ignoresCodeFencesRestartedListsAndNonRemovalEdits() {
        assertEquals(
            "```\n1. A\n3. C\n```",
            continueList(TextFieldValue("```\n1. A\n2. B\n3. C\n```", TextRange(14)), TextFieldValue("```\n1. A\n3. C\n```", TextRange(9))).text
        )
        assertEquals(
            "1. A\n2. C\n1. New\n2. Next",
            continueList(TextFieldValue("1. A\n2. B\n3. C\n1. New\n2. Next", TextRange(10)), TextFieldValue("1. A\n3. C\n1. New\n2. Next", TextRange(5))).text
        )
        assertEquals(
            "2. B\n3. C",
            continueList(TextFieldValue("\n2. B\n3. C", TextRange(1)), TextFieldValue("2. B\n3. C", TextRange(0))).text
        )
    }
}
