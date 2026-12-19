package com.codefathers.knot.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.codefathers.knot.ui.theme.Haptics
import com.codefathers.knot.ui.theme.Brand
import com.codefathers.knot.ui.theme.Motion
import com.codefathers.knot.ui.theme.Radii
import com.codefathers.knot.ui.theme.Space

/**
 * Knot's own icon set: one style everywhere (24 grid, 1.8 stroke, round caps), drawn for Knot.
 * No icon library, no filled/outlined mix.
 */
object KnotIcons {
    private fun icon(name: String, vararg paths: String): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (p in paths) b.addPath(
            PathParser().parsePathString(p).toNodes(),
            stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
        return b.build()
    }

    val Back = icon("back", "M19 12H5", "M11 6l-6 6 6 6")
    val Close = icon("close", "M6 6l12 12", "M18 6L6 18")
    val Chevron = icon("chevron", "M9.5 6l6 6-6 6")
    val Settings = icon("settings", "M4 7h9", "M19 7h1", "M4 17h3", "M13 17h7", "M18 7a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0", "M12 17a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0")
    val Scan = icon("scan", "M4 8.5V6a2 2 0 0 1 2-2h2.5", "M15.5 4H18a2 2 0 0 1 2 2v2.5", "M20 15.5V18a2 2 0 0 1-2 2h-2.5", "M8.5 20H6a2 2 0 0 1-2-2v-2.5", "M7.5 12h9")
    val Ask = icon("ask", "M15.8 15.8L20 20", "M17.5 10.5a7 7 0 1 1-14 0a7 7 0 1 1 14 0")
    val Mic = icon("mic", "M12 3.5a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0v-5a3 3 0 0 0-3-3z", "M6 11.5a6 6 0 0 0 12 0", "M12 17.5v3")
    val Send = icon("send", "M12 19V5.5", "M6.5 11l5.5-5.5 5.5 5.5")
    val Lock = icon("lock", "M7.5 11V8a4.5 4.5 0 0 1 9 0v3", "M6 11h12v9H6z")
    val Check = icon("check", "M5 12.5l4.5 4.5L19 7.5")
    val Calendar = icon("calendar", "M5 6h14v14H5z", "M5 10.5h14", "M9 3.5v4", "M15 3.5v4")
    val Shield = icon("shield", "M12 3.5l7 3v5c0 4.3-2.9 7.6-7 9-4.1-1.4-7-4.7-7-9v-5z", "M9 12l2 2 4-4")
    val Activity = icon("activity", "M9 6.5h11", "M9 12h11", "M9 17.5h11", "M4.5 6.5h.01", "M4.5 12h.01", "M4.5 17.5h.01")
    val Lab = icon("lab", "M4.5 18a7.5 7.5 0 1 1 15 0", "M12 18l3.5-5.5")
    val Person = icon("person", "M15.5 8a3.5 3.5 0 1 1-7 0a3.5 3.5 0 1 1 7 0", "M5 20a7 7 0 0 1 14 0")
    val Bell = icon("bell", "M6.5 16v-5a5.5 5.5 0 0 1 11 0v5l1.5 1.5h-14z", "M10 20.5h4")
    val Text = icon("text", "M5 7V5h14v2", "M12 5v14", "M9 19h6")
    val Widget = icon("widget", "M4.5 4.5h6v6h-6z", "M13.5 4.5h6v6h-6z", "M4.5 13.5h6v6h-6z", "M13.5 13.5h6v6h-6z")
    val Plus = icon("plus", "M12 5v14", "M5 12h14")
    val Fill = icon("fill", "M4 6.5h16", "M4 12h10", "M4 17.5h7", "M16 15.5l2 2 3.5-3.5")
    val Eye = icon("eye", "M2.5 12s3.5-6.5 9.5-6.5 9.5 6.5 9.5 6.5-3.5 6.5-9.5 6.5S2.5 12 2.5 12z", "M14.5 12a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0")
    val Warning = icon("warning", "M12 4l9 16H3z", "M12 10v4.5", "M12 17.5h.01")
    val Thread = icon("thread", "M3 15c3 0 4-8 7-8s3 4 0 4-3-4 0-4 4 8 11 8")
    val Clock = icon("clock", "M20 12a8 8 0 1 1-16 0a8 8 0 1 1 16 0", "M12 7.5V12l3 2")
    val Pin = icon("pin", "M12 21s-6.5-5.6-6.5-11a6.5 6.5 0 0 1 13 0c0 5.4-6.5 11-6.5 11z", "M14.5 10a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0")
    val Share = icon("share", "M12 15V4", "M7.5 8.5L12 4l4.5 4.5", "M5 13v6h14v-6")
    val Edit = icon("edit", "M4 20h4L19 9l-4-4L4 16z", "M13.5 6.5l4 4")
    val Trash = icon("trash", "M4.5 7h15", "M9.5 7V4.5h5V7", "M6.5 7l1 13h9l1-13")
    val Download = icon("download", "M12 4v11", "M7.5 10.5L12 15l4.5-4.5", "M5 19.5h14")
}

