package com.codefathers.knot.ui.ledger

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.codefathers.knot.act.Reply
import com.codefathers.knot.act.ReplyLang
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.ui.components.KnotGlyph
import com.codefathers.knot.understand.llm.Gemma
import kotlinx.coroutines.launch

/**
 * "Reply for me" on a knot: a few short replies in the other person's language. The user picks
 * one, can change it, and sends it from their own app through the share sheet. Knot never sends.
 */
@Composable
fun ReplyCard(k: Knot) {
    if (!remember(k) { Reply.canReply(k) }) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember(k.id) { mutableStateOf(false) }
    val lang = remember(k) { Reply.languageOf(k) }
    val drafts = remember(k, lang) { Reply.drafts(k, lang) }
    var picked by remember(k.id) { mutableStateOf<Int?>(null) }
    var text by remember(k.id) { mutableStateOf("") }
    var rewriting by remember(k.id) { mutableStateOf(false) }
    val canRewrite = remember { Gemma.available(context) }
    val who = (k.speaker?.takeIf { it != "me" } ?: k.counterparty)?.substringBefore(' ')

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.animateContentSize()) {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(18.dp), tight = 0.4f)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Reply for me", style = MaterialTheme.typography.titleSmall)
                    Text(
                        (if (lang == ReplyLang.Other) "Ready in English, Gemma can match their language" else "In ${lang.label}, the way ${who ?: "they"} wrote"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(if (open) "Hide" else "Show", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (!open) return@Column
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                drafts.forEachIndexed { i, d ->
                    val chosen = picked == i
                    Surface(
                        color = if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        border = if (chosen) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        onClick = { picked = i; text = d },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(d, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp)) }
                }
                if (picked != null) {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it },
                        label = { Text("Your reply") }, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.trim())
                                context.startActivity(Intent.createChooser(send, "Send your reply").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                com.codefathers.knot.lab.Lab.logAsync("reply_draft", k.id, k.title, "${lang.label}, opened share sheet")
                            },
                            enabled = text.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = com.codefathers.knot.ui.theme.Brand.look.cta, contentColor = androidx.compose.ui.graphics.Color.White),
                        ) { Text("Send…") }
                        if (lang != ReplyLang.English && canRewrite) {
                            TextButton(onClick = {
                                rewriting = true
                                scope.launch {
                                    Gemma.answer(context, Reply.REWRITE_SYSTEM, "Earlier message: ${k.sourceText.take(600)}\nReply: $text", maxTokens = 160)
                                        ?.trim()?.takeIf { it.length > 3 }?.let { text = it }
                                    rewriting = false
                                }
                            }, enabled = !rewriting) { Text(if (rewriting) "Rewriting on your phone…" else "In their words") }
                        }
                    }
                    Text(
                        "Knot doesn't send anything. You pick the chat and press send.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
