package com.codefathers.knot.understand

import com.codefathers.knot.understand.llm.DeviceProfile
import com.codefathers.knot.understand.llm.DeviceProfile.Tier
import com.codefathers.knot.understand.llm.ModelChoice
import com.codefathers.knot.understand.llm.ModelSpec
import com.codefathers.knot.understand.llm.Proc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

class DeviceTierTest {
    private val e4bGpu = ModelSpec(File("gemma-4-E4B-it-gpu.litertlm"), Proc.GPU)
    private val e2bGpu = ModelSpec(File("gemma-4-E2B-it-gpu.litertlm"), Proc.GPU)
    private val e2bCpu = ModelSpec(File("gemma-4-E2B-it.litertlm"), Proc.CPU)
    private val e4bCpu = ModelSpec(File("gemma-4-E4B-it.litertlm"), Proc.CPU)
    private val e2bNpu = ModelSpec(File("gemma-4-E2B-it_qualcomm_sm8850.litertlm"), Proc.NPU)
    private val all = listOf(e4bGpu, e2bGpu, e2bCpu, e4bCpu)

    @Test fun tiers_from_ram() {
        assertEquals(Tier.FLAGSHIP, DeviceProfile.tierFor(11.5)) // iQOO 16, 12 GB (reports ~11.5)
        assertEquals(Tier.FLAGSHIP, DeviceProfile.tierFor(15.4)) // 16 GB variant
        assertEquals(Tier.MID, DeviceProfile.tierFor(5.3)) // Galaxy M35, 6 GB
        assertEquals(Tier.LOW, DeviceProfile.tierFor(3.6))
    }

    @Test fun iqoo16_runs_e4b_on_gpu_first() {
        val plan = DeviceProfile.planFor(Tier.FLAGSHIP, hot = false, warm = false)
        assertTrue(plan.useBig && plan.speculative)
        assertEquals(4096, plan.maxTokens)
        val order = ModelSpec.order(all, Tier.FLAGSHIP, ModelSpec.wantBig(plan, ModelChoice()), ModelChoice())
        assertEquals(listOf(e4bGpu, e2bGpu, e2bCpu, e4bCpu), order)
    }

    @Test fun npu_model_goes_first_when_present() {
        val plan = DeviceProfile.planFor(Tier.FLAGSHIP, hot = false, warm = false)
        val order = ModelSpec.order(all + e2bNpu, Tier.FLAGSHIP, ModelSpec.wantBig(plan, ModelChoice()), ModelChoice())
        assertEquals(e2bNpu, order.first())
        assertEquals(e4bGpu, order[1])
    }

    @Test fun m35_never_tries_e4b() {
        val plan = DeviceProfile.planFor(Tier.MID, hot = false, warm = false)
        assertFalse(plan.speculative)
        val order = ModelSpec.order(all, Tier.MID, ModelSpec.wantBig(plan, ModelChoice()), ModelChoice())
        assertEquals(listOf(e2bGpu, e2bCpu), order)
    }

    @Test fun hot_flagship_steps_down_to_e2b() {
        val plan = DeviceProfile.planFor(Tier.FLAGSHIP, hot = true, warm = true)
        assertFalse(plan.useBig)
        assertEquals(30_000L, plan.keepWarmMs)
        val order = ModelSpec.order(all, Tier.FLAGSHIP, ModelSpec.wantBig(plan, ModelChoice()), ModelChoice())
        assertEquals(e2bGpu, order.first())
    }

    @Test fun slow_e4b_is_remembered_and_user_pick_wins() {
        val plan = DeviceProfile.planFor(Tier.FLAGSHIP, hot = false, warm = false)
        assertFalse(ModelSpec.wantBig(plan, ModelChoice(bigTooSlow = true)))
        assertTrue(ModelSpec.wantBig(plan, ModelChoice(model = "e4b", bigTooSlow = true)))
        assertEquals(e2bCpu, ModelSpec.order(all, Tier.FLAGSHIP, true, ModelChoice(proc = "cpu")).first())
        assertEquals(e4bCpu, ModelSpec.order(all, Tier.FLAGSHIP, true, ModelChoice(model = "e4b", proc = "cpu")).first())
        assertTrue(ModelSpec.tooSlow(outChars = 300, decodeMs = 30_000)) // 10 chars/s
        assertFalse(ModelSpec.tooSlow(outChars = 300, decodeMs = 4_000)) // 75 chars/s
        assertFalse(ModelSpec.tooSlow(outChars = 40, decodeMs = 30_000)) // too short to judge
    }

    @Test fun each_phone_downloads_what_it_runs() {
        val iqoo = com.codefathers.knot.understand.llm.ModelDownload.wanted(Tier.FLAGSHIP)
        assertEquals(listOf("gemma-4-E4B-it-gpu.litertlm", "gemma-4-E2B-it-gpu.litertlm", "embeddinggemma-2-text-270m.litertlm"), iqoo.map { it.name })
        assertEquals(listOf("gemma-4-E2B-it-gpu.litertlm", "embeddinggemma-2-text-270m.litertlm"), com.codefathers.knot.understand.llm.ModelDownload.wanted(Tier.MID).map { it.name })
        // pinned to a revision so the file never changes under the app
        assertTrue(iqoo.all { it.url.startsWith("https://huggingface.co/litert-community/") && !it.url.contains("/main/") && it.sha256.length == 64 })
    }

    @Test fun labels_name_size_and_chip() {
        assertEquals("gemma-4-e4b-gpu", e4bGpu.label)
        assertEquals("gemma-4-e2b-npu", e2bNpu.label)
        assertEquals("gemma-4-e2b-cpu", e2bCpu.label)
    }

    @Test fun long_chat_keeps_newest_messages_with_their_numbers() {
        val lines = (1..40).map { ChatLine("message number $it about the lab submission tomorrow", speaker = "Priya") }
        val t = Transcript(lines, LocalDateTime.of(2026, 12, 18, 10, 0), isChat = true)
        val full = t.render()
        val cut = t.render(budget = 600)
        assertTrue(full.contains("[1] ") && full.contains("[40] "))
        assertTrue(cut.contains("[40] ") && !cut.contains("[1] "))
        assertTrue(cut.contains("older messages left out"))
        assertTrue(cut.length < full.length)
        // a single huge message still goes in
        val one = Transcript(listOf(ChatLine("x".repeat(500))), LocalDateTime.of(2026, 12, 18, 10, 0))
        assertTrue(one.render(budget = 10).contains("[1] "))
    }
}
