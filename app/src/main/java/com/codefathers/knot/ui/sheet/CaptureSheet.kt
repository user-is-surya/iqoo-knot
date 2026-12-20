package com.codefathers.knot.ui.sheet

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import com.codefathers.knot.ui.components.*
import com.codefathers.knot.ui.theme.AmountStyle
import com.codefathers.knot.ui.theme.Haptics
import com.codefathers.knot.ui.theme.Motion
import com.codefathers.knot.ui.theme.Radii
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
import androidx.compose.runtime.mutableIntStateOf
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
    // "Save as a note" when nothing on screen is worth a knot (null if it holds an OTP or Aadhaar)
    val note = remember { Reading.asNote(transcript, capture.sourcePackage) }
    var status by remember { mutableStateOf<ReadStatus>(if (Gemma.available(context)) ReadStatus.Rules else ReadStatus.NoModel) }
    // once the model is in memory the wait is the read itself
    LaunchedEffect(status is ReadStatus.Loading) {
        while (status is ReadStatus.Loading) { if (Gemma.isWarm) { status = ReadStatus.Reading; break }; delay(300) }
    }
    var catchUp by remember { mutableStateOf<List<CatchUpLine>>(emptyList()) }
    var openTitles by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var editing by remember { mutableStateOf<Draft?>(null) }
    val tied = remember { mutableStateListOf<Draft>() }
    var closing by remember { mutableStateOf(false) }
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var routerUsed by remember { mutableStateOf(false) }
    // the router lets go of its memory when the sheet closes
    DisposableEffect(Unit) { onDispose { if (routerUsed) FunctionGemmaRouter.releaseNow() } }
    var attempt by remember { mutableIntStateOf(0) }
    // the time the user waits, from the tap to the answer (model start included), not just the read
    var readStartedAt by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
    var modelInput by remember { mutableStateOf<Pair<List<Pair<Long, String>>, List<OpenKnot>>?>(null) }
    // the on-phone model reads it all; on "Try again" only this part runs again, the rules' cards stay
    suspend fun readWithModel(openForModel: List<Pair<Long, String>>, open: List<OpenKnot>) {
        // a warm-up from the side key or menu tap may still be loading: say so instead of "reading"
        status = if (Gemma.isWarm) ReadStatus.Reading else ReadStatus.Loading(Gemma.currentLabel())
        if (attempt > 0) readStartedAt = android.os.SystemClock.elapsedRealtime()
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
                    status = ReadStatus.Done(e.model, (android.os.SystemClock.elapsedRealtime() - readStartedAt) / 1000.0, e.count)
                    // Gemma read the whole chat and kept nothing (or nothing it said held up against the text):
                    // say so instead of showing the rules' guesses
                    if (transcript.isChat && (e.count == 0 || first)) drafts = emptyList()
                    // a message with a full date and time that Gemma left out still gets its card
                    if (transcript.isChat) drafts = drafts + split(Reading.missed(transcript, drafts, open))
                    if (transcript.catchUp) catchUp = (CatchUp.checked(transcript, e.digest) + catchUp).distinctBy { it.line to it.say }
                    Log.i(TAG, "shown=${drafts.size} merged=${drafts.sumOf { it.mentions - 1 }} already=${drafts.count { it.alreadyTied }} updates=${drafts.count { it.updatesKnotId != null }}")
                }
                is ReadEvent.Failed -> status = if (e.reason == "no model") ReadStatus.NoModel else ReadStatus.Failed(e.reason)
            }
        }
    }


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
        modelInput = openForModel to open
        readWithModel(openForModel, open)
    }
    LaunchedEffect(attempt) {
        val input = modelInput
        if (attempt == 0 || input == null) return@LaunchedEffect
        readWithModel(input.first, input.second)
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
        containerColor = MaterialTheme.colorScheme.background,
        shape = Radii.sheet,
        scrimColor = Color.Black.copy(alpha = 0.42f),
        dragHandle = { SheetHandle() },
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
            // "From Knot" or "From Shell" says nothing: only a real app, or the chat's name
            val app = com.codefathers.knot.understand.Understand.realSource(capture.sourcePackage, capture.sourceLabel)
            val from = listOfNotNull(transcript.chatTitle, app).distinct().joinToString(" · ").ifEmpty { null }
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
                    heading = when {
                        // a scam and nothing else: not a knot to tie
                        scams.isNotEmpty() && drafts.none { it !in tied } -> "Careful"
                        capture.mode == CaptureMode.Screen -> "On this screen"
                        capture.mode == CaptureMode.Do -> "Do something with this"
                        else -> "Tie a knot"
                    },
                    from = from,
                    transcript = transcript,
                    scams = scams,
                    catchUp = catchUp,
                    openTitles = openTitles,
                    onTie = { tie(it) },
                    onTieAll = { drafts.filter { it !in tied && !it.alreadyTied }.forEach { tie(it) } },
                    onOpen = { editing = it },
                    onRetry = { attempt++ },
                    onClose = onClose,
                    onSaveNote = note?.let { n -> { tie(n) } },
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
            Transcript(
                capture.text.lines().map { it.trim() }.filter { it.length > 3 && !ChatLayout.isUiStamp(it) }.map { ChatLine(it) },
                now, capture.sourceLabel, isChat = true,
            )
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
        KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(32.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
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
    onRetry: () -> Unit,
    onClose: () -> Unit,
    /** Keep the whole thing as a plain note; null when it can't be saved (an OTP or Aadhaar in it). */
    onSaveNote: (() -> Unit)? = null,
) {
    SheetHeader(heading, from)
    StatusLine(status, drafts.size, tiedCount, onRetry)
    for ((i, v) in scams) ScamCard(transcript.lines[i], v)
    if (catchUp.isNotEmpty()) CatchUpCard(catchUp, transcript)

    val reading = status is ReadStatus.Loading || status == ReadStatus.Reading || status == ReadStatus.Rules
    if (drafts.isEmpty() && !reading && scams.isNotEmpty()) {
        PrimaryButton("Close", onClose)
        return
    }
    if (drafts.isEmpty() && !reading) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.semantics(mergeDescendants = true) {}) {
            Text("Nothing to save here", style = MaterialTheme.typography.titleLarge)
            Text(Reading.nothingReason(transcript), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // on a chat, nothing found is the answer: closing is the main move, a note is the side option
        if (transcript.isChat) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onSaveNote != null) KnotButton("Save as a note", onSaveNote, kind = ButtonKind.Secondary)
            KnotButton("Close", onClose, modifier = Modifier.weight(1f))
        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KnotButton("Close", onClose, kind = ButtonKind.Secondary)
            if (onSaveNote != null) KnotButton("Save as a note", onSaveNote, modifier = Modifier.weight(1f), haptic = true)
        }
        return
    }

    // a group chat: the rules alone pick up too much, so wait for the on-phone read before showing anything
    val groupRead = Reading.isGroupRead(transcript)
    val holdBack = groupRead && reading
    val shownDrafts = if (holdBack) drafts.filter { it.filledBy != "rules" } else drafts
    if (holdBack && shownDrafts.isEmpty()) {
        ReadingSkeleton()
        PrivacyLine("Only this screen was read, because you asked. It stays on this phone.")
        return
    }
    val fresh = shownDrafts.filter { !it.alreadyTied }
    Column(
        Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (d in fresh) {
            val poll = d.sourceIndex?.let { transcript.lines.getOrNull(it)?.poll }?.takeIf { d.type == CardType.Poll }
            if (transcript.isChat && transcript.lines.size > 1) ChatItemCard(d, d.updatesKnotId?.let { openTitles[it] }, poll, onTie = { onTie(d) }, onOpen = { onOpen(d) })
            else FoundCard(d, d.updatesKnotId?.let { openTitles[it] }, poll, onTie = { onTie(d) }, onOpen = { onOpen(d) })
        }
        val old = shownDrafts.filter { it.alreadyTied }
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
    // not while the read is still going: the list can still change under the user's thumb
    if (fresh.size > 1 && !(groupRead && reading)) KnotButton("Tie all ${fresh.size}", onTieAll, modifier = Modifier.fillMaxWidth(), haptic = true)
    PrivacyLine(if (transcript.isChat) "Only this screen was read, because you asked. It stays on this phone." else "Read and kept on this phone. Nothing was sent anywhere.")
}

