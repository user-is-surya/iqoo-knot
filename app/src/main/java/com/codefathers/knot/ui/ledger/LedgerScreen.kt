package com.codefathers.knot.ui.ledger

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.AssistChip
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.codefathers.knot.act.ActionInput
import com.codefathers.knot.act.Actions
import com.codefathers.knot.ui.edit.Fields
import com.codefathers.knot.ui.edit.FieldsEditor
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.codefathers.knot.KnotApp
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.KnotRepository
import com.codefathers.knot.knots.Status
import com.codefathers.knot.ui.components.DueTone
import com.codefathers.knot.ui.components.KnotGlyph
import com.codefathers.knot.ui.components.dueLabel
import com.codefathers.knot.ui.components.rupees
import com.codefathers.knot.ui.sheet.TypePill
import com.codefathers.knot.ui.theme.KnotColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Tab(val label: String) { Owed("Owed to you"), Owe("You owe"), Saved("Saved") }

@Composable
fun LedgerScreen(openId: Long? = null, onOpened: () -> Unit = {}, onSettings: () -> Unit = {}, onAsk: () -> Unit = {}, onPilot: () -> Unit = {}) {
    val repo by produceState<KnotRepository?>(null) { value = withContext(Dispatchers.IO) { KnotApp.instance.repository } }
    val owed by remember(repo) { repo?.ledger(Direction.OwedToYou) ?: flowOf(emptyList()) }.collectAsState(emptyList())
    val owe by remember(repo) { repo?.ledger(Direction.YouOwe) ?: flowOf(emptyList()) }.collectAsState(emptyList())
    val saved by remember(repo) { repo?.saved() ?: flowOf(emptyList()) }.collectAsState(emptyList())
    val renewals by remember(repo) { repo?.renewals() ?: flowOf(emptyList()) }.collectAsState(emptyList())

    var tab by rememberSaveable { mutableStateOf(Tab.Owed) }
    var open by remember { mutableStateOf<Knot?>(null) }
    val list = when (tab) { Tab.Owed -> owed; Tab.Owe -> owe; Tab.Saved -> saved }

    // opened from a reminder: jump straight to that knot
    LaunchedEffect(openId, repo) {
        val r = repo ?: return@LaunchedEffect
        val id = openId ?: return@LaunchedEffect
        open = withContext(Dispatchers.IO) { r.get(id) }
        onOpened()
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Header(owed, owe, onSettings) }
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onAsk),
                ) {
                    Text("Ask Knot: \"rahul wifi password?\"", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
            }
            item { PilotCard(onPilot) }
            item { SubscriptionsStrip(com.codefathers.knot.promise.Trials.totals(renewals)) { k -> open = k } }
            item { SweepCard(repo) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
                    for (t in Tab.entries) {
                        val n = when (t) { Tab.Owed -> owed.size; Tab.Owe -> owe.size; Tab.Saved -> saved.size }
                        TabPill("${t.label}  $n", selected = tab == t) { tab = t }
                    }
                }
            }
            if (list.isEmpty()) {
                item { EmptyState(tab, nothingAtAll = owed.isEmpty() && owe.isEmpty() && saved.isEmpty()) }
            } else {
                items(list, key = { it.id }) { k -> KnotRow(k) { open = k } }
            }
        }
    }

    com.codefathers.knot.promise.Trials.askCancelled.value?.let { id ->
        val k = renewals.firstOrNull { it.id == id }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { com.codefathers.knot.promise.Trials.askCancelled.value = null },
            title = { Text("Did you cancel ${k?.counterparty ?: "it"}?") },
            text = { Text(k?.amountPaise?.let { "Then Knot unties it and counts ₹${"%,d".format(it / 100)} a month saved." } ?: "Then Knot unties the knot.") },
            confirmButton = {
                TextButton(onClick = {
                    com.codefathers.knot.promise.Trials.askCancelled.value = null
                    scope.launch(Dispatchers.IO) { repo?.let { com.codefathers.knot.promise.Trials.markCancelled(it, id) } }
                }) { Text("Yes, cancelled") }
            },
            dismissButton = { TextButton(onClick = { com.codefathers.knot.promise.Trials.askCancelled.value = null }) { Text("Not yet") } },
        )
    }

    open?.let { first ->
        // a private knot asks for the fingerprint or screen lock first
        val lockContext = LocalContext.current
        var unlocked by remember(first.id) { mutableStateOf(!com.codefathers.knot.knots.PrivateKnots.isLocked(first)) }
        LaunchedEffect(first.id) {
            if (!unlocked) com.codefathers.knot.knots.PrivateKnots.unlock(lockContext) { ok -> if (ok) unlocked = true else open = null }
        }
        if (unlocked) {
            val live by remember(first.id, repo) { repo?.observe(first.id) ?: flowOf(first) }.collectAsState(first)
            KnotDetail(live ?: first, repo, onDismiss = { open = null })
        }
    }
}

