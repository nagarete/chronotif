// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import app.chronotif.core.Appearance

/** Which system the phone runs, for the shade Stock copies (ADR 0035) and what the maker adds. */
object SystemLook {
    /**
     * HyperOS's major version, or null on any other system. A system update reboots the phone,
     * so it's read once per process.
     */
    val hyperOs: Int? by lazy { Appearance.hyperOs(property("ro.mi.os.version.name")) }

    /** A system property's value, or null when it's empty or not set. Android has no public way to read one. */
    internal fun property(name: String): String? = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as String
    }.getOrNull()?.trim()?.ifEmpty { null }
}
