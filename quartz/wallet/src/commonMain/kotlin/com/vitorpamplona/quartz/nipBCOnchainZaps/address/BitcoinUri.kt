/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.quartz.nipBCOnchainZaps.address

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.SilentPaymentAddress

/**
 * A BIP-21 payment URI: `bitcoin:<address>?amount=<btc>&label=<l>&message=<m>`,
 * plus the `lightning=` parameter of unified (BIP-21 + BOLT-11) QR codes.
 *
 * This is what another wallet's "Receive" screen shows as a QR code, and what
 * a payer scans. [parseAddressOrUri] also takes a bare address, since many
 * wallets put just that in the QR.
 *
 * @property address Where to pay. Null for a silent-payment-only or lightning-only URI
 *           (`bitcoin:?sp=sp1q…`, `bitcoin:?lightning=lnbc…`).
 * @property amountSats The requested amount, or null when the payer chooses.
 * @property label The payee's name for the request, percent-decoded.
 * @property message A note describing the payment, percent-decoded.
 * @property lightning A BOLT-11 invoice offered as an alternative, if any.
 * @property otherParams Parameters this codec does not interpret, decoded.
 *           Never one starting with `req-`: those make the URI invalid.
 * @property silentPayment A BIP-352 silent payment address offered instead of, or beside,
 *           [address]: the `sp=` parameter, or an `sp1…` address where the address goes. A payer
 *           that supports silent payments pays it and leaves [address] as the fallback.
 */
