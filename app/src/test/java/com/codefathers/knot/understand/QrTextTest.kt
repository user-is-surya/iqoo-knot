package com.codefathers.knot.understand

import com.codefathers.knot.capture.camera.QrText
import com.codefathers.knot.capture.camera.QrText.Kind
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.Extractors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrTextTest {
    @Test fun wifi_qr_feeds_the_wifi_extractor() {
        val r = QrText.describe("WIFI:T:WPA;S:Rahul_5G;P:chai\\;time42;H:false;;")
        assertEquals(Kind.Wifi, r.kind)
        assertEquals("Wi-Fi Rahul_5G", r.headline)
        val e = Extractors.extract(r.text)
        assertEquals("Rahul_5G", e.first { it.kind == Entity.Kind.WifiName }.value)
        assertTrue(e.any { it.kind == Entity.Kind.WifiPassword })
    }

    @Test fun open_wifi_has_no_password() {
        val r = QrText.describe("WIFI:S:Cafe Guest;T:nopass;;")
        assertTrue(r.text.contains("(open)"))
    }

    @Test fun upi_qr_reads_payee_and_amount() {
        val r = QrText.describe("upi://pay?pa=ravistores@okaxis&pn=Ravi%20Stores&am=250.00&cu=INR")
        assertEquals(Kind.Upi, r.kind)
        assertEquals("Pay Ravi Stores ₹250", r.headline)
        val e = Extractors.extract(r.text)
        assertTrue(e.any { it.kind == Entity.Kind.UpiId && it.value == "ravistores@okaxis" })
        assertTrue(e.any { it.kind == Entity.Kind.Money })
    }

    @Test fun event_qr_reads_title_time_and_place() {
        val r = QrText.describe("BEGIN:VEVENT\nSUMMARY:Hackathon finale\nDTSTART:20261226T093000\nLOCATION:Bengaluru\nEND:VEVENT")
        assertEquals(Kind.Event, r.kind)
        assertEquals("Hackathon finale on 26 Dec 2026, 9:30 AM at Bengaluru.", r.text)
    }

    @Test fun contact_and_link() {
        val c = QrText.describe("MECARD:N:Kumar,Arjun;TEL:+919876543210;EMAIL:arjun@example.com;;")
        assertEquals(Kind.Contact, c.kind)
        assertEquals("Arjun Kumar", c.headline)
        val l = QrText.describe("https://example.com/ticket/123")
        assertEquals(Kind.Link, l.kind)
    }
}
