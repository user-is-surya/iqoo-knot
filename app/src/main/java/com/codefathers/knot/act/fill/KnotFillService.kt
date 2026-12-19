package com.codefathers.knot.act.fill

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.util.Log
import android.view.View
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import com.codefathers.knot.R

/**
 * Knot Fill: fills sign-up and other forms in any app or site from the profile you keep in Knot.
 *
 * The suggestion only says what it will fill. Your details leave Knot after you tap it: the
 * tap opens [FillPickActivity] for a moment, which hands over the values and logs the fill.
 * Passwords, OTPs, PINs, card, bank, Aadhaar and PAN boxes are never touched.
 */
class KnotFillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess(null)
        val pkg = structure.activityComponent?.packageName
        if (pkg == packageName) return callback.onSuccess(null)
        val domain = structure.webDomain()
        val all = ProfileStore.loadAll(this)
        val profile = Personas.pick(all, pkg, domain)
        if (profile.isEmpty) return callback.onSuccess(null)

        val boxes = Forms.read(structure)
        val response = FillResponse.Builder()
        var offered = 0
        // one suggestion per persona, the one that fits this app or site first
        for (persona in Personas.ordered(all, profile)) {
            val fillable = Forms.plan(boxes, persona)
            // one stray box (a search bar that looks like a name) isn't a form
            if (fillable.isEmpty() || (fillable.size == 1 && fillable[0].slot !in setOf(Slot.Email, Slot.Phone))) continue
            val what = fillable.map { it.slot }.distinct().map { it.label }
            val summary = what.take(2).joinToString(", ") + if (what.size > 2) " +${what.size - 2}" else ""
            val presentation = RemoteViews(packageName, R.layout.fill_suggestion).apply {
                setTextViewText(R.id.fill_title, if (all.size > 1) "Fill as ${persona.label}" else "Fill with Knot")
                setTextViewText(R.id.fill_detail, summary)
            }
            val pick = Intent(this, FillPickActivity::class.java)
                .putParcelableArrayListExtra(FillPickActivity.EXTRA_IDS, ArrayList(fillable.map { it.id }))
                .putExtra(FillPickActivity.EXTRA_SLOTS, fillable.map { it.slot.name }.toTypedArray())
                .putExtra(FillPickActivity.EXTRA_TEN, fillable.map { it.tenDigits }.toBooleanArray())
                .putExtra(FillPickActivity.EXTRA_DATE, fillable.map { it.isDate }.toBooleanArray())
                .putExtra(FillPickActivity.EXTRA_ONE_LINE, fillable.map { it.oneLineAddress }.toBooleanArray())
                .putExtra(FillPickActivity.EXTRA_APP, domain ?: appLabel(pkg))
                .putExtra(FillPickActivity.EXTRA_PERSONA, persona.label)
            val sender = PendingIntent.getActivity(
                this, ((System.currentTimeMillis() + offered) and 0xffff).toInt(), pick,
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE,
            ).intentSender
            @Suppress("DEPRECATION")
            val dataset = Dataset.Builder(presentation).apply {
                for (b in fillable) setValue(b.id, null, presentation)
                setAuthentication(sender)
            }.build()
            response.addDataset(dataset)
            offered++
        }
        Log.i(TAG, "request pkg=$pkg boxes=${boxes.size} blocked=${boxes.count { it.slot == Slot.Blocked }} personas=$offered first=${profile.label}")
        callback.onSuccess(if (offered == 0) null else response.build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) = callback.onSuccess()

    private fun appLabel(pkg: String?): String? = pkg?.let {
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString() }.getOrDefault(it)
    }

    private fun AssistStructure.webDomain(): String? {
        for (i in 0 until windowNodeCount) Forms.walk(getWindowNodeAt(i).rootViewNode) { n -> n.webDomain?.let { return it } }
        return null
    }

    companion object { const val TAG = "Knot.Fill" }
}

/** A form box Knot can fill. */
data class Box(
    val id: AutofillId,
    val slot: Slot,
    /** Takes 10 digits (maxlength 10 or a "10 digit" hint): give the number without +91. */
    val tenDigits: Boolean = false,
    /** A real date picker (AUTOFILL_TYPE_DATE) rather than a text box. */
    val isDate: Boolean = false,
    /** The only address box on the form: put city, state and pincode in it too. */
    val oneLineAddress: Boolean = false,
)

object Forms {

    inline fun walk(n: AssistStructure.ViewNode, f: (AssistStructure.ViewNode) -> Unit) {
        val stack = ArrayDeque<AssistStructure.ViewNode>().apply { add(n) }
        while (stack.isNotEmpty()) {
            val v = stack.removeLast()
            f(v)
            for (i in v.childCount - 1 downTo 0) stack.add(v.getChildAt(i))
        }
    }

    /** Every box on screen, with what it asks for. A label is the last plain text seen before the box. */
    fun read(s: AssistStructure): List<Box> {
        val out = ArrayList<Box>()
        for (w in 0 until s.windowNodeCount) {
            var lastText: String? = null
            walk(s.getWindowNodeAt(w).rootViewNode) { n ->
                val id = n.autofillId
                val type = n.autofillType
                if (id != null && (type == View.AUTOFILL_TYPE_TEXT || type == View.AUTOFILL_TYPE_DATE) && n.visibility == View.VISIBLE) {
                    val html = n.htmlInfo?.attributes?.associate { it.first.lowercase() to it.second }.orEmpty()
                    val info = FieldInfo(
                        autofillHints = n.autofillHints?.toList().orEmpty(),
                        idEntry = n.idEntry,
                        hint = n.hint,
                        label = lastText,
                        inputType = n.inputType,
                        html = html,
                        contentDescription = n.contentDescription?.toString(),
                    )
                    FieldClassifier.classify(info)?.let { slot ->
                        val hintText = listOfNotNull(n.hint, lastText).joinToString(" ").lowercase()
                        val ten = n.maxTextLength == 10 || html["maxlength"] == "10" || "10 digit" in hintText || "10-digit" in hintText
                        out += Box(id, slot, tenDigits = ten, isDate = type == View.AUTOFILL_TYPE_DATE)
                    }
                    lastText = null
                } else if (n.childCount == 0) {
                    n.text?.toString()?.trim()?.takeIf { it.length in 2..60 }?.let { lastText = it }
                }
            }
        }
        return out
    }

    /** The boxes to fill: ones the profile has a value for, never a blocked one, each slot once. */
    fun plan(boxes: List<Box>, p: Profile): List<Box> {
        val slots = boxes.map { it.slot }.toSet()
        val single = Slot.Address in slots && Slot.City !in slots && Slot.Pincode !in slots
        val seen = HashSet<Slot>()
        return boxes.filter { b ->
            b.slot != Slot.Blocked && p.value(b.slot) != null && seen.add(b.slot)
        }.map { if (it.slot == Slot.Address && single) it.copy(oneLineAddress = true) else it }
    }

    /** What actually goes in a box. */
    fun valueFor(b: Box, p: Profile): String? = when {
        b.slot == Slot.Phone && b.tenDigits -> Profile.tenDigits(p.phone)
        b.slot == Slot.Address && b.oneLineAddress -> p.fullAddress()
        else -> p.value(b.slot)
    }
}
