// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

/** At most [max] bytes of the stream, ending early once [stop] says so; InputStream.readNBytes needs API 33. */
internal fun java.io.InputStream.readNBytesCompat(max: Int, stop: () -> Boolean = { false }): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < max && !stop()) {
        val n = read(buf, 0, minOf(buf.size, max - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
