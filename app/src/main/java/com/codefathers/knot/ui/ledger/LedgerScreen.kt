package com.codefathers.knot.ui.ledger

import androidx.compose.material3.IconButton
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import com.codefathers.knot.ui.components.*
import com.codefathers.knot.ui.theme.AmountStyle
import com.codefathers.knot.ui.theme.Brand
import com.codefathers.knot.ui.theme.Radii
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
    // open on a tab that has something in it, once, when the knots first load
    var tabPicked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(owed.size, owe.size, saved.size) {
        if (tabPicked || (owed.isEmpty() && owe.isEmpty() && saved.isEmpty())) return@LaunchedEffect
        tabPicked = true
        if (owed.isEmpty()) tab = if (owe.isNotEmpty()) Tab.Owe else Tab.Saved
    }
    var open by remember { mutableStateOf<Knot?>(null) }
    val list = when (tab) { Tab.Owed -> owed; Tab.Owe -> owe; Tab.Saved -> saved }
    val look = Brand.look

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
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Header(owed, owe, onSettings) }
            item { ReaderOffBanner() }
            item { AskBar(onAsk) }
            nextUp(owed + owe)?.let { k -> item { NextUpCard(k) { open = k } } }
            item { SweepCard(repo) }
            item {
                Segmented(
                    Tab.entries, tab,
                    label = { t -> "${t.label}  ${when (t) { Tab.Owed -> owed.size; Tab.Owe -> owe.size; Tab.Saved -> saved.size }}" },
                    onSelect = { tab = it },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (list.isEmpty()) {
                item { LedgerEmpty(tab, nothingAtAll = owed.isEmpty() && owe.isEmpty() && saved.isEmpty()) }
            } else if (look.groupedRows) {
                // Paper: one surface, rows split by hairlines, like a page of a ledger
                item {
                    RowGroup {
                        list.forEachIndexed { i, k ->
                            if (i > 0) RowDivider()
                            LedgerRow(k, grouped = true) { open = k }
                        }
                    }
                }
            } else {
                items(list, key = { it.id }) { k -> LedgerRow(k, grouped = false) { open = k } }
            }
            // the extras sit under the ledger, quiet, so the first screen is about promises
            item { SectionTitle("More from Knot", Modifier.padding(top = 12.dp)) }
            item {
                RowGroup {
                    KnotRow(
                        "Get in, get out",
                        "Sign up, log in or cancel in any app. Knot fills, you press the last button.",
                        icon = KnotIcons.Fill, onClick = onPilot,
                    )
                    val t = com.codefathers.knot.promise.Trials.totals(renewals)
                    if (t.open.isNotEmpty() || t.cancelled > 0) {
                        RowDivider()
                        SubscriptionsRow(t) { k -> open = k }
                    }
                }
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
    val context = androidx.compose.ui.platform.LocalContext.current
    val cs = MaterialTheme.colorScheme
    val look = Brand.look
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            KnotGlyph(cs.primary, Modifier.size(34.dp))
            Spacer(Modifier.width(8.dp))
            Text("Knots", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                context.startActivity(android.content.Intent(context, com.codefathers.knot.capture.camera.CameraActivity::class.java))
            }) { KnotIcon(KnotIcons.Scan, "Scan a bill, poster or QR code") }
            IconButton(onClick = onSettings) { KnotIcon(KnotIcons.Settings, "Settings") }
        }
        val late = (owed + owe).count { k -> k.dueAt != null && dueLabel(k.dueAt, k.dueHasTime).tone == DueTone.Late }
        val week = (owed + owe).count { k -> k.dueAt != null && k.dueAt < System.currentTimeMillis() + 7 * 86_400_000L }
        val open = owed.size + owe.size
        val line = if (open == 0) "Select. Remember. Do."
            else listOfNotNull(
                "$open open ${if (open == 1) "knot" else "knots"}",
                week.takeIf { it > 0 }?.let { "$it due this week" },
                late.takeIf { it > 0 }?.let { "$it late" },
            ).joinToString("  ·  ")
        Text(line, style = MaterialTheme.typography.bodyLarge, color = if (late > 0) cs.primary else cs.onSurfaceVariant)
    }
}

/** The one promise that needs you soonest: late first, then the nearest due date. */
private fun nextUp(open: List<Knot>): Knot? = open
    .filter { it.dueAt != null && !com.codefathers.knot.knots.PrivateKnots.isLocked(it) }
    .minByOrNull { it.dueAt!! }

