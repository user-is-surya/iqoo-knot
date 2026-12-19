package com.codefathers.knot.ui.sheet

import com.codefathers.knot.understand.ScamVerdict
import com.codefathers.knot.understand.Scam
import com.codefathers.knot.knots.CardType
import androidx.compose.material3.FilterChip
import com.codefathers.knot.capture.assist.KnotReaderService
import com.codefathers.knot.understand.PollInfo
import com.codefathers.knot.understand.CatchUpLine
import com.codefathers.knot.understand.CatchUp
import com.codefathers.knot.understand.Split
import com.codefathers.knot.settings.Features
import com.codefathers.knot.settings.Feature
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AssistChip
import androidx.core.content.ContextCompat
import com.codefathers.knot.act.ActionInput
import com.codefathers.knot.act.Actions
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.ui.edit.Fields
import com.codefathers.knot.ui.edit.FieldsEditor
import com.codefathers.knot.understand.OpenKnot
import com.codefathers.knot.understand.Same
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.codefathers.knot.KnotApp
import com.codefathers.knot.capture.Capture
import com.codefathers.knot.capture.CaptureMode
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.ui.components.KnotGlyph
import com.codefathers.knot.ui.components.rupees
import com.codefathers.knot.ui.theme.KnotColors
import com.codefathers.knot.understand.ChatLayout
import com.codefathers.knot.understand.ChatLine
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.Reading
import com.codefathers.knot.understand.Transcript
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.understand.llm.ReadEvent
import com.codefathers.knot.understand.tier0.BaseTime
import com.codefathers.knot.understand.tier0.DateEngine
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.codefathers.knot.understand.router.FunctionGemmaRouter
import com.codefathers.knot.understand.router.Router
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

private const val TAG = "Knot.Sheet"

