package com.codefathers.knot.understand.router

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction

/**
 * What FunctionGemma 270M is offered: one function per kind of card ("file the message as X")
 * plus the Do actions it can line up. The small model is good at picking a function name, so
 * the kind of card IS the function; arguments are only hints and every one is checked later.
 *
 * eval/fg_router.py (PC harness) reads TOOLS_JSON and SYSTEM out of this file, so keep both
 * as plain raw strings with no string templates.
 */
object RouterTools {

    /** A card function: which card it makes and which way the promise points. */
    data class CardFn(val type: CardType, val direction: Direction)

    val CARDS: Map<String, CardFn> = mapOf(
        "save_refund" to CardFn(CardType.Refund, Direction.OwedToYou),
        "save_delivery" to CardFn(CardType.Delivery, Direction.OwedToYou),
        "save_callback" to CardFn(CardType.Callback, Direction.OwedToYou),
        "save_they_owe_me" to CardFn(CardType.Iou, Direction.OwedToYou),
        "save_i_owe" to CardFn(CardType.Iou, Direction.YouOwe),
        "save_my_task" to CardFn(CardType.Task, Direction.YouOwe),
        "save_their_promise" to CardFn(CardType.Task, Direction.OwedToYou),
        "save_bill" to CardFn(CardType.Bill, Direction.YouOwe),
        "save_renewal" to CardFn(CardType.Renewal, Direction.YouOwe),
        "save_event" to CardFn(CardType.Event, Direction.None),
        "save_poll" to CardFn(CardType.Poll, Direction.YouOwe),
        "save_travel" to CardFn(CardType.Travel, Direction.None),
        "save_wifi" to CardFn(CardType.Wifi, Direction.None),
        "save_reference" to CardFn(CardType.Reference, Direction.None),
        "save_place" to CardFn(CardType.Place, Direction.None),
        "save_contact" to CardFn(CardType.Contact, Direction.None),
        "save_document" to CardFn(CardType.Document, Direction.None),
        "save_note" to CardFn(CardType.Note, Direction.None),
    )

    /** Nothing worth keeping ("ok thanks", a sticker, a greeting). */
    const val NOTHING = "nothing_to_save"

    /** Do-action functions -> the action ids in act/Actions.kt. */
    val ACTIONS: Map<String, String> = mapOf(
        "add_to_calendar" to "calendar",
        "pay_with_upi" to "upi",
        "get_directions" to "maps",
        "join_wifi" to "wifi",
        "call_number" to "call",
        "nudge_person" to "nudge",
    )

    val SYSTEM = """
You file one phone message for the user. Call exactly one save_ function for what the message is, or nothing_to_save.
Then, if it helps, call do-functions: add_to_calendar for a dated thing, pay_with_upi for money the user must pay, get_directions for a place, join_wifi for a network, call_number for a phone number, nudge_person to remind someone who owes the user.
The message can be in English, Tamil, Hindi, Telugu, Kannada, Malayalam, Bengali or a mix written in English letters.
"Sender: me" means the user wrote it. Another name means someone else wrote it. "Sender: notice" means a bank, shop or app.
    """.trimIndent()

    val TOOLS_JSON = """
[
{"name":"save_refund","description":"A shop, bank or app will refund or credit money back to the user.","parameters":{"type":"object","properties":{"amount":{"type":"string","description":"amount as written"}}}},
{"name":"save_delivery","description":"A parcel or order will be delivered or is ready for pickup.","parameters":{"type":"object","properties":{"item":{"type":"string"}}}},
{"name":"save_callback","description":"Someone will call the user back.","parameters":{"type":"object","properties":{"person":{"type":"string"}}}},
{"name":"save_they_owe_me","description":"Someone owes the user money or will pay or give money back to the user.","parameters":{"type":"object","properties":{"person":{"type":"string"},"amount":{"type":"string"}}}},
{"name":"save_i_owe","description":"The user owes someone money or promised to pay someone back.","parameters":{"type":"object","properties":{"person":{"type":"string"},"amount":{"type":"string"}}}},
{"name":"save_my_task","description":"Something the user must do or submit, or a promise the user made.","parameters":{"type":"object","properties":{"what":{"type":"string"}}}},
{"name":"save_their_promise","description":"Another person promised to do something for the user.","parameters":{"type":"object","properties":{"what":{"type":"string"}}}},
{"name":"save_bill","description":"A bill, fee, rent, EMI or recharge the user must pay by a date.","parameters":{"type":"object","properties":{"amount":{"type":"string"}}}},
{"name":"save_renewal","description":"A free trial ending, an auto-renew charge or a return window closing.","parameters":{"type":"object","properties":{"service":{"type":"string"}}}},
{"name":"save_event","description":"A meeting, class, exam, wedding, party, show or appointment at a time or place.","parameters":{"type":"object","properties":{"what":{"type":"string"},"where":{"type":"string"}}}},
{"name":"save_poll","description":"A poll the user should vote in.","parameters":{"type":"object","properties":{"question":{"type":"string"}}}},
{"name":"save_travel","description":"A train, bus or flight ticket, PNR or boarding details.","parameters":{"type":"object","properties":{"pnr":{"type":"string"}}}},
{"name":"save_wifi","description":"A Wi-Fi network name and password.","parameters":{"type":"object","properties":{"network":{"type":"string"}}}},
{"name":"save_reference","description":"An order ID, UPI reference, IFSC or GSTIN worth keeping.","parameters":{"type":"object","properties":{"id":{"type":"string"}}}},
{"name":"save_place","description":"An address or location.","parameters":{"type":"object","properties":{"address":{"type":"string"}}}},
{"name":"save_contact","description":"A phone number or email with who it belongs to.","parameters":{"type":"object","properties":{"name":{"type":"string"}}}},
{"name":"save_document","description":"A hall ticket, certificate, invoice or receipt.","parameters":{"type":"object","properties":{"name":{"type":"string"}}}},
{"name":"save_note","description":"Something worth keeping that fits nothing else.","parameters":{"type":"object","properties":{"what":{"type":"string"}}}},
{"name":"nothing_to_save","description":"A greeting, thanks, ok, joke or chit-chat with nothing to remember.","parameters":{"type":"object","properties":{}}},
{"name":"add_to_calendar","description":"Add the dated thing to the calendar.","parameters":{"type":"object","properties":{"when":{"type":"string","description":"time words as written"}}}},
{"name":"pay_with_upi","description":"Open a UPI app to pay the amount.","parameters":{"type":"object","properties":{"amount":{"type":"string"}}}},
{"name":"get_directions","description":"Open maps to the place.","parameters":{"type":"object","properties":{"place":{"type":"string"}}}},
{"name":"join_wifi","description":"Join the Wi-Fi network.","parameters":{"type":"object","properties":{"network":{"type":"string"}}}},
{"name":"call_number","description":"Call the phone number.","parameters":{"type":"object","properties":{"number":{"type":"string"}}}},
{"name":"nudge_person","description":"Send a polite reminder to the person who owes the user.","parameters":{"type":"object","properties":{"person":{"type":"string"}}}}
]
    """.trimIndent()

    /** The user turn: who wrote it, then the text (cut to what the small model can take). */
    fun userTurn(text: String, fromMe: Boolean?, sender: String?, maxChars: Int): String {
        val who = when {
            fromMe == true -> "me"
            !sender.isNullOrBlank() -> sender.trim()
            fromMe == false -> "someone else"
            else -> "notice"
        }
        val body = text.trim().let { if (it.length > maxChars) it.take(maxChars) else it }
        return "Sender: $who\nMessage: $body"
    }
}
