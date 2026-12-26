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

    @Test fun `codes after a full stop or a comma`() = check(
        "Hi Maya. 482913 is your Northbank code." to "482913",
        "Do not share this OTP. 482913 is your OTP." to "482913",
        "Your code is ready, 482913" to "482913",
        "Your sign-in code is below. 482913" to "482913",
        "Verification code. 482913" to "482913",
        "Never share your card. 482913 is your OTP" to "482913",
        "You spent 1.482913 on your code" to null,
        "It cost 1,4821 and the code is late" to null,
        "Kode.482913" to null,
    )

    @Test fun `codes inside a warning or chat marks`() = check(
        "Never share this code: 482913" to "482913",
        "Don't share your code 482913 with anyone" to "482913",
        "Jangan berikan kode OTP 482913 kepada siapapun" to "482913",
        "Never use code 4821 for this door" to null,
        "Never share your code. Card 48291357 was charged" to null,
        "Your Murmur code is *482913*" to "482913",
        "*482913* is your Murmur code" to "482913",
        "*Your code: 482913*" to "482913",
        "Your code was sent to ****482913" to null,
        "OTP for card no. XX4821 is 773410" to "773410",
        "OTP for card no. 4821 is 773410" to "773410",
        "OTP was sent for card XX4821" to null,
    )

    @Test fun `codes beside words that rule others out`() = check(
        "Kode OTP transaksi Anda: 482913" to "482913",
        "Your order OTP is 4821" to "4821",
        "482913 is the OTP for 20% off at Kopi Kita" to "482913",
        "Your verification code is 482913. Get 20% off your first order." to "482913",
        "Your code is 482913. Feel free to reply." to "482913",
        "Use code 482913 to sign in. New members get 20% off" to "482913",
        "Your code to approve the deploy is 482913" to "482913",
        "Your PIN code is 482913" to "482913",
        "482913 is your PIN" to "482913",
        "PIN Anda: 482913" to "482913",
        "PIN code: 4821" to "4821",
        "Use verification code 482913 for Murmur" to "482913",
        "482913 is your Murmur code. Don't share it." to "482913",
        "Masukkan kode 482913 untuk masuk" to "482913",
        "Kode OTP 482913 utk transaksi Rp500.000 di Kopi Kita. JANGAN BERIKAN ke siapa pun" to "482913",
        "Your security code: 482913. We'll never ask for it." to "482913",
        "Murmur code: 482913. Valid for 10 minutes" to "482913",
        "Your code to deliver order 48291 is 7734" to "7734",
    )

    @Test fun `codes of other kinds`() = check(
        "Use code SAVE20 at checkout" to null,
        "Use code SAVE20 today" to null,
        "Use code 2024 at checkout for 20% off" to null,
        "Flash sale at Kopi Kita! Use code 482913 today" to null,
        "Enter code 5000 to get a free drink" to null,
        "Kode pembayaran: 88081234" to null,
        "Kode unik transfer: 123456" to null,
        "Kode QRIS: transaksi 150000 berhasil" to null,
        "Claude Code: build 482913 finished" to null,
        "Claude Code\n482913" to null,
        "VS Code 1108 released" to null,
        "VSCode 1108 is out" to null,
        "PIN code 560034, Bangalore" to null,
        "Pincode: 560034" to null,
        "We don't deliver to your PIN code 560034 yet" to null,
        "IFSC code HDFC0001" to null,
        "the code in commit 4821935 broke" to null,
        "The code from yesterday broke in 4821935" to null,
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

    @Test fun `cash on delivery isn't a code`() = check(
        "Paket COD 88012345 sedang dikirim" to null,
        "Tagihan COD: 85000" to null,
        "COD de verificare: 482913" to "482913",
        "Cod: 4821" to "4821",
    )
}
