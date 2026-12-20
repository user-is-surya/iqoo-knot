package com.codefathers.knot.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.codefathers.knot.KnotApp
import com.codefathers.knot.capture.DoActivity
import com.codefathers.knot.capture.RememberActivity
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Status
import com.codefathers.knot.promise.Untie
import com.codefathers.knot.ui.components.KnotIcons
import com.codefathers.knot.ui.components.KnotRow
import com.codefathers.knot.ui.components.KnotTopBar
import com.codefathers.knot.ui.components.RowDivider
import com.codefathers.knot.ui.components.RowGroup
import com.codefathers.knot.ui.components.SectionTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Demo kit: the five demo flows, one tap each, for filming and for judges trying the APK.
 * Every button runs the real pipeline on a sample message (the same sheet, rules, Gemma and
 * untie matcher as a real one). Nothing is sent anywhere: the "credit arrives" step hands a
 * sample bank SMS to the matcher on this phone instead of waiting for a real one.
 */
object DemoSamples {
    const val REFUND = "Your refund of Rs.1,249 for order OD4312987765 has been initiated and will be credited to your account in 5-7 working days. - QuickBite"
    const val CREDIT = "Rs.1,249.00 credited to your A/c XX4821 by QuickBite refund. UPI Ref 436512987654. -HDFC Bank"
    const val BILL = "Dear Customer, your electricity bill of Rs 1,860 for service no 0423156 is due on 24-12-2026. Pay via UPI to tneb@sbi to avoid disconnection."
    const val EVENT = "Alumni meetup this Saturday 6 PM at BIEC, Tumkur Road, Bengaluru. Dinner after. Don't miss it!"
    const val WIFI = "Rahul's wifi: Rahul_Home password mango@1234"
    const val TANGLISH = "tmrw 10am ku lab submission iruku, record ah marakkadha da"
    const val SCAM = "Dear customer your KYC has expired and your SBI account will be blocked today. Update now: http://sbi-kyc-update.in/verify"
    val GROUP = listOf(
        "Priya: Guys project review moved to Monday 11 AM, not Friday",
        "Arjun: venue also changed, it's Seminar Hall 2 now",
        "You: ok I'll bring the printouts",
    )

    /** Pieces of text that only knots made from these samples carry. */
    fun marks(): List<String> =
        listOf(REFUND, CREDIT, BILL, EVENT, WIFI, TANGLISH, SCAM).map { it.take(40) } +
            GROUP.map { it.substringAfter(": ").take(30) }
}

