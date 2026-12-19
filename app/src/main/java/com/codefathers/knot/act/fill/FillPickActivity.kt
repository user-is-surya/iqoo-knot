package com.codefathers.knot.act.fill

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.autofill.Dataset
import android.util.Log
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.codefathers.knot.KnotApp
import com.codefathers.knot.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Opens for a blink when you tap "Fill with Knot": hands the form its values and writes the
 * fill to the activity log. No screen of its own.
 */
class FillPickActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ids: List<AutofillId> = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(EXTRA_IDS, AutofillId::class.java).orEmpty()
        else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<AutofillId>(EXTRA_IDS).orEmpty()
        val slots = intent.getStringArrayExtra(EXTRA_SLOTS).orEmpty()
        val ten = intent.getBooleanArrayExtra(EXTRA_TEN) ?: BooleanArray(ids.size)
        val date = intent.getBooleanArrayExtra(EXTRA_DATE) ?: BooleanArray(ids.size)
        val oneLine = intent.getBooleanArrayExtra(EXTRA_ONE_LINE) ?: BooleanArray(ids.size)
        val app = intent.getStringExtra(EXTRA_APP)
        val wanted = intent.getStringExtra(EXTRA_PERSONA)
        val all = ProfileStore.loadAll(this)
        val profile = all.firstOrNull { it.label == wanted } ?: all.first()

        val presentation = RemoteViews(packageName, R.layout.fill_suggestion)
        @Suppress("DEPRECATION")
        val builder = Dataset.Builder(presentation)
        val filled = ArrayList<String>()
        for (i in ids.indices) {
            val slot = runCatching { Slot.valueOf(slots[i]) }.getOrNull() ?: continue
            if (slot == Slot.Blocked) continue
            val box = Box(ids[i], slot, ten.getOrElse(i) { false }, date.getOrElse(i) { false }, oneLine.getOrElse(i) { false })
            val text = Forms.valueFor(box, profile) ?: continue
            val value = if (box.isDate) dobMillis(text)?.let { AutofillValue.forDate(it) } ?: continue else AutofillValue.forText(text)
            @Suppress("DEPRECATION") builder.setValue(ids[i], value, presentation)
            filled += slot.label
        }
        Log.i(KnotFillService.TAG, "filled ${filled.size} in $app: ${filled.joinToString()}")
        if (filled.isNotEmpty()) {
            setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, builder.build()))
            val repo = (application as KnotApp).repository
            CoroutineScope(Dispatchers.IO).launch {
                repo.log("fill", title = "Filled a form${app?.let { " in $it" } ?: ""} as ${profile.label}", detail = filled.joinToString(", "))
            }
        } else setResult(RESULT_CANCELED)
        finish()
    }

    private fun dobMillis(s: String): Long? = runCatching {
        LocalDate.parse(s.trim(), DateTimeFormatter.ofPattern("d/M/uuuu")).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()

    companion object {
        const val EXTRA_IDS = "knot.fill.ids"
        const val EXTRA_SLOTS = "knot.fill.slots"
        const val EXTRA_TEN = "knot.fill.ten"
        const val EXTRA_DATE = "knot.fill.date"
        const val EXTRA_ONE_LINE = "knot.fill.oneline"
        const val EXTRA_APP = "knot.fill.app"
        const val EXTRA_PERSONA = "knot.fill.persona"
    }
}
