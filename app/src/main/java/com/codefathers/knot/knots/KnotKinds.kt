package com.codefathers.knot.knots

/** What a knot is about. Names are stored in the database, so don't rename them. */
enum class CardType(val label: String, val promise: Boolean) {
    Refund("Refund", true),
    Delivery("Delivery or pickup", true),
    Callback("Callback", true),
    Iou("Money owed", true),
    Task("Task", true),
    Bill("Bill", true),
    Event("Event", false),
    Poll("Poll", true),
    /** A free trial turning paid, an auto-renewal, or a return window closing. */
    Renewal("Renewal", true),
    Travel("Travel", false),
    Place("Place", false),
    Wifi("Wi-Fi", false),
    Reference("Reference number", false),
    Contact("Contact", false),
    Warranty("Warranty", false),
    List("List", false),
    Document("Document", false),
    Note("Note", false);

    companion object {
        fun parse(s: String?): CardType? = entries.firstOrNull { it.name.equals(s?.trim()?.replace("_", ""), ignoreCase = true) }
    }
}

/** Which way a promise points. */
enum class Direction(val label: String) {
    OwedToYou("Owed to you"),
    YouOwe("You owe"),
    None("");

    companion object {
        fun parse(s: String?): Direction? = when (s?.trim()?.lowercase()?.replace(" ", "_")) {
            "owed_to_you", "owedtoyou" -> OwedToYou
            "you_owe", "youowe" -> YouOwe
            "none", "" -> None
            else -> null
        }
    }
}
