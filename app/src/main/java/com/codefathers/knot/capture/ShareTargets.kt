package com.codefathers.knot.capture

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.codefathers.knot.MainActivity
import com.codefathers.knot.R

/**
 * Direct-share targets: "Remember" and "Do" sit in the top row of Android's share sheet, so sharing
 * to Knot is one tap and goes straight to the right sheet. Matched by the share-target in shortcuts.xml.
 */
object ShareTargets {
    const val REMEMBER = "share_remember"
    const val DO = "share_do"
    private const val CATEGORY = "com.codefathers.knot.category.SHARE_TARGET"

    fun publish(context: Context) {
        val icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher)
        for ((id, label) in listOf(REMEMBER to context.getString(R.string.action_remember), DO to context.getString(R.string.action_do))) {
            val info = ShortcutInfoCompat.Builder(context, id)
                .setShortLabel(label)
                .setLongLabel(if (id == DO) "Do it with Knot" else "Remember with Knot")
                .setIcon(icon)
                .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW))
                .setCategories(setOf(CATEGORY))
                .setLongLived(true)
                .setRank(if (id == REMEMBER) 0 else 1)
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(context, info)
        }
    }
}
