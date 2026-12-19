package com.codefathers.knot.act.fill

import org.json.JSONArray
import org.json.JSONObject

/**
 * Several profiles for the same person: Personal, Work, College, Parent. Knot Fill and the
 * sign-up agent use the one that fits the app or site, and you can always switch.
 */
object Personas {

    val STARTERS = listOf("Personal", "Work", "College", "Parent")

    fun encode(list: List<Profile>): String = JSONArray().apply { list.forEach { put(it.toJsonObject()) } }.toString()

    /** Reads the stored list, or a single profile saved before personas existed. */
    fun decode(s: String): List<Profile> {
        val t = s.trim()
        val list = if (t.startsWith("[")) JSONArray(t).let { a -> (0 until a.length()).map { Profile.fromJsonObject(a.getJSONObject(it)) } }
        else listOf(Profile.fromJsonObject(JSONObject(t)))
        return list.ifEmpty { listOf(Profile()) }
    }

    /**
     * Which persona to fill with in [pkg] (an app) or on [domain] (a website).
     * 1. one you linked to that app or site; 2. a kind that fits it (work tools -> Work, college
     * portals -> College); 3. your first persona. Empty personas are never picked over a filled one.
     */
    fun pick(list: List<Profile>, pkg: String?, domain: String?): Profile {
        val filled = list.filter { !it.isEmpty }.ifEmpty { list.ifEmpty { listOf(Profile()) } }
        val keys = listOfNotNull(pkg?.lowercase(), domain?.lowercase()?.removePrefix("www."))
        filled.firstOrNull { p -> p.apps.any { a -> keys.any { k -> matches(k, a.lowercase().trim()) } } }?.let { return it }
        kindOf(pkg, domain)?.let { kind -> filled.firstOrNull { it.label.equals(kind, true) }?.let { return it } }
        return filled.first()
    }

    /** The others, after [first]: for the "Fill as ..." list. */
    fun ordered(list: List<Profile>, first: Profile): List<Profile> = listOf(first) + list.filter { it !== first && !it.isEmpty }

    private fun matches(key: String, linked: String): Boolean =
        linked.isNotEmpty() && (key == linked || key.endsWith(".$linked") || key.startsWith("$linked."))

    /** "Work" for office tools and job sites, "College" for campus portals; null when it could be anything. */
    fun kindOf(pkg: String?, domain: String?): String? {
        val k = listOfNotNull(pkg, domain).joinToString(" ").lowercase()
        if (k.isBlank()) return null
        if (WORK.any { it in k }) return "Work"
        if (COLLEGE.any { it in k } || Regex("\\.(ac|edu)(\\.in)?\\b").containsMatchIn(k)) return "College"
        return null
    }

    private val WORK = listOf(
        "com.microsoft.teams", "com.slack", "com.linkedin", "naukri", "zoho", "com.microsoft.office.outlook", "workday",
        "darwinbox", "greythr", "keka", "zoom.us", "atlassian", "jira", "salesforce", "freshworks", "indeed", "foundit", "instahyre",
    )
    private val COLLEGE = listOf("unstop", "internshala", "nptel", "swayam", "scholarship", "collegedunia", "aicte", "ugc.ac", "coursera", "erp.")
}