@Composable
fun KnotIcon(icon: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface, size: Dp = 22.dp) {
    Icon(icon, contentDescription, modifier.size(size), tint = tint)
}

enum class ButtonKind { Primary, Secondary, Quiet, Danger }

/**
 * Buttons say exactly what happens. Primary is the one brand-red action on a screen.
 * Every button is at least 48 dp tall; primary and secondary are 52 dp for the thumb.
 */
@Composable
fun KnotButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    haptic: Boolean = false,
) {
    val view = LocalView.current
    val look = Brand.look
    val click = { if (haptic) { if (kind == ButtonKind.Danger) Haptics.destructive(view) else Haptics.tie(view) }; onClick() }
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val pad = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    when (kind) {
        ButtonKind.Primary -> Button(
            onClick = click, enabled = enabled, modifier = modifier.heightIn(min = 52.dp), shape = Radii.button, contentPadding = pad,
            colors = ButtonDefaults.buttonColors(containerColor = look.cta, contentColor = look.onCta),
            content = content,
        )
        ButtonKind.Secondary -> OutlinedButton(
            onClick = click, enabled = enabled, modifier = modifier.heightIn(min = 52.dp), shape = Radii.button, contentPadding = pad,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            content = content,
        )
        ButtonKind.Danger -> OutlinedButton(
            onClick = click, enabled = enabled, modifier = modifier.heightIn(min = 52.dp), shape = Radii.button, contentPadding = pad,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            content = content,
        )
        ButtonKind.Quiet -> TextButton(
            onClick = click, enabled = enabled, modifier = modifier.heightIn(min = 48.dp), shape = Radii.button,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            content = content,
        )
    }
}

/** A small verb-first action ("Add to calendar", "Open in Maps"). Sentence case, 40 dp tall inside a 48 dp touch area. */
@Composable
fun ActionChip(text: String, onClick: () -> Unit, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = Radii.field,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.heightIn(min = 40.dp).semantics { role = Role.Button },
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(6.dp)) }
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

enum class TagTone { Neutral, Owed, Owe, Done, Warn }

/** The card type ("Refund", "Bill"). Sentence case, never all caps. */
@Composable
fun KnotTag(text: String, tone: TagTone = TagTone.Neutral) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        TagTone.Neutral -> cs.surfaceContainerHighest to cs.onSurfaceVariant
        TagTone.Owed -> cs.tertiaryContainer to cs.onTertiaryContainer
        TagTone.Owe -> cs.secondaryContainer to cs.onSecondaryContainer
        TagTone.Done -> cs.tertiaryContainer to cs.onTertiaryContainer
        TagTone.Warn -> cs.errorContainer to cs.onErrorContainer
    }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = fg,
        maxLines = 1,
        modifier = Modifier.background(bg, Radii.tag).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/**
 * A card. Paper: white on paper with a hairline. Ink: a tonal fill and no line.
 * [raised] cards (the one thing to act on) get the brighter surface in both.
 */
@Composable
fun KnotCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tone: Color? = null,
    padding: Dp = Space.l,
    content: @Composable ColumnScope.() -> Unit,
) {
    val look = Brand.look
    val cs = MaterialTheme.colorScheme
    val color = tone ?: if (look.outlinedCards) cs.surface else cs.surfaceContainerHigh
    val border = if (look.outlinedCards && tone == null) BorderStroke(1.dp, look.hairline) else null
    val inner: @Composable () -> Unit = { Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(6.dp), content = content) }
    if (onClick != null) Surface(onClick = onClick, color = color, shape = Radii.card, border = border, modifier = modifier.fillMaxWidth(), content = inner)
    else Surface(color = color, shape = Radii.card, border = border, modifier = modifier.fillMaxWidth(), content = inner)
}

/** Screen title with a drawn back arrow (48 dp target) and optional trailing actions. */
@Composable
fun KnotTopBar(title: String, onBack: (() -> Unit)?, sub: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.padding(start = 0.dp)) {
                    KnotIcon(KnotIcons.Back, "Back")
                }
            }
            Spacer(Modifier.weight(1f))
            actions()
        }
        Text(title, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 4.dp).semantics { heading() })
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Sentence-case section heading, never an all-caps eyebrow. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = Space.m, bottom = 2.dp).semantics { heading() },
    )
}

