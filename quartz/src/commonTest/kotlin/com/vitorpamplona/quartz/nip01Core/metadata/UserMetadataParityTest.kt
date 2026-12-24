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
package com.vitorpamplona.quartz.nip01Core.metadata

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * [MetadataEvent.contactMetaData] against the kotlinx.serialization decode it replaced
 * ([UserMetadataParity.reference]), over a hand-written adversarial corpus: every field (and an
 * unknown one) with every kind of value, in four positions, and whole documents that break the
 * object around them. The two must build the same [UserMetadata], field for field, and reject
 * the same inputs. The capture's real profiles and random edits of them are in
 * `UserMetadataCaptureParityTest` (jvmTest).
 */
class UserMetadataParityTest {
    @Test
    fun everyFieldWithEveryValueMatchesKotlinx() {
        val t = UserMetadataParity.Tally()
        UserMetadataParity.quietly {
            for (field in FIELDS) {
                for (value in VALUES + BIRTHDAYS) {
                    val kv = "\"$field\":$value"
                    UserMetadataParity.compare("{$kv}", t)
                    UserMetadataParity.compare("{\"name\":\"n\",$kv}", t)
                    UserMetadataParity.compare("{$kv,\"about\":\"a\"}", t)
                    UserMetadataParity.compare("{$kv \"about\":\"a\"}", t)
                    UserMetadataParity.compare(" {\n\t$kv\r\n} ", t)
                }
            }
        }
        println(t.report("fields x values"))
        assertTrue(t.mismatches.isEmpty(), t.mismatches.joinToString("\n"))
        assertTrue(t.accepted > 1000 && t.rejected > 1000, t.report("fields x values"))
    }

    @Test
    fun wholeDocumentsMatchKotlinx() {
        val t = UserMetadataParity.Tally()
        UserMetadataParity.quietly { for (doc in documents()) UserMetadataParity.compare(doc, t) }
        println(t.report("documents"))
        assertTrue(t.mismatches.isEmpty(), t.mismatches.joinToString("\n"))
    }

    @Test
    fun everyTruncationMatchesKotlinx() {
        val t = UserMetadataParity.Tally()
        UserMetadataParity.quietly {
            for (doc in listOf(FULL_PROFILE, ESCAPED_PROFILE)) {
                for (k in 0..doc.length) UserMetadataParity.compare(doc.substring(0, k), t)
            }
        }
        println(t.report("truncations"))
        assertTrue(t.mismatches.isEmpty(), t.mismatches.joinToString("\n"))
    }

