package com.codefathers.knot.ui.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Surface
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.tier0.DueMention
import com.codefathers.knot.understand.tier0.Extractors
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The parts of a knot a person can change. */
data class Fields(
    val type: CardType,
    val direction: Direction,
    val title: String,
    val who: String,
    val place: String,
    val amount: String,
    val date: LocalDate?,
    val time: LocalTime?,
    /** How the date was worked out, kept while the user hasn't changed it. */
    val explanation: String?,
) {
    val amountPaise: Long? get() = amount.trim().removePrefix("₹").takeIf { it.isNotBlank() }?.let(Extractors::toPaise)

    fun applyTo(d: Draft): Draft {
        val changedDate = date != d.due?.date || time != d.due?.time
        val due = when {
            date == null -> null
            !changedDate -> d.due
            else -> DueMention(0, 0, "set by you", date, time, DueMention.Kind.Absolute, "Set by you")
        }
        return d.copy(
            type = type, direction = direction, title = title.trim().ifEmpty { type.label },
            counterparty = who.trim().ifEmpty { null }, place = place.trim().ifEmpty { null },
            amountPaise = amountPaise, due = due, dateNote = if (changedDate) null else d.dateNote,
        )
    }

    fun applyTo(k: Knot): Knot {
        val zone = ZoneId.systemDefault()
        val oldDate = k.dueAt?.let { localOf(it) }
        val changedDate = date != oldDate?.toLocalDate() || time != (if (k.dueHasTime) oldDate?.toLocalTime() else null)
        val dueAt = date?.atTime(time ?: LocalTime.of(23, 59))?.atZone(zone)?.toInstant()?.toEpochMilli()
        return k.copy(
            type = type, direction = direction, title = title.trim().ifEmpty { type.label },
            counterparty = who.trim().ifEmpty { null }, place = place.trim().ifEmpty { null }, amountPaise = amountPaise,
            dueAt = dueAt, dueHasTime = time != null,
            dueExplanation = if (changedDate) (if (date != null) "Set by you" else null) else k.dueExplanation,
            duePhrase = if (changedDate) null else k.duePhrase,
        )
    }

    companion object {
        fun of(d: Draft) = Fields(
            d.type, d.direction, d.title, d.counterparty.orEmpty(), d.place.orEmpty(),
            d.amountPaise?.let { Extractors.formatRupees(it).removePrefix("₹") }.orEmpty(),
            d.due?.date, d.due?.time, d.due?.explanation,
        )

        fun of(k: Knot): Fields {
            val due = k.dueAt?.let { localOf(it) }
            return Fields(
                k.type, k.direction, k.title, k.counterparty.orEmpty(), k.place.orEmpty(),
                k.amountPaise?.let { Extractors.formatRupees(it).removePrefix("₹") }.orEmpty(),
                due?.toLocalDate(), if (k.dueHasTime) due?.toLocalTime() else null, k.dueExplanation,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FieldsEditor(f: Fields, onChange: (Fields) -> Unit, original: Fields? = null) {
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val options = listOf(Direction.OwedToYou to "Owed to you", Direction.YouOwe to "You owe", Direction.None to "Just save")
            options.forEachIndexed { i, (dir, label) ->
                SegmentedButton(
                    selected = f.direction == dir,
                    onClick = { onChange(f.copy(direction = dir)) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                )
            }
        }
        OutlinedTextField(
            value = f.title, onValueChange = { onChange(f.copy(title = it)) },
            label = { Text("What") }, textStyle = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        )
        TitleLanguage(f.title) { onChange(f.copy(title = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = f.who, onValueChange = { onChange(f.copy(who = it)) }, label = { Text("Who") },
                singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
            )
            OutlinedTextField(
                value = f.amount, onValueChange = { v -> onChange(f.copy(amount = v.filter { it.isDigit() || it == '.' || it == ',' })) },
                label = { Text("₹ Amount") }, singleLine = true, modifier = Modifier.weight(0.8f), shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
        OutlinedTextField(
            value = f.place, onValueChange = { onChange(f.copy(place = it)) }, label = { Text("Where") },
            singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        )
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            com.codefathers.knot.ui.components.ActionChip(f.date?.let { "Due ${fmtDay(it)}" } ?: "Add a due date", onClick = { pickDate = true }, icon = com.codefathers.knot.ui.components.KnotIcons.Calendar)
            if (f.date != null) {
                com.codefathers.knot.ui.components.ActionChip(f.time?.let { fmtTime(it) } ?: "Add a time", onClick = { pickTime = true }, icon = com.codefathers.knot.ui.components.KnotIcons.Clock)
                com.codefathers.knot.ui.components.KnotButton("No date", { onChange(f.copy(date = null, time = null, explanation = null)) }, kind = com.codefathers.knot.ui.components.ButtonKind.Quiet)
            }
        }
        val unchanged = original != null && f.date == original.date && f.time == original.time
        if (unchanged && f.explanation != null) {
            Text(f.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (f.date ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onChange(f.copy(date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())) }
                    pickDate = false
                }) { Text("Set") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    if (pickTime) {
        val t = f.time ?: LocalTime.of(10, 0)
        val state = rememberTimePickerState(initialHour = t.hour, initialMinute = t.minute, is24Hour = false)
        Dialog(onDismissRequest = { pickTime = false }) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TimePicker(state)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { onChange(f.copy(time = null)); pickTime = false }) { Text("No time") }
                        TextButton(onClick = { pickTime = false }) { Text("Cancel") }
                        TextButton(onClick = { onChange(f.copy(time = LocalTime.of(state.hour, state.minute))); pickTime = false }) { Text("Set") }
                    }
                }
            }
        }
    }
}

/** Keep a knot in the language it came in, or save it in English. Both stay one tap apart; Gemma translates on the phone. */
@Composable
private fun TitleLanguage(title: String, onTitle: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var native by remember { mutableStateOf<String?>(null) }
    var english by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    if (native == null && !remember(title) { com.codefathers.knot.understand.Lang.isNotEnglish(title) }) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val inEnglish = native != null && title == english
        AssistChip(
            onClick = { if (inEnglish) { onTitle(native!!) } },
            label = { Text("Original") },
            enabled = inEnglish,
        )
        AssistChip(
            onClick = {
                if (inEnglish || busy) return@AssistChip
                val cached = english.takeIf { native == title }
                if (cached != null) { onTitle(cached); return@AssistChip }
                busy = true
                scope.launch {
                    val en = com.codefathers.knot.understand.llm.Gemma.answer(
                        context, com.codefathers.knot.promise.FollowUp.TRANSLATE_SYSTEM, title.take(400), maxTokens = 80,
                    )?.trim()?.trim('"')?.takeIf { it.isNotEmpty() }
                    busy = false
                    if (en != null) { native = title; english = en; onTitle(en) }
                }
            },
            label = { Text(if (busy) "Translating on your phone…" else "In English") },
            enabled = !inEnglish && !busy,
        )
    }
}

