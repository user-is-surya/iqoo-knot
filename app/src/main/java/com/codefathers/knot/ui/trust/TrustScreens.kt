package com.codefathers.knot.ui.trust

import androidx.compose.ui.semantics.semantics
import android.content.Intent
import android.content.pm.PackageManager
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codefathers.knot.KnotApp
import com.codefathers.knot.knots.Activity
import com.codefathers.knot.lab.Lab
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.ui.theme.KnotColors
import com.codefathers.knot.understand.Transcript
import com.codefathers.knot.understand.llm.DeviceProfile
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.understand.llm.ModelChoice
import com.codefathers.knot.understand.llm.ModelDownload
import com.codefathers.knot.understand.llm.ReadEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
private fun Page(title: String, blurb: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { com.codefathers.knot.ui.components.KnotTopBar(title, onBack, sub = blurb) }
            content()
        }
    }
}

@Composable
private fun Tile(content: @Composable () -> Unit) {
    com.codefathers.knot.ui.components.KnotCard { content() }
}

@Composable
private fun Fact(ok: Boolean, title: String, body: String) = Tile {
    Row(verticalAlignment = Alignment.CenterVertically) {
        com.codefathers.knot.ui.components.KnotIcon(
            if (ok) com.codefathers.knot.ui.components.KnotIcons.Check else com.codefathers.knot.ui.components.KnotIcons.Warning,
            if (ok) "Yes" else "Not yet", tint = if (ok) KnotColors.Untied else MaterialTheme.colorScheme.primary, size = 20.dp,
        )
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
    Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---------------------------------------------------------------- privacy

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uid = remember { Process.myUid() }
    val noInternet = remember {
        val perms = runCatching {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        }.getOrNull().orEmpty()
        android.Manifest.permission.INTERNET !in perms
    }
    val modelReady = remember { ModelDownload.missing(context).isEmpty() }
    // Bytes this app sent, counted by Android, not by Knot. Best baseline: the moment the model
    // download finished (same boot). Without one (models copied by USB, or a restart since), count
    // from when this page opened, so the big number is never the download itself.
    val opened = remember { TrafficStats.getUidTxBytes(uid) }
    val baseline = remember { ModelDownload.txAfterDownload(context)?.takeIf { opened >= it } }
    val since = baseline ?: opened
    val sent by produceState(if (opened < 0) -1L else opened - since) {
        while (true) {
            val now = TrafficStats.getUidTxBytes(uid)
            value = if (now < 0) -1L else (now - since).coerceAtLeast(0)
            delay(1000)
        }
    }
    val airplane by produceState(false) {
        while (true) { value = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1; delay(1500) }
    }
    val model = remember { Gemma.candidates(context).firstOrNull() }
    var details by remember { mutableStateOf(false) }

    Page("Privacy", "What Knot sees, where it keeps it, and proof that it stays on this phone.", onBack) {
        item {
            val cs = MaterialTheme.colorScheme
            Surface(color = cs.inverseSurface, contentColor = cs.inverseOnSurface, shape = com.codefathers.knot.ui.theme.Radii.card, modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (sent < 0) {
                        Text("Not reported", style = MaterialTheme.typography.headlineMedium)
                        Text("This phone doesn't share its network count with apps.", color = cs.inverseOnSurface.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
                    } else {
                        val (num, unit) = PrivacyText.size(sent)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(num, style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"), maxLines = 1)
                            Text(" $unit", style = MaterialTheme.typography.headlineSmall, maxLines = 1, softWrap = false, modifier = Modifier.padding(bottom = 8.dp))
                        }
                        Text(PrivacyText.sentLine(baseline != null), color = cs.inverseOnSurface.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
                        Text("Android counts this, not Knot. Leave this page open while you use Knot to watch it stay at 0.", color = cs.inverseOnSurface.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                    }
                    if (airplane) {
                        Spacer(Modifier.padding(top = 6.dp))
                        Surface(color = KnotColors.Saffron, contentColor = KnotColors.Ink, shape = com.codefathers.knot.ui.theme.Radii.tag) {
                            Text("Airplane mode on. Knot still works.", modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        item {
            Fact(true, if (noInternet) "Knot can't go online" else "Internet only for the AI download",
                if (noInternet) "Knot never asks Android for internet access, so it can't send anything. There is no server."
                else if (modelReady) "Knot only goes online to download its AI, once. There is no server and no account. Your messages never leave this phone."
                else "Knot goes online only to download its AI, once. There is no server and no account. Your messages never leave this phone.")
        }
        item {
            Fact(model != null, "Understanding runs on this phone",
                if (model != null) "Knot's AI reads your messages here, on the phone. Nothing goes to a server."
                else "Knot's AI isn't on this phone yet, so Knot uses its built-in rules. Those run on the phone too.")
        }
        item { Fact(true, "Your knots are locked", "They're stored encrypted, with a key only this phone has.") }
        item { Fact(true, "It reads only when you ask", "The screen is read only when you hold the side key, select text or share. Password boxes are never read.") }
        item { Fact(true, "Some things are never kept", "OTPs, Aadhaar numbers, card numbers and passwords are never saved. Scam messages get a warning and aren't saved.") }
        item { Fact(true, "Logs carry numbers, not words", "Timings and counts only. Your message text never goes into a log.") }
        item {
            Tile {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Details", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { details = !details }) { Text(if (details) "Hide" else "Show") }
                }
                if (details) {
                    val lines = buildList {
                        add("Encryption: SQLCipher database, key kept in the Android Keystore.")
                        add("Network count: TrafficStats for Knot's app ID ($uid).")
                        model?.let { add("AI model: ${it.label}, ${it.file.length() / 1_000_000} MB, on the ${it.proc.name}.") }
                        if (baseline == null && opened > 0) add("Sent by Knot since the phone started: ${PrivacyText.size(opened).let { (n, u) -> "$n $u" }}. That count includes the one-time AI download, if it ran since then.")
                    }
                    for (l in lines) Text(l, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/** Privacy page wording, kept pure so it can be tested. */
object PrivacyText {
    /** "0" "bytes", "812" "bytes", "4.2" "KB", "29.5" "MB": short enough that the unit never wraps. */
    fun size(bytes: Long): Pair<String, String> = when {
        bytes < 1_000 -> bytes.coerceAtLeast(0).toString() to if (bytes == 1L) "byte" else "bytes"
        bytes < 1_000_000 -> String.format(java.util.Locale.US, "%.1f", bytes / 1_000.0) to "KB"
        bytes < 1_000_000_000 -> String.format(java.util.Locale.US, "%.1f", bytes / 1_000_000.0) to "MB"
        else -> String.format(java.util.Locale.US, "%.2f", bytes / 1_000_000_000.0) to "GB"
    }

    fun sentLine(sinceDownload: Boolean): String =
        if (sinceDownload) "sent by Knot since the AI download finished" else "sent by Knot since you opened this page"
}

// ---------------------------------------------------------------- lab

/** Lab page rules, kept pure so they can be tested. */
object LabText {
    fun median(xs: List<Long>): Long? = xs.sorted().takeIf { it.isNotEmpty() }?.let { it[it.size / 2] }

    fun runs(n: Int): String = if (n == 1) "1 run" else "$n runs"

    /** E4B only on phones that can load it (or when it's already picked, so it can be switched back). */
    fun offerBig(tier: DeviceProfile.Tier, picked: String): Boolean = tier == DeviceProfile.Tier.FLAGSHIP || picked == "e4b"

    /** The NPU route exists only for Snapdragon chips in Knot. */
    fun offerNpu(qualcomm: Boolean, picked: String): Boolean = qualcomm || picked == "npu"
}

@Composable
fun LabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    val runs = remember(tick) { Lab.runs(context).reversed() }
    var bench by remember { mutableStateOf<String?>(null) }
    var benching by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(3000); tick++ } }

    var choiceTick by remember { mutableStateOf(0) }
    val profile = remember(tick) { DeviceProfile.of(context) }
    val choice = remember(choiceTick) { ModelChoice.read(context) }
    val model = remember(choiceTick, profile.thermal) { Gemma.candidates(context).firstOrNull()?.label ?: "none" }

    Page("Lab", "For developers. Real numbers from real runs on this phone, to export as CSV.", onBack) {
        item {
            Tile {
                Text("${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}", style = MaterialTheme.typography.titleMedium)
                Text("Android ${Build.VERSION.RELEASE} · ${profile.socModel.takeIf { it.isNotBlank() && it != Build.UNKNOWN } ?: Build.HARDWARE} · %.1f GB RAM · ${profile.tier.name.lowercase()} phone".format(profile.ramGb),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val plan = profile.plan
                Text("Runs $model · ${plan.maxTokens} tokens of context · keeps it ready ${plan.keepWarmMs / 60_000.0} min" +
                    (if (plan.speculative) " · multi-token decoding" else "") +
                    (if (profile.hot) " · phone is hot, using the small model" else if (profile.warm) " · phone is warm" else ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Tile {
                // only offer what can run here: E4B needs a flagship's memory, NPU a Snapdragon
                val bigOk = LabText.offerBig(profile.tier, choice.model)
                val npuOk = LabText.offerNpu(profile.qualcomm, choice.proc)
                Text("Gemma on this phone", style = MaterialTheme.typography.titleMedium)
                Text(if (bigOk) "Auto picks from memory, chip and heat. E4B reads better, E2B is lighter." else "Auto picks from memory, chip and heat. This phone runs E2B; E4B needs about 12 GB of RAM.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChoiceRow(listOfNotNull("auto" to "Auto", ("e4b" to "E4B").takeIf { bigOk }, "e2b" to "E2B"), choice.model) { ModelChoice.setModel(context, it); choiceTick++ }
                ChoiceRow(listOfNotNull("auto" to "Auto", ("npu" to "NPU").takeIf { npuOk }, "gpu" to "GPU", "cpu" to "CPU"), choice.proc) { ModelChoice.setProc(context, it); choiceTick++; if (it == "npu") ModelDownload.start(context) }
                if (choice.proc == "npu") Text(
                    if (profile.hasQualcommNpuRuntime) "NPU: Gemma is fetched once more in a form this Snapdragon can compile (2.6 GB on Wi-Fi), then built for this chip the first time it runs (a few minutes, once). Until then Knot uses the GPU."
                    else "This phone's chip has no NPU route in Knot yet, so Gemma runs on the GPU.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (choice.bigTooSlow && choice.model == ModelChoice.AUTO) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto moved to E2B because E4B was slow here.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { ModelChoice.markBigTooSlow(context, false); choiceTick++ }) { Text("Try E4B again") }
                }
                if (npuOk && !profile.hasQualcommNpuRuntime) Text("NPU: needs a model built for this chip; Knot uses the GPU meanwhile.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            val reads = runs.filter { it.kind == "read" }
            fun secs(xs: List<Long>) = LabText.median(xs)?.let { "%.1f s".format(it / 1000.0) to xs.size }
            val tok = reads.mapNotNull { it.approxTokPerSec }
            val rows = listOf(
                "Rules, no AI" to runs.filter { it.kind == "tier0" }.map { it.ms }.let { xs -> LabText.median(xs)?.let { "$it ms" to xs.size } },
                "Model load" to secs(runs.filter { it.kind == "load" }.map { it.ms }),
                "First knot" to secs(reads.mapNotNull { it.firstMs }),
                "Whole read" to secs(reads.map { it.ms }),
                "Writing speed" to tok.sorted().takeIf { it.isNotEmpty() }?.let { "≈ %.0f tokens/s".format(it[it.size / 2]) to it.size },
                "Memory (app)" to runs.mapNotNull { it.pssMb?.toLong() }.let { xs -> LabText.median(xs)?.let { "$it MB" to xs.size } },
            )
            Tile {
                Text("Typical numbers", style = MaterialTheme.typography.titleMedium)
                Text(if (runs.isEmpty()) "No runs yet. Tie a knot or tap Benchmark." else "Middle value (median) of the runs counted on the right.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for ((k, v) in rows) Row {
                    Text(k, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(v?.first ?: "—", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(v?.second?.let { "  ${LabText.runs(it)}" } ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Writing speed is estimated from the characters written over the whole read (about 3.5 per token), so it is a floor.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(colors = com.codefathers.knot.ui.components.ctaColors(), onClick = {
                    benching = true; bench = "Running 3 reads…"
                    scope.launch {
                        bench = benchmark(context)
                        benching = false; tick++
                    }
                }, enabled = !benching, shape = RoundedCornerShape(16.dp)) { Text(if (benching) "Running…" else "Benchmark this phone") }
                OutlinedButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_TEXT, Lab.csv(runs.reversed()))
                        .putExtra(Intent.EXTRA_SUBJECT, "knot-lab-${Build.MODEL}.csv")
                    context.startActivity(Intent.createChooser(send, "Export Lab CSV"))
                }, enabled = runs.isNotEmpty(), shape = RoundedCornerShape(16.dp)) { Text("Export CSV") }
            }
            bench?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
        }
        items(runs.take(40), key = { it.at.toString() + it.kind }) { r ->
            val t = localOf(r.at).format(DateTimeFormatter.ofPattern("d MMM HH:mm:ss"))
            Text(
                "$t  ${r.kind}  ${r.model ?: ""}  ${r.ms} ms" + (r.firstMs?.let { "  first $it ms" } ?: "") + (r.pssMb?.let { "  ${it} MB" } ?: "") +
                    (r.thermal?.let { "  heat $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { TextButton(onClick = { Lab.clear(context); tick++ }) { Text("Clear runs") } }
    }
}

private const val BENCH_TEXT = "Hi, your refund of Rs 1,249 for order OD4312987 has been initiated and will be credited to your account in 5-7 working days. Team Flipkart"

/** Three reads of the same message: one cold, two warm. Measures charge used and heat, not just time. */
private suspend fun benchmark(context: android.content.Context): String {
    if (!Gemma.available(context)) return "No model on this phone."
    val bm = context.getSystemService(BatteryManager::class.java)
    val pm = context.getSystemService(PowerManager::class.java)
    Gemma.releaseNow(); delay(800)
    val uah0 = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
    val th0 = pm.currentThermalStatus
    val times = mutableListOf<Long>()
    repeat(3) {
        val prompt = Transcript.ofText(BENCH_TEXT, LocalDateTime.now(), "Messages").render()
        Gemma.read(context, prompt).collect { e -> if (e is ReadEvent.Done) times += e.totalMs + (e.loadMs ?: 0) }
    }
    val uah1 = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
    val used = if (uah0 > 0 && uah1 > 0) (uah0 - uah1) / 1000.0 else null
    val charging = bm.isCharging
    val line = "Cold ${times.getOrNull(0)?.let { "%.1f".format(it / 1000.0) } ?: "?"} s, warm ${times.drop(1).joinToString(" / ") { "%.1f".format(it / 1000.0) }} s. " +
        (if (charging) "Charging, so battery use isn't measured. " else used?.let { "Used about %.1f mAh. ".format(it) } ?: "") +
        "Heat level $th0 → ${pm.currentThermalStatus}."
    Lab.logAsync("benchmark", null, Build.MODEL, line)
    return line
}

// ---------------------------------------------------------------- activity log

@Composable
fun ActivityScreen(onBack: () -> Unit, onOpenKnot: (Long) -> Unit) {
    val repo = KnotApp.instance.repository
    val scope = rememberCoroutineScope()
    val items by remember { repo.activity() }.collectAsState(emptyList())
    var confirmClear by remember { mutableStateOf(false) }
    if (confirmClear) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear the activity log?") },
        text = { Text("This removes the list of what Knot did. Your knots stay.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; scope.launch { repo.clearActivity() } }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
    )
    Page("Activity", "Everything Knot did or helped you do, newest first. Kept for 90 days, encrypted.", onBack) {
        if (items.isEmpty()) item { Text("Nothing yet. When you tie a knot or Knot opens something for you, it shows up here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(items, key = { it.id }) { a -> ActivityRow(a, onOpenKnot) }
        if (items.isNotEmpty()) item {
            Spacer(Modifier.padding(top = 12.dp))
            TextButton(onClick = { confirmClear = true }) { Text("Clear the log") }
        }
    }
}

/** Older log lines said "Refund, from Knot" or "from Shell": the app itself is not a source. */
internal fun cleanDetail(detail: String?): String? =
    detail?.replace(Regex(",? ?from (Knot|Shell|Android)(?=,|$)", RegexOption.IGNORE_CASE), "")?.trim()?.trimEnd(',')?.takeIf { it.isNotBlank() }

private val VERB = mapOf(
    "tie" to "Tied", "edit" to "Edited", "untie" to "Untied", "auto_untie" to "Untied by itself", "reopen" to "Tied again",
    "snooze" to "Snoozed", "delete" to "Deleted", "action" to "Opened", "vote" to "Voted", "follow_up" to "Sent a follow-up",
    "reminder" to "Reminded you", "scam_blocked" to "Stopped a scam", "benchmark" to "Benchmarked",
)

@Composable
private fun ActivityRow(a: Activity, onOpenKnot: (Long) -> Unit) {
    val t = localOf(a.at).format(DateTimeFormatter.ofPattern("d MMM, h:mm a"))
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
        onClick = { a.knotId?.let(onOpenKnot) }, enabled = a.knotId != null && a.what != "delete",
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row {
                Text(VERB[a.what] ?: a.what, style = MaterialTheme.typography.labelLarge, color = if (a.what == "scam_blocked") KnotColors.Red else MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            a.title?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            cleanDetail(a.detail)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** A row of chips; one is picked. */
@Composable
private fun ChoiceRow(options: List<Pair<String, String>>, picked: String, onPick: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        for ((key, label) in options) FilterChip(selected = key == picked, onClick = { onPick(key) }, label = { Text(label) })
    }
}
