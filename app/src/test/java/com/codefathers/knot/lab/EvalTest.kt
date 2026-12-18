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

    @Test fun setIsWellFormed() {
        assertEquals(80, cases.size)
        assertEquals(cases.size, cases.map { it.id }.toSet().size)
        assertTrue(cases.groupBy { it.lang }.size >= 10)
    }

    @Test fun scoreRulesAndAnyPhoneRuns() {
        val out = File(root, "eval/results").apply { mkdirs() }
        val rules = cases.map(Eval::rules)
        File(out, "rules.tsv").writeText(rules.joinToString("\n", postfix = "\n") { Eval.line(it) })
        val report = StringBuilder(Eval.render("Rules only (tier 0 + router, no model), on the PC", Eval.table(cases, rules.associateBy { it.id })))
        report.appendLine("avg ${"%.1f".format(rules.map { it.ms }.average())} ms per message on the PC")

        for (f in out.listFiles { f -> f.name.startsWith("gemma-") && f.name.endsWith(".tsv") }.orEmpty().sortedBy { it.name }) {
            val got = f.readLines().mapNotNull(Eval::readLine).associateBy { it.id }
            val ran = cases.filter { it.id in got }
            report.appendLine()
            report.append(Eval.render("${f.nameWithoutExtension} (${ran.size} of ${cases.size} messages, on the phone)", Eval.table(ran, got)))
            got.values.map { it.ms }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.let { report.appendLine("avg ${it.average().toLong()} ms per message on the phone") }
        }
        File(out, "summary.txt").writeText(report.toString())
        println(report)
    }
}
