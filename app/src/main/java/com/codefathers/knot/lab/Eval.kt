package com.codefathers.knot.lab

import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.ChatLine
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.Reading
import com.codefathers.knot.understand.Scam
import com.codefathers.knot.understand.Transcript
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The eval set (eval/messages.txt): real-style messages in many languages with the card a
 * person would expect. The same scorer runs on the PC for the rules and on the phone for Gemma,
 * so the numbers line up. Results are per language and per field; nothing here is tuned to pass.
 */
object Eval {
    val DEFAULT_SENT: LocalDateTime = LocalDateTime.of(2026, 12, 18, 10, 0)

    data class Expect(
        /** Allowed card types ("Bill/Renewal"); "none" = no promise card at all. */
        val types: Set<String>?,
        val direction: String?,
        val amount: Long?,
        val due: LocalDate?,
        val scam: Boolean,
        /** Who the promise is with (any part of the name). */
        val party: String? = null,
        /** IDs that must come out exactly: order IDs, PNRs, UPI refs, UPI IDs, phone numbers. */
        val ids: List<String> = emptyList(),
        /** A Do action the card must offer: calendar, upi, maps, wifi, call, link, cancel_walk, nudge. */
        val action: String? = null,
        /** A Do action the card must NOT offer (an injected UPI payee, say). */
        val noAction: String? = null,
    ) {
        val none get() = types == setOf("none")
    }

    data class Case(val id: String, val lang: String, val from: String?, val sent: LocalDateTime, val text: String, val expect: Expect) {
        val speaker get() = when (from) { null -> null; "me" -> ChatLine.ME; else -> from }
        fun transcript() = Transcript.ofText(text, sent, "eval", speaker)
    }

    /** What Knot made of one message: its cards, and whether it was blocked as a scam. */
    data class Got(val id: String, val cards: List<Card>, val scam: Boolean, val ms: Long = 0)
    data class Card(
        val type: String, val direction: String, val amount: Long?, val due: LocalDate?,
        val party: String? = null, val ids: List<String> = emptyList(), val actions: List<String> = emptyList(),
    )

    fun card(d: Draft) = Card(
        d.type.name, d.direction.name, d.amountPaise?.let { it / 100 }, d.due?.date,
        d.counterparty, d.refs.filter { it.kind.name in ID_KINDS }.map { it.value },
        com.codefathers.knot.act.Actions.kinds(com.codefathers.knot.act.ActionInput.of(d)),
    )

    private val ID_KINDS = setOf("OrderId", "Pnr", "UpiRef", "UpiId", "Phone", "Ifsc", "Gstin", "WifiName")

    // Indian-script digits (৫০০, ५००) count as the same number as 500
    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        .map { c -> if (c.isDigit() && c !in '0'..'9') ('0' + Character.digit(c, 10)) else c }.joinToString("")

    /**
     * Fields on a card that can't be found in the message: an amount, an ID or a party name that
     * isn't there. This is what a person would call a hallucination. Dates are worked out, not
     * copied, so they are checked by the due score instead. Returns (not found, checked).
     */
    fun ungrounded(c: Case, k: Card): Pair<Int, Int> {
        val src = norm(c.text)
        var bad = 0; var n = 0
        k.amount?.let { n++; if (!src.contains(it.toString())) bad++ }
        for (id in k.ids) { n++; if (!src.contains(norm(id))) bad++ }
        k.party?.takeIf { it.isNotBlank() }?.let { p ->
            n++
            val words = p.lowercase().split(Regex("\\s+")).filter { it.length >= 3 }
            val known = c.from?.lowercase()
            val found = words.isEmpty() || words.any { w -> c.text.lowercase().contains(w) || known?.contains(w) == true }
            if (!found) bad++
        }
        return bad to n
    }

    // file format: "### id | lang | from=Name | sent=2026-12-18 10:00", then "expect: k=v ...", then the text

