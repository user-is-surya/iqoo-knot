package com.codefathers.knot.ui.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Settings row: put the "Today" widget on the home screen in one tap, where the launcher allows it. */
@Composable
fun WidgetPinRow() {
    val context = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(context) }
    val canPin = remember { manager.isRequestPinAppWidgetSupported }
    val placed = remember { TodayWidget.ids(context).isNotEmpty() }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = com.codefathers.knot.ui.theme.Radii.card, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Today widget", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        placed -> "It's on your home screen: what's late and due today, one tap to open."
                        canPin -> "What's late and due today, on your home screen."
                        else -> "Long-press your home screen, tap Widgets and pick Knot."
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (canPin && !placed) {
                Spacer(Modifier.width(12.dp))
                OutlinedButton(
                    onClick = { manager.requestPinAppWidget(ComponentName(context, TodayWidget::class.java), null, null) },
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Add") }
            }
        }
    }
}
