package com.codefathers.knot.understand.tier0

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.tier0.Entity.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractorsTest {

    private fun kinds(text: String) = Extractors.extract(text).map { it.kind to it.value }
    private fun of(text: String, k: Kind) = Extractors.extract(text).filter { it.kind == k }.map { it.value }

    @Test fun refundMessage() {
        val e = Extractors.extract("Sorry about that! Your refund of ₹1,249 for order #QB-58213 will be credited in 5-7 working days.")
        assertEquals(124900L, e.single { it.kind == Kind.Money }.paise)
        assertEquals("QB-58213", e.single { it.kind == Kind.OrderId }.value)
        assertEquals(2, e.size)
    }

    @Test fun moneyFormats() {
        assertEquals(listOf(50000L), Extractors.extract("Rs. 500 debited").mapNotNull { it.paise })
        assertEquals(listOf(10000000L), Extractors.extract("INR 1,00,000.00 credited").mapNotNull { it.paise })
        assertEquals(listOf(30000L), Extractors.extract("300 rupees tharanum").mapNotNull { it.paise })
        assertEquals(listOf(129950L), Extractors.extract("pay ₹1299.50 now").mapNotNull { it.paise })
        assertEquals(listOf(45000L), Extractors.extract("fees 450/- only").mapNotNull { it.paise })
    }

    @Test fun formatRupees() {
        assertEquals("₹1,249", Extractors.formatRupees(124900))
        assertEquals("₹1,00,000", Extractors.formatRupees(10000000))
        assertEquals("₹1,299.50", Extractors.formatRupees(129950))
        assertEquals("₹300", Extractors.formatRupees(30000))
    }

    @Test fun pnrAndPhoneDontClash() {
        val e = kinds("PNR: 4523167890, call 9876543210 for help")
        assertTrue(e.contains(Kind.Pnr to "4523167890"))
        assertTrue(e.contains(Kind.Phone to "9876543210"))
    }

    @Test fun upiRef() {
        assertEquals(listOf("412345678901"), of("Rs 1249 credited to a/c XX1234. UPI Ref no 412345678901", Kind.UpiRef))
        assertEquals(listOf("612345678901"), of("UTR: 612345678901", Kind.UpiRef))
    }

    @Test fun ifscAndGstin() {
        assertEquals(listOf("HDFC0001234"), of("IFSC HDFC0001234 branch", Kind.Ifsc))
        assertEquals(listOf("33AABCU9603R1ZM"), of("GSTIN 33AABCU9603R1ZM", Kind.Gstin))
        assertTrue(of("GSTIN 33AABCU9603R1ZM", Kind.Ifsc).isEmpty())
    }

    @Test fun otpIsSensitive() {
        val e = Extractors.extract("482913 is your OTP for login. Do not share.")
        assertTrue(e.single().sensitive)
        assertEquals("482913", e.single().value)
        assertEquals(listOf("7731"), of("Your verification code is 7731", Kind.Otp))
    }

    @Test fun aadhaarIsSensitiveNotAUpiRef() {
        val e = Extractors.extract("my aadhaar 1234 5678 9012")
        assertEquals(Kind.Aadhaar, e.single().kind)
        assertTrue(e.single().sensitive)
    }

    @Test fun emailUrlPhone() {
        val e = kinds("mail help@quickbite.in or visit https://quickbite.in/help. Call +91 98765 43210.")
        assertTrue(e.contains(Kind.Email to "help@quickbite.in"))
        assertTrue(e.contains(Kind.Url to "https://quickbite.in/help"))
        assertTrue(e.contains(Kind.Phone to "+91 98765 43210"))
    }

    @Test fun wifiNameAfterALabel() {
        val e = kinds("Priya home wifi - name: PriyaHome_5G, password: mango2026")
        assertTrue(e.toString(), e.contains(Kind.WifiName to "PriyaHome_5G"))
        assertTrue(e.toString(), e.none { it.first == Kind.WifiName && it.second.startsWith("name") })
    }

    @Test fun wifiPasswordWithoutColon() {
        val e = kinds("Rahul home wifi: Rahul_Home_5G password mango@1234")
        assertTrue(e.toString(), e.contains(Kind.WifiName to "Rahul_Home_5G"))
        assertTrue(e.toString(), e.contains(Kind.WifiPassword to "mango@1234"))
        // a plain word after "password" isn't a password
        val reset = kinds("wifi password reset tomorrow by the warden")
        assertTrue(reset.toString(), reset.none { it.first == Kind.WifiPassword })
    }

    @Test fun wifi() {
        val e = kinds("rahul home wifi name: Rahul_5G password: chai@1234")
        assertTrue(e.toString(), e.contains(Kind.WifiName to "Rahul_5G"))
        assertTrue(e.toString(), e.contains(Kind.WifiPassword to "chai@1234"))
        val qr = kinds("WIFI:T:WPA;S:Cafe Coffee;P:latte2026;;")
        assertTrue(qr.toString(), qr.contains(Kind.WifiName to "Cafe Coffee"))
        assertTrue(qr.toString(), qr.contains(Kind.WifiPassword to "latte2026"))
    }

    @Test fun plainSentenceHasNothing() {
        assertTrue(Extractors.extract("see you at the canteen, bring the notes").isEmpty())
    }

    // ---------- router ----------

    @org.junit.Test fun wifiWithFiveGNameIsWifiNotTravel() {
        org.junit.Assert.assertEquals(com.codefathers.knot.knots.CardType.Wifi, route("Rahul home wifi - name: RahulHome_5G password: sunflower42").type)
    }

    private fun route(text: String, fromMe: Boolean? = null) = RulesRouter.route(text, Extractors.extract(text), fromMe)

    @Test fun routeRefund() {
        val r = route("Your refund of ₹1,249 for order #QB-58213 will be credited in 5-7 working days.", fromMe = false)
        assertEquals(CardType.Refund, r.type)
        assertEquals(Direction.OwedToYou, r.direction)
    }

    @Test fun routeTanglishPromiseFromMe() {
        val r = route("ok sir, naalaiku 10am ku DT report anupidren, lab record um submit pannren", fromMe = true)
        assertEquals(CardType.Task, r.type)
        assertEquals(Direction.YouOwe, r.direction)
        assertTrue(r.confident)
    }

    @Test fun routeHindiPromiseFromThem() {
        val r = route("kal tak bhej dunga bhai", fromMe = false)
        assertEquals(CardType.Task, r.type)
        assertEquals(Direction.OwedToYou, r.direction)
    }

    @Test fun routeIou() {
        val a = route("I owe Arjun 300")
        assertEquals(CardType.Iou, a.type); assertEquals(Direction.YouOwe, a.direction); assertEquals(30000L, a.bareAmountPaise)
        val b = route("bro you owe me 500 for the movie")
        assertEquals(Direction.OwedToYou, b.direction); assertEquals(50000L, b.bareAmountPaise)
        val c = route("I'll pay you back 300 on Sunday", fromMe = false)
        assertEquals(CardType.Iou, c.type); assertEquals(Direction.OwedToYou, c.direction)
    }

    @Test fun routeBill() {
        val r = route("TNEB: Your bill of Rs 1,840 is due on 18 Dec. Pay online.")
        assertEquals(CardType.Bill, r.type); assertEquals(Direction.YouOwe, r.direction)
    }

    @Test fun routeTravelWifiEvent() {
        assertEquals(CardType.Travel, route("PNR 4523167890 coach S4 berth 32").type)
        assertEquals(CardType.Wifi, route("wifi password: chai@1234").type)
        assertEquals(CardType.Event, route("Venue changed to Seminar Hall 2, 4 pm").type)
    }

    @Test fun routeDeliveryAndCallback() {
        assertEquals(CardType.Delivery, route("Your parcel is out for delivery").type)
        assertEquals(CardType.Callback, route("Our team will call you back within 24 hours").type)
    }

    @Test fun routeAskedOfMe() {
        val r = route("Please submit the lab record by Friday")
        assertEquals(CardType.Task, r.type); assertEquals(Direction.YouOwe, r.direction)
    }

    @Test fun routeReferenceAndNote() {
        assertEquals(CardType.Reference, route("UPI Ref no 412345678901").type)
        assertEquals(CardType.Note, route("nice weather today").type)
    }

    // ---------- grounding ----------

    @Test fun groundingIds() {
        val src = "refund for order #QB-58213, UPI ref 412345678901"
        assertTrue(Grounding.isGrounded("QB-58213", src))
        assertTrue(Grounding.isGrounded("qb58213", src))
        assertFalse(Grounding.isGrounded("QB-58231", src))
        assertTrue(Grounding.isGrounded("4123 4567 8901", src))
    }

    @Test fun groundingAmounts() {
        assertTrue(Grounding.amountGrounded(124900, "refund of ₹1,249"))
        assertFalse(Grounding.amountGrounded(129900, "refund of ₹1,249"))
        assertTrue(Grounding.amountGrounded(30000, "I owe Arjun 300"))
        assertFalse(Grounding.amountGrounded(30000, "I owe Arjun 3000"))
    }

    @Test fun groundingNames() {
        val src = "Sent by QuickBite Support: your refund..."
        assertTrue(Grounding.nameGrounded("QuickBite Support", src))
        assertFalse(Grounding.nameGrounded("Amazon", src))
        assertTrue(Grounding.nameGrounded("Arjun", "owe him 300", extra = "Arjun"))
    }
}