/** Calm placeholder cards while the whole chat is read, instead of half-right guesses. */
@Composable
private fun ReadingSkeleton() {
    val cs = MaterialTheme.colorScheme
    val t = rememberInfiniteTransition(label = "skeleton")
    val a by t.animateFloat(0.35f, 0.7f, infiniteRepeatable(tween(900, easing = Motion.standard), RepeatMode.Reverse), label = "alpha")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text("Reading the chat…", style = MaterialTheme.typography.titleMedium)
        Text(
            "Knot keeps only deadlines, plan changes and money owed, and skips the chit-chat.",
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
        )
        repeat(2) {
            Surface(color = cs.surfaceContainer, shape = Radii.card, modifier = Modifier.fillMaxWidth().height(84.dp).graphicsLayer { alpha = a }) {}
        }
    }
}

/** A scam, said plainly: what it is, why we think so, and what to do. Never tied. */
@Composable
private fun ScamCard(line: ChatLine, v: ScamVerdict) {
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.errorContainer, contentColor = cs.onErrorContainer, shape = Radii.card, modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KnotIcon(KnotIcons.Warning, null, tint = cs.onErrorContainer)
                Spacer(Modifier.width(10.dp))
                Text("This looks like a scam", style = MaterialTheme.typography.titleLarge)
            }
            for (r in v.reasons.take(4)) Text("It $r", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Don't tap its link, call its number or share any code. Banks and the EB never ask for KYC or payment by message. " +
                    "Report it at sancharsaathi.gov.in (Chakshu) or call 1930.",
                style = MaterialTheme.typography.bodySmall,
            )
            SourceQuote(line.text.trim().take(160), maxLines = 3)
            Text("Knot didn't save this.", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun CatchUpCard(lines: List<CatchUpLine>, t: Transcript) {
    var open by remember { mutableStateOf<Int?>(null) }
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.secondaryContainer, contentColor = cs.onSecondaryContainer, shape = Radii.card, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Catch-up", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            for (l in lines) {
                Column(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { open = if (open == l.line) null else l.line }) {
                    Text((if (l.mention) "@ " else "") + l.say, style = MaterialTheme.typography.bodyLarge)
                    if (open == l.line) {
                        val src = t.lines.getOrNull(l.line)
                        if (src != null) SourceQuote(src.text.trim(), from = src.speaker?.let { if (it == ChatLine.ME) "You" else it })
                    }
                }
            }
        }
    }
}

