package com.codefathers.knot.lab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Runs the eval set through the rules (tier 0 + router) on the PC and scores any Gemma results
 * pulled off a phone (eval/results/gemma-*.tsv). Prints the tables and writes them next to the
 * set. It reports; it doesn't fail on a low score.
 */
class EvalTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "eval/messages.txt").isFile }
    private val cases = Eval.parse(File(root, "eval/messages.txt").readText())
    private val holdout = Eval.parse(File(root, "eval/holdout.txt").readText())
    private val stress = Eval.parse(File(root, "eval/stress.txt").readText())

    @Test fun setIsWellFormed() {
        assertEquals(105, cases.size)
        assertEquals(cases.size, cases.map { it.id }.toSet().size)
        assertTrue(cases.groupBy { it.lang }.size >= 10)
        assertEquals(40, holdout.size)
        assertTrue("ids must not overlap", cases.none { c -> holdout.any { it.id == c.id } })
        assertEquals(42, stress.size)
        assertTrue("stress ids must not overlap", (cases + holdout).none { c -> stress.any { it.id == c.id } })
        assertTrue("150+ messages in all", cases.size + holdout.size + stress.size >= 150)
    }

    @Test fun scoreRulesAndAnyPhoneRuns() {
        val out = File(root, "eval/results").apply { mkdirs() }
        val rules = cases.map(Eval::rules)
        val held = holdout.map(Eval::rules)
        val hard = stress.map(Eval::rules)
        File(out, "rules.tsv").writeText((rules + held + hard).joinToString("\n", postfix = "\n") { Eval.line(it) })
        val report = StringBuilder(Eval.render("Rules only (tier 0 + router, no model), messages.txt: the set the rules were tuned on", Eval.table(cases, rules.associateBy { it.id })))
        report.appendLine()
        report.append(Eval.render("Rules only, holdout.txt: written after tuning, never tuned on", Eval.table(holdout, held.associateBy { it.id })))
        report.appendLine()
        report.append(Eval.render("Rules only, stress.txt: injection, OTP/Aadhaar, long chat, more languages; never tuned on", Eval.table(stress, hard.associateBy { it.id })))
        report.appendLine()
        report.append(Eval.render("Rules only, all three sets", Eval.table(cases + holdout + stress, (rules + held + hard).associateBy { it.id })))
        report.appendLine("avg ${"%.1f".format((rules + held + hard).map { it.ms }.average())} ms per message on the PC")
        File(out, "misses-rules.txt").writeText(
            (cases + holdout + stress).filterNot { c -> Eval.mark(c, (rules + held + hard).first { it.id == c.id }).all }.joinToString("\n", postfix = "\n") { c ->
                "${c.id} ${c.lang}  got ${Eval.line((rules + held + hard).first { it.id == c.id }).substringAfter('\t').substringBeforeLast('\t')}  want ${c.expect}"
            },
        )
        val all = cases + holdout + stress

        for (f in out.listFiles { f -> f.name.startsWith("gemma-") && f.name.endsWith(".tsv") }.orEmpty().sortedBy { it.name }) {
            val got = f.readLines().mapNotNull(Eval::readLine).associateBy { it.id }
            // split like the rules: the holdout is the number we quote, the rules were tuned on the rest
            for ((name, set) in listOf("messages.txt" to cases, "holdout.txt" to holdout, "stress.txt" to stress)) {
                val ran = set.filter { it.id in got }
                if (ran.isEmpty()) continue
                report.appendLine()
                report.append(Eval.render("${f.nameWithoutExtension}, $name (${ran.size} messages, on the phone)", Eval.table(ran, got)))
            }
            val ran = all.filter { it.id in got }
            // what it got wrong, next to what we expected, so misses can be read without the phone
            File(out, "misses-" + f.nameWithoutExtension.removePrefix("gemma-") + ".txt").writeText(
                ran.filterNot { Eval.mark(it, got.getValue(it.id)).all }.joinToString("\n", postfix = "\n") { c ->
                    "${c.id} ${c.lang}  got ${Eval.line(got.getValue(c.id)).substringAfter('\t').substringBeforeLast('\t')}  want ${c.expect}"
                },
            )
            report.appendLine()
            report.append(Eval.render("${f.nameWithoutExtension}, both sets (${ran.size} messages, on the phone)", Eval.table(ran, got)))
            got.values.map { it.ms }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.let { report.appendLine("avg ${it.average().toLong()} ms per message on the phone") }
        }
        File(out, "summary.txt").writeText(report.toString())
        println(report)
    }
}