@Immutable
data class BitcoinUri(
    val address: BitcoinAddress?,
    val amountSats: Long? = null,
    val label: String? = null,
    val message: String? = null,
    val lightning: String? = null,
    val otherParams: Map<String, String> = emptyMap(),
    val silentPayment: SilentPaymentAddress? = null,
) {
    /** Whether a wallet can pay this on-chain: it has an address or a silent payment address. */
    val hasOnchainDestination: Boolean get() = address != null || silentPayment != null

    /** This request as a `bitcoin:` URI, with [otherParams] left out. */
    fun toUri(): String = build(address?.address.orEmpty(), amountSats, label, message, lightning, silentPayment?.address)

    companion object {
        const val SCHEME = "bitcoin"

        /** 21 million BTC: no amount can exceed it. */
        const val MAX_SATS = 21_000_000L * 100_000_000L

        private const val SATS_PER_BTC = 100_000_000L
        private const val BTC_DECIMALS = 8
        private const val HEX = "0123456789ABCDEF"

        /**
         * Parse a `bitcoin:` URI. The scheme is case-insensitive and may be
         * followed by `//`, which some wallets write.
         *
         * @throws IllegalArgumentException when it is not a `bitcoin:` URI, the
         *         address (or `sp=` silent payment address) is not a payable mainnet one, the amount is
         *         malformed, a parameter repeats, or the URI carries a `req-`
         *         parameter this codec does not understand (BIP-21 requires
         *         refusing those).
         */
        fun parse(input: String): BitcoinUri {
            val trimmed = input.trim()
            val colon = trimmed.indexOf(':')
            require(colon > 0 && trimmed.substring(0, colon).equals(SCHEME, ignoreCase = true)) { "not a bitcoin: URI" }

            var rest = trimmed.substring(colon + 1)
            if (rest.startsWith("//")) rest = rest.substring(2)

            val question = rest.indexOf('?')
            val addressPart = if (question < 0) rest else rest.substring(0, question)
            val query = if (question < 0) "" else rest.substring(question + 1)

            var amountSats: Long? = null
            var label: String? = null
            var message: String? = null
            var lightning: String? = null
            var silentPayment: SilentPaymentAddress? = null
            val other = LinkedHashMap<String, String>()
            val seen = HashSet<String>()

            for (pair in query.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val key = percentDecode(if (eq < 0) pair else pair.substring(0, eq))
                val value = percentDecode(if (eq < 0) "" else pair.substring(eq + 1))
                val normalizedKey = key.lowercase()
                require(seen.add(normalizedKey)) { "parameter '$key' appears twice" }

                when (normalizedKey) {
                    "amount" -> {
                        amountSats = parseBtcAmount(value).takeIf { it > 0 }
                    }

                    "label" -> {
                        label = value
                    }

                    "message" -> {
                        message = value
                    }

                    "lightning" -> {
                        lightning = value.takeIf { it.isNotBlank() }
                    }

                    "sp" -> {
                        silentPayment = SilentPaymentAddress.parse(value)
                    }

                    else -> {
                        require(!normalizedKey.startsWith("req-")) { "unsupported required parameter '$key'" }
                        other[key] = value
                    }
                }
            }

            val decodedAddress = percentDecode(addressPart).trim()
            val address =
                when {
                    decodedAddress.isEmpty() -> {
                        require(lightning != null || silentPayment != null) { "bitcoin: URI has no address" }
                        null
                    }

                    isSilentPaymentAddress(decodedAddress) -> {
                        // `bitcoin:sp1q…`: the silent payment address where the address goes.
                        require(silentPayment == null) { "two silent payment addresses" }
                        silentPayment = SilentPaymentAddress.parse(decodedAddress)
                        null
                    }

                    else -> {
                        BitcoinAddress.parse(decodedAddress)
                    }
                }

            return BitcoinUri(address, amountSats, label, message, lightning, other, silentPayment)
        }

        /** [parse], or null when [input] is not a valid `bitcoin:` URI. */
        fun parseOrNull(input: String): BitcoinUri? =
            try {
                parse(input)
            } catch (_: IllegalArgumentException) {
                null
            }

        /**
         * What a scanned QR code or a pasted string asks to be paid on-chain:
         * a `bitcoin:` URI, a bare payable mainnet address, or a bare silent
         * payment address. Null when it is none of these, or a URI with no
         * on-chain destination ([hasOnchainDestination]).
         */
        fun parseAddressOrUri(input: String): BitcoinUri? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            val uri =
                when {
                    trimmed.startsWith("$SCHEME:", ignoreCase = true) -> {
                        parseOrNull(trimmed)
                    }

                    isSilentPaymentAddress(trimmed) -> {
                        SilentPaymentAddress.parseOrNull(trimmed)?.let { BitcoinUri(address = null, silentPayment = it) }
                    }

                    else -> {
                        BitcoinAddress.parseOrNull(trimmed)?.let { BitcoinUri(it) }
                    }
                }
            return uri?.takeIf { it.hasOnchainDestination }
        }

        private fun isSilentPaymentAddress(value: String): Boolean =
            value.startsWith(SilentPaymentAddress.HRP_MAINNET + "1", ignoreCase = true) ||
                value.startsWith(SilentPaymentAddress.HRP_TESTNET + "1", ignoreCase = true)

        /**
         * Build a `bitcoin:` URI for [address]. Null or blank optional fields
         * are left out, so `build(address)` is `bitcoin:<address>`. A
         * [silentPayment] address goes in `sp=`; with an empty [address] the
         * URI offers only the silent payment (`bitcoin:?sp=…`).
         */
        fun build(
            address: String,
            amountSats: Long? = null,
            label: String? = null,
            message: String? = null,
            lightning: String? = null,
            silentPayment: String? = null,
        ): String {
            val params =
                buildList {
                    if (amountSats != null && amountSats > 0) add("amount=" + formatBtcAmount(amountSats))
                    if (!label.isNullOrBlank()) add("label=" + percentEncode(label))
                    if (!message.isNullOrBlank()) add("message=" + percentEncode(message))
                    if (!lightning.isNullOrBlank()) add("lightning=" + percentEncode(lightning))
                    if (!silentPayment.isNullOrBlank()) add("sp=" + percentEncode(silentPayment))
                }
            return if (params.isEmpty()) "$SCHEME:$address" else "$SCHEME:$address?" + params.joinToString("&")
        }

        /**
         * [sats] as a decimal BTC amount with no trailing zeros, the form
         * BIP-21's `amount` takes: 100000 → `0.001`, 100000000 → `1`.
         */
        fun formatBtcAmount(sats: Long): String {
            require(sats >= 0) { "negative amount" }
            val whole = sats / SATS_PER_BTC
            val fraction = sats % SATS_PER_BTC
            if (fraction == 0L) return whole.toString()
            val digits = fraction.toString().padStart(BTC_DECIMALS, '0').trimEnd('0')
            return "$whole.$digits"
        }

        /**
         * Parse a decimal BTC amount (`0.001`, `1`, `.5`) into sats, exactly.
         *
         * @throws IllegalArgumentException on anything but digits and one dot,
         *         more than 8 decimals, or more than 21 million BTC.
         */
        fun parseBtcAmount(value: String): Long {
            val s = value.trim()
            require(s.isNotEmpty() && s != ".") { "empty amount" }
            val dot = s.indexOf('.')
            val wholePart = if (dot < 0) s else s.substring(0, dot)
            val fractionPart = if (dot < 0) "" else s.substring(dot + 1)
            require(wholePart.all { it in '0'..'9' } && fractionPart.all { it in '0'..'9' }) { "invalid amount '$value'" }
            require(fractionPart.length <= BTC_DECIMALS) { "amount has more than 8 decimals" }
            // 8 digits of whole BTC already exceed the supply cap; checked before multiplying.
            val wholeDigits = wholePart.trimStart('0')
            require(wholeDigits.length <= 8) { "amount exceeds 21 million BTC" }

            val whole = if (wholeDigits.isEmpty()) 0L else wholeDigits.toLong()
            val fraction = if (fractionPart.isEmpty()) 0L else fractionPart.padEnd(BTC_DECIMALS, '0').toLong()
            val sats = whole * SATS_PER_BTC + fraction
            require(sats <= MAX_SATS) { "amount exceeds 21 million BTC" }
            return sats
        }

        /** RFC 3986 percent-decoding as UTF-8. A `+` stays a `+`. */
        private fun percentDecode(value: String): String {
            if (value.indexOf('%') < 0) return value
            val out = ByteArray(value.length * 3)
            var size = 0
            var i = 0
            while (i < value.length) {
                if (value[i] == '%') {
                    require(i + 3 <= value.length) { "truncated percent escape" }
                    val hi = value[i + 1].digitToIntOrNull(16)
                    val lo = value[i + 2].digitToIntOrNull(16)
                    require(hi != null && lo != null) { "invalid percent escape" }
                    out[size++] = ((hi shl 4) or lo).toByte()
                    i += 3
                } else {
                    // Copy the run up to the next escape whole, so surrogate pairs encode together.
                    var end = value.indexOf('%', i)
                    if (end < 0) end = value.length
                    val bytes = value.substring(i, end).encodeToByteArray()
                    bytes.copyInto(out, size)
                    size += bytes.size
                    i = end
                }
            }
            return out.decodeToString(0, size)
        }

        /** Percent-encodes every byte of [value]'s UTF-8 form outside RFC 3986's unreserved set. */
        private fun percentEncode(value: String): String {
            val sb = StringBuilder(value.length)
            for (b in value.encodeToByteArray()) {
                val c = (b.toInt() and 0xFF)
                val ch = c.toChar()
                if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '.' || ch == '_' || ch == '~') {
                    sb.append(ch)
                } else {
                    sb.append('%').append(HEX[c shr 4]).append(HEX[c and 0x0F])
                }
            }
            return sb.toString()
        }
    }
}