@Composable
private fun AlreadyRow(d: Draft, title: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onOpen).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KnotGlyph(KnotColors.Untied, Modifier.size(22.dp), tight = 1f)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (d.mentions > 1) "Said ${d.mentions} times here. Nothing new." else "Nothing new here.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("Edit", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun StatusLine(status: ReadStatus, shown: Int, tiedCount: Int, onRetry: () -> Unit) {
    val busy = status is ReadStatus.Loading || status == ReadStatus.Reading || status == ReadStatus.Rules
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        if (busy) {
            // the thread drawing itself in, over and over, instead of a spinner
            val t = rememberInfiniteTransition(label = "reading")
            val drawn by t.animateFloat(0.1f, 1f, infiniteRepeatable(tween(1100, easing = Motion.standard), RepeatMode.Reverse), label = "drawn")
            KnotGlyph(KnotColors.Saffron, Modifier.size(20.dp), drawn = drawn, strokeWidth = 2.6f)
            Spacer(Modifier.width(8.dp))
        } else if (status is ReadStatus.Done) {
            KnotIcon(KnotIcons.Check, null, tint = KnotColors.Untied, size = 18.dp)
            Spacer(Modifier.width(6.dp))
        }
        val tiedText = if (tiedCount > 0) "  ·  $tiedCount tied" else ""
        Text(
            when (status) {
                ReadStatus.Rules, ReadStatus.Reading -> "Knot is reading the whole thing on this phone…"
                is ReadStatus.Loading -> "Getting ready. The first read after a while takes about 20 seconds…"
                is ReadStatus.Done -> (if (status.seconds < 10) "Read on this phone in %.1f s".format(status.seconds)
                    else "Read on this phone in ${status.seconds.toInt()} s") + tiedText
                is ReadStatus.Failed -> "Quick read for now: the on-phone reader didn't start.$tiedText"
                ReadStatus.NoModel -> "Quick read only. The on-phone reader isn't ready, so these come from Knot's rules.$tiedText"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (status is ReadStatus.Failed) {
            Spacer(Modifier.width(8.dp))
            Text(
                "Try again",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClickLabel = "Read again on this phone") { onRetry() }.padding(vertical = 8.dp),
            )
        }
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
    val cs = MaterialTheme.colorScheme
    KnotCard(onClick = onOpen, padding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KnotTag(d.type.label, toneFor(d.direction))
            if (d.direction != Direction.None) {
                Spacer(Modifier.width(8.dp))
                Text(d.direction.label, style = MaterialTheme.typography.labelMedium, color = directionColor(d.direction))
            }
            if (d.mentions > 1) {
                Spacer(Modifier.width(8.dp))
                Text("said ${d.mentions} times", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            }
        }
        // the on-phone read often sharpens the quick title: fade it over instead of a jump
        AnimatedContent(d.title, transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(160)) }, label = "title") { title ->
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        val facts = listOfNotNull(d.counterparty, d.place).distinctBy { it.trim().lowercase() }
        if (d.amountPaise != null || facts.isNotEmpty()) {
            Row(verticalAlignment = Alignment.Bottom) {
                d.amountPaise?.let { Text(rupees(it), style = AmountStyle.copy(fontSize = 24.sp, lineHeight = 30.sp)); Spacer(Modifier.width(10.dp)) }
                if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        d.due?.let { due ->
            Surface(color = cs.surfaceContainer, shape = Radii.field, modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(whenLine(d.type, due), style = MaterialTheme.typography.titleMedium)
                    WorkingLine(due.explanation)
                }
            }
        }
        d.dateNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.primary) }
        if (updatesTitle != null) {
            Text("Changes your knot: $updatesTitle", style = MaterialTheme.typography.labelMedium, color = KnotColors.Untied)
        }
        val who = when (d.speaker) { null -> null; ChatLine.ME -> "You"; else -> d.speaker }
        Spacer(Modifier.height(2.dp))
        SourceQuote(d.text.trim(), from = who, maxLines = 3) {
            com.codefathers.knot.ui.ledger.EnglishVersion(d.text.trim())
        }
        if (poll != null) PollVote(poll)
        val actions = remember(d) { Actions.forInput(ActionInput.of(d), context).filter { it.id != "share" && !(poll != null && it.id == "open_source") } }
        if (actions.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                for (a in actions) ActionChip(a.label, onClick = { a.run(context, null, d.title) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
            KnotButton("Edit", onOpen, kind = ButtonKind.Secondary)
            KnotButton(
                if (updatesTitle != null) "Update it" else "Tie it",
                onTie, modifier = Modifier.weight(1f), haptic = true,
            )
        }
    }
}

