package com.codefathers.knot.lab

import android.app.ActivityManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.codefathers.knot.ui.theme.KnotTheme
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * Spike 3 bench: load a Gemma model, turn two test messages into Knot cards, report real numbers.
 *
 * adb shell am start -n com.codefathers.knot/.lab.LlmSpikeActivity \
 *   --es model gemma-4-E2B-it-gpu.litertlm --es backend gpu --ez constrained true
 */
@OptIn(ExperimentalApi::class)
class LlmSpikeActivity : ComponentActivity() {

    private val lines = mutableStateListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KnotTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Text(
                        lines.joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
                    )
                }
            }
        }

        val model = intent.getStringExtra("model") ?: "gemma-4-E2B-it-gpu.litertlm"
        val backendName = intent.getStringExtra("backend") ?: "gpu"
        val constrained = intent.getBooleanExtra("constrained", true)
        val mtp = intent.getBooleanExtra("mtp", false)
        lifecycleScope.launch(Dispatchers.Default) { runBench(model, backendName, constrained, mtp) }
    }

    private fun report(line: String) {
        Log.i(TAG, line)
        runOnUiThread { lines += line }
    }

    private fun runBench(model: String, backendName: String, constrained: Boolean, mtp: Boolean) {
        val file = File(getExternalFilesDir("models"), model)
        report("model=$model exists=${file.exists()} size=${file.length() / 1_000_000}MB backend=$backendName constrained=$constrained mtp=$mtp")
        if (!file.exists()) return

        val backend = when (backendName) {
            "cpu" -> Backend.CPU()
            "npu" -> Backend.NPU(nativeLibraryDir = applicationInfo.nativeLibraryDir)
            else -> Backend.GPU()
        }
        val power = getSystemService(PowerManager::class.java)
        val battery = getSystemService(BatteryManager::class.java)
        val chargeStart = battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        report("thermal=${power.currentThermalStatus} availMem=${availMb()}MB rss=${proc("VmRSS")}")

        ExperimentalFlags.enableBenchmark = true
        val t0 = SystemClock.elapsedRealtime()
        val engine = try {
            Engine(EngineConfig(
                modelPath = file.path, backend = backend, maxNumTokens = 2048, cacheDir = cacheDir.path,
                speculativeDecodingConfig = if (mtp) SpeculativeDecodingConfig(mode = SpeculativeDecodingMode.ON) else null,
            ))
                .also { it.initialize() }
        } catch (t: Throwable) {
            report("LOAD FAILED: ${t.javaClass.simpleName}: ${t.message}")
            return
        }
        report("load_ms=${SystemClock.elapsedRealtime() - t0} availMem=${availMb()}MB rss=${proc("VmRSS")} peak=${proc("VmHWM")}")

        for ((name, text) in TESTS) {
            try {
                val config = ConversationConfig(
                    systemInstruction = Contents.of(SYSTEM),
                    samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                    enableResponseFormat = constrained,
                )
                engine.createConversation(config).use { conversation ->
                    val t1 = SystemClock.elapsedRealtime()
                    val reply = conversation.sendMessage(
                        Message.user(text),
                        responseFormat = if (constrained) ResponseFormat.json(SCHEMA) else null,
                    )
                    val ms = SystemClock.elapsedRealtime() - t1
                    val b = conversation.getBenchmarkInfo()
                    report(
                        "[$name] total_ms=$ms ttft_s=%.2f prefill=%d tok @ %.0f tok/s decode=%d tok @ %.1f tok/s ".format(
                            b.timeToFirstTokenInSecond, b.lastPrefillTokenCount, b.lastPrefillTokensPerSecond,
                            b.lastDecodeTokenCount, b.lastDecodeTokensPerSecond,
                        ),
                    )
                    report("[$name] json=${reply.toString().replace("\n", " ")}")
                }
            } catch (t: Throwable) {
                report("[$name] FAILED: ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        val chargeEnd = battery.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        report("after: thermal=${power.currentThermalStatus} availMem=${availMb()}MB peak=${proc("VmHWM")} charge_delta_uAh=${chargeEnd - chargeStart} (USB charging skews this)")
        engine.close()
        report("done")
    }

    private fun availMb(): Long {
        val info = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        return info.availMem / 1_000_000
    }

    private fun proc(key: String): String =
        File("/proc/self/status").readLines().firstOrNull { it.startsWith("$key:") }
            ?.substringAfter(":")?.trim() ?: "?"

    companion object {
        const val TAG = "Knot.Lab"

        val SYSTEM = """
            You read one message that a phone user selected, and fill a small JSON card about it.
            Copy reference IDs, amounts and time phrases exactly as they appear in the message. Never invent a value; use null when it is missing.
            direction: "owed_to_you" when someone promised the user something (a refund, a delivery, a callback, money back);
            "you_owe" when the user has to do or pay something; otherwise "none".
            title: a short label in English, at most 6 words.
            Reply with only this JSON object and these keys:
            {"card_type": one of refund, delivery, callback, iou, task, bill, event, travel, place, wifi, reference, contact, warranty, list, document, note,
             "direction": owed_to_you | you_owe | none, "title": string, "counterparty": string or null, "amount": string or null,
             "reference_ids": [strings], "due_phrase": string or null}
        """.trimIndent()

        val SCHEMA = """
            {"type":"object","additionalProperties":false,
             "required":["card_type","direction","title","counterparty","amount","reference_ids","due_phrase"],
             "properties":{
               "card_type":{"type":"string","enum":["refund","delivery","callback","iou","task","bill","event","travel","place","wifi","reference","contact","warranty","list","document","note"]},
               "direction":{"type":"string","enum":["owed_to_you","you_owe","none"]},
               "title":{"type":"string"},
               "counterparty":{"type":["string","null"]},
               "amount":{"type":["string","null"]},
               "reference_ids":{"type":"array","items":{"type":"string"}},
               "due_phrase":{"type":["string","null"]}}}
        """.trimIndent()

        val TESTS = listOf(
            "refund_en" to "Sent Fri 11 Dec 2026, 10:34, by QuickBite Support:\n" +
                "Sorry about that! Your refund of ₹1,249 for order #QB-58213 will be credited to your original payment method in 5-7 working days.",
            "task_tanglish" to "Sent Mon 14 Dec 2026, 21:10, in Class A group, by me:\n" +
                "ok sir, naalaiku 10am ku DT report anupidren, lab record um submit pannren",
        )
    }
}
