package com.codefathers.knot.ui.sheet

import android.content.Intent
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
    val drafts = remember { mutableStateListOf<Draft>().apply { addAll(Reading.fallback(transcript)) } }
    var status by remember { mutableStateOf<ReadStatus>(if (Gemma.available(context)) ReadStatus.Rules else ReadStatus.NoModel) }
    val openTitles = remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var editing by remember { mutableStateOf<Draft?>(null) }
    val tied = remember { mutableStateListOf<Draft>() }
    var closing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        Log.i(TAG, "transcript lines=${transcript.lines.size} chat=${transcript.isChat} mine=${transcript.lines.count { it.speaker == ChatLine.ME }} " +
            "named=${transcript.lines.count { it.speaker != null && it.speaker != ChatLine.ME }} rules=${drafts.size}")
        if (status == ReadStatus.NoModel || transcript.lines.isEmpty()) return@LaunchedEffect
        val open = withContext(Dispatchers.IO) { KnotApp.instance.repository.recentOpen() }
        openTitles.value = open.associate { it.id to it.title }
        val openForModel = open.map { k ->
            k.id to (k.title + (k.dueAt?.let { " (due ${fmtDay(com.codefathers.knot.ui.components.localOf(it).toLocalDate())})" } ?: ""))
        }
        val prompt = transcript.render(openForModel)
        status = ReadStatus.Reading
        var first = true
        Gemma.read(context, prompt).collect { e ->
            when (e) {
                is ReadEvent.Loading -> status = ReadStatus.Loading(e.model)
                is ReadEvent.Found -> {
                    status = ReadStatus.Reading
                    val d = Reading.draft(transcript, e.knot, open.map { it.id }.toSet(), Gemma.currentLabel(), null) ?: return@collect
                    if (first) { drafts.clear(); first = false }
                    if (drafts.none { it.sourceIndex == d.sourceIndex && it.title == d.title }) drafts += d
                }
                is ReadEvent.Done -> {
                    status = ReadStatus.Done(e.model, ((e.loadMs ?: 0) + e.totalMs) / 1000.0, e.count)
                    // Gemma looked and found nothing: say so instead of showing the rules' guesses
                    if (e.count == 0 && transcript.isChat) drafts.clear()
                }
                is ReadEvent.Failed -> status = if (e.reason == "no model") ReadStatus.NoModel else ReadStatus.Failed(e.reason)
            }
        }
    }

    fun tie(d: Draft) {
        if (d in tied) return
        tied += d
        scope.launch {
            val repo = withContext(Dispatchers.IO) { KnotApp.instance.repository }
            withContext(Dispatchers.IO) {
                val knot = d.toKnot()
                if (d.updatesKnotId != null) repo.applyUpdate(d.updatesKnotId, knot) else repo.tie(knot)
            }
            editing = null
            val left = drafts.count { it !in tied }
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
                closing -> TiedView(drafts.lastOrNull()?.title ?: "", drafts.size)
                edit != null -> DraftEditor(edit, from, onBack = { editing = null }, onTie = { tie(it) }, onChange = { new ->
                    val i = drafts.indexOf(edit)
                    if (i >= 0) drafts[i] = new
                    editing = new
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
                    openTitles = openTitles.value,
                    onTie = { tie(it) },
                    onTieAll = { drafts.filter { it !in tied }.forEach { tie(it) } },
                    onOpen = { editing = it },
                    onClose = onClose,
                )
            }
        }
    }
}

private fun buildTranscript(capture: Capture, now: LocalDateTime): Transcript {
    val screen = capture.screen
    return when {
        screen != null && screen.pieces.isNotEmpty() ->
            ChatLayout.transcript(screen.pieces, screen.width, screen.height, now, capture.sourceLabel)
        capture.mode == CaptureMode.Screen ->
            Transcript(capture.text.lines().map { it.trim() }.filter { it.length > 3 }.map { ChatLine(it) }, now, capture.sourceLabel, isChat = true)
        else -> Transcript.ofText(capture.text, now, capture.sourceLabel)
    }
}