/**
 * One thing found in a chat, kept short so a list of them reads at a glance: what it is, who said it,
 * when it's due, what changed, their words, and one tap to tie. Actions live in Edit.
 */
@Composable
private fun ChatItemCard(d: Draft, updatesTitle: String?, poll: PollInfo?, onTie: () -> Unit, onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    KnotCard(onClick = onOpen, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KnotTag(d.type.label, toneFor(d.direction))
            if (d.direction != Direction.None) {
                Spacer(Modifier.width(8.dp))
                Text(d.direction.label, style = MaterialTheme.typography.labelMedium, color = directionColor(d.direction))
            }
            if (d.mentions > 1) {
                Spacer(Modifier.width(8.dp))
                Text("said ${d.mentions} times", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            }
        }
        Text(d.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        val who = when (d.speaker) { null -> null; ChatLine.ME -> "You"; else -> d.speaker }
        val whenText = d.due?.let { whenLine(d.type, it) }
        val facts = listOfNotNull(
            d.amountPaise?.let { rupees(it) },
            whenText,
            d.place,
            who?.let { "from $it" },
        )
        if (facts.isNotEmpty()) {
            Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        d.replaces?.let { Text("Changed. It was $it", style = MaterialTheme.typography.labelMedium, color = KnotColors.Untied) }
        d.dateNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.primary) }
        if (updatesTitle != null) Text("Changes your knot: $updatesTitle", style = MaterialTheme.typography.labelMedium, color = KnotColors.Untied)
        SourceQuote(d.text.trim(), from = who, maxLines = 2)
        if (poll != null) PollVote(poll)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
            KnotButton("Edit", onOpen, kind = ButtonKind.Secondary)
            KnotButton(
                if (updatesTitle != null) "Update it" else "Tie it",
                onTie, modifier = Modifier.weight(1f), haptic = true,
            )
        }
    }
}

/**
 * "Due Tue 29 Dec" for promises and bills, "On Wed 23 Dec, 4:30 PM" for things that happen, and
 * "This was on Sat 19 Dec" once the day has gone, so nobody sets a reminder for yesterday.
 */
