package com.codefathers.knot.act.appfunctions

import android.content.Context
import android.util.Log
import com.codefathers.knot.KnotApp
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.OpenKnot
import com.codefathers.knot.understand.Reading
import com.codefathers.knot.understand.Same
import com.codefathers.knot.understand.Split
import com.codefathers.knot.understand.Transcript
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.understand.llm.ReadEvent
import com.codefathers.knot.understand.router.Router
import com.codefathers.knot.understand.tier0.fmtDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * What Knot's App Functions do, on any Android version (the service that exposes them needs 16+).
 * Text goes through the same steps as the tie sheet: scam guard, tier 0 + rules, the router when
 * its file is on the phone, Gemma when it is installed, and the grounding check on every value
 * Gemma gives. Every call is written to the Activity log, never with the message text.
 */
object KnotFunctions {
    private const val TAG = "Knot.AppFn"
    /** An assistant is waiting: if Gemma can't load and read in this time, the rules' cards stand. */
    private const val GEMMA_MS = 45_000L
    private const val WHO = "Assistant"
    private const val LOG_WHAT = "Answered an assistant"

    suspend fun createFromText(context: Context, text: String, from: String?): TieResult = withContext(Dispatchers.Default) {
        val app = context.applicationContext
        val repo = KnotApp.instance.repository
        Log.i(TAG, "create len=${text.length} from=${if (from == null) "unknown" else if (from.equals("me", true)) "me" else "someone"}")
        when (val g = KnotCalls.gate(text)) {
            is KnotCalls.Gate.Refuse -> {
                repo.log(LOG_WHAT, null, "Didn't save a text", g.why)
                return@withContext TieResult(emptyList(), emptyList(), 0, g.why, emptyList(), "rules")
            }
            is KnotCalls.Gate.ScamText -> {
                repo.log("scam_blocked", null, "From an assistant", g.reasons.take(2).joinToString(", "))
                return@withContext TieResult(emptyList(), emptyList(), 0, "This looks like a scam, so Knot didn't save it.", g.reasons, "rules")
            }
            KnotCalls.Gate.Go -> Unit
        }

        val now = LocalDateTime.now()
        val speaker = from?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it.equals("me", true)) com.codefathers.knot.understand.ChatLine.ME else it }
        val transcript = Transcript.ofText(text, now, WHO, speaker)
        val all = repo.recentOpen()
        val open = Same.relevant(all.map { k -> openKnot(k) }, false, null, null, text)
        val openKnots = all.filter { k -> open.any { it.id == k.id } }

        // tier 0 + rules, then the router's second look at unsure cards (only with its file on the phone)
        var drafts = split(Reading.fallback(transcript, open))
        val changed = Router.refine(app, drafts)
        if (changed.isNotEmpty()) drafts = drafts.map { changed[it] ?: it }
        var readBy = drafts.firstOrNull()?.filledBy ?: "rules"

        // Gemma, when installed: the same read and grounding as the sheet
        if (Gemma.available(app)) {
            val openForModel = openKnots.map { k -> k.id to (k.title + (k.dueAt?.let { " (due ${fmtDay(day(it))})" } ?: "")) }
            var found = emptyList<Draft>()
            var done = false
            withTimeoutOrNull(GEMMA_MS) {
                Gemma.read(app, transcript.render(openForModel, Gemma.inputBudget(app))).collect { e ->
                    when (e) {
                        is ReadEvent.Found -> Reading.draft(transcript, e.knot, open, Gemma.currentLabel(), null)
                            ?.let { d -> found = split(listOf(d)).fold(found) { acc, x -> Same.mergeInto(acc, x) } }
                        is ReadEvent.Done -> done = true
                        else -> Unit
                    }
                }
            }
            Log.i(TAG, "gemma done=$done found=${found.size}")
            if (done && found.isNotEmpty()) { drafts = found; readBy = Gemma.currentLabel() }
        }

        KnotCalls.nothingToSave(drafts)?.let { why ->
            repo.log(LOG_WHAT, null, "Didn't save a text", why)
            return@withContext TieResult(emptyList(), emptyList(), drafts.count { it.alreadyTied }, why, emptyList(), readBy)
        }
        val ms = System.currentTimeMillis()
        val tied = mutableListOf<KnotInfo>()
        val updated = mutableListOf<KnotInfo>()
        for (d in KnotCalls.toSave(drafts)) {
            val knot = d.toKnot()
            if (d.updatesKnotId != null) {
                repo.applyUpdate(d.updatesKnotId, knot)
                repo.get(d.updatesKnotId)?.let { updated += KnotCalls.info(it, ms) }
            } else {
                // repository.tie writes the "Tied ... from Assistant" line and sets the reminder
                val id = repo.tie(knot)
                repo.get(id)?.let { tied += KnotCalls.info(it, ms) }
            }
        }
        Log.i(TAG, "create tied=${tied.size} updated=${updated.size} by=$readBy")
        TieResult(tied, updated, drafts.count { it.alreadyTied }, null, emptyList(), readBy)
    }

    suspend fun listDue(days: Int?): DueList = withContext(Dispatchers.IO) {
        val repo = KnotApp.instance.repository
        val n = (days ?: 7).coerceIn(0, 60)
        val now = System.currentTimeMillis()
        val list = KnotCalls.dueSoon(repo.openWithDue(), now, n)
        val out = DueList(KnotCalls.dueSummary(list, now, n), list.take(25).map { KnotCalls.info(it, now) }, list.count { KnotCalls.isLate(it, now) })
        repo.log(LOG_WHAT, null, "What's due · ${list.size} knot${if (list.size == 1) "" else "s"}", "App Functions, next $n days")
        Log.i(TAG, "due days=$n count=${list.size}")
        out
    }

    suspend fun search(query: String): SearchAnswer = withContext(Dispatchers.IO) {
        val repo = KnotApp.instance.repository
        val q = query.trim().take(300)
        if (q.isEmpty()) return@withContext SearchAnswer(null, emptyList())
        val now = System.currentTimeMillis()
        val open = repo.recentOpen(200)
        val hits = repo.search(q)
        val (answer, knots) = KnotCalls.answer(q, open, hits, LocalDate.now())
        repo.log(LOG_WHAT, null, "Searched knots · ${knots.size} found", "App Functions")
        Log.i(TAG, "search words=${q.split(' ').size} hits=${knots.size} answered=${answer != null}")
        SearchAnswer(answer, knots.take(10).map { KnotCalls.info(it, now) })
    }

    private fun split(list: List<Draft>) = if (Features.isOn(Feature.SplitIt)) list.flatMap { Split.expand(it) ?: listOf(it) } else list

    private fun day(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).toLocalDate()

    private fun openKnot(k: com.codefathers.knot.knots.Knot) =
        OpenKnot(k.id, k.title, k.sourceText, k.dueAt?.let(::day), k.place, k.chatTitle, k.sourcePackage, k.refList.map { it.second })
}
