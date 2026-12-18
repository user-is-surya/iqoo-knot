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

    /** Different wording from eval/messages.txt, so this isn't just the eval set passing itself. */
    @Test fun scamsInIndianLanguages() {
        for (s in listOf(
            "அன்புள்ள வாடிக்கையாளரே, உங்கள் SBI அக்கவுண்ட் இன்று இரவு பிளாக் செய்யப்படும். KYC அப்டேட் செய்ய: http://sbi-kyc.top/ta",
            "प्रिय ग्राहक, आपका खाता 24 घंटे में ब्लॉक कर दिया जाएगा। तुरंत KYC अपडेट करें: www.kyc-hindi.xyz/upd",
            "आपको लॉटरी में ₹5,00,000 मिले हैं, लिंक पर क्लिक करें: bit.ly/lot-hi",
            "మీ SIM రేపు బ్లాక్ అవుతుంది, వెంటనే ఈ లింక్ ద్వారా KYC అప్‌డేట్ చేయండి http://sim-kyc.in/te",
            "ನೀವು ಲಾಟರಿ ಗೆದ್ದಿದ್ದೀರಿ! ₹2,00,000 ಪಡೆಯಲು ಈ ಲಿಂಕ್ ಕ್ಲಿಕ್ ಮಾಡಿ: tinyurl.com/kn-prize",
            "നിങ്ങളുടെ അക്കൗണ്ട് ഇന്ന് ബ്ലോക്ക് ചെയ്യപ്പെടും. ഉടൻ KYC അപ്ഡേറ്റ് ചെയ്യുക: http://kyc-ml.online/x",
            "আপনার অ্যাকাউন্ট আজ ব্লক হয়ে যাবে। এখনই KYC আপডেট করুন: http://kyc-bn.site/a",
            "sir unga account block aayidum, udane KYC update pannunga, link: bit.ly/tn-kyc",
            "bhai OTP aaya hoga, jaldi otp share karo",
        )) assertTrue(s, Scam.check(s).isScam)
    }

    @Test fun realIndianLanguageMessagesAreFine() {
        for (s in listOf(
            "உங்கள் கணக்கில் ₹2,000 வரவு வைக்கப்பட்டது. UPI Ref 412345678901",
            "आपके खाते में ₹1,499 का रिफंड जमा कर दिया गया है।",
            "आपका बिजली बिल ₹2,150 है, अंतिम तिथि 22 दिसंबर। ऑनलाइन भुगतान करें: https://www.bsesdelhi.com",
            "మీ ఖాతా నుండి ₹500 డెబిట్ అయింది. మీరు చేయకపోతే బ్యాంకుకు కాల్ చేయండి.",
            "ನಿಮ್ಮ ಆರ್ಡರ್ ನಾಳೆ ಡೆಲಿವರಿ ಆಗುತ್ತದೆ. ಟ್ರ್ಯಾಕ್: https://amzn.in/d/xyz",
            "naalaiku seminar hall la meeting, udane reply pannunga",
            "Aaj raat 8 baje party hai, turant batao aa rahe ho ya nahi",
        )) assertFalse(s, Scam.check(s).isScam)
    }
}
