// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

/**
 * Marks a test that has stopped a real mistake, and names the mistake in [caught]. If one is in the
 * way of a change, check for that mistake before editing or deleting the test.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.SOURCE)
annotation class GoodTest(val caught: String)