@Composable
private fun NextUpCard(k: Knot, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val d = k.dueAt?.let { dueLabel(it, k.dueHasTime) }
    KnotCard(onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KnotGlyph(if (d?.tone == DueTone.Late) cs.primary else KnotColors.Saffron, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (k.direction == Direction.OwedToYou) "NEXT UP  ·  OWED TO YOU" else "NEXT UP  ·  YOU OWE",
                    style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                )
            }
            Text(k.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(d?.text, k.counterparty, k.amountPaise?.let { rupees(it) })
            Text(
                meta.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium,
                color = when (d?.tone) { DueTone.Late -> cs.primary; DueTone.Soon -> cs.secondary; else -> cs.onSurface },
            )
            k.dueExplanation?.let { WorkingLine(it) }
        }
    }
}

/** Screen reading switches itself off after an app update or a force stop: say so, one tap to fix. */
@Composable
private fun ReaderOffBanner() {
    val context = LocalContext.current
    var off by remember { mutableStateOf(false) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) off = com.codefathers.knot.capture.assist.ReaderWatch.wasTurnedOff(context)
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (!off) return
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        },
        color = cs.secondaryContainer, contentColor = cs.onSecondaryContainer, shape = Radii.card, modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            KnotIcon(KnotIcons.Warning, null, tint = cs.onSecondaryContainer, size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Screen reading turned off", style = MaterialTheme.typography.titleMedium)
                Text("Android switches it off after an update. Hold to Knot and Get in, get out need it. Tap to turn it back on.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun AskBar(onAsk: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(onClick = onAsk, color = cs.surfaceContainerHigh, shape = Radii.field, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            KnotIcon(KnotIcons.Ask, null, tint = cs.onSurfaceVariant, size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Text("Ask Knot: rahul wifi password?", style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            KnotIcon(KnotIcons.Mic, null, tint = cs.onSurfaceVariant, size = 20.dp)
        }
    }
}



@Composable
private fun LedgerRow(k: Knot, grouped: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val hidden = com.codefathers.knot.knots.PrivateKnots.isLocked(k)
    val d = k.dueAt?.let { dueLabel(it, k.dueHasTime) }
    val row: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            // the thread colour: open promises in brand colours, late ones in red
            val dot = when {
                hidden -> cs.outline
                d?.tone == DueTone.Late -> cs.primary
                k.direction == Direction.OwedToYou -> cs.tertiary
                k.direction == Direction.YouOwe -> KnotColors.Saffron
                else -> cs.outline
            }
            if (hidden) KnotIcon(KnotIcons.Lock, null, tint = cs.onSurfaceVariant, size = 18.dp) else ThreadDot(dot)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (hidden) "Private ${k.type.label.lowercase()}" else k.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = if (hidden) listOf("Unlock to see it") else listOfNotNull(k.counterparty, k.sourceLabel?.let { "from $it" })
                if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!hidden) k.amountPaise?.let { Text(rupees(it), style = AmountStyle) }
                if (d != null) Text(
                    d.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = when (d.tone) {
                        DueTone.Late -> cs.primary
                        DueTone.Soon -> cs.secondary
                        DueTone.Later -> cs.onSurfaceVariant
                    },
                )
            }
        }
    }
    if (grouped) row() else KnotCard(padding = 0.dp) { row() }
}

