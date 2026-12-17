package com.codefathers.knot.ui.sheet

import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.ModelFields
import com.codefathers.knot.understand.ScreenSplitter
import com.codefathers.knot.understand.Understand
import com.codefathers.knot.understand.llm.CardModel
import com.codefathers.knot.understand.tier0.BaseTime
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureSheet(capture: Capture, onClose: () -> Unit) {
    val context = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val now = remember { LocalDateTime.ofInstant(Instant.ofEpochMilli(capture.receivedAt), ZoneId.systemDefault()) }

    // start loading the model while the user reads the card
    LaunchedEffect(Unit) { if (capture.text.isNotBlank()) CardModel.warmUp(context) }

    val screen = capture.mode == CaptureMode.Screen
    val candidates = remember {
        if (screen && capture.text.isNotBlank()) {
            ScreenSplitter.candidates(capture.text, now, capture.sourcePackage, capture.sourceLabel).also {
                Log.i("Knot.Sheet", "screen candidates=${it.size}")
            }
        } else emptyList()
    }
    var picked by remember {
        mutableStateOf(
            if (!screen && capture.text.isNotBlank()) {
                Understand.quick(capture.text, BaseTime(now, fromMessage = false), null, capture.sourcePackage, capture.sourceLabel)
                    .also { Log.i("Knot.Sheet", "quick type=${it.type} dir=${it.direction} due=${it.due != null} tier0_ms=${it.tier0Millis}") }
            } else null,
        )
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
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val draft = picked
            when {
                capture.text.isBlank() -> NothingCame(screen, capture, onClose)
                draft != null -> DraftEditor(
                    initial = draft,
                    heading = if (capture.mode == CaptureMode.Do) "Do something with this" else "Tie a knot",
                    from = capture.sourceLabel,
                    onBack = if (screen) ({ picked = null }) else null,
                    onClose = onClose,
                )
                else -> PickList(candidates, capture, onPick = { picked = it }, onClose = onClose)
            }
        }
    }
}