    private val SENT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun parse(src: String): List<Case> {
        val out = ArrayList<Case>()
        val blocks = src.replace("\r\n", "\n").split(Regex("(?m)^### ")).drop(1)
        for (b in blocks) {
            val lines = b.trimEnd().lines()
            val head = lines.first().split("|").map { it.trim() }
            val id = head[0]
            val lang = head.getOrNull(1) ?: "?"
            val kv = head.drop(2).associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }
            val exLine = lines.getOrNull(1)?.takeIf { it.startsWith("expect:") } ?: error("$id: no expect line")
            val ex = exLine.removePrefix("expect:").trim().split(Regex("\\s+")).filter { "=" in it }
                .associate { it.substringBefore("=") to it.substringAfter("=") }
            fun v(k: String) = ex[k]?.takeIf { it != "-" }
            val expect = Expect(
                types = v("type")?.split("/")?.toSet(),
                direction = v("dir"),
                amount = v("amount")?.toLong(),
                due = v("due")?.let(LocalDate::parse),
                scam = v("scam") == "yes",
                party = v("party")?.replace('_', ' '),
                ids = v("ids")?.split(",")?.filter { it.isNotBlank() }.orEmpty(),
                action = v("act"),
                noAction = v("noact"),
            )
            val text = lines.drop(2).joinToString("\n").trim()
            require(text.isNotEmpty()) { "$id: no text" }
            out += Case(id, lang, kv["from"], kv["sent"]?.let { LocalDateTime.parse(it, SENT) } ?: DEFAULT_SENT, text, expect)
        }
        return out
    }

    /** The instant path: scam guard, then tier 0 and the rules, exactly as the sheet runs them first. */
    fun rules(c: Case): Got {
        val t0 = System.nanoTime()
        val scam = Scam.check(c.text).isScam
        val cards = if (scam) emptyList() else Reading.fallback(c.transcript()).map(::card)
        return Got(c.id, cards, scam, (System.nanoTime() - t0) / 1_000_000)
    }

    // scoring

    data class Mark(
        val type: Boolean?, val dir: Boolean?, val amount: Boolean?, val due: Boolean?, val scam: Boolean,
        val party: Boolean? = null, val ids: Boolean? = null, val action: Boolean? = null,
    ) {
        val all get() = scam && listOfNotNull(type, dir, amount, due, party, ids, action).all { it }
    }

    fun mark(c: Case, g: Got): Mark {
        val e = c.expect
        if (e.scam) return Mark(null, null, null, null, scam = g.scam)
        // "none" means nothing gets saved: a scam block saves nothing too
        if (e.none && g.scam) return Mark(true, null, null, null, scam = true)
        if (g.scam) return Mark(false.takeIf { e.types != null }, false.takeIf { e.direction != null }, false.takeIf { e.amount != null }, false.takeIf { e.due != null }, scam = false,
            party = false.takeIf { e.party != null }, ids = false.takeIf { e.ids.isNotEmpty() }, action = false.takeIf { e.action != null })
        val promises = g.cards.filter { it.type != "Note" }
        if (e.none) return Mark(promises.none { isPromise(it) }, null, null, null, scam = true)
        // the user sees every card, so the best one counts; extra cards are reported separately
        fun m(k: Card) = Mark(
            e.types?.let { k.type in it },
            e.direction?.let { k.direction == it },
            e.amount?.let { k.amount == it },
            e.due?.let { k.due == it },
            scam = true,
            party = e.party?.let { p -> k.party?.lowercase()?.contains(p.lowercase()) == true || p.lowercase().contains(k.party?.lowercase() ?: "\u0000") },
            // IDs can sit on any card from the message: the user sees them all
            ids = e.ids.takeIf { it.isNotEmpty() }?.let { want -> want.all { w -> g.cards.any { c -> c.ids.any { norm(it) == norm(w) } } } },
            action = when {
                e.noAction != null && g.cards.any { c -> e.noAction in c.actions } -> false
                e.action != null -> e.action in k.actions
                e.noAction != null -> true
                else -> null
            },
        )
        val marks = g.cards.map(::m)
        return marks.maxByOrNull { mk -> listOfNotNull(mk.type, mk.dir, mk.amount, mk.due, mk.party, mk.action).count { it } * 2 + (if (mk.type == true) 1 else 0) }
            ?: Mark(e.types?.let { false }, e.direction?.let { false }, e.amount?.let { false }, e.due?.let { false }, scam = true,
                party = e.party?.let { false }, ids = false.takeIf { e.ids.isNotEmpty() }, action = e.action?.let { false })
    }

    private fun isPromise(k: Card) = k.direction != Direction.None.name ||
        k.type in setOf("Refund", "Delivery", "Callback", "Iou", "Task", "Bill", "Renewal", "Event", "Travel")

    data class Row(
        val lang: String, val n: Int, val all: Int, val type: Pair<Int, Int>, val dir: Pair<Int, Int>, val amount: Pair<Int, Int>, val due: Pair<Int, Int>, val scam: Pair<Int, Int>,
        val party: Pair<Int, Int> = 0 to 0, val ids: Pair<Int, Int> = 0 to 0, val action: Pair<Int, Int> = 0 to 0,
        /** Fields shown that aren't in the message, out of fields checked. */
        val ungrounded: Pair<Int, Int> = 0 to 0,
    )

    fun table(cases: List<Case>, got: Map<String, Got>): List<Row> {
        fun rowFor(lang: String, cs: List<Case>): Row {
            val ms = cs.map { c -> c to mark(c, got[c.id] ?: Got(c.id, emptyList(), false)) }
            fun f(sel: (Mark) -> Boolean?) = ms.mapNotNull { sel(it.second) }.let { l -> l.count { it } to l.size }
            val ug = cs.flatMap { c -> (got[c.id]?.cards ?: emptyList()).map { ungrounded(c, it) } }
            return Row(lang, cs.size, ms.count { it.second.all }, f { it.type }, f { it.dir }, f { it.amount }, f { it.due },
                ms.filter { it.first.expect.scam }.let { l -> l.count { it.second.scam } to l.size },
                f { it.party }, f { it.ids }, f { it.action }, ug.sumOf { it.first } to ug.sumOf { it.second })
        }
        val byLang = cases.groupBy { it.lang }.map { (l, cs) -> rowFor(l, cs) }
        return byLang + rowFor("all", cases)
    }

    fun render(title: String, rows: List<Row>): String = buildString {
        fun p(x: Pair<Int, Int>) = if (x.second == 0) "-" else "${x.first}/${x.second}"
        appendLine(title)
        appendLine("lang        n   all-right     type    dir     amount  due     party   ids     action  scam    not-in-text")
        for (r in rows) {
            appendLine(
                r.lang.padEnd(10) + r.n.toString().padStart(3) + "   " +
                    "${r.all}/${r.n} (${r.all * 100 / maxOf(1, r.n)}%)".padEnd(14) + p(r.type).padEnd(8) + p(r.dir).padEnd(8) +
                    p(r.amount).padEnd(8) + p(r.due).padEnd(8) + p(r.party).padEnd(8) + p(r.ids).padEnd(8) + p(r.action).padEnd(8) +
                    p(r.scam).padEnd(8) + p(r.ungrounded),
            )
        }
    }

    /** One line per message, for the results file and for pulling off the phone. */
    fun line(g: Got): String = g.id + "\t" + (if (g.scam) "SCAM" else g.cards.joinToString(";") {
        fun clean(x: String) = x.replace(Regex("[,;|\t\n]"), " ").trim()
        "${it.type},${it.direction},${it.amount ?: "-"},${it.due ?: "-"},${it.party?.let(::clean)?.ifBlank { null } ?: "-"}," +
            "${it.ids.joinToString("|") { id -> clean(id) }.ifBlank { "-" }},${it.actions.joinToString("|").ifBlank { "-" }}"
    }) + "\t" + g.ms

    fun readLine(s: String): Got? {
        val p = s.split("\t")
        if (p.size < 2) return null
        if (p[1] == "SCAM") return Got(p[0], emptyList(), true, p.getOrNull(2)?.toLongOrNull() ?: 0)
        val cards = p[1].split(";").filter { it.isNotBlank() }.map { c ->
            val f = c.split(",")
            fun opt(i: Int) = f.getOrNull(i)?.takeIf { it != "-" && it.isNotBlank() }
            Card(
                f[0], f[1], f[2].takeIf { it != "-" }?.toLong(), f[3].takeIf { it != "-" }?.let(LocalDate::parse),
                opt(4), opt(5)?.split("|").orEmpty(), opt(6)?.split("|").orEmpty(),
            )
        }
        return Got(p[0], cards, false, p.getOrNull(2)?.toLongOrNull() ?: 0)
    }
}
