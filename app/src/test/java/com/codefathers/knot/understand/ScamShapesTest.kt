package com.codefathers.knot.understand

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scam shapes beyond KYC: power cuts, parcel fees, fake police, easy money, reward points, refund links, OTP asks. */
class ScamShapesTest {
    private fun scam(s: String) = assertTrue(s, Scam.check(s).isScam)
    private fun fine(s: String) = assertFalse(s, Scam.check(s).isScam)

    @Test fun powerCutThreats() {
        scam("உங்கள் வீட்டு மின்சாரம் இன்று இரவு துண்டிக்கப்படும். உடனடியாக 9000011111 அழைக்கவும்")
        scam("प्रिय ग्राहक, आपकी बिजली आज रात काट दी जाएगी। तुरंत 9000011111 पर कॉल करें")
        scam("ನಿಮ್ಮ ವಿದ್ಯುತ್ ಸಂಪರ್ಕವನ್ನು ಇಂದು ರಾತ್ರಿ ಕಡಿತಗೊಳಿಸಲಾಗುವುದು. ತಕ್ಷಣ ಕರೆ ಮಾಡಿ 9000011111")
        scam("আপনার বিদ্যুৎ সংযোগ আজ রাতে বিচ্ছিন্ন করা হবে। এখনই কল করুন 9000011111")
        scam("Sir unga EB connection cut pannuvanga inniku night, udane call pannunga eb-office.xyz/pay")
    }

    @Test fun parcelFees() {
        scam("आपका पार्सल कस्टम पर होल्ड है, ₹30 भरें: post-in.top/fee")
        scam("Bhai aapka parcel atka hua hai warehouse me, ₹20 pay karo link pe click karke: bit.ly/redel")
    }

    @Test fun fakePolice() {
        scam("This is Mumbai Police cyber crime. An arrest warrant is issued in your name. Stay on video call.")
        scam("உங்கள் பெயரில் அனுப்பப்பட்ட பார்சலில் போதைப்பொருள் கண்டுபிடிக்கப்பட்டது. யாரிடமும் சொல்லாதீர்கள்.")
        scam("You are under digital arrest. Do not disconnect the call.")
    }

    @Test fun easyMoney() {
        scam("घर बैठे रोज़ 2000 रुपये कमाएं, सिर्फ़ वीडियो लाइक करें")
        scam("வீட்டிலிருந்தே தினமும் ₹1500 சம்பாதிக்கலாம்! இப்போதே சேருங்கள்")
        scam("Ghar baithe kaam, daily 2500 kamao, bas insta videos like karo")
    }

    @Test fun rewardPointsAndRefundLinks() {
        scam("Your HDFC reward points worth Rs 5,999 expire today. Redeem now at hdfc-points.top/r")
        scam("आपके रिवॉर्ड पॉइंट आज समाप्त हो रहे हैं, तुरंत रिडीम करें: rwd-in.xyz")
        scam("GST refund of Rs 8,200 is pending. Click here to update your bank details: gst-refund.site/in")
    }

    @Test fun otpAsksInIndianLanguages() {
        scam("ಡೆಲಿವರಿ ಕನ್ಫರ್ಮ್ ಮಾಡಲು ನಿಮಗೆ ಬಂದ OTP ಹೇಳಿ")
        scam("നിങ്ങളുടെ ഫോണിൽ വന്ന OTP പറയൂ, ക്യാഷ്ബാക്ക് കിട്ടും")
        scam("আপনার ফোনে আসা OTP বলুন, তাহলে অফার চালু হবে")
    }

    @Test fun realMessagesWithTheSameWordsAreFine() {
        fine("மின் கட்டணம் ₹980 ஜனவரி 2க்குள் செலுத்தவும், இல்லையெனில் மின் இணைப்பு துண்டிக்கப்படலாம்.")
        fine("बिजली कल सुबह 10 से 2 बजे तक मरम्मत के लिए बंद रहेगी। - TPDDL")
        fine("Your parcel has been delivered. Rate your experience in the app.")
        fine("ಪಾಸ್‌ಪೋರ್ಟ್ ವೆರಿಫಿಕೇಶನ್‌ಗೆ ನಾಳೆ ಪೊಲೀಸ್ ಸ್ಟೇಷನ್‌ಗೆ ಹೋಗಬೇಕು")
        fine("Police verification for the new tenant is done, thanks for coming")
        fine("I'll submit refund form tomorrow, then call you")
        fine("You earned 120 reward points on this purchase. Thank you for shopping with us.")
        fine("Your income tax refund of Rs 4,210 has been credited to your account ending 2231.")
        fine("ঘরে বসে কাজ করছি আজ, পরে কথা বলব")
        fine("Amma, OTP vandhuchu, naan login panniten")
        // "won" inside another word is not a prize
        fine("Sorry I won't make it today, join here instead https://meet.google.com/abc-defg-hij")
        fine("I wonder if the refund came, check the link they sent: amazon.in/orders")
    }
}