/** Where the cards on screen came from. */
private sealed interface ReadStatus {
    data object Rules : ReadStatus
    data class Loading(val model: String) : ReadStatus
    data object Reading : ReadStatus
    data class Done(val model: String, val seconds: Double, val count: Int) : ReadStatus
    data class Failed(val reason: String) : ReadStatus
    data object NoModel : ReadStatus
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureSheet(capture: Capture, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val now = remember { LocalDateTime.ofInstant(Instant.ofEpochMilli(capture.receivedAt), ZoneId.systemDefault()) }

    val transcript = remember { buildTranscript(capture, now) }
    // scam guard: lines that look like scams never become knots
    val scams = remember { transcript.lines.mapIndexedNotNull { i, l -> Scam.check(l.text).takeIf { it.isScam }?.let { i to it } } }
    val scamLines = remember { scams.map { it.first }.toSet() }
    LaunchedEffect(Unit) {
        for ((_, v) in scams) com.codefathers.knot.lab.Lab.logAsync("scam_blocked", null, capture.sourceLabel?.let { "In $it" }, v.reasons.take(2).joinToString(", "))
    }
    fun split(list: List<Draft>) = (if (Features.isOn(Feature.SplitIt)) list.flatMap { Split.expand(it) ?: listOf(it) } else list)
        .filter { it.sourceIndex !in scamLines }
    var drafts by remember { mutableStateOf(split(Reading.fallback(transcript))) }
    var status by remember { mutableStateOf<ReadStatus>(if (Gemma.available(context)) ReadStatus.Rules else ReadStatus.NoModel) }
    var catchUp by remember { mutableStateOf<List<CatchUpLine>>(emptyList()) }
    var openTitles by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var editing by remember { mutableStateOf<Draft?>(null) }
    val tied = remember { mutableStateListOf<Draft>() }
    var closing by remember { mutableStateOf(false) }
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var routerUsed by remember { mutableStateOf(false) }
    // the router lets go of its memory when the sheet closes
    DisposableEffect(Unit) { onDispose { if (routerUsed) FunctionGemmaRouter.releaseNow() } }

    LaunchedEffect(Unit) {
        val all = withContext(Dispatchers.IO) { KnotApp.instance.repository.recentOpen() }
        val open = Same.relevant(
            all.map { k ->
                OpenKnot(k.id, k.title, k.sourceText, k.dueAt?.let { localOf(it).toLocalDate() }, k.place, k.chatTitle, k.sourcePackage, k.refList.map { it.second })
            },
            transcript.isChat, transcript.chatTitle, capture.sourcePackage, capture.text,
        )
        val openKnots = all.filter { k -> open.any { it.id == k.id } }
        openTitles = openKnots.associate { it.id to it.title }
        val t0 = android.os.SystemClock.elapsedRealtime()
        val rulesDrafts = withContext(Dispatchers.Default) { Reading.fallback(transcript, open) }
        com.codefathers.knot.lab.Lab.record(context, "tier0", null, android.os.SystemClock.elapsedRealtime() - t0, inChars = capture.text.length)
        if (status == ReadStatus.Rules || status == ReadStatus.NoModel) drafts = split(rulesDrafts)
        // tier 1: FunctionGemma takes a second look at the cards the rules weren't sure of, on one selection
        // or shared text. Only when a router file is on the phone; with none, nothing here runs.
        if (!transcript.isChat && withContext(Dispatchers.IO) { Router.isOn(context) }) {
            routerUsed = true
            val before = drafts
            launch {
                val changed = Router.refine(context, before)
                // swap in only cards still on screen (Gemma's own cards replace these when it finishes)
                if (changed.isNotEmpty()) drafts = drafts.map { changed[it] ?: it }
                Log.i(TAG, "router looked at ${before.count { !it.route.confident }} changed=${changed.size}")
            }
        }
        Log.i(TAG, "transcript lines=${transcript.lines.size} chat=${transcript.isChat} mine=${transcript.lines.count { it.speaker == ChatLine.ME }} " +
            "named=${transcript.lines.count { it.speaker != null && it.speaker != ChatLine.ME }} rules=${drafts.size} open=${open.size}")
        if (transcript.catchUp) catchUp = CatchUp.mentions(transcript, Features.myName)
        if (status == ReadStatus.NoModel || transcript.lines.isEmpty()) return@LaunchedEffect

        val openForModel = openKnots.map { k ->
            k.id to (k.title + (k.dueAt?.let { " (due ${fmtDay(localOf(it).toLocalDate())})" } ?: ""))
        }
        status = ReadStatus.Reading
        var first = true
        Gemma.read(context, transcript.render(openForModel, Gemma.inputBudget(context))).collect { e ->
            when (e) {
                is ReadEvent.Loading -> status = ReadStatus.Loading(e.model)
                is ReadEvent.Found -> {
                    status = ReadStatus.Reading
                    val d = Reading.draft(transcript, e.knot, open, Gemma.currentLabel(), null) ?: return@collect
                    drafts = split(listOf(d)).fold(if (first) emptyList() else drafts) { acc, x -> Same.mergeInto(acc, x) }
                    first = false
                }
                is ReadEvent.Done -> {
                    status = ReadStatus.Done(e.model, ((e.loadMs ?: 0) + e.totalMs) / 1000.0, e.count)
                    // Gemma looked and found nothing: say so instead of showing the rules' guesses
                    if (e.count == 0 && transcript.isChat) drafts = emptyList()
                    if (transcript.catchUp) catchUp = (CatchUp.checked(transcript, e.digest) + catchUp).distinctBy { it.line to it.say }
                    Log.i(TAG, "shown=${drafts.size} merged=${drafts.sumOf { it.mentions - 1 }} already=${drafts.count { it.alreadyTied }} updates=${drafts.count { it.updatesKnotId != null }}")
                }
                is ReadEvent.Failed -> status = if (e.reason == "no model") ReadStatus.NoModel else ReadStatus.Failed(e.reason)
            }
        }
    }

    fun tie(d: Draft) {
        if (d in tied) return
        tied += d
        if (Build.VERSION.SDK_INT >= 33 && d.due != null &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        scope.launch {
            withContext(Dispatchers.IO) {
                val repo = KnotApp.instance.repository
                val pic = capture.attachments.firstOrNull()
                val knot = d.toKnot().copy(attachment = keepPicture(context, pic), origin = pic?.toString())
                if (d.updatesKnotId != null) repo.applyUpdate(d.updatesKnotId, knot) else repo.tie(knot)
            }
            editing = null
            val left = drafts.count { it !in tied && !it.alreadyTied }
            if (left == 0) { closing = true; delay(1300); onClose() }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val from = listOfNotNull(transcript.chatTitle, capture.sourceLabel).distinct().joinToString(" · ").ifEmpty { null }
            val edit = editing
            when {
                capture.text.isBlank() -> NothingCame(capture.mode == CaptureMode.Screen, capture, onClose)
                closing -> TiedView(tied.lastOrNull()?.title ?: "", tied.size)
                edit != null -> DraftEditor(edit, from, onBack = { editing = null }, onTie = { new ->
                    drafts = drafts.map { if (it == edit) new else it }
                    tie(new)
                })
                else -> FoundList(
                    drafts = drafts.filter { it !in tied },
                    tiedCount = tied.size,
                    status = status,
                    heading = when (capture.mode) {
                        CaptureMode.Screen -> "On this screen"
                        CaptureMode.Do -> "Do something with this"
                        CaptureMode.Remember -> "Tie a knot"
                    },
                    from = from,
                    transcript = transcript,
                    scams = scams,
                    catchUp = catchUp,
                    openTitles = openTitles,
                    onTie = { tie(it) },
                    onTieAll = { drafts.filter { it !in tied && !it.alreadyTied }.forEach { tie(it) } },
                    onOpen = { editing = it },
                    onClose = onClose,
                )
            }
        }
    }
}

private fun buildTranscript(capture: Capture, now: LocalDateTime): Transcript {
    val screen = capture.screen
    val t = when {
        screen != null && screen.rows.size >= 2 -> {
            val title = ChatLayout.transcript(screen.pieces, screen.width, screen.height, now, capture.sourceLabel).chatTitle
            ChatLayout.fromRows(screen.rows, screen.width, screen.height, now, capture.sourceLabel, title)
        }
        screen != null && screen.pieces.isNotEmpty() ->
            ChatLayout.transcript(screen.pieces, screen.width, screen.height, now, capture.sourceLabel)
        capture.mode == CaptureMode.Screen ->
            Transcript(capture.text.lines().map { it.trim() }.filter { it.length > 3 }.map { ChatLine(it) }, now, capture.sourceLabel, isChat = true)
        else -> Transcript.ofText(capture.text, now, capture.sourceLabel, capture.speaker)
    }
    return if (Features.isOn(Feature.GroupCatchUp) && CatchUp.wanted(t)) t.copy(catchUp = true, myName = Features.myName) else t
}

/** A private, downsized copy of a shared picture, so the knot can show it after the share is gone. */
private fun keepPicture(context: android.content.Context, uri: android.net.Uri?): String? = runCatching {
    uri ?: return null
    val bmp = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
        d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        val big = maxOf(info.size.width, info.size.height)
        if (big > 1600) d.setTargetSize(info.size.width * 1600 / big, info.size.height * 1600 / big)
    }
    val dir = java.io.File(context.filesDir, "pictures").apply { mkdirs() }
    val f = java.io.File(dir, "k-${System.currentTimeMillis()}.jpg")
    f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
    f.absolutePath
}.getOrNull()

@Composable
internal fun SheetHeader(title: String, sub: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(26.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NothingCame(screen: Boolean, capture: Capture, onClose: () -> Unit) {
    val context = LocalContext.current
    SheetHeader(if (screen) "On this screen" else "Tie a knot", capture.sourceLabel?.let { "From $it" })
    Text(
        if (screen) "Knot couldn't read this screen. Turn on Knot screen reading once, and holding the side key will work in any app."
        else "Nothing came through. This app didn't share the selected text.",
        style = MaterialTheme.typography.bodyLarge,
    )
    PrimaryButton(if (screen) "Turn on screen reading" else "Close") {
        if (screen) context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        onClose()
    }
}

@Composable
private fun FoundList(
    drafts: List<Draft>,
    tiedCount: Int,
    status: ReadStatus,
    heading: String,
    from: String?,
    transcript: Transcript,
    scams: List<Pair<Int, ScamVerdict>>,
    catchUp: List<CatchUpLine>,
    openTitles: Map<Long, String>,
    onTie: (Draft) -> Unit,
    onTieAll: () -> Unit,
    onOpen: (Draft) -> Unit,
    onClose: () -> Unit,
) {
    SheetHeader(heading, from)
    StatusLine(status, drafts.size, tiedCount)
    for ((i, v) in scams) ScamCard(transcript.lines[i], v)
    if (catchUp.isNotEmpty()) CatchUpCard(catchUp, transcript)

    val reading = status is ReadStatus.Loading || status == ReadStatus.Reading || status == ReadStatus.Rules
    if (drafts.isEmpty() && !reading && scams.isNotEmpty()) {
        PrimaryButton("Close", onClose)
        return
    }
    if (drafts.isEmpty() && !reading) {
        Text(
            if (transcript.isChat) "Nothing here with a date, a promise or a detail worth keeping."
            else "Nothing to tie in this text. You can still save it as a note.",
            style = MaterialTheme.typography.bodyLarge,
        )
        PrimaryButton("Close", onClose)
        return
    }

    val fresh = drafts.filter { !it.alreadyTied }
    Column(
        Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (d in fresh) {
            val poll = d.sourceIndex?.let { transcript.lines.getOrNull(it)?.poll }?.takeIf { d.type == CardType.Poll }
            FoundCard(d, d.updatesKnotId?.let { openTitles[it] }, poll, onTie = { onTie(d) }, onOpen = { onOpen(d) })
        }
        val old = drafts.filter { it.alreadyTied }
        if (old.isNotEmpty()) {
            Text(
                "Already in your knots",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            for (d in old) AlreadyRow(d, d.updatesKnotId?.let { openTitles[it] } ?: d.title, onOpen = { onOpen(d) })
        }
    }
    if (fresh.size > 1) PrimaryButton("Tie all ${fresh.size}", onTieAll)
    PrivacyLine(if (transcript.isChat) "Only this screen was read, because you asked. It stays on this phone." else "Read and kept on this phone. Nothing was sent anywhere.")
}

/** A scam, said plainly: what it is, why we think so, and what to do. Never tied. */
@Composable
private fun ScamCard(line: ChatLine, v: ScamVerdict) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("This looks like a scam", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onErrorContainer)
            for (r in v.reasons.take(4)) Text("• It $r", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            Text(
                "Don't click its link, call its number or share any code. Banks and the EB never ask for KYC or payment through a message. " +
                    "Report it at sancharsaathi.gov.in (Chakshu) or call 1930.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text("“${line.text.trim().take(160)}”", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.75f), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text("Knot didn't save this.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@Composable
private fun CatchUpCard(lines: List<CatchUpLine>, t: Transcript) {
    var open by remember { mutableStateOf<Int?>(null) }
    Surface(color = KnotColors.Saffron.copy(alpha = 0.14f), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Catch-up", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (l in lines) {
                Column(Modifier.fillMaxWidth().clickable { open = if (open == l.line) null else l.line }) {
                    Text((if (l.mention) "@ " else "• ") + l.say, style = MaterialTheme.typography.bodyLarge)
                    if (open == l.line) {
                        val src = t.lines.getOrNull(l.line)
                        if (src != null) Text(
                            (src.speaker?.let { if (it == ChatLine.ME) "You: " else "$it: " } ?: "") + "“${src.text.trim()}”",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlreadyRow(d: Draft, title: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KnotGlyph(KnotColors.Untied, Modifier.size(18.dp), tight = 1f)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (d.mentions > 1) "Mentioned ${d.mentions} times here, nothing new" else "Nothing new here",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("Edit", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun StatusLine(status: ReadStatus, shown: Int, tiedCount: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val busy = status is ReadStatus.Loading || status == ReadStatus.Reading || status == ReadStatus.Rules
        if (busy) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = KnotColors.Saffron)
            Spacer(Modifier.width(8.dp))
        }
        val tiedText = if (tiedCount > 0) "  ·  $tiedCount tied" else ""
        Text(
            when (status) {
                ReadStatus.Rules, ReadStatus.Reading -> "Gemma is reading the whole thing on the phone…"
                is ReadStatus.Loading -> "Waking up ${pretty(status.model)} on the phone…"
                is ReadStatus.Done -> "${pretty(status.model)} read it in %.1f s".format(status.seconds) + tiedText
                is ReadStatus.Failed -> "Quick read only (Gemma didn't answer)$tiedText"
                ReadStatus.NoModel -> "Quick read only (no model on this phone)$tiedText"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun pretty(label: String?): String = when {
    label == null -> "Gemma"
    label.contains("e4b", true) -> "Gemma 4 E4B"
    label.contains("e2b", true) -> "Gemma 4 E2B"
    else -> label
}

@Composable
private fun FoundCard(d: Draft, updatesTitle: String?, poll: PollInfo?, onTie: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TypePill(d.type.label)
                if (d.direction != Direction.None) {
                    Spacer(Modifier.width(8.dp))
                    Text(d.direction.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (d.mentions > 1) {
                    Spacer(Modifier.width(8.dp))
                    Text("· said ${d.mentions} times", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(d.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(d.counterparty, d.amountPaise?.let(::rupees), d.place)
            if (facts.isNotEmpty()) {
                Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            d.due?.let { due ->
                Text("Due ${fmtDay(due.date)}${due.time?.let { ", ${fmtTime(it)}" } ?: ""}", style = MaterialTheme.typography.titleMedium)
                Text(due.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            d.dateNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            if (updatesTitle != null) {
                Text("Changes your knot: $updatesTitle", style = MaterialTheme.typography.labelMedium, color = KnotColors.Untied)
            }
            val who = when (d.speaker) { null -> null; ChatLine.ME -> "You"; else -> d.speaker }
            Text(
                (who?.let { "$it: " } ?: "") + "“${d.text.trim()}”",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            com.codefathers.knot.ui.ledger.EnglishVersion(d.text.trim())
            if (poll != null) PollVote(poll)
            val actions = remember(d) { Actions.forInput(ActionInput.of(d), context).filter { it.id != "share" && !(poll != null && it.id == "open_source") } }
            if (actions.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (a in actions) AssistChip(onClick = { a.run(context, null, d.title) }, label = { Text(a.label) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 2.dp)) {
                OutlinedButton(onClick = onOpen, shape = RoundedCornerShape(14.dp)) { Text("Edit") }
                Button(
                    onClick = onTie,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                ) {
                    Text(
                        when {
                            updatesTitle != null -> "Update it"
                            d.direction == Direction.None -> "Save it"
                            else -> "Tie it"
                        },
                    )
                }
            }
        }
    }
}

/** Vote right here: Knot taps the option in the chat underneath, only when you tap it here. */
@Composable
private fun PollVote(poll: PollInfo, appLabel: String? = null) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val label = appLabel ?: remember {
        KnotReaderService.lastPackage?.let { pkg ->
            if (pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b") "WhatsApp"
            else runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
        }
    }
    val activity = context.let { c ->
        var x: android.content.Context? = c
        while (x is android.content.ContextWrapper && x !is android.app.Activity) x = x.baseContext
        x as? android.app.Activity
    }
    var voted by remember(poll) { mutableStateOf(poll.options.filter { it.mine }.map { it.label }.toSet()) }
    var note by remember { mutableStateOf<String?>(null) }
    Text(if (poll.multi) "Tap to vote (you can pick more than one)" else "Tap to vote", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (o in poll.options) {
            val on = o.label in voted
            FilterChip(
                selected = on,
                onClick = {
                    if (on) return@FilterChip
                    val reader = KnotReaderService.active
                    if (reader == null) { note = "Turn on Knot screen reading to vote from here."; return@FilterChip }
                    note = "Voting…"
                    scope.launch {
                        var r = withContext(Dispatchers.Default) { reader.vote(poll.question, o.label) }
                        if (r == KnotReaderService.Vote.Hidden) {
                            // Android can't reach a chat that our own sheet fully covers: say so, step aside,
                            // tap the option in the chat, let the tick show, then come back
                            val act = activity
                            val app = label ?: "the chat"
                            note = "Voting in $app…"
                            delay(250)
                            android.widget.Toast.makeText(context, "Voting for ${o.label}…", android.widget.Toast.LENGTH_SHORT).show()
                            act?.moveTaskToBack(true)
                            r = reader.voteWhenVisible(poll.question, o.label)
                            delay(450)
                            act?.let { reader.bringBack(it.taskId) }
                        }
                        when (r) {
                            KnotReaderService.Vote.Done -> {
                                voted = if (poll.multi) voted + o.label else setOf(o.label)
                                note = "Voted for ${o.label} ✓"
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
                                com.codefathers.knot.lab.Lab.logAsync("vote", null, poll.question.take(80), o.label)
                            }
                            KnotReaderService.Vote.NotFound -> note = "The poll scrolled out of view. Scroll back to it and try again."
                            else -> note = "Couldn't reach the poll. Open the chat with the poll and try again."
                        }
                    }
                },
                label = { Text(o.label + (o.votes?.let { "  $it" } ?: "")) },
            )
        }
    }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("Voted")) KnotColors.Untied else MaterialTheme.colorScheme.primary) }
}

@Composable
private fun DraftEditor(draft: Draft, from: String?, onBack: () -> Unit, onTie: (Draft) -> Unit) {
    val original = remember(draft) { Fields.of(draft) }
    var fields by remember(draft) { mutableStateOf(original) }

    SheetHeader(if (draft.updatesKnotId != null) "Update the knot" else "Tie a knot", from)
    Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TypePill(draft.type.label)
        FieldsEditor(fields, onChange = { fields = it }, original = original)

        val refs = draft.refs.filter { it.kind != Entity.Kind.WifiPassword }
        if (refs.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in refs) RefChip(refLabel(r.kind), r.value)
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            val who = when (draft.speaker) { null -> null; ChatLine.ME -> "You"; else -> draft.speaker }
            Text(
                (who?.let { "$it: " } ?: "") + "“${(draft.fullText ?: draft.text).trim()}”",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(14.dp),
            )
        }
        com.codefathers.knot.ui.ledger.EnglishVersion((draft.fullText ?: draft.text).trim())
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 52.dp)) { Text("Back") }
        Button(
            onClick = { onTie(fields.applyTo(draft)) },
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
            Text(
                when {
                    draft.updatesKnotId != null -> "Update it"
                    fields.direction == Direction.None -> "Save it"
                    else -> "Tie it"
                },
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun TiedView(title: String, count: Int) {
    val drawn = remember { Animatable(0f) }
    val tight = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        drawn.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        tight.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
    }
    AnimatedContent(count, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "tied") { n ->
        Column(
            Modifier.fillMaxWidth().padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(96.dp), drawn = drawn.value, tight = tight.value, strokeWidth = 1.8f)
            Text(if (n > 1) "Tied $n knots" else "Tied", style = MaterialTheme.typography.titleLarge)
            if (n <= 1) Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("They're in your ledger.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun TypePill(label: String) {
    Text(
        label.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .background(KnotColors.Saffron.copy(alpha = 0.18f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

@Composable
private fun RefChip(label: String, value: String) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun refLabel(k: Entity.Kind) = when (k) {
    Entity.Kind.Pnr -> "PNR"
    Entity.Kind.UpiRef -> "UPI ref"
    Entity.Kind.Ifsc -> "IFSC"
    Entity.Kind.Gstin -> "GSTIN"
    Entity.Kind.OrderId -> "Order"
    Entity.Kind.Phone -> "Phone"
    Entity.Kind.Email -> "Email"
    Entity.Kind.Url -> "Link"
    Entity.Kind.WifiName -> "Wi-Fi"
    else -> k.name
}

@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
internal fun PrivacyLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
    )
}

/** Shown while a shared picture or PDF is being read. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PictureWaitSheet(failed: Boolean, onClose: () -> Unit, voice: Boolean = false) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SheetHeader(if (failed) (if (voice) "Couldn't hear this" else "Couldn't read this") else if (voice) "Listening to the voice note" else "Reading the picture", null)
            if (failed) {
                Text(
                    if (voice) "Knot couldn't make out the words, or Gemma isn't on this phone yet." else "No text found in it. Try a sharper photo, or select the text instead.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                PrimaryButton("Close", onClose)
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary)
                PrivacyLine("Read on this phone. Nothing is uploaded.")
            }
        }
    }
}
