package com.codefathers.knot.capture.voice

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.codefathers.knot.understand.llm.Gemma

/**
 * "Say it to Knot" tile. Quick Settings opens from the lock screen too, so this is the way to
 * tie a knot by voice without unlocking, on Samsung, OriginOS and stock Android alike.
 */
class SayTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            subtitle = "by voice"
            updateTile()
        }
    }

    override fun onTileAdded() = markAdded(this, true)
    override fun onTileRemoved() = markAdded(this, false)

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        Gemma.warmUp(this, media = true)
        Log.i("Knot.Say", "say tile tapped locked=$isLocked")
        val intent = Intent(this, SayActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 8, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val PREFS = "tile"
        fun isAdded(context: android.content.Context) = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getBoolean("say_added", false)
        fun markAdded(context: android.content.Context, added: Boolean) =
            context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putBoolean("say_added", added).apply()
    }
}
