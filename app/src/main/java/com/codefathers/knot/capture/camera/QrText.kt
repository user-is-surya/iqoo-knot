package com.codefathers.knot.capture.camera

import java.net.URLDecoder

/**
 * Turns what a QR code holds into plain words the rest of Knot already understands
 * (Wi-Fi, UPI, events, contacts, links). Nothing here goes online.
 */
object QrText {

    /** A short line for the camera screen and the text Knot reads. */
    data class Read(val kind: Kind, val headline: String, val text: String)

    enum class Kind { Wifi, Upi, Event, Contact, Link, Text }

    fun describe(raw: String): Read {
        val v = raw.trim()
        return when {
            v.startsWith("WIFI:", true) -> wifi(v)
            v.startsWith("upi://", true) -> upi(v)
            v.contains("BEGIN:VEVENT", true) -> event(v)
            v.startsWith("BEGIN:VCARD", true) || v.startsWith("MECARD:", true) -> contact(v)
            Regex("^(https?://|www\\.)\\S+$", RegexOption.IGNORE_CASE).matches(v) -> Read(Kind.Link, v.removePrefix("https://").removePrefix("http://").take(40), "Link from a QR code: $v")
            else -> Read(Kind.Text, v.take(40), "QR code: $v")
        }
    }

    // WIFI:T:WPA;S:Home_5G;P:secret;H:false;;   (\ escapes ; , : and \)
    private fun wifi(v: String): Read {
        val f = fields(v.substring(5), ';', ':')
        val ssid = f["S"].orEmpty()
        val pass = f["P"]?.takeIf { it.isNotEmpty() && f["T"]?.equals("nopass", true) != true }
        // the raw WIFI: form stays in, so the tier-0 Wi-Fi extractor picks up name and password exactly
        val raw = "WIFI:S:${esc(ssid)};" + (pass?.let { "P:${esc(it)};" } ?: "") + ";"
        return Read(Kind.Wifi, "Wi-Fi $ssid", "Wi-Fi network $ssid${if (pass == null) " (open)" else ""}. $raw")
    }

    // upi://pay?pa=shop@okaxis&pn=Ravi%20Stores&am=250.00&tn=...
    private fun upi(v: String): Read {
        val q = v.substringAfter('?', "").split('&').mapNotNull {
            val k = it.substringBefore('=', "")
            if (k.isEmpty()) null else k.lowercase() to runCatching { URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault(it.substringAfter('='))
        }.toMap()
        val pa = q["pa"].orEmpty()
        val pn = q["pn"]?.takeIf { it.isNotBlank() }
        val am = q["am"]?.toDoubleOrNull()?.takeIf { it > 0 }
        val amount = am?.let { if (it % 1.0 == 0.0) "₹%,d".format(it.toLong()) else "₹%,.2f".format(it) }
        val who = pn ?: pa
        val text = buildString {
            append("Pay $who")
            amount?.let { append(" $it") }
            q["tn"]?.takeIf { it.isNotBlank() }?.let { append(" for $it") }
            // the UPI ID goes last with nothing stuck to it, so the UPI ID extractor finds it whole
            append(" by UPI, UPI ID $pa")
        }
        return Read(Kind.Upi, listOfNotNull("Pay $who", amount).joinToString(" "), text)
    }

    private fun event(v: String): Read {
        val f = lines(v)
        val title = f["SUMMARY"] ?: "Event"
        val start = f.entries.firstOrNull { it.key.startsWith("DTSTART") }?.value?.let(::icsTime)
        val place = f["LOCATION"]
        val text = listOfNotNull(title, start?.let { "on $it" }, place?.let { "at $it" }).joinToString(" ") + "."
        return Read(Kind.Event, title.take(40), text)
    }

    private fun contact(v: String): Read {
        val name: String?
        val phone: String?
        val email: String?
        if (v.startsWith("MECARD:", true)) {
            val f = fields(v.substring(7), ';', ':')
            name = f["N"]?.split(',')?.reversed()?.joinToString(" ")?.trim(); phone = f["TEL"]; email = f["EMAIL"]
        } else {
            val f = lines(v)
            name = f["FN"] ?: f["N"]?.split(';')?.filter { it.isNotBlank() }?.reversed()?.joinToString(" ")
            phone = f.entries.firstOrNull { it.key.startsWith("TEL") }?.value
            email = f.entries.firstOrNull { it.key.startsWith("EMAIL") }?.value
        }
        val text = listOfNotNull(name?.let { "Contact: $it" } ?: "Contact", phone?.let { "phone $it" }, email?.let { "email $it" }).joinToString(", ") + "."
        return Read(Kind.Contact, name ?: phone ?: "Contact", text)
    }

    /** "KEY:value" lines (vCard, iCalendar); parameters after ';' stay in the key. */
    private fun lines(v: String): Map<String, String> =
        v.replace("\r\n ", "").lines().mapNotNull { l ->
            val i = l.indexOf(':')
            if (i <= 0) null else l.substring(0, i).uppercase() to l.substring(i + 1).trim()
        }.toMap()

    /** "K:v;K2:v2" with backslash escapes. */
    private fun fields(body: String, sep: Char, kv: Char): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val cur = StringBuilder()
        var i = 0
        fun flush() {
            val s = cur.toString(); cur.clear()
            val k = s.indexOf(kv)
            if (k > 0) out[s.substring(0, k).uppercase()] = s.substring(k + 1).replace("\u0000", "")
        }
        while (i < body.length) {
            val c = body[i]
            when {
                c == '\\' && i + 1 < body.length -> { cur.append(body[i + 1]); i += 2; continue }
                c == sep -> flush()
                else -> cur.append(c)
            }
            i++
        }
        flush()
        return out
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:")

    /** 20261224T183000 -> "24 Dec 2026, 6:30 PM" style words the date engine reads. */
    private fun icsTime(v: String): String {
        val m = Regex("(\\d{4})(\\d{2})(\\d{2})(?:T(\\d{2})(\\d{2}))?").find(v) ?: return v
        val (y, mo, d) = m.destructured
        val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val date = "${d.toInt()} ${months[mo.toInt() - 1]} $y"
        val h = m.groups[4]?.value?.toInt() ?: return date
        val min = m.groups[5]!!.value
        val ampm = if (h < 12) "AM" else "PM"
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "$date, $h12:$min $ampm"
    }
}
