package com.codefathers.knot.act.agent

/** "Sign me up on Spotify as work", "log me into Netflix", "cancel my Prime trial" -> what the pilot should do. */
data class PilotCommand(val goal: Goal, val service: String?, val persona: String?) {
    companion object {
        private val SIGN_UP = Regex("\\b(sign (?:me )?up|signup|register me|create (?:an? |my )?account|make (?:me )?an? account|join)\\b")
        private val LOG_IN = Regex("\\b(log (?:me )?in(?:to)?|login|sign (?:me )?in(?:to)?)\\b")
        private val CANCEL = Regex("\\b(cancel|stop|end|unsubscribe(?: me)?(?: from)?)\\b.*\\b(trial|subscription|membership|plan|premium|prime|${Services.ALL.joinToString("|") { Regex.escape(it.words.first()) }})\\b")
        private val AS = Regex("\\bas (?:my )?(personal|work|office|college|student|parent|amma|appa|mom|dad)\\b")

        fun parse(text: String): PilotCommand? {
            val t = text.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()
            val goal = when {
                CANCEL.containsMatchIn(t) -> Goal.Cancel
                SIGN_UP.containsMatchIn(t) -> Goal.SignUp
                LOG_IN.containsMatchIn(t) -> Goal.LogIn
                else -> return null
            }
            val service = Services.find(t)?.name
            // "sign up" alone in a note ("remind me to sign up for the hackathon") isn't a command
            if (service == null) return null
            val persona = AS.find(t)?.groupValues?.get(1)?.let {
                when (it) { "office" -> "Work"; "student" -> "College"; "amma", "appa", "mom", "dad" -> "Parent"; else -> it.replaceFirstChar(Char::uppercase) }
            }
            return PilotCommand(goal, service, persona)
        }
    }
}