@Composable
private fun SheetHeader(title: String, sub: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(26.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NothingCame(screen: Boolean, capture: Capture, onClose: () -> Unit) {
    val context = LocalContext.current
    SheetHeader(if (screen) "Knots on this screen" else "Tie a knot", capture.sourceLabel?.let { "From $it" })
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
private fun PickList(candidates: List<Draft>, capture: Capture, onPick: (Draft) -> Unit, onClose: () -> Unit) {
    SheetHeader("Knots on this screen", capture.sourceLabel?.let { "From $it" })
    if (candidates.isEmpty()) {
        Text(
            "Nothing with a date, a promise or a detail worth keeping here. Try a chat with a deadline in it.",
            style = MaterialTheme.typography.bodyLarge,
        )
        PrimaryButton("Close", onClose)
        return
    }
    Text(
        "Found ${candidates.size}. Pick one to tie.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(
        Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (d in candidates) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().clickable { onPick(d) },
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TypePill(d.type.label)
                        if (d.due != null) {
                            Spacer(Modifier.width(8.dp))
                            Text(dueText(d), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text(d.text, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    PrivacyLine("Only this screen was read, because you asked. It stays on this phone.")
}

private fun dueText(d: Draft): String {
    val due = d.due ?: return ""
    return fmtDay(due.date) + (due.time?.let { ", ${fmtTime(it)}" } ?: "")
}

private enum class ModelState { Thinking, Done, Failed, Off }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftEditor(initial: Draft, heading: String, from: String?, onBack: (() -> Unit)?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var base by remember { mutableStateOf(initial.base) }
    var model by remember { mutableStateOf<ModelFields?>(null) }
    var modelState by remember { mutableStateOf(if (CardModel.available(context)) ModelState.Thinking else ModelState.Off) }
    var titleEdit by remember { mutableStateOf<String?>(null) }
    var directionPick by remember { mutableStateOf<Direction?>(null) }
    var pickingDate by remember { mutableStateOf(false) }
    var tied by remember { mutableStateOf(false) }

    val quick = remember(base) {
        Understand.quick(initial.text, base, initial.fromMe, initial.sourcePackage, initial.sourceLabel)
    }
    val draft = model?.let { Understand.merge(quick, it) } ?: quick
    val direction = directionPick ?: draft.direction
    val title = titleEdit ?: draft.title

    LaunchedEffect(Unit) {
        if (modelState == ModelState.Thinking && initial.blockedReason == null) {
            val m = CardModel.fill(context, Understand.header(quick), quick.text)
            model = m
            modelState = if (m != null) ModelState.Done else ModelState.Failed
        }
    }

    val blocked = draft.blockedReason
    SheetHeader(if (tied) "Tied" else heading, from?.let { "From $it" })

    if (blocked != null) {
        WarningCard(blocked)
        PrimaryButton("Close", onClose)
        return
    }

    AnimatedContent(tied, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "tie") { done ->
        if (done) {
            TiedView(title, direction)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val options = listOf(Direction.OwedToYou to "Owed to you", Direction.YouOwe to "You owe", Direction.None to "Just save")
                    options.forEachIndexed { i, (d, label) ->
                        SegmentedButton(
                            selected = direction == d,
                            onClick = { directionPick = d },
                            shape = SegmentedButtonDefaults.itemShape(i, options.size),
                            label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TypePill(draft.type.label)
                    BasicTextField(
                        value = title,
                        onValueChange = { titleEdit = it },
                        textStyle = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val facts = listOfNotNull(
                        draft.counterparty,
                        draft.amountPaise?.let(::rupees),
                    )
                    if (facts.isNotEmpty()) {
                        Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                DueCard(draft, base, onChangeBase = { pickingDate = true })

                val refs = draft.refs.filter { it.kind != Entity.Kind.WifiPassword }
                if (refs.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (r in refs) RefChip(refLabel(r.kind), r.value)
                    }
                }

                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "“${initial.text.trim()}”",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(14.dp),
                    )
                }

                ModelLine(modelState, model)

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (onBack != null) {
                        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 52.dp)) { Text("Back") }
                    }
                    Button(
                        onClick = {
                            val knot = draft.toKnot().copy(title = title.trim().ifEmpty { draft.title }, direction = direction)
                            scope.launch {
                                withContext(Dispatchers.IO) { KnotApp.instance.repository.tie(knot) }
                                tied = true
                                delay(1300)
                                onClose()
                            }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Text(if (direction == Direction.None) "Save it" else "Tie it", style = MaterialTheme.typography.labelLarge)
                    }
                }
                PrivacyLine("Read and kept on this phone. Nothing was sent anywhere.")
            }
        }
    }

    if (pickingDate) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = base.at.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val day = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        base = BaseTime(day.atTime(base.at.toLocalTime()), fromMessage = true)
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
private fun DueCard(draft: Draft, base: BaseTime, onChangeBase: () -> Unit) {
    val due = draft.due
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp)),
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(KnotColors.Saffron, RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)))
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (due != null) {
                Text("Due ${dueText(draft)}", style = MaterialTheme.typography.titleLarge)
                Text(due.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("No date found", style = MaterialTheme.typography.titleMedium)
            }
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
private fun ModelLine(state: ModelState, model: ModelFields?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (state == ModelState.Thinking) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = KnotColors.Saffron)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            when (state) {
                ModelState.Thinking -> "Gemma is reading it on the phone…"
                ModelState.Done -> "Checked by ${prettyModel(model?.model)} in %.1f s".format((model?.millis ?: 0) / 1000.0)
                ModelState.Failed -> "Filled by rules (the model didn't answer)"
                ModelState.Off -> "Filled by rules"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun prettyModel(label: String?): String = when {
    label == null -> "Gemma"
    label.contains("e4b", true) -> "Gemma 4 E4B"
    label.contains("e2b", true) -> "Gemma 4 E2B"
    else -> label
}

@Composable
private fun TiedView(title: String, direction: Direction) {
    val drawn = remember { Animatable(0f) }
    val tight = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        drawn.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        tight.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(96.dp), drawn = drawn.value, tight = tight.value, strokeWidth = 1.8f)
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            when (direction) {
                Direction.OwedToYou -> "In your ledger under Owed to you."
                Direction.YouOwe -> "In your ledger under You owe."
                Direction.None -> "Saved to your knots."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WarningCard(text: String) {
    Surface(color = KnotColors.Red.copy(alpha = 0.10f), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(16.dp))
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
