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
package com.vitorpamplona.quartz.nip01Core.signers

import kotlin.jvm.JvmStatic

/**
 * Whether [NostrSignerSync.sign] turns an unsigned private zap request (a kind 9734 with an empty
 * `anon` tag) into a private zap, as it always has: always `true` here.
 *
 * That branch keeps NIP-04, the shared-key cache and the private-zap builder in every app that
 * signs anything, because `sign` is the one entry for every kind and R8 can't prove that no call
 * passes a 9734 (the branch itself calls `sign` again, for the kind-9733 copy it encrypts, so even
 * an app that signs one constant kind keeps it). An app that never signs a private zap through
 * `sign` can let R8 drop it by assuming this `false` in its rules:
 *
 * ```
 * -assumevalues class com.vitorpamplona.quartz.nip01Core.signers.PrivateZapAutoSign {
 *     public static boolean signsPrivateZaps() return false;
 * }
 * ```
 *
 * `sign` then refuses an unsigned private zap with [SignerExceptions.UnsupportedMethodException]
 * (it never signs one in the clear), and the app signs private zaps with
 * [NostrSignerSync.signPrivateZapRequest]. Without R8 (debug builds, the JVM without ProGuard)
 * this returns `true` and nothing changes.
 */
object PrivateZapAutoSign {
    @JvmStatic
    fun signsPrivateZaps(): Boolean = true
}