@Composable
private fun Header(owed: List<Knot>, owe: List<Knot>, onSettings: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Knots", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.width(10.dp))
            KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(30.dp))
            Spacer(Modifier.weight(1f))
            val context = androidx.compose.ui.platform.LocalContext.current
            TextButton(onClick = {
                context.startActivity(android.content.Intent(context, com.codefathers.knot.capture.camera.CameraActivity::class.java))
            }) { Text("Scan") }
            TextButton(onClick = onSettings) { Text("Settings") }
        }
        val owedMoney = owed.mapNotNull { it.amountPaise }.sum()
        val late = (owed + owe).count { k -> k.dueAt != null && dueLabel(k.dueAt, k.dueHasTime).tone == DueTone.Late }
        Text(
            buildAnnotatedString {
                if (owedMoney > 0) {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append(rupees(owedMoney)) }
                    append(" owed to you.  ")
                }
                append("${owe.size} promise${if (owe.size == 1) "" else "s"} you owe")
                if (late > 0) {
                    append(", ")
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("$late late") }
                }
                append(".")
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TabPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .background(if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun KnotRow(k: Knot, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val hidden = com.codefathers.knot.knots.PrivateKnots.isLocked(k)
                Text(if (hidden) "Private knot" else k.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = if (hidden) listOf("Locked. Tap and unlock to see it") else listOfNotNull(k.counterparty, k.amountPaise?.let(::rupees), k.sourceLabel?.let { "from $it" })
                if (meta.isNotEmpty()) {
                    Text(meta.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            if (k.dueAt != null) {
                Spacer(Modifier.width(12.dp))
                val d = dueLabel(k.dueAt, k.dueHasTime)
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        d.text,
                        style = MaterialTheme.typography.labelLarge,
                        color = when (d.tone) {
                            DueTone.Late -> MaterialTheme.colorScheme.primary
                            DueTone.Soon -> MaterialTheme.colorScheme.onSurface
                            DueTone.Later -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    d.sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(tab: Tab, nothingAtAll: Boolean) {
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            when {
                nothingAtAll -> "Nothing tied yet."
                tab == Tab.Owed -> "Nobody owes you anything right now."
                tab == Tab.Owe -> "You don't owe anyone anything. Nice."
                else -> "Wi-Fi passwords, reference numbers and places you save land here."
            },
            style = MaterialTheme.typography.titleLarge,
        )
        if (nothingAtAll) {
            Text(
                buildAnnotatedString {
                    append("Long-press text in any app and pick ")
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("Remember") }
                    append(", hold the side key on a chat, or share to Knot. Try it on the message below.")
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("QuickBite Support", style = MaterialTheme.typography.titleMedium)
                    SelectionContainer {
                        Text(
                            "Sorry about that! Your refund of ₹1,249 for order #QB-58213 will be credited to your original payment method in 5-7 working days.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KnotDetail(k: Knot, repo: KnotRepository?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    var untying by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val tight = remember { Animatable(1f) }

    LaunchedEffect(untying) {
        if (untying) {
            tight.animateTo(0f, tween(520, easing = FastOutSlowInEasing))
            repo?.let { r -> withContext(Dispatchers.IO) { r.untie(k.id, null) } }
            delay(350)
            onDismiss()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KnotGlyph(
                    if (untying) KnotColors.Untied else MaterialTheme.colorScheme.primary,
                    Modifier.size(34.dp),
                    tight = if (k.direction == Direction.None) 0f else tight.value,
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    TypePill(k.type.label)
                    if (k.direction != Direction.None) {
                        Text(k.direction.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (editing) {
                KnotEditor(k, onCancel = { editing = false }, onSave = { new ->
                    scope.launch { repo?.let { r -> withContext(Dispatchers.IO) { r.update(new) } }; editing = false }
                })
                return@Column
            }
            Text(if (untying) "Untied" else k.title, style = MaterialTheme.typography.headlineSmall)
            com.codefathers.knot.ui.elder.ReadAloud(k)
            val record by produceState<com.codefathers.knot.knots.PromiseRecord?>(null, k.counterparty) {
                val who = k.counterparty
                value = if (who != null && repo != null && com.codefathers.knot.settings.Features.isOn(com.codefathers.knot.settings.Feature.PromiseRecord)) {
                    withContext(Dispatchers.IO) { repo.record(who) }?.takeIf { it.total >= 1 && k.direction == Direction.OwedToYou }
                } else null
            }
            val meta = listOfNotNull(k.counterparty, k.amountPaise?.let(::rupees), k.place)
            if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), style = MaterialTheme.typography.titleMedium)
            record?.let { r ->
                Text(r.line, style = MaterialTheme.typography.labelLarge, color = if (r.late + r.stillLate == 0) KnotColors.Untied else MaterialTheme.colorScheme.primary)
            }

            if (k.dueAt != null) {
                val d = dueLabel(k.dueAt, k.dueHasTime)
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(d.text + (d.sub?.let { "  ·  $it" } ?: ""), style = MaterialTheme.typography.titleMedium)
                        k.dueExplanation?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            k.attachment?.let { path ->
                val pic = remember(path) {
                    runCatching { android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() }.getOrNull()
                }
                if (pic != null) {
                    androidx.compose.foundation.Image(
                        pic, contentDescription = "The picture this knot came from",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(16.dp)),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                }
            }
            if (k.refList.isNotEmpty()) {
                Text(
                    k.refList.filter { it.first != "WifiPassword" }.joinToString("   ") { "${it.first}: ${it.second}" },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    k.sourceLabel?.let { Text("From $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text("“${k.sourceText.trim()}”", style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    EnglishVersion(k.sourceText.trim())
                }
            }
            if (k.status == Status.Open) FollowUpCard(k)
            if (k.status == Status.Open && com.codefathers.knot.promise.FollowUp.step(k) == null) ReplyCard(k)
            if (k.status == Status.Open) BundleCard(k)
            val actions = remember(k) { Actions.forInput(ActionInput.of(k), context) }
            val countable = com.codefathers.knot.promise.Countdown.canCount(k)
            var counting by remember(k.id) { mutableStateOf(com.codefathers.knot.promise.Countdown.isPinned(context, k.id)) }
            if ((actions.isNotEmpty() || countable) && k.status == Status.Open) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (a in actions) AssistChip(onClick = { a.run(context, k.id, k.title) }, label = { Text(a.label) })
                    if (countable) AssistChip(
                        onClick = {
                            if (counting) com.codefathers.knot.promise.Countdown.stop(context, k.id)
                            else com.codefathers.knot.promise.Countdown.start(context, k)
                            counting = !counting
                        },
                        label = { Text(if (counting) "Stop countdown" else "Live countdown") },
                    )
                }
            }
            // private: behind the fingerprint, hidden on the widget and in replies
            AssistChip(
                onClick = { scope.launch { repo?.let { r -> withContext(Dispatchers.IO) { r.setPrivate(k.id, !k.sensitive) } } } },
                label = { Text(if (k.sensitive) "Private · make it open" else "Make private") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { editing = true }, modifier = Modifier.heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text("Edit") }
                OutlinedButton(
                    onClick = { scope.launch { repo?.let { r -> withContext(Dispatchers.IO) { r.delete(k.id) } }; onDismiss() } },
                    modifier = Modifier.heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) { Text("Delete") }
                if (k.status == Status.Open && k.direction != Direction.None) {
                    Button(
                        onClick = { untying = true },
                        enabled = !untying,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    ) { Text(if (k.direction == Direction.OwedToYou) "It came. Untie" else "Done. Untie", style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
}

/** "3 screenshots have done their job": clear them, with Android's own confirm dialog. */
@Composable
private fun SweepCard(repo: KnotRepository?) {
    if (repo == null || android.os.Build.VERSION.SDK_INT < 30 || !com.codefathers.knot.settings.Features.isOn(com.codefathers.knot.settings.Feature.ScreenshotSweeper)) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    val past by produceState(emptyList<Knot>(), refresh) { value = withContext(Dispatchers.IO) { repo.pastPictures() } }
    val clear = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) scope.launch {
            withContext(Dispatchers.IO) { repo.forgetOrigins(past.map { it.id }) }
            refresh++
        }
    }
    if (past.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${past.size} old screenshot${if (past.size == 1) "" else "s"}", style = MaterialTheme.typography.titleMedium)
                Text("Their day is over and Knot kept what mattered.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = {
                val uris = past.mapNotNull { it.origin?.let(android.net.Uri::parse) }
                val req = android.provider.MediaStore.createDeleteRequest(context.contentResolver, uris)
                clear.launch(androidx.activity.result.IntentSenderRequest.Builder(req.intentSender).build())
            }) { Text("Clear") }
        }
    }
}

@Composable
private fun KnotEditor(k: Knot, onCancel: () -> Unit, onSave: (Knot) -> Unit) {
    val original = remember(k.id) { Fields.of(k) }
    var fields by remember(k.id) { mutableStateOf(original) }
    Text("Edit knot", style = MaterialTheme.typography.headlineSmall)
    Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FieldsEditor(fields, onChange = { fields = it }, original = original)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 52.dp)) { Text("Cancel") }
        Button(
            onClick = { onSave(fields.applyTo(k)) },
            enabled = fields.title.isNotBlank(),
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) { Text("Save changes", style = MaterialTheme.typography.labelLarge) }
    }
}

/** The hero: Knot signs you up, logs you in, or walks you to the cancel button. */
@Composable
private fun PilotCard(onPilot: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onPilot),
    ) {
        Column(Modifier.padding(18.dp)) {
            Text("Get in, get out", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                "Sign up on Spotify, Netflix, Amazon or any app with a persona. Knot fills it, you type the OTP, and the trial gets a knot.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

/** Trials and auto-renewals: what's coming due a month, and what cancelling has saved. */
@Composable
private fun SubscriptionsStrip(t: com.codefathers.knot.promise.Trials.Totals, onOpen: (Knot) -> Unit) {
    if (t.open.isEmpty() && t.cancelled == 0) return
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Subscriptions", style = MaterialTheme.typography.titleMedium)
            val parts = listOfNotNull(
                t.open.size.takeIf { it > 0 }?.let { n -> "$n running" + if (t.monthlyPaise > 0) ", ₹${"%,d".format(t.monthlyPaise / 100)}/month if kept" else "" },
                t.savedPaise.takeIf { it > 0 }?.let { "saved ₹${"%,d".format(it / 100)}/month by cancelling" }
                    ?: t.cancelled.takeIf { it > 0 }?.let { "$it cancelled in time" },
            )
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (k in t.open.take(3)) {
                Text(
                    "${k.counterparty ?: k.title} · ${k.dueAt?.let { com.codefathers.knot.ui.components.localOf(it).toLocalDate().let { d -> "${d.dayOfMonth} ${d.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase)}" } } ?: ""}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().clickable { onOpen(k) }.padding(top = 8.dp),
                )
            }
        }
    }
}
