package com.codefathers.knot.ui.ledger

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.promise.FollowUp
import com.codefathers.knot.ui.theme.KnotColors
import com.codefathers.knot.understand.Lang
import com.codefathers.knot.understand.llm.Gemma
import kotlinx.coroutines.launch

/** "Show English version" under a message in another language or a code-mixed one. Gemma does it, on the phone. */
@Composable
fun EnglishVersion(text: String) {
    if (!remember(text) { Lang.isNotEnglish(text) }) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var english by remember(text) { mutableStateOf<String?>(null) }
    var busy by remember(text) { mutableStateOf(false) }
    Column(Modifier.animateContentSize()) {
        when {
            english != null -> Column {
                Text("In English", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(english!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> TextButton(onClick = {
                busy = true
                scope.launch {
                    english = Gemma.answer(context, FollowUp.TRANSLATE_SYSTEM, text.take(1200), maxTokens = 220)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: "Couldn't translate this one."
                    busy = false
                }
            }, enabled = !busy) { Text(if (busy) "Translating on your phone…" else "Show English version") }
        }
    }
}

/** The follow-up ladder for a late promise: one draft at a time, sent by the user from their own app. */
@Composable
fun FollowUpCard(k: Knot) {
    val step = remember(k) { FollowUp.step(k) } ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember(k, step) { mutableStateOf(FollowUp.draft(k, step)) }
    var matching by remember(k) { mutableStateOf(false) }
    val late = FollowUp.daysLate(k) ?: 0
    Surface(color = KnotColors.Saffron.copy(alpha = 0.14f), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                (if (late > 0) "$late day${if (late == 1L) "" else "s"} late. " else "Due today and not here yet. ") + step.label.lowercase().replaceFirstChar { it.uppercase() } + " is ready",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(draft, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, draft)
                    context.startActivity(Intent.createChooser(send, "Send follow-up").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    com.codefathers.knot.lab.Lab.logAsync("follow_up", k.id, k.title, step.label)
                }, shape = RoundedCornerShape(14.dp)) { Text("Send…") }
                if (step == FollowUp.Step.Complaint) {
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FollowUp.HELPLINE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }, shape = RoundedCornerShape(14.dp)) { Text("Consumer helpline") }
                } else if (Lang.isNotEnglish(k.sourceText)) {
                    TextButton(onClick = {
                        matching = true
                        scope.launch {
                            Gemma.answer(context, FollowUp.REWRITE_SYSTEM, "Earlier message: ${k.sourceText.take(600)}\nDraft: $draft", maxTokens = 200)
                                ?.trim()?.takeIf { it.length > 10 }?.let { draft = it }
                            matching = false
                        }
                    }, enabled = !matching) { Text(if (matching) "Rewriting…" else "In their language") }
                }
            }
        }
    }
}
