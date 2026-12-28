package io.github.muhammadhanzala103.sadaa.record

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.muhammadhanzala103.sadaa.MainActivity
import io.github.muhammadhanzala103.sadaa.R
import io.github.muhammadhanzala103.sadaa.SadaaApp

/** Button in the quick settings: opens the app and records at once, or saves a running recording. */
class RecordTile : TileService() {
    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.label = SadaaApp.localized(this).getString(R.string.tile_record)
        tile.state = if (SadaaApp.of(this).recorder.state.value.busy) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // The new way exists only from Android 14 on.
    override fun onClick() {
        val recorder = SadaaApp.of(this).recorder
        if (recorder.state.value.busy) {
            recorder.stop()
            return
        }
        // Android lets an app record only while it is visible, so the page has to open.
        val intent = Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_RECORD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
