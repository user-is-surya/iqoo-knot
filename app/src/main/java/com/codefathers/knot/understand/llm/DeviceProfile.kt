package com.codefathers.knot.understand.llm

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import java.io.File

/**
 * What kind of phone this is, so Gemma runs the way that suits it.
 *
 * Flagship (12 GB+, e.g. the iQOO 16): the bigger E4B model on the GPU with multi-token decoding,
 * a longer context so whole chats fit, and the NPU first when a model built for this chip is on
 * the phone. Mid (6 to 8 GB, e.g. the Galaxy M35): E2B on the GPU. Low: E2B, CPU as the fallback.
 * When the phone runs hot we step down to E2B and let go of the model sooner.
 */
data class DeviceProfile(
    val ramGb: Double,
    val socMaker: String,
    val socModel: String,
    val maker: String,
    val model: String,
    val thermal: Int,
    val nativeLibDir: String,
    /** Debug builds only: act as another tier, to run the flagship path on a mid phone. */
    val forcedTier: Tier? = null,
) {
    enum class Tier { FLAGSHIP, MID, LOW }

    val tier: Tier get() = forcedTier ?: tierFor(ramGb)

    val qualcomm: Boolean get() = socMaker.contains("qti", true) || socMaker.contains("qualcomm", true)

    /** vivo and iQOO phones (OriginOS / Funtouch). */
    val vivoFamily: Boolean get() = maker.equals("vivo", true) || maker.equals("iqoo", true)

    /** Severe or worse: step down to the small model and don't stay loaded. */
    val hot: Boolean get() = thermal >= PowerManager.THERMAL_STATUS_SEVERE

    /** Moderate: still fine to run, but don't keep the model warm for long. */
    val warm: Boolean get() = thermal >= PowerManager.THERMAL_STATUS_MODERATE

    /** Qualcomm's NPU runtime is inside our APK (it isn't bundled yet; see KNOT_STATE). */
    val hasQualcommNpuRuntime: Boolean get() = qualcomm && File(nativeLibDir, NPU_DISPATCH_LIB).isFile

    val plan: LlmPlan get() = planFor(tier, hot, warm)

    /** How the FunctionGemma router (tier 1) runs here. */
    val router: RouterPlan get() = routerFor(tier, hot)

    /** One line for the Lab screen and the logs. */
    fun describe(): String = buildString {
        append("${maker.replaceFirstChar { it.uppercase() }} $model")
        if (socModel.isNotBlank()) append(" · $socModel")
        append(" · %.1f GB · ${tier.name.lowercase()}".format(ramGb))
        if (forcedTier != null) append(" (forced)")
        if (thermal > 0) append(" · heat $thermal")
    }

    companion object {
        const val NPU_DISPATCH_LIB = "libLiteRtDispatch_Qualcomm.so"

        fun tierFor(ramGb: Double): Tier = when {
            ramGb >= 10.5 -> Tier.FLAGSHIP
            ramGb >= 4.5 -> Tier.MID
            else -> Tier.LOW
        }

        fun planFor(tier: Tier, hot: Boolean, warm: Boolean): LlmPlan {
            val base = when (tier) {
                // E4B GPU decodes ~22 tok/s on 8 Elite class phones, ~46 with multi-token prediction.
                Tier.FLAGSHIP -> LlmPlan(useBig = true, maxTokens = 4096, inputChars = 9000, keepWarmMs = 10 * 60_000L, speculative = true, alwaysMedia = true)
                // On the M35 multi-token prediction gave no gain (Spike 3), so it stays off.
                Tier.MID -> LlmPlan(useBig = false, maxTokens = 3072, inputChars = 5000, keepWarmMs = 5 * 60_000L, speculative = false)
                Tier.LOW -> LlmPlan(useBig = false, maxTokens = 2048, inputChars = 2400, keepWarmMs = 2 * 60_000L, speculative = false)
            }
            return when {
                hot -> base.copy(useBig = false, keepWarmMs = 30_000L, alwaysMedia = false)
                warm -> base.copy(keepWarmMs = minOf(base.keepWarmMs, 2 * 60_000L))
                else -> base
            }
        }

        /**
         * FunctionGemma 270M is ~290 MB. Flagship: on the GPU, and it may stay loaded next to E4B
         * (12 GB+). Mid (M35): on the CPU, because the Mali GPU barely fits E2B, and never while
         * Gemma is loaded or loading. Low: on the CPU, the one model that fits. Hot: CPU, let go fast.
         */
        fun routerFor(tier: Tier, hot: Boolean): RouterPlan {
            val base = when (tier) {
                Tier.FLAGSHIP -> RouterPlan(proc = Proc.GPU, alongsideGemma = true, keepWarmMs = 10 * 60_000L, timeoutMs = 2_000L)
                Tier.MID -> RouterPlan(proc = Proc.CPU, alongsideGemma = false, keepWarmMs = 60_000L, timeoutMs = 3_000L)
                Tier.LOW -> RouterPlan(proc = Proc.CPU, alongsideGemma = false, keepWarmMs = 2 * 60_000L, timeoutMs = 4_000L)
            }
            return if (hot) base.copy(proc = Proc.CPU, keepWarmMs = 15_000L) else base
        }

        fun of(context: Context): DeviceProfile {
            val mi = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            return DeviceProfile(
                ramGb = mi.totalMem / 1e9,
                socMaker = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER else Build.HARDWARE,
                socModel = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.BOARD,
                maker = Build.MANUFACTURER,
                model = Build.MODEL,
                thermal = pm.currentThermalStatus,
                nativeLibDir = context.applicationInfo.nativeLibraryDir,
                forcedTier = if (!com.codefathers.knot.BuildConfig.DEBUG) null else
                    context.getSharedPreferences(ModelChoice.PREFS, Context.MODE_PRIVATE).getString("tier", null)
                        ?.let { t -> Tier.entries.firstOrNull { it.name.equals(t, true) } },
            )
        }
    }
}

/** How Gemma should run on this phone right now. */
data class LlmPlan(
    /** Prefer Gemma 4 E4B over E2B when both are here. */
    val useBig: Boolean,
    /** Context size (prompt + answer). */
    val maxTokens: Int,
    /** How much of a chat to hand over; older messages are left out beyond this. */
    val inputChars: Int,
    /** How long the model stays loaded after the last use. */
    val keepWarmMs: Long,
    /** Multi-token prediction on the GPU. */
    val speculative: Boolean,
    /** Load the picture and audio parts with the model every time (plenty of memory), so a photo or voice note never waits for a reload. */
    val alwaysMedia: Boolean = false,
)

/** How the FunctionGemma router should run on this phone right now. */
data class RouterPlan(
    val proc: Proc,
    /** May be loaded while Gemma is loaded (enough memory); otherwise it waits its turn and the rules answer. */
    val alongsideGemma: Boolean,
    val keepWarmMs: Long,
    /** Past this the rules answer instead; the router must never hold up the sheet. */
    val timeoutMs: Long,
    /** Tools take ~1,450 tokens; they are prefilled once and the conversation is cloned per message. */
    val maxTokens: Int = 2048,
    /** Message text handed over (the 270M model only needs the gist). */
    val inputChars: Int = 600,
)
