package com.codefathers.knot.capture

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.codefathers.knot.understand.llm.Gemma

/**
 * "Knot this screen" in Quick Settings: the same as holding the side key, for phones where the
 * side key can't open a third-party assistant (OriginOS, some One UI versions). Pull down the
 * shade, tap the tile, and Knot reads the app underneath once the shade is gone.
 */
class KnotTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) subtitle = "This screen"
            updateTile()
        }
    }

    override fun onTileAdded() {
        markAdded(this, true)
    }

    override fun onTileRemoved() {
        markAdded(this, false)
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        Gemma.warmUp(this)
        Log.i(TAG, "tile tapped")
        // the shade covers the app, so the sheet reads it after the shade has gone
        val intent = Intent(this, AssistActivity::class.java)
            .putExtra(AssistActivity.EXTRA_READ_LATER, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 7, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val TAG = "Knot.Tile"
        private const val PREFS = "tile"

        fun isAdded(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("added", false)

        fun markAdded(context: Context, added: Boolean) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("added", added).apply()
    }
}