@Composable
fun KnotSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    Switch(
        checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White, checkedTrackColor = Brand.look.cta, checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = cs.onSurfaceVariant, uncheckedTrackColor = cs.surfaceContainerHighest, uncheckedBorderColor = cs.outline,
        ),
    )
}

/** A settings-style row: icon, title, one line of why, and a trailing control or chevron. */
@Composable
fun KnotRow(
    title: String,
    sub: String? = null,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Space.l, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            KnotIcon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(Space.l))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) { Spacer(Modifier.width(Space.m)); trailing() }
        else if (onClick != null) { Spacer(Modifier.width(Space.s)); KnotIcon(KnotIcons.Chevron, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp) }
    }
}

/** Rows grouped in one surface with hairline dividers, the way OriginOS and One UI settings read. */
@Composable
fun RowGroup(content: @Composable ColumnScope.() -> Unit) {
    val look = Brand.look
    Surface(
        color = if (look.outlinedCards) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = Radii.card,
        border = if (look.outlinedCards) BorderStroke(1.dp, look.hairline) else null,
        modifier = Modifier.fillMaxWidth(),
    ) { Column(content = content) }
}

@Composable
fun RowDivider() = HorizontalDivider(Modifier.padding(start = Space.l), thickness = 1.dp, color = Brand.look.hairline)

/** Segmented tabs: the selected one is ink on a raised pill, readable in both themes. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    // big text (font scale 1.4x and up): options wrap as pills instead of getting cut off
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.4f) {
        androidx.compose.foundation.layout.FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (o in options) {
                val on = o == selected
                Text(
                    label(o),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) cs.inverseOnSurface else cs.onSurface,
                    modifier = Modifier
                        .background(if (on) cs.inverseSurface else cs.surfaceContainerHigh, RoundedCornerShape(12.dp))
                        .clickable(role = Role.Tab) { if (!on) { Haptics.tick(view); onSelect(o) } }
                        .semantics { this.selected = on }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
        return
    }
    Row(
        modifier.fillMaxWidth().background(cs.surfaceContainerHigh, RoundedCornerShape(14.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (o in options) {
            val on = o == selected
            val bg by animateColorAsState(if (on) cs.surface else Color.Transparent, tween(Motion.fast), label = "seg")
            // width follows the label, so "Owed to you 2" never gets cut while "Saved 4" stays small
            Box(
                Modifier
                    .weight(label(o).length + 6f)
                    .heightIn(min = 48.dp)
                    .background(bg, RoundedCornerShape(11.dp))
                    .clickable(role = Role.Tab) { if (!on) { Haptics.tick(view); onSelect(o) } }
                    .semantics { this.selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(o),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) cs.onSurface else cs.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** An empty screen invites the first action. The glyph, a plain sentence, and what to do. */
@Composable
fun EmptyState(title: String, body: String?, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = Space.xl), horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(Space.s)) {
        KnotGlyph(MaterialTheme.colorScheme.outline, Modifier.size(44.dp), loose = 0.85f, strokeWidth = 1.8f)
        Text(title, style = MaterialTheme.typography.titleLarge)
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 420.dp))
        if (action != null) { Spacer(Modifier.size(Space.xs)); action() }
    }
}

/** "How this date was worked out": a quiet line with the thread icon, never fine print. */
@Composable
fun WorkingLine(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        KnotIcon(KnotIcons.Calendar, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A round badge with a direction colour, used at the start of ledger rows. */
@Composable
fun ThreadDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).background(color, CircleShape))
}

/** The quote of the original message, set apart so it never reads as Knot's own words. */
@Composable
fun SourceQuote(text: String, from: String? = null, maxLines: Int = 4, extra: @Composable ColumnScope.() -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(cs.outline, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (from != null) Text(from, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            extra()
        }
    }
}

/** The drawn back arrow, nudged so the arrow lines up with the screen's text edge. */
@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack, modifier = Modifier.padding(start = 0.dp).offset(x = (-12).dp)) {
        KnotIcon(KnotIcons.Back, "Back")
    }
}

/** The card surface on its own (no padding), for cards that lay out their own content. */
@Composable
fun CardSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val look = Brand.look
    Surface(
        color = if (look.outlinedCards) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = Radii.card,
        border = if (look.outlinedCards) BorderStroke(1.dp, look.hairline) else null,
        modifier = modifier,
        content = content,
    )
}

/** Brand red with white text for any plain Button that isn't a KnotButton yet (both themes, >= 4.5:1). */
@Composable
fun ctaColors() = ButtonDefaults.buttonColors(containerColor = Brand.look.cta, contentColor = Color.White)

/** While this is on screen, no screenshots, screen recordings or recents previews of it. */
@Composable
fun SecureScreen() {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity ?: return
    androidx.compose.runtime.DisposableEffect(activity) {
        activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
