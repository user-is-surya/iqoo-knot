package com.codefathers.knot.ui.ask

import com.codefathers.knot.ui.components.*
import com.codefathers.knot.ui.theme.Radii
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import android.content.Intent
import android.speech.RecognizerIntent
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.codefathers.knot.KnotApp
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.ui.theme.KnotColors
import com.codefathers.knot.ui.components.dueLabelFor
import com.codefathers.knot.ui.components.shownSource
import com.codefathers.knot.understand.Ask
import com.codefathers.knot.understand.AskAnswer
import com.codefathers.knot.understand.llm.Gemma
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.codefathers.knot.knots.MeaningIndex
import com.codefathers.knot.understand.Meaning
import com.codefathers.knot.understand.llm.Embedder
import java.time.LocalDate

private const val TAG = "Knot.Ask"

/** Ask Knot: questions about your knots, answered on the phone, each answer showing its source. */
@Composable
fun AskScreen(onBack: () -> Unit, onOpenKnot: (Long) -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<AskAnswer?>(null) }
    // what the user has saved, for the chips: null while loading, so nothing flashes in
    var saved by remember { mutableStateOf<Int?>(null) }
    var chips by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        val repo = KnotApp.instance.repository
        runCatching {
            val open = withContext(Dispatchers.IO) { repo.recentOpen(200) }
            val count = withContext(Dispatchers.IO) { repo.askable() }.size
            chips = Ask.suggestions(open, LocalDate.now())
            saved = count
        }.onFailure { Log.w(TAG, "chips: ${it.javaClass.simpleName}"); saved = 0 }
    }
    // load the search model and index new cards while the question is being typed
    LaunchedEffect(Unit) {
        val repo = KnotApp.instance.repository
        if (Embedder.available(context)) runCatching { MeaningIndex.refresh(context, repo, withContext(Dispatchers.IO) { repo.askable() }) }
    }

    fun ask(question: String) {
        if (question.isBlank()) return
        busy = true; answer = null
        scope.launch {
            val t0 = System.currentTimeMillis()
            val repo = KnotApp.instance.repository
            val open = withContext(Dispatchers.IO) { repo.recentOpen(200) }
            val a = Ask.exact(question, open, LocalDate.now(), showPrivate = true) ?: run {
                val byWords = Ask.rank(question, withContext(Dispatchers.IO) { repo.search(Ask.keywords(question).joinToString(" ")) })
                // and by meaning (EmbeddingGemma on the phone): other words, other languages
                val askable = withContext(Dispatchers.IO) { repo.askable() }
                val byMeaning = AskGuard.meaningful(
                    runCatching { MeaningIndex.find(context, repo, askable, question) }.getOrDefault(emptyList()),
                    askable.size,
                )
                val pool = (askable + byWords).associateBy { it.id }
                val hits = Meaning.merge(byMeaning.map { it.first }, byWords.map { it.id }).mapNotNull { pool[it] }
                Log.i(TAG, "words=${byWords.size} meaning=${byMeaning.size}")
                when {
                    hits.isEmpty() -> AskAnswer(if (askable.isEmpty()) Ask.NOTHING_SAVED else AskGuard.noMatch(question), emptyList(), true)
                    else -> Ask.direct(question, hits[0]) ?: run {
                        val worded = if (Gemma.available(context)) Gemma.answer(context, Ask.SYSTEM, "Knots:\n${Ask.facts(hits)}\n\nQuestion: $question") else null
                        AskAnswer(worded ?: "Closest match: ${hits[0].title}", hits.take(3), worded == null)
                    }
                }
            }
            Log.i(TAG, "kind=${Ask.kind(question)} sources=${a.sources.size} exact=${a.exact} private=${a.sources.count { it.sensitive }} locked=${com.codefathers.knot.knots.PrivateKnots.anyLocked(a.sources)} ms=${System.currentTimeMillis() - t0}")
            // an answer from a private knot (a Wi-Fi password) shows only after the fingerprint or screen lock
            if (com.codefathers.knot.knots.PrivateKnots.anyLocked(a.sources)) {
                com.codefathers.knot.knots.PrivateKnots.unlock(context) { ok ->
                    answer = if (ok) a else AskAnswer("That's in a private knot. Unlock to see it.", emptyList(), true)
                    busy = false
                }
            } else { answer = a; busy = false }
        }
    }

    val speak = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) { q = said; ask(said) }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.safeDrawingPadding().imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                KnotTopBar("Ask Knot", onBack, sub = "Answers come from your knots, on this phone. Works in airplane mode.")
            }
            item {
                val speakNow = {
                    runCatching {
                        speak.launch(
                            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask Knot"),
                        )
                    }
                    Unit
                }
                OutlinedTextField(
                    value = q, onValueChange = { q = it },
                    placeholder = { Text("Ask about anything you saved") },
                    singleLine = true,
                    shape = Radii.field,
                    leadingIcon = { KnotIcon(KnotIcons.Ask, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp) },
                    trailingIcon = {
                        if (q.isBlank()) IconButton(onClick = speakNow) { KnotIcon(KnotIcons.Mic, "Ask by voice") }
                        else IconButton(onClick = { ask(q) }) { KnotIcon(KnotIcons.Send, "Ask", tint = MaterialTheme.colorScheme.primary) }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { ask(q) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (saved == 0) Text(
                    "Nothing saved yet. Save a message, a bill or a ticket to Knot first, then ask about it here.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
                if (chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                    for (s in chips) {
                        ActionChip(s, onClick = { q = s; ask(s) })
                    }
                }
            }
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest) }
            answer?.let { a ->
                item {
                    KnotCard(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text(a.text, style = MaterialTheme.typography.titleLarge)
                        if (a.sources.isEmpty()) Text(
                            "Answers only come from what you saved on this phone.",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (a.sources.isNotEmpty()) Text(
                            if (a.exact) "Straight from your knots" else "Worded on this phone from the knots below",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (a.sources.isNotEmpty()) item { SectionTitle("From") }
                if (a.sources.isNotEmpty()) item {
                    RowGroup { a.sources.forEachIndexed { i, k -> if (i > 0) RowDivider(); SourceRow(k) { onOpenKnot(k.id) } } }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(k: Knot, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(k.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(
                k.counterparty, k.dueAt?.let { dueLabelFor(k.type, it, k.dueHasTime).text },
                shownSource(k.sourceLabel, k.counterparty)?.let { "from $it" },
                if (k.status == Status.Done) "untied" else null,
            )
            if (sub.isNotEmpty()) Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        KnotIcon(KnotIcons.Chevron, "Open", tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp)
    }
}

/** Plain rules that keep Ask Knot from answering with a card that has nothing to do with the question. */
object AskGuard {
    /**
     * Meaning search alone can't tell "related" from "the only card there is": with a handful of
     * knots every card scores about the same. So with fewer than 4 knots a meaning hit has to be
     * a clear one ([Meaning.SURE]); with more, [Meaning.nearest] already checks it stands out.
     */
    fun meaningful(hits: List<Pair<Long, Float>>, knotCount: Int): List<Pair<Long, Float>> =
        if (knotCount >= 4) hits else hits.filter { it.second >= Meaning.SURE }

    /** "Nothing about gas booking in your knots yet." Falls back to the general line when the question has no real words. */
    fun noMatch(question: String): String {
        val words = Ask.keywords(question).filter { it.any(Char::isLetterOrDigit) }.take(4)
        return if (words.isEmpty()) Ask.NO_MATCH else "Nothing about ${words.joinToString(" ")} in your knots yet."
    }
}