@Composable
private fun SheetHeader(title: String, sub: String?) {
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
    openTitles: Map<Long, String>,
    onTie: (Draft) -> Unit,
    onTieAll: () -> Unit,
    onOpen: (Draft) -> Unit,
    onClose: () -> Unit,
) {
    SheetHeader(heading, from)
    StatusLine(status, drafts.size, tiedCount)

    val reading = status is ReadStatus.Loading || status == ReadStatus.Reading || status == ReadStatus.Rules
    if (drafts.isEmpty() && !reading) {
        Text(
            if (transcript.isChat) "Nothing here with a date, a promise or a detail worth keeping."
            else "Nothing to tie in this text. You can still save it as a note.",
            style = MaterialTheme.typography.bodyLarge,
        )
        PrimaryButton("Close", onClose)
        return
    }

    Column(
        Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (d in drafts) {
            FoundCard(d, d.updatesKnotId?.let { openTitles[it] }, onTie = { onTie(d) }, onOpen = { onOpen(d) })
        }
    }
    if (drafts.size > 1) {
        PrimaryButton("Tie all ${drafts.size}", onTieAll)
    }
    PrivacyLine(if (transcript.isChat) "Only this screen was read, because you asked. It stays on this phone." else "Read and kept on this phone. Nothing was sent anywhere.")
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
private fun FoundCard(d: Draft, updatesTitle: String?, onTie: () -> Unit, onOpen: () -> Unit) {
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftEditor(draft: Draft, from: String?, onBack: () -> Unit, onTie: (Draft) -> Unit, onChange: (Draft) -> Unit) {
    var pickingDate by remember { mutableStateOf(false) }

    SheetHeader("Tie a knot", from)

    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val options = listOf(Direction.OwedToYou to "Owed to you", Direction.YouOwe to "You owe", Direction.None to "Just save")
        options.forEachIndexed { i, (dir, label) ->
            SegmentedButton(
                selected = draft.direction == dir,
                onClick = { onChange(draft.copy(direction = dir)) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TypePill(draft.type.label)
        BasicTextField(
            value = draft.title,
            onValueChange = { onChange(draft.copy(title = it)) },
            textStyle = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth(),
        )
        val facts = listOfNotNull(draft.counterparty, draft.amountPaise?.let(::rupees), draft.place)
        if (facts.isNotEmpty()) {
            Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    DueCard(draft, onChangeBase = { pickingDate = true })

    val refs = draft.refs.filter { it.kind != Entity.Kind.WifiPassword }
    if (refs.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in refs) RefChip(refLabel(r.kind), r.value)
        }
    }

    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        val who = when (draft.speaker) { null -> null; ChatLine.ME -> "You"; else -> draft.speaker }
        Text(
            (who?.let { "$it: " } ?: "") + "“${draft.text.trim()}”",
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(14.dp),
        )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 52.dp)) { Text("Back") }
        Button(
            onClick = { onTie(draft.copy(title = draft.title.trim().ifEmpty { draft.type.label })) },
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
            Text(if (draft.direction == Direction.None) "Save it" else "Tie it", style = MaterialTheme.typography.labelLarge)
        }
    }

    if (pickingDate) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = draft.base.at.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val day = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        val base = BaseTime(day.atTime(draft.base.at.toLocalTime()), fromMessage = true)
                        val due = draft.due?.phrase?.let { DateEngine.due(it, base) } ?: DateEngine.due(draft.text, base)
                        onChange(draft.copy(base = base, due = due, dateNote = null))
                    }
                    pickingDate = false
                }) { Text("Use this date") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Cancel") } },
        ) {
            DatePicker(pickerState, title = { Text("When was this written?", Modifier.padding(start = 24.dp, top = 16.dp)) })
        }
    }
}

@Composable
private fun DueCard(draft: Draft, onChangeBase: () -> Unit) {
    val due = draft.due
    val base = draft.base
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp)),
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(KnotColors.Saffron, RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)))
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (due != null) {
                Text("Due ${fmtDay(due.date)}${due.time?.let { ", ${fmtTime(it)}" } ?: ""}", style = MaterialTheme.typography.titleLarge)
                Text(due.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("No date found", style = MaterialTheme.typography.titleMedium)
            }
            draft.dateNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            Text(
                "Counted from: ${base.label}${if (base.fromMessage) "" else " (today)"}.  Change",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onChangeBase).padding(top = 4.dp),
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
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun PrivacyLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
    )
}
