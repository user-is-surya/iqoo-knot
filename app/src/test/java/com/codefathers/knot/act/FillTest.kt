package com.codefathers.knot.act

import com.codefathers.knot.act.fill.FieldClassifier
import com.codefathers.knot.act.fill.FieldInfo
import com.codefathers.knot.act.fill.Profile
import com.codefathers.knot.act.fill.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FillTest {

    private fun c(label: String? = null, id: String? = null, hint: String? = null, type: Int = 1, hints: List<String> = emptyList(), html: Map<String, String> = emptyMap()) =
        FieldClassifier.classify(FieldInfo(hints, id, hint, label, type, html))

    @Test fun indian_signup_words() {
        assertEquals(Slot.Name, c("Full Name"))
        assertEquals(Slot.Name, c("Student name"))
        assertEquals(Slot.Email, c("Email address"))
        assertEquals(Slot.Phone, c("Mobile number (10 digits)"))
        assertEquals(Slot.Dob, c("Date of Birth"))
        assertEquals(Slot.College, c("College name"))
        assertEquals(Slot.College, c("Name of the Institution"))
        assertEquals(Slot.Roll, c("Register No."))
        assertEquals(Slot.Roll, c(id = "et_roll_no"))
        assertEquals(Slot.Roll, c("USN"))
        assertEquals(Slot.Pincode, c("PIN code"))
        assertEquals(Slot.Pincode, c("Pincode"))
        assertEquals(Slot.City, c("City"))
        assertEquals(Slot.State, c("State"))
        assertEquals(Slot.Address, c("Address"))
        assertEquals(Slot.FirstName, c(id = "firstName"))
        assertEquals(Slot.LastName, c("Surname"))
    }

    @Test fun secrets_are_never_filled() {
        assertEquals(Slot.Blocked, c("Password"))
        assertEquals(Slot.Blocked, c("Confirm password"))
        assertEquals(Slot.Blocked, c("Enter OTP"))
        assertEquals(Slot.Blocked, c("UPI PIN"))
        assertEquals(Slot.Blocked, c("Aadhaar number"))
        assertEquals(Slot.Blocked, c("Aadhar No"))
        assertEquals(Slot.Blocked, c("PAN"))
        assertEquals(Slot.Blocked, c("Card number"))
        assertEquals(Slot.Blocked, c("CVV"))
        assertEquals(Slot.Blocked, c("Account number"))
        // a password box with a friendly label is still a password box
        assertEquals(Slot.Blocked, c("Name", type = 0x81))
        assertEquals(Slot.Blocked, c(hints = listOf("password")))
        assertEquals(Slot.Blocked, c(html = mapOf("type" to "password", "name" to "user_name")))
        assertEquals(Slot.Blocked, c(html = mapOf("autocomplete" to "one-time-code")))
    }

    @Test fun other_peoples_details_are_left_alone() {
        assertNull(c("Father's name"))
        assertNull(c("Parent / Guardian mobile"))
        assertNull(c("Username"))
        assertNull(c("Search"))
        assertNull(c("Emergency contact number"))
    }

    @Test fun declared_hints_and_keyboards() {
        assertEquals(Slot.Email, c(hints = listOf("emailAddress")))
        assertEquals(Slot.Phone, c(type = 3))
        assertEquals(Slot.Email, c(type = 0x21))
        assertEquals(Slot.Pincode, c(html = mapOf("autocomplete" to "postal-code")))
        assertEquals(Slot.Dob, c(html = mapOf("autocomplete" to "bday")))
        assertEquals(Slot.Phone, c(html = mapOf("type" to "tel")))
    }

    @Test fun profile_values() {
        val p = Profile(name = "Surya Balaji", phone = "+91 98765 43210", address = "12 Gandhi St", city = "Chennai", state = "Tamil Nadu", pincode = "600042")
        assertEquals("Surya", p.value(Slot.FirstName))
        assertEquals("Balaji", p.value(Slot.LastName))
        assertEquals("9876543210", Profile.tenDigits(p.phone))
        assertEquals("12 Gandhi St, Chennai, Tamil Nadu 600042", p.fullAddress())
        assertNull(p.value(Slot.Email))
        assertNull(p.value(Slot.Blocked))
    }
}
