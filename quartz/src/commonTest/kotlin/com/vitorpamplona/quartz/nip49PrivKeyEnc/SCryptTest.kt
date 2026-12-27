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
package com.vitorpamplona.quartz.nip49PrivKeyEnc

import com.vitorpamplona.quartz.utils.Hex
import kotlin.test.Test
import kotlin.test.assertEquals

class SCryptTest {
    private fun scrypt(
        password: String,
        salt: String,
        n: Int,
        r: Int,
        p: Int,
        length: Int,
    ) = Hex.encode(SCrypt.scrypt(password.encodeToByteArray(), salt.encodeToByteArray(), n, r, p, length))

    /** RFC 7914, section 12. */
    @Test
    fun rfc7914Vectors() {
        assertEquals(
            "fdbabe1c9d3472007856e7190d01e9fe7c6ad7cbc8237830e77376634b373162" +
                "2eaf30d92e22a3886ff109279d9830dac727afb94a83ee6d8360cbdfa2cc0640",
            scrypt("password", "NaCl", 1024, 8, 16, 64),
        )
        assertEquals(
            "7023bdcb3afd7348461c06cd81fd38ebfda8fbba904f8e3ea9b543f6545da1f2" +
                "d5432955613f0fcf62d49705242a9af9e61e85dc0d651e40dfcf017b45575887",
            scrypt("pleaseletmein", "SodiumChloride", 16384, 8, 1, 64),
        )
    }

    /** The smallest cost, and an odd block size over more than one block. From OpenSSL. */
    @Test
    fun smallParameters() {
        assertEquals("a2f63b8c062d326091944189baeb665b072c901775e8e81b1376ebc572a17849", scrypt("password", "NaCl", 2, 1, 1, 32))
        assertEquals("ffa3ac6d2d52537492c4964735b25c1ab2775b300dc38b7275d15c7880b13364ac58ee207a3d1e8f", scrypt("password", "NaCl", 16, 3, 2, 40))
    }
}
