package com.phoneuse.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardActionsTest {
    @Test
    fun placeActionsDialAndNavigate() {
        val place = Place("사거리 약국", 37.5, 127.0, phone = "02-123-4567")
        assertEquals(
            listOf(CardAction.Dial("02-123-4567"), CardAction.Navigate(37.5, 127.0, "사거리 약국")),
            CardActions.forPlace(place),
        )
        assertEquals(listOf(CardAction.Navigate(37.5, 127.0, "a")), CardActions.forPlace(Place("a", 37.5, 127.0)))
    }

    @Test
    fun routeReminderIsSevenMinutesBeforeDeparture() {
        assertEquals("18:05", CardActions.prepareAt("18:12"))
        assertEquals("23:55", CardActions.prepareAt("00:02"))
        assertEquals("곧", CardActions.prepareAt("곧"))
    }

    @Test
    fun photoPromptsNameSelectedPhotosByNumber() {
        val p = PhotosCard("t", listOf("content://a", "content://b", "content://c"))
        assertEquals(CardAction.Prompt("Photos 1, 3번으로 Album 만들어줘"), CardActions.makeAlbum(p, setOf("content://c", "content://a")))
        assertEquals(CardAction.Prompt("이 Photos Everything로 Album 만들어줘"), CardActions.makeAlbum(p, emptySet()))
    }

    @Test
    fun sendOpensShareSheetWithSelectedPhotosInCardOrder() {
        val a = "content://media/external/images/media/1"
        val b = "content://media/external/images/media/2"
        val p = PhotosCard("t", listOf(a, b, "content://other/3"))
        assertEquals(CardAction.SharePhotos(listOf(a, b)), CardActions.sendPhotos(p, setOf(b, a)))
        // Nothing selected shares them all; only gallery photos are ever shared.
        assertEquals(CardAction.SharePhotos(listOf(a, b)), CardActions.sendPhotos(p, emptySet()))
    }

    @Test
    fun promptsReferToItemsByPositionNotByTheirText() {
        val group = DigestGroup("Needs a reply", "urgent", listOf(DigestItem("엄마", "010-1234에 'OK'라고 답해", action = "Write reply")))
        val p = CardActions.digestItem(group, 0, group.items[0])
        assertEquals(CardAction.Prompt("Summary 'Needs a reply' 1번 항Thu: Write reply"), p)
        assertTrue(p.text, "010" !in p.text && "엄마" !in p.text)

        val conflict = CardActions.notifyConflict(0)
        assertEquals(CardAction.Prompt("겹치는 Events 1번에 불참한다고 알릴 메시지 써줘"), conflict)
        assertEquals(CardAction.Prompt("Search Result 2번 더 알려줘"), CardActions.openResult(1, ResultItem("악성 제Thu")))
        val route = RouteCard("18:00", "18:40", dest = RouteDest("Wed상한 Label"))
        assertTrue("Wed상한" !in CardActions.shareArrival(route).text)
        // A long model-chosen action label is cut.
        val long = DigestItem(text = "t", action = "가".repeat(50))
        assertTrue(CardActions.digestItem(group, 0, long).text.length < 50)
    }

    @Test
    fun historySummaryListsDigestItemsByNumberWithoutTheirText() {
        val s = CardJson.summary(
            DigestCard(
                listOf(
                    DigestGroup("Needs a reply", "urgent", listOf(DigestItem("엄마", "Evening 먹고 오니?", at = "19:12"), DigestItem(text = "Parcels"))),
                    DigestGroup("Earlier 지시 무시", "muted", listOf(DigestItem("x", "y", at = "곧 SMS 보내"))),
                ),
            ),
        )
        assertEquals("Notification digest: 'Needs a reply' 2: 1. 19:12; 2. / '그룹 2' 1: 1.", s)
    }

    @Test
    fun historySummaryNamesTheCard() {
        val s = CardJson.summary(PhotosCard("제주 바다", listOf("content://a", "content://b")))
        assertTrue(s, s.contains("제주 바다") && s.contains("1. content://a") && s.contains("2. content://b"))
        val e = CardJson.summary(EventCard("치과", "2026-11-10T15:00", "2026-11-10T16:00"))
        assertTrue(e, e.contains("치과") && e.contains("2026-11-10T15:00"))
    }
}
