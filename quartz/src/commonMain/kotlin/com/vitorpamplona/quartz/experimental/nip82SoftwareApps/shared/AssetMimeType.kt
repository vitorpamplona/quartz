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

/**
 * NIP-82 Appendix C: the MIME types an asset's `m` tag can have, the primary source of truth for
 * its runtime. Generic archives (zip, gzip) and packages with dependencies (deb, rpm) are not
 * supported by the spec.
 */
object AssetMimeType {
    const val ANDROID_APK = "application/vnd.android.package-archive"
    const val IOS_IPA = "application/vnd.apple.ipa"
    const val MACOS_DMG = "application/x-apple-diskimage"
    const val MACOS_PKG = "application/vnd.apple.installer+xml"
    const val WINDOWS_MSI = "application/x-msi"
    const val LINUX_APPIMAGE = "application/vnd.appimage"
    const val LINUX_FLATPAK = "application/vnd.flatpak"
    const val OCI_IMAGE = "application/vnd.oci.image.manifest.v1+json"
    const val LINUX_ELF = "application/x-executable"
    const val MACOS_MACH_O = "application/x-mach-binary"
    const val WINDOWS_PE = "application/vnd.microsoft.portable-executable"
    const val VSCODE_VSIX = "application/vsix"
    const val CHROME_CRX = "application/x-chrome-extension"
    const val FIREFOX_XPI = "application/x-xpinstall"
    const val WASM = "application/wasm"
    const val WEB_BUNDLE = "application/webbundle"

    /** Every type of the table, in its order. */
    val ALL =
        setOf(
            ANDROID_APK,
            IOS_IPA,
            MACOS_DMG,
            MACOS_PKG,
            WINDOWS_MSI,
            LINUX_APPIMAGE,
            LINUX_FLATPAK,
            OCI_IMAGE,
            LINUX_ELF,
            MACOS_MACH_O,
            WINDOWS_PE,
            VSCODE_VSIX,
            CHROME_CRX,
            FIREFOX_XPI,
            WASM,
            WEB_BUNDLE,
        )
}
