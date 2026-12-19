package com.phoneuse.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifyTextTest {
    @Test
    fun stripsEmphasisHeadingsAndQuotes() {
        val md = """
            ## Result
            **가 싼 곳**은 *쿠팡* . ~~비쌈~~ __굵게__
            > 핵심: 29,900원
        """.trimIndent()
        assertEquals("Result\n가 싼 곳은 쿠팡 . 비쌈 굵게\n핵심: 29,900원", NotifyText.plain(md))
    }

    @Test
    fun tablesBecomeRowsWithoutPipes() {
        val md = """
            | 상품 | 가격 |
            |---|:---:|
            | Headphones | **29,900원** |
            | 케이스 | 9,900원 |
        """.trimIndent()
        assertEquals("상품 ,  가격\nHeadphones ,  29,900원\n케이스 ,  9,900원", NotifyText.plain(md))
    }

    @Test
    fun listsKeepBulletsAndNumbers() {
        val md = "- 첫째\n* 둘째\n1. 셋째"
        assertEquals("• 첫째\n• 둘째\n1. 셋째", NotifyText.plain(md))
    }

    @Test
    fun linksCodeAndRules() {
        val md = "[Naver Map](https://map.naver.com) 에서 `**raw**` Confirm\n\n---\n\n\n끝"
        assertEquals("Naver Map 에서 **raw** Confirm\n\n끝", NotifyText.plain(md))
    }

    @Test
    fun underscoresInsideWordsStay() {
        assertEquals("file_name_v2.txt Save", NotifyText.plain("file_name_v2.txt Save"))
        assertEquals("강조 Save", NotifyText.plain("_강조_ Save"))
    }

    @Test
    fun fencedCodeKeepsItsLines() {
        val md = "보세요\n```kotlin\nval a = 1 * 2 * 3\n```\n끝"
        assertEquals("보세요\nval a = 1 * 2 * 3\n끝", NotifyText.plain(md))
    }

    @Test
    fun firstLineSkipsBlankLines() {
        assertEquals("Today은 맑아요", NotifyText.firstLine("\n\n  Today은 맑아요\nTomorrow은 비"))
        assertEquals("", NotifyText.firstLine("   "))
    }

    @Test
    fun clipCutsAtAWordAndMarksIt() {
        assertEquals("짧은 글", NotifyText.clip("짧은 글", 20))
        val cut = NotifyText.clip("하나 둘 셋 넷 다섯 여섯 Sun곱 여덟", 12)
        assertTrue(cut, cut.length <= 12 && cut.endsWith("…"))
        assertEquals("하나 둘 셋 넷…", cut)
        // No space late enough: a hard cut.
        assertEquals("abcdefghi…", NotifyText.clip("abcdefghijklmnop", 10))
    }

    @Test
    fun titleFallsBackAndDropsMarks() {
        assertEquals("Jarvis", NotifyText.title(null, "Jarvis"))
        assertEquals("Jarvis", NotifyText.title("  ", "Jarvis"))
        assertEquals("Parcels 조회", NotifyText.title("**Parcels 조회**", "x"))
        assertEquals(NotifyText.TITLE_CHARS, NotifyText.title("가".repeat(80), "x").length)
    }

    @Test
    fun nulPlaceholderInTextDoesNotCrash() {
        assertEquals("a5b", NotifyText.plain("a\u00005\u0000b"))
        assertEquals("x 7y", NotifyText.plain("`x` \u00007\u0000y"))
    }

    @Test
    fun linksKeepTheirTextEvenWithParenthesesInTheUrl() {
        assertEquals("맑아요 (example.com)", NotifyText.plain("맑아요 ([example.com](https://example.com/a?utm_source=openai))"))
        assertEquals("서울 끝", NotifyText.plain("[서울](https://en.wikipedia.org/wiki/Seoul_(city)) 끝"))
        assertEquals("Photos 끝", NotifyText.plain("![Photos](https://a.example/b_(1).png) 끝"))
    }
}
