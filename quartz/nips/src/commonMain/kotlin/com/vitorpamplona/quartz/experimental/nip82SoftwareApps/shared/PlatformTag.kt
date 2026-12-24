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
package com.vitorpamplona.quartz.experimental.nip82SoftwareApps.shared

import com.vitorpamplona.quartz.nip82SoftwareApps.shared.Platform as Nip82Platform
import com.vitorpamplona.quartz.nip82SoftwareApps.shared.PlatformTag as Nip82PlatformTag

/** The old name of [Nip82Platform]. */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.shared.Platform instead. Removed in 3.0.0.",
    ReplaceWith("Platform", "com.vitorpamplona.quartz.nip82SoftwareApps.shared.Platform"),
)
object Platform {
    const val ANDROID_ARM64_V8A = Nip82Platform.ANDROID_ARM64_V8A
    const val ANDROID_ARMEABI_V7A = Nip82Platform.ANDROID_ARMEABI_V7A
    const val ANDROID_X86 = Nip82Platform.ANDROID_X86
    const val ANDROID_X86_64 = Nip82Platform.ANDROID_X86_64
    const val DARWIN_ARM64 = Nip82Platform.DARWIN_ARM64
    const val DARWIN_X86_64 = Nip82Platform.DARWIN_X86_64
    const val LINUX_AARCH64 = Nip82Platform.LINUX_AARCH64
    const val LINUX_X86_64 = Nip82Platform.LINUX_X86_64
    const val WINDOWS_AARCH64 = Nip82Platform.WINDOWS_AARCH64
    const val WINDOWS_X86_64 = Nip82Platform.WINDOWS_X86_64
    const val IOS_ARM64 = Nip82Platform.IOS_ARM64
    const val FREEBSD_X86_64 = Nip82Platform.FREEBSD_X86_64
    const val FREEBSD_AARCH64 = Nip82Platform.FREEBSD_AARCH64
    const val LINUX_ARMV7L = Nip82Platform.LINUX_ARMV7L
    const val LINUX_RISCV64 = Nip82Platform.LINUX_RISCV64
    const val WASM32 = Nip82Platform.WASM32
    const val WASM64 = Nip82Platform.WASM64
    const val WASI_WASM32 = Nip82Platform.WASI_WASM32
    const val WASI_WASM64 = Nip82Platform.WASI_WASM64
}

/** The old name of [Nip82PlatformTag], whose functions it calls. */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.shared.PlatformTag instead. Removed in 3.0.0.",
    ReplaceWith("PlatformTag", "com.vitorpamplona.quartz.nip82SoftwareApps.shared.PlatformTag"),
)
class PlatformTag {
    companion object {
        const val TAG_NAME = Nip82PlatformTag.TAG_NAME

        fun parse(tag: Array<String>): String? = Nip82PlatformTag.parse(tag)

        fun assemble(platform: String) = Nip82PlatformTag.assemble(platform)

        fun assemble(platforms: List<String>) = Nip82PlatformTag.assemble(platforms)
    }
}
