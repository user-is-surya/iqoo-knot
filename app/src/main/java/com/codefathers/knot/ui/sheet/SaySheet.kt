package com.codefathers.knot.ui.sheet

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp
import com.codefathers.knot.ui.components.KnotGlyph

enum class SayState { Listening, Hearing, Nothing, Failed, NoMic, NeedUnlock }

/** The mic sheet: a knot that swells with your voice, then "Writing it down". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaySheet(state: SayState, level: Float, onDone: () -> Unit, onUnlock: () -> Unit, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SheetHeader(
                when (state) {
                    SayState.Listening -> "Say it to Knot"
                    SayState.Hearing -> "Writing it down"
                    SayState.Nothing -> "Didn't hear anything"
                    SayState.Failed -> "Couldn't hear this"
                    SayState.NoMic -> "Knot can't use the mic"
                    SayState.NeedUnlock -> "Unlock once to start"
                },
                null,
            )
            when (state) {
                SayState.Listening -> {
                    val swell by animateFloatAsState(1f + level * 0.45f, spring(stiffness = 400f), label = "swell")
                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.size(112.dp).scale(swell).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f + level * 0.2f), CircleShape),
                        )
                        KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(52.dp))
                    }
                    Text(
                        "\"I owe Arjun 300 by Sunday\", \"EB bill due on the 18th\". Knot stops when you do.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PrimaryButton("Done", onDone)
                }
                SayState.Hearing -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary)
                }
                SayState.Nothing, SayState.Failed -> {
                    Text(
                        if (state == SayState.Nothing) "Try again a little closer to the phone." else "Knot couldn't make out the words. If Knot's on-phone AI isn't downloaded yet, finish Set up first.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    PrimaryButton("Close", onClose)
                }
                SayState.NoMic -> {
                    Text("Allow the microphone for Knot in Settings, then try again.", style = MaterialTheme.typography.bodyLarge)
                    PrimaryButton("Close", onClose)
                }
                SayState.NeedUnlock -> {
                    Text("Knot needs your OK to use the mic. After that it works right from the lock screen.", style = MaterialTheme.typography.bodyLarge)
                    PrimaryButton("Unlock", onUnlock)
                    TextButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Not now") }
                }
            }
            PrivacyLine("Heard and written down on this phone. Nothing is uploaded, and the recording isn't kept.")
        }
    }
}
