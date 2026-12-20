package com.codefathers.knot.ui.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.codefathers.knot.ui.components.KnotCard
import com.codefathers.knot.ui.components.KnotGlyph
import com.codefathers.knot.ui.components.KnotIcon
import com.codefathers.knot.ui.components.KnotIcons
import com.codefathers.knot.ui.theme.Radii
import com.codefathers.knot.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Plain rules behind the home screen, kept out of Compose so they can be tested. */
object Home {
    /** The line under "Knots". [week] counts knots due in the next 7 days that are not late yet. */
    fun summary(open: Int, week: Int, late: Int): String =
        if (open == 0) "Select. Remember. Do."
        else listOfNotNull(
            "$open open ${if (open == 1) "knot" else "knots"}",
            week.takeIf { it > 0 }?.let { "$it due this week" },
            late.takeIf { it > 0 }?.let { "$it late" },
        ).joinToString("  ·  ")

    /**
     * "Next up" only earns its space when the list is long enough that the soonest one could get
     * lost. With one or two knots it would just show the same knot twice on a short screen.
     */
    fun showNextUp(openCount: Int): Boolean = openCount >= 3

    /** The one setup row on home, or null when setup is finished. */
    fun setupTitle(done: Int, total: Int): String? =
        if (total <= 0 || done >= total) null else "Finish setup (${done.coerceAtLeast(0)} of $total)"

    fun setupSub(readerWasTurnedOff: Boolean): String =
        if (readerWasTurnedOff) "Screen reading got switched off after an update. Tap to turn it back on."
        else "A few switches so Knot can read the screen and remind you on time."

    /**
     * Ways in, one line each, for the first-run panel. Samsung hides Remember under the ⋮ of the
     * text menu, so it says so; vivo/iQOO reach Knot through the Quick Settings tile.
     */
    fun waysIn(vivo: Boolean, samsung: Boolean = false): List<String> = listOf(
        if (samsung) "Select any text, tap ⋮, then Remember." else "Select any text and tap Remember.",
        when {
            vivo -> "On a chat, tap the Knot tile in Quick Settings."
            samsung -> "On a chat, press and hold the side key."
            else -> "On a chat, hold the side key or tap the Knot tile."
        },
        "Share a message, photo or PDF to Knot.",
    )
}

/** Fresh install: what Knot is for and the three ways to tie a knot. No sample data. */
@Composable
internal fun FirstKnotPanel(onTrySample: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val vivo = remember { com.codefathers.knot.ui.onboarding.Setup.isVivo() }
    val samsung = remember { android.os.Build.MANUFACTURER.equals("samsung", ignoreCase = true) }
    val icons = listOf(KnotIcons.Text, KnotIcons.Thread, KnotIcons.Share)
    KnotCard(modifier = Modifier.padding(top = Space.s)) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
            KnotGlyph(cs.primary, Modifier.size(44.dp), loose = 0.85f, strokeWidth = 1.8f)
            Text("Tie your first knot", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(
                "Knot keeps track of what people owe you and what you owe them, and reminds you before it's due.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.size(Space.xs))
            Home.waysIn(vivo, samsung).forEachIndexed { i, line -> WayIn(i + 1, icons[i], line) }
            // samples live in Settings > Demo kit, never on this screen
            if (onTrySample != null) {
                androidx.compose.material3.TextButton(onClick = onTrySample, modifier = Modifier.padding(top = Space.xs)) {
                    Text("No message handy? Try a sample", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun WayIn(n: Int, icon: ImageVector, line: String) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.size(28.dp).background(cs.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelLarge, color = cs.primary)
        }
        Spacer(Modifier.width(Space.m))
        Text(line, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(Space.s))
        KnotIcon(icon, null, tint = cs.onSurfaceVariant, size = 20.dp)
    }
}

/**
 * One compact "Finish setup (x of y)" row, only while setup is incomplete. Re-checked every time the
 * app comes back to the front, so it ticks itself off after the user returns from Settings.
 * If screen reading was on and Android switched it off (after an update), the tap goes straight
 * to Accessibility settings.
 */
@Composable
internal fun SetupRow(onOpenSetup: () -> Unit) {
    val context = LocalContext.current
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var readerOff by remember { mutableStateOf(false) }
    var resumes by remember { mutableStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    androidx.compose.runtime.LaunchedEffect(resumes) {
        val (p, off) = withContext(Dispatchers.Default) {
            runCatching { com.codefathers.knot.ui.onboarding.setupProgress(context) }.getOrNull() to
                runCatching { com.codefathers.knot.capture.assist.ReaderWatch.wasTurnedOff(context) }.getOrDefault(false)
        }
        progress = p
        readerOff = off
    }
    val (done, total) = progress ?: return
    val title = Home.setupTitle(done, total) ?: return
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = {
            if (readerOff) runCatching {
                context.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure { onOpenSetup() }
            else onOpenSetup()
        },
        color = if (readerOff) cs.secondaryContainer else cs.surfaceContainerHigh,
        contentColor = if (readerOff) cs.onSecondaryContainer else cs.onSurface,
        shape = Radii.card, modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = Space.l, vertical = Space.m), verticalAlignment = Alignment.CenterVertically) {
            KnotIcon(
                if (readerOff) KnotIcons.Warning else KnotIcons.Check, null,
                tint = if (readerOff) cs.onSecondaryContainer else cs.primary, size = 20.dp,
            )
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(Home.setupSub(readerOff), style = MaterialTheme.typography.bodySmall, color = if (readerOff) cs.onSecondaryContainer else cs.onSurfaceVariant)
            }
            Spacer(Modifier.width(Space.s))
            KnotIcon(KnotIcons.Chevron, null, tint = cs.onSurfaceVariant, size = 20.dp)
        }
    }
}