internal fun whenLine(type: CardType, due: com.codefathers.knot.understand.tier0.DueMention, today: java.time.LocalDate = java.time.LocalDate.now()): String {
    val time = due.time?.let { ", ${fmtTime(it)}" }.orEmpty() + due.endTime?.let { " to ${fmtTime(it)}" }.orEmpty()
    val day = fmtDay(due.date) + time
    val happens = type in setOf(CardType.Event, CardType.Travel, CardType.Place, CardType.Document, CardType.Note)
    return when {
        due.date.isBefore(today) && happens -> "This was on $day"
        due.date.isBefore(today) -> "Was due $day, now late"
        happens -> "On $day"
        else -> "Due $day"
    }
}

/** Owed to you is green-ish (it comes back to you), you owe is saffron (your move). */
@Composable
internal fun toneFor(d: Direction) = when (d) {
    Direction.OwedToYou -> TagTone.Owed
    Direction.YouOwe -> TagTone.Owe
    else -> TagTone.Neutral
}

@Composable
internal fun directionColor(d: Direction) = when (d) {
    Direction.OwedToYou -> MaterialTheme.colorScheme.tertiary
    Direction.YouOwe -> MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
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
                                note = "Voted for ${o.label}."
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
        KnotTag(draft.type.label, toneFor(draft.direction))
        FieldsEditor(fields, onChange = { fields = it }, original = original)

        val refs = draft.refs.filter { it.kind != Entity.Kind.WifiPassword }
        if (refs.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in refs) RefChip(refLabel(r.kind), r.value)
            }
        }
        val who = when (draft.speaker) { null -> null; ChatLine.ME -> "You"; else -> draft.speaker }
        SourceQuote((draft.fullText ?: draft.text).trim(), from = who, maxLines = 6) {
            com.codefathers.knot.ui.ledger.EnglishVersion((draft.fullText ?: draft.text).trim())
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KnotButton("Back", onBack, kind = ButtonKind.Secondary)
        KnotButton(
            if (draft.updatesKnotId != null) "Update it" else "Tie it",
            { onTie(fields.applyTo(draft)) }, modifier = Modifier.weight(1f), haptic = true,
        )
    }
}

@Composable
private fun TiedView(title: String, count: Int) {
    val context = LocalContext.current
    val view = LocalView.current
    val reduced = remember { Motion.reduced(context) }
    val drawn = remember { Animatable(if (reduced) 1f else 0f) }
    val tight = remember { Animatable(if (reduced) 1f else 0f) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        if (!reduced) {
            drawn.animateTo(1f, tween(Motion.slow, easing = Motion.emphasizedIn))
            launch { scale.animateTo(1.08f, tween(120)); scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 600f)) }
            tight.animateTo(1f, tween(Motion.base, easing = Motion.standard))
        }
        Haptics.tie(view)
    }
    AnimatedContent(count, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "tied") { n ->
        Column(
            Modifier.fillMaxWidth().padding(vertical = 24.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KnotGlyph(
                MaterialTheme.colorScheme.primary,
                Modifier.size(128.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value },
                drawn = drawn.value, tight = tight.value, strokeWidth = 1.7f,
            )
            Text(if (n > 1) "Tied $n knots" else "Tied", style = MaterialTheme.typography.headlineMedium)
            if (n <= 1) Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text("It's in your ledger. Knot will remind you when it's due.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun TypePill(label: String) = KnotTag(label)

@Composable
private fun RefChip(label: String, value: String) {
    Surface(shape = Radii.field, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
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
internal fun PrimaryButton(text: String, onClick: () -> Unit) = KnotButton(text, onClick, modifier = Modifier.fillMaxWidth())

@Composable
internal fun PrivacyLine(text: String) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        KnotIcon(KnotIcons.Shield, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Shown while a shared picture or PDF is being read. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PictureWaitSheet(failed: Boolean, onClose: () -> Unit, voice: Boolean = false) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.background,
        shape = Radii.sheet,
        scrimColor = Color.Black.copy(alpha = 0.42f),
        dragHandle = { SheetHandle() },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SheetHeader(if (failed) (if (voice) "Couldn't hear this" else "Couldn't read this") else if (voice) "Listening to the voice note" else "Reading the picture", null)
            if (failed) {
                Text(
                    if (voice) "Knot couldn't make out the words. If Knot's on-phone AI isn't downloaded yet, finish Set up first." else "No text found in it. Try a sharper photo, or select the text instead.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                PrimaryButton("Close", onClose)
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                PrivacyLine("Read on this phone. Nothing is uploaded.")
            }
        }
    }
}

@Composable
internal fun SheetHandle() {
    Box(
        Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 36.dp, height = 4.dp)
            .background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)),
    )
}