@Composable
fun DemoScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun sheet(text: String, doIt: Boolean = false) {
        val cls = if (doIt) DoActivity::class.java else RememberActivity::class.java
        context.startActivity(
            Intent(context, cls).setAction(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
                .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
                .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                KnotTopBar(
                    "Demo kit", onBack,
                    sub = "Each button runs the real thing on a sample message, on this phone. Use it to film or to try Knot without your own messages.",
                )
            }
            item {
                RowGroup {
                    KnotRow("Start fresh", "Removes only the knots made from these samples, so a take starts clean", KnotIcons.Trash, onClick = {
                        scope.launch {
                            val n = withContext(Dispatchers.IO) {
                                val repo = KnotApp.instance.repository
                                val marks = DemoSamples.marks()
                                repo.askable(5_000).filter { k -> marks.any { k.sourceText.contains(it, ignoreCase = true) } }
                                    .onEach { repo.delete(it.id) }.size
                            }
                            toast(if (n == 0) "Nothing from the Demo kit to remove" else "Removed $n sample ${if (n == 1) "knot" else "knots"}")
                        }
                    })
                }
            }
            item {
                SectionTitle("1. A refund comes back")
                RowGroup {
                    KnotRow("Refund message", "Opens Remember on a QuickBite refund, due in 5-7 working days", KnotIcons.Text, onClick = { sheet(DemoSamples.REFUND) })
                    RowDivider()
                    KnotRow("Make it late", "Moves the newest open refund to yesterday, so the follow-up shows", KnotIcons.Clock, onClick = {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                val repo = KnotApp.instance.repository
                                val k = repo.openOwedWithAmount().filter { it.type == CardType.Refund && it.status == Status.Open }.maxByOrNull { it.createdAt }
                                    ?: return@withContext false
                                val now = System.currentTimeMillis()
                                repo.update(k.copy(dueAt = now - 86_400_000L, updatedAt = now, dueExplanation = (k.dueExplanation ?: "") + " (moved to yesterday in the Demo kit)"))
                                true
                            }
                            toast(if (ok) "The refund is now a day late" else "Tie the refund first")
                        }
                    })
                    RowDivider()
                    KnotRow("A credit arrives", "Hands a sample bank SMS (₹1,249 credited) to the untie matcher", KnotIcons.Check, onClick = {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val c = Untie.parse(DemoSamples.CREDIT, "JD-HDFCBK", now)
                            if (c == null) { toast("Couldn't read the sample credit"); return@launch }
                            val before = withContext(Dispatchers.IO) { KnotApp.instance.repository.openOwedWithAmount().size }
                            withContext(Dispatchers.IO) { Untie.onCredit(context.applicationContext, c) }
                            val after = withContext(Dispatchers.IO) { KnotApp.instance.repository.openOwedWithAmount().size }
                            toast(if (after < before) "Untied: ₹1,249 is back" else "No open ₹1,249 knot to untie")
                        }
                    })
                }
            }
            item {
                SectionTitle("2. Hold to Knot on a group chat")
                Text(
                    "Send these from two phones in a WhatsApp group, open the chat, then hold the side key (or the Knot tile). Tap a line to copy it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                RowGroup {
                    DemoSamples.GROUP.forEachIndexed { i, line ->
                        if (i > 0) RowDivider()
                        KnotRow(line.substringAfter(": "), line.substringBefore(":"), onClick = { copy(context, line.substringAfter(": ")); toast("Copied") }, trailing = {})
                    }
                }
            }
            item {
                SectionTitle("3. Do it")
                RowGroup {
                    KnotRow("Pay a bill", "EB bill ₹1,860: UPI opens filled in, you enter the PIN", KnotIcons.Send, onClick = { sheet(DemoSamples.BILL, doIt = true) })
                    RowDivider()
                    KnotRow("Add an event", "Alumni meetup: calendar and directions", KnotIcons.Calendar, onClick = { sheet(DemoSamples.EVENT, doIt = true) })
                    RowDivider()
                    KnotRow("Join Wi-Fi", "Rahul_Home: one tap to connect", KnotIcons.Widget, onClick = { sheet(DemoSamples.WIFI, doIt = true) })
                }
            }
            item {
                SectionTitle("4. Offline and in your language")
                RowGroup {
                    KnotRow("Save Rahul's Wi-Fi", "Then turn on airplane mode and ask \"What's Rahul's Wi-Fi password?\"", KnotIcons.Lock, onClick = { sheet(DemoSamples.WIFI) })
                    RowDivider()
                    KnotRow("Ask Knot", "Answers from your knots, with the source", KnotIcons.Ask, onClick = { onOpen("ask") })
                    RowDivider()
                    KnotRow("A message in Tanglish", "Tamil typed in English letters. Knot reads it and shows an English version", KnotIcons.Text, onClick = { sheet(DemoSamples.TANGLISH) })
                }
            }
            item {
                SectionTitle("5. Safe by default")
                Text(
                    "The Knot Fill screen records as a black screen once it holds your details. That's on purpose, so your phone and address never end up in a video.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                RowGroup {
                    KnotRow("A scam message", "KYC expired, click here: warned, never saved", KnotIcons.Warning, onClick = { sheet(DemoSamples.SCAM) })
                    RowDivider()
                    KnotRow("Demo Shop", "Our test shop app: Knot Fill on a sign-up form, and a refund request that stops before Submit", KnotIcons.Fill, onClick = {
                        val i = context.packageManager.getLaunchIntentForPackage(com.codefathers.knot.act.agent.Scripts.SHOP)
                        if (i != null) context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else toast("Install the Demo Shop APK first")
                    })
                    RowDivider()
                    KnotRow("Watch Knot fill a sign-up", "Knot fills Demo Shop's form step by step, with Stop on screen. You do the password and Create account", KnotIcons.Person, onClick = {
                        val installed = context.packageManager.getLaunchIntentForPackage(com.codefathers.knot.act.agent.Scripts.SHOP) != null
                        val profile = com.codefathers.knot.act.fill.ProfileStore.loadAll(context).firstOrNull { !it.isEmpty }
                        when {
                            !installed -> toast("Install the Demo Shop APK first")
                            profile == null -> { toast("Fill your details in Knot Fill first"); onOpen("fill") }
                            else -> com.codefathers.knot.act.agent.KnotAgent.pilot(
                                context, com.codefathers.knot.act.agent.Goal.SignUp, "Demo Shop", profile,
                                pkg = null, url = null,
                                component = com.codefathers.knot.act.agent.Scripts.SHOP to "${com.codefathers.knot.act.agent.Scripts.SHOP}.SignUpActivity",
                            )
                        }
                    })
                    RowDivider()
                    KnotRow("Sign up, log in or cancel", "Any app: Knot fills your details, you type the password", KnotIcons.Person, onClick = { onOpen("pilot") })
                }
            }
        }
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Knot demo", text))
}
