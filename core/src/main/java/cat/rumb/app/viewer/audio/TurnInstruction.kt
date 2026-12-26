package cat.rumb.app.viewer.audio

import android.content.Context
import cat.rumb.core.R

/** Use the display or voice context selected by the caller. */
fun Context.turnAround(meters: Int): String =
    if (meters == 0) getString(R.string.nav_turn_around)
    else resources.getQuantityString(R.plurals.nav_turn_around_in, meters, meters)