    companion object {
        val FIELDS =
            listOf(
                "name",
                "display_name",
                "picture",
                "banner",
                "website",
                "about",
                "bot",
                "pronouns",
                "birthday",
                "nip05",
                "domain",
                "lud06",
                "lud16",
                "clink_offer",
                "twitter",
                // not fields: skipped, and must not be mistaken for one
                "unknown",
                "displayName",
                "Name",
                "name ",
                "",
            )

        val VALUES =
            listOf(
                // strings
                "\"plain\"",
                "\"\"",
                "\"  padded  \"",
                "\" \"",
                "\"null\"",
                "\"true\"",
                "\"TRUE\"",
                "\"False\"",
                "\"yes\"",
                "\"1\"",
                "\"é ❤ \uD83D\uDE00 中文\"",
                "\"tab\there\"",
                "\"nul\u0000char\"",
                "\"line\nbreak\"",
                "\"\u2028\u00a0\"",
                "\"lone " + Char(0xD800) + " high\"",
                "\"lone " + Char(0xDC00) + " low\"",
                // escapes, valid and not
                "\"\\u0041\\n\\t\\r\\b\\f\\\"\\\\\\/\"",
                "\"\\uD83D\\uDE00\"",
                "\"\\uD83D\"",
                "\"\\uDE00x\"",
                "\"\\u00e9\\u00E9\"",
                "\"\\U0041\"",
                "\"\\x41\"",
                "\"\\'\"",
                "\"\\a\"",
                "\"\\u12\"",
                "\"\\u12G4\"",
                "\"\\u\"",
                "\"\\\"",
                "\"a\\",
                "\"open",
                "\"a\"b",
                // numbers
                "1",
                "0",
                "-0",
                "-1",
                "1.5",
                "1e3",
                "1E+3",
                "1e-3",
                "0x10",
                "01",
                "+1",
                "-",
                "--1",
                "1-",
                "e5",
                ".5",
                "99999999999999999999",
                "2147483647",
                "2147483648",
                "-2147483649",
                "9223372036854775808",
                "1e400",
                "NaN",
                "Infinity",
                // booleans and null, and words that start like them
                "true",
                "false",
                "True",
                "FALSE",
                "tRuE",
                "truex",
                "t",
                "null",
                "nul",
                "NULL",
                "Null",
                "nullx",
                "null0",
                "undefined",
                // unquoted (lenient) words
                "plain",
                "a:b",
                "'single'",
                "nu ll",
                "~",
                "\u007f",
                "é",
                "\\",
                "\u0001",
                // objects
                "{}",
                "{ }",
                "{\"a\":1}",
                "{\"a\":{\"b\":[1,{\"c\":\"}\"}]}}",
                "{\"a\"}",
                "{\"a\":}",
                "{,}",
                "{,\"a\":1}",
                "{\"a\":1,}",
                "{\"a\":1,,\"b\":2}",
                "{a:1}",
                "{null:1}",
                "{\"a\":1 \"b\":2}",
                "{\"a\" 1}",
                "{\"a\":1]",
                "{\"a\":\"\\q\"}",
                "{[]:1}",
                // arrays
                "[]",
                "[ ]",
                "[\"x\"]",
                "[ \"x\" ]",
                "[1]",
                "[true]",
                "[null]",
                "[\"null\"]",
                "[\"\"]",
                "[\"a\",\"b\"]",
                "[[\"x\"]]",
                "[{}]",
                "[,]",
                "[\"x\",]",
                "[,\"x\"]",
                "[\"x\" \"y\"]",
                "[x]",
                "[nullx]",
                "[\"x\"}",
                "[\"\\q\"]",
                // nothing, or not a value
                "",
                " ",
                ",",
                ":",
                "}",
                "]",
                "{",
                "[",
                "[\"x\"",
            )

        val BIRTHDAYS =
            listOf(
                "{\"year\":1990,\"month\":5,\"day\":3}",
                "{\"day\":3,\"month\":5,\"year\":1990,\"zodiac\":\"taurus\"}",
                "{\"year\":\"1990\"}",
                "{\"year\":\" 1990 \"}",
                "{\"year\":\"\\\"1990\\\"\"}",
                "{\"year\":\"\\\"1990\"}",
                "{\"year\":\"\\\"\"}",
                "{\"year\":null}",
                "{\"year\":\"null\"}",
                "{\"year\":nullx}",
                "{\"year\":1.5}",
                "{\"year\":1.0}",
                "{\"year\":1e3}",
                "{\"year\":15e-1}",
                "{\"year\":10e-1}",
                "{\"year\":1e10}",
                "{\"year\":1E2}",
                "{\"year\":1e+2}",
                "{\"year\":1e-+2}",
                "{\"year\":1e}",
                "{\"year\":\"1e+\"}",
                "{\"year\":{}}",
                "{\"year\":[1]}",
                "{\"year\":true}",
                "{\"year\":1,\"year\":2}",
                "{\"year\":{},\"year\":2}",
                "{\"year\":2,\"year\":{}}",
                "{\"other\":{}}",
                "{\"month\":\"05\"}",
                "{\"day\":-0}",
                "{\"day\":-}",
                "{\"day\":\"-\"}",
                "{\"day\":\"--1\"}",
                "{\"day\":\"+1\"}",
                "{\"day\":\"1-\"}",
                "{\"day\":\"e1\"}",
                "{\"year\":2147483647}",
                "{\"year\":2147483648}",
                "{\"year\":-2147483648}",
                "{\"year\":-2147483649}",
                "{\"year\":9223372036854775807}",
                "{\"year\":-9223372036854775808}",
                "{\"year\":9223372036854775808}",
                "{\"year\":99999999999999999999}",
                "{\"year\":-99999999999999999999}",
                "{\"year\":184467440737095516150}",
                "{\"year\":\"\"}",
                "{\"year\":\"1 2\"}",
                "{\"year\":\"12a\"}",
                "{\"year\":\"1\\t\"}",
                "{\"year\":\"\\t1\"}",
                "{\"year\":\"\\u00a01\"}",
                "{year:1990}",
                "{\"ye\\u0061r\":7}",
                "{\"Year\":1}",
                "{\"year\":1990,}",
                "{\"year\":1990 \"month\":1}",
                "{\"year\":1990,\"month\":}",
                "\"10-24\"",
                "[1990,5,3]",
                "1990",
            )

        const val FULL_PROFILE =
            "{\"name\":\"alice\",\"display_name\":\"Alice A.\",\"picture\":\"https://example.com/a.jpg\"," +
                "\"banner\":\"https://example.com/b.jpg\",\"website\":\"https://alice.example\",\"about\":\"hi there\"," +
                "\"bot\":false,\"pronouns\":\"she/her\",\"birthday\":{\"year\":1990,\"month\":5,\"day\":3}," +
                "\"nip05\":\"alice@example.com\",\"domain\":\"example.com\",\"lud06\":\"lnurl1dp68gurn8ghj7\"," +
                "\"lud16\":\"alice@getalby.com\",\"clink_offer\":\"noffer1abc\",\"twitter\":\"alice\"," +
                "\"extra\":[1,{\"deep\":[true,null]}],\"bot\":\"TRUE\"}"

        const val ESCAPED_PROFILE =
            "{ \"na\\u006de\" : \"\\u00e9l\\u00e8ve \\uD83D\\uDE00\" , \"about\":\"line\\nbreak \\\"quoted\\\" \\\\ \\/\"," +
                " name2: lenient , \"nip05\":[\"x@y.z\"] ,\"bot\":1 }"

        fun documents(): List<String> {
            val deep = { open: String, close: String, depth: Int -> open.repeat(depth) + close.repeat(depth) }
            return listOf(
                "",
                " ",
                "\n\t ",
                "{}",
                " {} ",
                "\t{}\n",
                "{ }",
                "[]",
                "null",
                "\"str\"",
                "1",
                "true",
                "{",
                "}",
                "{}}",
                "{}x",
                "{} {}",
                "{}{}",
                "{},",
                "{,}",
                ",{}",
                "{\"name\":\"a\"",
                "{\"name\":\"a\"}x",
                "{\"name\":\"a\"} ",
                "{\"name\":\"a\"}}",
                "{\"name\":\"a\"}]",
                "{\"name\":\"a\",}",
                "{,\"name\":\"a\"}",
                "{\"name\":\"a\",,\"about\":\"b\"}",
                "{\"name\":\"a\" \"about\":\"b\"}",
                "{\"name\":\"a\"\"about\":\"b\"}",
                "{\"name\":\"a\" , \"about\":\"b\" , }",
                "{\"name\" \"a\"}",
                "{\"name\"}",
                "{\"name\":}",
                "{\"name\":,}",
                "{\"name\"::\"a\"}",
                "{name:\"a\"}",
                "{name:a}",
                "{name:a,about:b}",
                "{null:\"a\"}",
                "{\"null\":\"a\"}",
                "{nullx:\"a\"}",
                "{\"na\\u006de\":\"x\"}",
                "{\"display\\u005fname\":\"x\"}",
                "{\"name\":\"a\",\"name\":\"b\"}",
                "{\"name\":\"a\",\"name\":null}",
                "{\"name\":\"a\",\"name\":{}}",
                "{\"name\":\"a\",\"name\":[\"c\"]}",
                "{\"name\":\"a\",\"name\":}",
                "{\"birthday\":{\"year\":1},\"birthday\":\"x\"}",
                "{\"birthday\":\"x\",\"birthday\":{\"year\":1}}",
                "{\"bot\":true,\"bot\":\"no\"}",
                "\uFEFF{}",
                "{\"name\":\"a\"}\u0000",
                "{\"name\":\"a\"\u0001}",
                "{\u0001\"name\":\"a\"}",
                "{\"name\"\u00a0:\"a\"}",
                "{\"name\":\"a\"\r\n}",
                "{\"name\":\"a\"\u000b}",
                "{\"name\":\"a\"\u000c}",
                "{[]:1}",
                "{{}:1}",
                "{\"a\\\":1}",
                "{\"\":1}",
                "{\"x\":[1,,2],\"name\":\"a\"}",
                "{\"x\":[}],\"name\":\"a\"}",
                "{\"x\":{],\"name\":\"a\"}",
                "{\"x\":[:::,,\\u0001\\],\"name\":\"a\"}",
                "{\"x\":{\"y\":[1,2,{\"z\":\"}\"}]},\"name\":\"a\"}",
                "{\"x\":\"\\q\",\"name\":\"a\"}",
                "{\"x\":[\"\\q\"],\"name\":\"a\"}",
                "{\"x\":\\,\"name\":\"a\"}",
                "{\"x\":,\"name\":\"a\"}",
                "{\"x\":}",
                "{\"x\"}",
                "{\"x\":1 2,\"name\":\"a\"}",
                "{\"x\":[1 2],\"name\":\"a\"}",
                "{\"x\":{\"a\" \"b\"},\"name\":\"a\"}",
                "{\"x\":[\"open],\"name\":\"a\"}",
                "{\"x\":[\"a\\u12\"],\"name\":\"a\"}",
                "{\"x\":\u0001,\"name\":\"a\"}",
                "{\"x\":[\u0001],\"name\":\"a\"}",
                "{\"x\":nul\u0001,\"name\":\"a\"}",
                "{\"x\":[[[[[[]]]]]],\"name\":\"a\"}",
                "{\"x\":[[[[[[]]]]],\"name\":\"a\"}",
                "{\"x\":{}}}",
                // nesting: kotlinx stops a value's tree at depth 400, but skips an unknown one at any depth
                "{\"name\":" + deep("[", "]", 398) + "}",
                "{\"name\":" + deep("[", "]", 399) + "}",
                "{\"name\":" + deep("[", "]", 400) + "}",
                "{\"name\":" + deep("[", "]", 401) + "}",
                "{\"name\":[\"x\"," + deep("[", "]", 398) + "]}",
                "{\"name\":[\"x\"," + deep("[", "]", 399) + "]}",
                "{\"name\":" + "{\"a\":".repeat(250) + "1" + "}".repeat(250) + "}",
                "{\"name\":" + "{\"a\":".repeat(399) + "1" + "}".repeat(399) + "}",
                "{\"name\":" + "{\"a\":".repeat(400) + "1" + "}".repeat(400) + "}",
                "{\"birthday\":{\"year\":" + deep("[", "]", 398) + "}}",
                "{\"birthday\":{\"year\":" + deep("[", "]", 399) + "}}",
                "{\"birthday\":{\"year\":" + deep("[", "]", 400) + "}}",
                "{\"x\":" + deep("[", "]", 100_000) + ",\"name\":\"a\"}",
                "{\"x\":" + "{\"a\":".repeat(20_000) + "1" + "}".repeat(20_000) + ",\"name\":\"a\"}",
                "{\"x\":" + "[".repeat(100_000) + ",\"name\":\"a\"}",
                // sizes
                "{\"about\":\"" + "x".repeat(1 shl 20) + "\"}",
                "{\"about\":\"" + "\\u00e9\\n".repeat(1 shl 16) + "\"}",
                "{\"about\":" + "x".repeat(1 shl 16) + "}",
                "{" + (0 until 10_000).joinToString(",") { "\"k$it\":$it" } + ",\"name\":\"a\"}",
                "{" + (0 until 1_000).joinToString(",") { "\"name\":\"v$it\"" } + "}",
                FULL_PROFILE,
                ESCAPED_PROFILE,
            )
        }
    }
}