@Composable
private fun LedgerEmpty(tab: Tab, nothingAtAll: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        EmptyState(
            when {
                nothingAtAll -> "Nothing tied yet"
                tab == Tab.Owed -> "Nobody owes you anything right now"
                tab == Tab.Owe -> "You don't owe anyone anything. Nice."
                else -> "Nothing saved yet"
            },
            when {
                nothingAtAll -> null
                tab == Tab.Owed -> "Select a refund message or \"I'll pay you back Sunday\" in any app and pick Remember."
                tab == Tab.Owe -> "Bills, deadlines and things you promised land here, with a reminder before they're due."
                else -> "Wi-Fi passwords, PNRs, reference numbers and places you save land here."
            },
        )
        if (nothingAtAll) {
            Text(
                buildAnnotatedString {
                    append("Long-press text in any app and pick ")
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)) { append("Remember") }
                    append(", hold the side key on a chat, or share to Knot. Try it on this message:")
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            KnotCard {
                Text("Flipkart", style = MaterialTheme.typography.titleMedium)
                SelectionContainer {
                    Text(
                        "Your refund of ₹1,249 for order OD43219876 has been initiated. It will be credited to your original payment method in 5-7 working days.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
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

    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(untying) {
        if (untying) {
            // untie: the loop opens back into a plain thread and turns green
            com.codefathers.knot.ui.theme.Haptics.untie(view)
            if (com.codefathers.knot.ui.theme.Motion.reduced(context)) tight.snapTo(0f)
            else tight.animateTo(0f, tween(700, easing = com.codefathers.knot.ui.theme.Motion.emphasizedIn))
            repo?.let { r -> withContext(Dispatchers.IO) { r.untie(k.id, null) } }
            delay(650)
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state, shape = Radii.sheet,
        containerColor = MaterialTheme.colorScheme.background,
        dragHandle = { com.codefathers.knot.ui.sheet.SheetHandle() },
        // a private knot (password, account number) can't be screenshotted or recorded
        properties = androidx.compose.material3.ModalBottomSheetProperties(
            securePolicy = if (k.sensitive) androidx.compose.ui.window.SecureFlagPolicy.SecureOn else androidx.compose.ui.window.SecureFlagPolicy.Inherit,
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val threadColor by androidx.compose.animation.animateColorAsState(
                if (untying || k.status != Status.Open) KnotColors.Untied else MaterialTheme.colorScheme.primary, tween(500), label = "thread",
            )
            if (!untying) Row(verticalAlignment = Alignment.CenterVertically) {
                KnotGlyph(
                    threadColor,
                    Modifier.size(40.dp),
                    loose = if (k.direction == Direction.None) 0f else 1f - tight.value,
                )
                Spacer(Modifier.width(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KnotTag(k.type.label, com.codefathers.knot.ui.sheet.toneFor(k.direction))
                    if (k.direction != Direction.None) {
                        Spacer(Modifier.width(8.dp))
                        Text(k.direction.label, style = MaterialTheme.typography.labelMedium, color = com.codefathers.knot.ui.sheet.directionColor(k.direction))
                    }
                }
            }
            if (untying) {
                // the untie moment: the loop opens back into a plain thread, green, centred
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp).semantics(mergeDescendants = true) { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KnotGlyph(threadColor, Modifier.size(140.dp), loose = 1f - tight.value, strokeWidth = 1.7f)
                    Text("Untied", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        when {
                            k.direction == Direction.OwedToYou && k.amountPaise != null -> "${rupees(k.amountPaise)} came back. One less thing to chase."
                            k.direction == Direction.OwedToYou -> "It came. One less thing to chase."
                            else -> "Done. Promise kept."
                        },
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                return@Column
            }
            if (editing) {
                KnotEditor(k, onCancel = { editing = false }, onSave = { new ->
                    scope.launch { repo?.let { r -> withContext(Dispatchers.IO) { r.update(new) } }; editing = false }
                })
                return@Column
            }
            Text(if (untying) "Untied" else k.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading(); liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
            com.codefathers.knot.ui.elder.ReadAloud(k)
            val record by produceState<com.codefathers.knot.knots.PromiseRecord?>(null, k.counterparty) {
                val who = k.counterparty
                value = if (who != null && repo != null && com.codefathers.knot.settings.Features.isOn(com.codefathers.knot.settings.Feature.PromiseRecord)) {
                    withContext(Dispatchers.IO) { repo.record(who) }?.takeIf { it.total >= 1 && k.direction == Direction.OwedToYou }
                } else null
            }
            val meta = listOfNotNull(k.counterparty, k.place)
            if (k.amountPaise != null || meta.isNotEmpty()) Row(verticalAlignment = Alignment.Bottom) {
                k.amountPaise?.let { Text(rupees(it), style = AmountStyle.copy(fontSize = 26.sp, lineHeight = 32.sp)); Spacer(Modifier.width(10.dp)) }
                if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 3.dp))
            }
            record?.let { r ->
                Text(r.line, style = MaterialTheme.typography.labelLarge, color = if (r.late + r.stillLate == 0) KnotColors.Untied else MaterialTheme.colorScheme.primary)
            }

            if (k.dueAt != null) {
                val d = dueLabel(k.dueAt, k.dueHasTime)
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = Radii.field, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            d.text + (d.sub?.let { "  ·  $it" } ?: ""), style = MaterialTheme.typography.titleMedium,
                            color = if (d.tone == DueTone.Late) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        k.dueExplanation?.let { WorkingLine(it) }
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
                    k.refList.filter { it.first != "WifiPassword" }.joinToString("   ·   ") { "${refName(it.first)} ${it.second}" },
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                )
            }
            SourceQuote(k.sourceText.trim(), from = k.sourceLabel?.let { "From $it" }, maxLines = 6) {
                EnglishVersion(k.sourceText.trim())
            }
            if (k.status == Status.Open) FollowUpCard(k)
            if (k.status == Status.Open && com.codefathers.knot.promise.FollowUp.step(k) == null) ReplyCard(k)
            if (k.status == Status.Open) BundleCard(k)
            val actions = remember(k) { Actions.forInput(ActionInput.of(k), context) }
            val countable = com.codefathers.knot.promise.Countdown.canCount(k)
            var counting by remember(k.id) { mutableStateOf(com.codefathers.knot.promise.Countdown.isPinned(context, k.id)) }
            if ((actions.isNotEmpty() || countable) && k.status == Status.Open) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (a in actions) ActionChip(a.label, onClick = { a.run(context, k.id, k.title) })
                    if (countable) ActionChip(
                        if (counting) "Stop countdown" else "Live countdown",
                        onClick = {
                            if (counting) com.codefathers.knot.promise.Countdown.stop(context, k.id)
                            else com.codefathers.knot.promise.Countdown.start(context, k)
                            counting = !counting
                        },
                        icon = KnotIcons.Clock,
                    )
                }
            }
            // private: behind the fingerprint, hidden on the widget and in replies
            ActionChip(
                if (k.sensitive) "Private. Make it open" else "Make private",
                onClick = { scope.launch { repo?.let { r -> withContext(Dispatchers.IO) { r.setPrivate(k.id, !k.sensitive) } } } },
                icon = KnotIcons.Lock,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                KnotButton("Edit", { editing = true }, kind = ButtonKind.Secondary)
                KnotButton(
                    "Delete",
                    { scope.launch { repo?.let { r -> withContext(Dispatchers.IO) { r.delete(k.id) } }; onDismiss() } },
                    kind = ButtonKind.Danger, haptic = true,
                )
                if (k.status == Status.Open && k.direction != Direction.None) {
                    KnotButton(
                        if (k.direction == Direction.OwedToYou) "It came, untie" else "Done, untie",
                        { untying = true }, enabled = !untying, modifier = Modifier.weight(1f),
                    )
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
    KnotCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${past.size} old screenshot${if (past.size == 1) "" else "s"}", style = MaterialTheme.typography.titleMedium)
                Text("Their day is over and Knot kept what mattered.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            KnotButton("Clear", kind = ButtonKind.Quiet, onClick = {
                val uris = past.mapNotNull { it.origin?.let(android.net.Uri::parse) }
                val req = android.provider.MediaStore.createDeleteRequest(context.contentResolver, uris)
                clear.launch(androidx.activity.result.IntentSenderRequest.Builder(req.intentSender).build())
            })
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
        KnotButton("Cancel", onCancel, kind = ButtonKind.Secondary)
        KnotButton("Save changes", { onSave(fields.applyTo(k)) }, enabled = fields.title.isNotBlank(), modifier = Modifier.weight(1f))
    }
}

/** The hero: Knot signs you up, logs you in, or walks you to the cancel button. */
/** Trials and auto-renewals in one row: how many are running and what cancelling has saved. */
@Composable
private fun SubscriptionsRow(t: com.codefathers.knot.promise.Trials.Totals, onOpen: (Knot) -> Unit) {
    val parts = listOfNotNull(
        t.open.size.takeIf { it > 0 }?.let { n -> "$n running" + (t.open.firstOrNull()?.let { k -> ", next ${k.counterparty ?: k.title}" } ?: "") },
        t.savedPaise.takeIf { it > 0 }?.let { "saved ₹${"%,d".format(it / 100)}/month" }
            ?: t.cancelled.takeIf { it > 0 }?.let { "$it cancelled in time" },
    )
    KnotRow("Free trials", parts.joinToString(" · "), icon = KnotIcons.Clock, onClick = t.open.firstOrNull()?.let { k -> { onOpen(k) } })
}

private fun refName(kind: String) = when (kind) {
    "OrderId" -> "Order"
    "Pnr" -> "PNR"
    "UpiRef" -> "UPI ref"
    "Ifsc" -> "IFSC"
    "Gstin" -> "GSTIN"
    "WifiName" -> "Wi-Fi"
    "Url" -> "Link"
    else -> kind
}
