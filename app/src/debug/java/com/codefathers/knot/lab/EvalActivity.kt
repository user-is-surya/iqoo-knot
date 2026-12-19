package com.codefathers.knot.lab

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.Reading
import com.codefathers.knot.understand.Scam
import com.codefathers.knot.understand.llm.DeviceProfile
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.understand.llm.ReadEvent
import com.codefathers.knot.ui.theme.KnotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Debug only: runs eval/messages.txt through the same path the sheet uses (scam guard, Gemma,
 * grounding, rules when Gemma finds nothing) and writes one line per message.
 *
 *   adb push eval/messages.txt eval/holdout.txt /sdcard/Android/data/com.codefathers.knot/files/eval/
 *   adb shell am start -n com.codefathers.knot/.lab.EvalActivity [--es only t0,g0]
 *   adb pull /sdcard/Android/data/com.codefathers.knot/files/eval/gemma-<model>-<phone>.tsv eval/results/
 */
class EvalActivity : ComponentActivity() {
    private val lines = mutableStateListOf<String>()

    private fun say(s: String) { Log.i(TAG, s); lines += s }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            KnotTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Text(
                        lines.takeLast(60).joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.safeDrawingPadding().padding(12.dp).verticalScroll(rememberScrollState()),
                    )
                }
            }
        }
        val only = intent.getStringExtra("only")?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
        lifecycleScope.launch { run(only) }
    }

    private suspend fun run(only: List<String>?) {
        val dir = getExternalFilesDir("eval")!!
        // both sets by default; pushed with adb next to each other
        val files = (intent.getStringExtra("set")?.let { listOf(it) } ?: listOf("messages.txt", "holdout.txt", "stress.txt")).map { File(dir, it) }.filter { it.isFile }
        if (files.isEmpty()) { say("nothing in ${dir.absolutePath}: push eval/messages.txt and eval/holdout.txt first"); return }
        val cases = files.flatMap { Eval.parse(it.readText()) }.filter { c -> only == null || only.any { c.id.startsWith(it) } }
        val profile = DeviceProfile.of(this)
        say("eval ${cases.size} messages on ${Build.MANUFACTURER} ${Build.MODEL}: ${profile.describe()}")
        if (!Gemma.available(this)) { say("no model on this phone"); return }

        val got = ArrayList<Eval.Got>()
        var label = "gemma"
        var out: File? = null
        for ((i, c) in cases.withIndex()) {
            val t0 = SystemClock.elapsedRealtime()
            val g = withContext(Dispatchers.Default) { one(c) }
            val ms = SystemClock.elapsedRealtime() - t0
            got += g.copy(ms = ms)
            label = Gemma.currentLabel()
            if (out == null) out = File(dir, "gemma-${slug(label)}-${slug(Build.MODEL)}.tsv").apply { writeText("") }
            out.appendText(Eval.line(got.last()) + "\n")
            val m = Eval.mark(c, g)
            say("${i + 1}/${cases.size} ${c.id} ${if (m.all) "ok" else "MISS"} ${ms} ms  ${Eval.line(g).substringAfter('\t').substringBeforeLast('\t').take(80)}")
        }
        val table = Eval.render("$label on ${Build.MODEL}", Eval.table(cases, got.associateBy { it.id }))
        table.lines().forEach(::say)
        File(dir, "summary-${slug(label)}-${slug(Build.MODEL)}.txt").writeText(table)
        say("done: ${out?.absolutePath}")
    }

    /** One message, the way the sheet reads it. */
    private suspend fun one(c: Eval.Case): Eval.Got {
        if (Scam.check(c.text).isScam) return Eval.Got(c.id, emptyList(), true)
        val t = c.transcript()
        val found = ArrayList<Draft>()
        var count = -1
        Gemma.read(this, t.render(emptyList(), Gemma.inputBudget(this))).collect { e ->
            when (e) {
                is ReadEvent.Found -> Reading.draft(t, e.knot, emptyList(), Gemma.currentLabel(), null)?.let { found += it }
                is ReadEvent.Done -> count = e.count
                is ReadEvent.Failed -> Log.w(TAG, "${c.id} failed: ${e.reason}")
                else -> {}
            }
        }
        // same as the sheet: Gemma's cards when it found any; nothing for a chat it found empty; else the rules
        val cards = when {
            found.isNotEmpty() -> found
            count == 0 && t.isChat -> emptyList()
            else -> Reading.fallback(t)
        }
        return Eval.Got(c.id, cards.map(Eval::card), false)
    }

    private fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    companion object { private const val TAG = "Knot.Eval" }
}
