// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.TileService

/**
 * Asks Android (13 and newer) to add [tile] to Quick Settings, which it only does for an app in
 * front. [answered] says whether the tile is there now: Android answers before it binds the tile,
 * so its onTileAdded may not have run yet.
 */
internal fun askToAddTile(
    context: Context, tile: Class<out TileService>, label: Int, icon: Int, answered: (added: Boolean) -> Unit = {},
) {
    if (Build.VERSION.SDK_INT < 33) return
    context.getSystemService(StatusBarManager::class.java).requestAddTileService(
        ComponentName(context, tile), context.getString(label), Icon.createWithResource(context, icon), context.mainExecutor,
    ) { result ->
        answered(result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
            result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
    }
}
