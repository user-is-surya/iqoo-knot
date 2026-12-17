package com.codefathers.knot.understand

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScamTest {
    @Test fun scams() {
        for (s in listOf(
            "Dear customer your KYC expired, click here to update or your account will be blocked today: bit.ly/sbi-kyc",
            "Dear Consumer, your electricity power will be disconnected tonight at 9.30 pm because your previous month bill was not updated. Call our officer 98xxxxxx21",
            "Congratulations! You have won Rs 25,00,000 in KBC lucky draw. Pay Rs 15,000 processing fee to release",
            "Your parcel is on hold due to incomplete address. Update here www.indiapost-track.top/upd",
            "Hi, I sent an OTP to your number by mistake, please send me the OTP",
            "Earn ₹3000 daily by liking YouTube videos, part time job, daily salary",
            "Install AnyDesk so our executive can process your refund",
        )) assertTrue(s, Scam.check(s).isScam)
    }

    @Test fun realMessagesAreFine() {
        for (s in listOf(
            "Sorry about that! Your refund of ₹1,249 for order #QB-58213 will be credited in 5-7 working days.",
            "Your OTP for login is 482913. Do not share it with anyone.",
            "DBMS record submission tomorrow 10am, don't forget!!",
            "Electricity bill of ₹1,240 for consumer 0123456789 is due on 20 Dec. Pay at tnebnet.org",
            "Your Amazon order has been shipped. Track: https://amzn.in/d/abc123",
        )) assertFalse(s, Scam.check(s).isScam)
    }
}
