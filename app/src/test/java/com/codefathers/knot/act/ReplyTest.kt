package com.codefathers.knot.act

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReplyTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 18)
    private fun ms(d: LocalDate) = d.atTime(23, 59).atZone(zone).toInstant().toEpochMilli()

    private fun knot(
        text: String, type: CardType = CardType.Iou, dir: Direction = Direction.OwedToYou, who: String? = "Arjun",
        speaker: String? = "Arjun", amount: Long? = null, due: LocalDate? = null, status: Status = Status.Open, sensitive: Boolean = false,
    ) = Knot(
        type = type, direction = dir, title = "t", counterparty = who, speaker = speaker, amountPaise = amount,
        dueAt = due?.let(::ms), baseAt = 0, baseFromMessage = false, sourceText = text, status = status,
        createdAt = 0, updatedAt = 0, sensitive = sensitive,
    )

    private fun drafts(k: Knot) = Reply.drafts(k, today = today, zone = zone)

    @Test fun languageFromScriptAndWords() {
        assertEquals(ReplyLang.Tamil, Reply.language("நாளைக்கு 300 ரூபாய் தருகிறேன்"))
        assertEquals(ReplyLang.Hindi, Reply.language("कल तक पैसे वापस कर दूँगा"))
        assertEquals(ReplyLang.Tanglish, Reply.language("naalaiku 300 tharen da, sorry"))
        assertEquals(ReplyLang.Hinglish, Reply.language("bhai kal tak paise wapas kar dunga"))
        assertEquals(ReplyLang.Other, Reply.language("రేపు 300 ఇస్తాను"))
        assertEquals(ReplyLang.English, Reply.language("I'll pay you back 300 on Sunday"))
    }

    @Test fun tanglishFriendPayingBack() {
        val k = knot("naalaiku 300 tharen da", amount = 30000, due = today.plusDays(1))
        val d = drafts(k)
        assertEquals("Seri Arjun, thanks. Naalaiku varaikum wait panren.", d[0])
        assertEquals("Ok, naalaikulla ₹300 anupidunga. Thanks!", d[1])
        assertEquals("No rush Arjun, mudinja appo kudunga.", d[2])
    }

    @Test fun tamilScriptPromiseIMade() {
        val k = knot("ரிப்போர்ட் திங்கள் அனுப்புங்க", type = CardType.Task, dir = Direction.YouOwe, due = today.plusDays(3))
        val d = drafts(k)
        assertTrue(d[0], d[0].startsWith("சரி Arjun, "))
        assertTrue(d[0], d[0].contains("அன்றைக்குள் முடிச்சிடுறேன்."))
        assertTrue(d[0], d[0].contains("டிசம்பர்"))
    }

    @Test fun hinglishPlanAndEnglishRefund() {
        val plan = knot("kal 5 baje milte hai canteen mein", type = CardType.Event, dir = Direction.None, due = today.plusDays(1))
        assertEquals("Haan, milte hain kal!", drafts(plan)[0])
        val refund = knot("Your refund of Rs 1,249 will be credited in 5-7 working days", type = CardType.Refund, who = "QuickBite", speaker = null,
            amount = 124900, due = LocalDate.of(2026, 12, 29))
        val d = drafts(refund)
        assertEquals(listOf("Okay QuickBite, thanks. I'll wait till Tue 29 Dec.", "Sure, please send the ₹1,249 by Tue 29 Dec. Thanks!"), d)
    }

    @Test fun pastDueDatesAreLeftOut() {
        val k = knot("I'll send it monday", type = CardType.Task, dir = Direction.YouOwe, due = today.minusDays(2))
        assertEquals("Sure Arjun, I'll get it done soon.", drafts(k)[0])
    }

    @Test fun otherLanguagesStartInEnglish() {
        val k = knot("రేపు 300 ఇస్తాను", amount = 30000)
        assertEquals("Okay Arjun, thanks.", drafts(k)[0])
    }

    @Test fun onlyWhenThereIsSomeoneToReplyTo() {
        assertTrue(Reply.canReply(knot("x")))
        assertFalse(Reply.canReply(knot("x", who = null, speaker = "me")))
        assertFalse(Reply.canReply(knot("x", type = CardType.Wifi)))
        assertFalse(Reply.canReply(knot("x", status = Status.Done)))
        assertFalse(Reply.canReply(knot("x", sensitive = true)))
    }
}
