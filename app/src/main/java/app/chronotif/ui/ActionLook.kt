// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Context
import android.content.res.ColorStateList
import android.widget.ImageView
import app.chronotif.Background
import app.chronotif.Launchables
import app.chronotif.R
import app.chronotif.core.CustomAction

/** How a Custom action shows wherever it's listed: its icon and its kind's name (ADR 0060). */
internal object ActionLook {
    fun icon(kind: CustomAction.Kind): Int = when (kind) {
        CustomAction.Kind.APP -> R.drawable.ic_section_general
        CustomAction.Kind.LINK -> R.drawable.ic_link
        CustomAction.Kind.PLACE -> R.drawable.ic_place
        CustomAction.Kind.NETWORK -> R.drawable.ic_network
        CustomAction.Kind.REQUEST -> R.drawable.ic_request
        CustomAction.Kind.BROADCAST -> R.drawable.ic_broadcast
    }

    fun label(kind: CustomAction.Kind): Int = when (kind) {
        CustomAction.Kind.APP -> R.string.action_kind_app
        CustomAction.Kind.LINK -> R.string.action_kind_link
        CustomAction.Kind.PLACE -> R.string.action_kind_place
        CustomAction.Kind.NETWORK -> R.string.action_kind_network
        CustomAction.Kind.REQUEST -> R.string.action_kind_request
        CustomAction.Kind.BROADCAST -> R.string.action_kind_broadcast
    }

    /**
     * Puts the action's icon in [v]: its app's for one that opens an app, found off the main thread,
     * else its kind's, tinted [tint]. The kind's icon shows until the app's arrives.
     */
    fun bind(context: Context, v: ImageView, action: CustomAction, tint: Int) {
        v.setImageResource(icon(action.kind))
        v.imageTintList = ColorStateList.valueOf(tint)
        if (action.kind != CustomAction.Kind.APP) return
        v.tag = action.id
        val app = context.applicationContext
        Background.run({ runCatching { Launchables.find(app, action.app) }.getOrNull() }) { found ->
            if (found == null || v.tag != action.id) return@run
            Launchables.icon(context, found) { d ->
                if (v.tag != action.id) return@icon
                v.imageTintList = null
                v.setImageDrawable(RoundedIcon(d))
            }
        }
    }
}
