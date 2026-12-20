package com.codefathers.knot.lab

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import com.codefathers.knot.KnotApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * Real measurements from real runs, for the Lab screen and the deck: how long each step took,
 * memory, battery and heat. Numbers only, never message text. Kept in a small local file.
 */
object Lab {
    data class Run(
        val at: Long,
        val kind: String,          // read, see, answer, tier0, load
        val model: String?,
        val ms: Long,              // total for this step
        val loadMs: Long? = null,
        val firstMs: Long? = null,
        val outChars: Int? = null,
        val inChars: Int? = null,
        val pssMb: Int? = null,
        val batteryPct: Int? = null,
        val chargeUah: Long? = null,
        val thermal: Int? = null,
        val headroom: Float? = null,
    ) {
        /**
         * About 3.5 characters a token for this mix of English and Indian languages: an estimate, labelled as one.
         * Counted over the whole read, not "after the first knot": the first knot can arrive near the end,
         * which left a few milliseconds to divide by and gave nonsense like 9,810 tokens/s.
         */
        val approxTokPerSec: Double? get() = Lab.tokPerSec(outChars, ms)
    }

    /** Characters written over [ms], as tokens a second. Null when there is too little to measure or the result can't be real. */
    fun tokPerSec(outChars: Int?, ms: Long): Double? {
        if (outChars == null || outChars < 20 || ms < 300) return null
        val rate = (outChars / 3.5) / (ms / 1000.0)
        return rate.takeIf { it in 0.1..300.0 }
    }

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val MAX = 500

    private fun file(ctx: Context) = File(ctx.filesDir, "lab/runs.jsonl").also { it.parentFile?.mkdirs() }

    fun record(ctx: Context, kind: String, model: String?, ms: Long, loadMs: Long? = null, firstMs: Long? = null, outChars: Int? = null, inChars: Int? = null) {
        val app = ctx.applicationContext
        io.launch {
            runCatching {
                val r = snapshot(app, Run(System.currentTimeMillis(), kind, model, ms, loadMs, firstMs, outChars, inChars))
                val f = file(app)
                synchronized(this@Lab) {
                    val lines = (if (f.exists()) f.readLines() else emptyList()) + toJson(r)
                    f.writeText(lines.takeLast(MAX).joinToString("\n") + "\n")
                }
            }
        }
    }

    private fun snapshot(ctx: Context, r: Run): Run {
        val mi = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val pm = ctx.getSystemService(PowerManager::class.java)
        return r.copy(
            pssMb = mi.totalPss / 1024,
            batteryPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 },
            chargeUah = bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it > 0 },
            thermal = pm?.currentThermalStatus,
            headroom = if (Build.VERSION.SDK_INT >= 30) pm?.getThermalHeadroom(10)?.takeIf { !it.isNaN() } else null,
        )
    }

    fun runs(ctx: Context): List<Run> = runCatching {
        file(ctx).takeIf { it.exists() }?.readLines()?.mapNotNull { fromJson(it) }.orEmpty()
    }.getOrDefault(emptyList())

    fun clear(ctx: Context) { runCatching { file(ctx).delete() } }

    fun csv(runs: List<Run>): String = buildString {
        append("time,kind,model,total_ms,load_ms,first_ms,out_chars,in_chars,approx_tok_per_s,pss_mb,battery_pct,charge_uah,thermal_status,thermal_headroom\n")
        for (r in runs) {
            append(listOf(
                java.time.Instant.ofEpochMilli(r.at), r.kind, r.model ?: "", r.ms, r.loadMs ?: "", r.firstMs ?: "", r.outChars ?: "", r.inChars ?: "",
                r.approxTokPerSec?.let { "%.1f".format(it) } ?: "", r.pssMb ?: "", r.batteryPct ?: "", r.chargeUah ?: "", r.thermal ?: "", r.headroom?.let { "%.2f".format(it) } ?: "",
            ).joinToString(","))
            append('\n')
        }
    }

    /** Writes an activity-log line from anywhere, without waiting. */
    fun logAsync(what: String, knotId: Long?, title: String?, detail: String?) {
        io.launch { KnotApp.instance.repository.log(what, knotId, title, detail) }
    }

    private fun toJson(r: Run) = JSONObject().apply {
        put("at", r.at); put("kind", r.kind); r.model?.let { put("model", it) }; put("ms", r.ms)
        r.loadMs?.let { put("load", it) }; r.firstMs?.let { put("first", it) }; r.outChars?.let { put("out", it) }; r.inChars?.let { put("in", it) }
        r.pssMb?.let { put("pss", it) }; r.batteryPct?.let { put("bat", it) }; r.chargeUah?.let { put("uah", it) }
        r.thermal?.let { put("th", it) }; r.headroom?.let { put("hr", it.toDouble()) }
    }.toString()

    private fun fromJson(s: String): Run? = runCatching {
        val o = JSONObject(s)
        fun l(k: String) = if (o.has(k)) o.getLong(k) else null
        fun i(k: String) = if (o.has(k)) o.getInt(k) else null
        Run(o.getLong("at"), o.getString("kind"), o.optString("model").ifEmpty { null }, o.getLong("ms"), l("load"), l("first"), i("out"), i("in"),
            i("pss"), i("bat"), l("uah"), i("th"), if (o.has("hr")) o.getDouble("hr").toFloat() else null)
    }.getOrNull()
}
