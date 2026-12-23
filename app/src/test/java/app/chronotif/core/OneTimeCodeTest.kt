// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OneTimeCodeTest {
    private fun check(vararg cases: Pair<String, String?>) =
        assertEquals("", cases.mapNotNull { (text, code) ->
            val got = OneTimeCode.find(text)
            if (got == code) null else "$got, not $code: $text"
        }.joinToString("\n"))

    @Test fun `codes in the words services use`() = check(
        "Your Northbank code is 482913. It expires in 10 minutes." to "482913",
        "482913 is your Murmur verification code." to "482913",
        "G-482913 is your Google verification code." to "482913",
        "Your WhatsApp code: 482-913\nDon't share this code with others" to "482913",
        "Your Parcelly code is 482 913" to "482913",
        "Use 4821 as your code to sign in" to "4821",
        "OTP: 4821. Valid for 5 minutes." to "4821",
        "Use code 77341 to log in to Murmur." to "77341",
        "Your one-time password is 48291357" to "48291357",
        "<#> Your Murmur code is 482913\nFA+9qCX9VSu" to "482913",
        "Your verification code\nEnter this to sign in.\n482913\nIt expires in 10 minutes." to "482913",
        "Verification code\n482913" to "482913",
        "Your code:\n482913" to "482913",
        "482913. Do not share this code." to "482913",
        "Your Steam Guard code is F3K9T" to "F3K9T",
        "Your PIN is 2026" to "2026",
        "Northbank: 482913 is the OTP for Rp 1.250.000 at Kopi Kita on card 4821. Never share your OTP." to "482913",
        "OTP for your payment of $1,200 with card ending 4821 is 773410" to "773410",
        "Your code for order 48291 is 7734" to "7734",
        "Your code is 482913. Open https://example.com/v/991188?c=123456 to finish." to "482913",
    )

    @Test fun `codes in other languages`() = check(
        "Kode OTP Anda: 482913. JANGAN BERIKAN kode ini kepada siapa pun." to "482913",
        "482913 adalah kode verifikasi Murmur Anda" to "482913",
        "Tu código de verificación es 482913" to "482913",
        "Votre code de vérification est 482913" to "482913",
        "Ihr Bestätigungscode lautet 482913" to "482913",
        "Il tuo codice è 4821" to "4821",
        "Ваш код: 4821" to "4821",
        "【Murmur】验证码482913，5分钟内有效" to "482913",
        "認証コードは482913です" to "482913",
        "인증번호 [482913]를 입력하세요" to "482913",
    )

    @Test fun `numbers that aren't codes`() = check(
        "Lunch at 1230? I booked for 4 people" to null,
        "Your parcel 48291357 is out for delivery" to null,
        "Payment of $482913 received" to null,
        "You spent Rp 482.913 at Kopi Kita. Never share your PIN or OTP with anyone." to null,
        "Card ending 4821 was charged. Never share your PIN." to null,
        "Order #482913 has shipped. Use promo code SAVE20 next time" to null,
        "Use promo code 482913 for 20% off" to null,
        "Kode promo 482913 berlaku sampai besok" to null,
        "The code review is at 1400" to null,
        "code review moved to 1530, room 48213" to null,
        "The zip code is 90210" to null,
        "Kode pos 12950" to null,
        "Call +1 202 555 0143 for a code" to null,
        "Your code expires on 20261223" to null,
        "Enter the code by 2026" to null,
        "Error code 482913 in the build" to null,
        "I'll pin 4821 on the map" to null,
        "The barcode 48291357 won't scan" to null,
        "Your code is on its way" to null,
        "See https://example.com/code/482913" to null,
        "Merged 1400 lines of code" to null,
        "" to null,
    )

    @Test fun `a long text is read quickly`() {
        val long = "code 12 is the code to code ".repeat(400) + "1".repeat(4_000)
        OneTimeCode.find(long)
        val start = System.nanoTime()
        repeat(20) { OneTimeCode.find(long) }
        val each = (System.nanoTime() - start) / 20 / 1_000_000
        assertTrue("$each ms", each < 50)
    }
}
