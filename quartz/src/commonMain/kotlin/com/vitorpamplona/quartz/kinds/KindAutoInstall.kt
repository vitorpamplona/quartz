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
package com.vitorpamplona.quartz.kinds

import kotlin.jvm.JvmStatic

/**
 * What [KindRegistry] installs before the app installs anything. Both answer `true`, so every
 * kind parses typed, as it always has.
 *
 * They are functions rather than constants so that a shrinker can be told otherwise. An Android
 * app that installs its own kinds (`KindRegistry.install(Nip68PictureKindModule, …)` at startup)
 * adds to its R8 rules
 *
 * ```
 * -assumevalues class com.vitorpamplona.quartz.kinds.KindAutoInstall {
 *     public static boolean installsAllKinds() return false;
 * }
 * ```
 *
 * and R8 folds the default install away: [AllKinds] becomes unreachable, and with it every
 * module the app did not name. ProGuard reads the same rule. Without a shrinker (debug builds,
 * the JVM, the other targets) the functions return `true` and everything is installed, which is
 * always correct: an app's own install of a module already installed changes nothing.
 *
 * [installsMachineryKinds] keeps [MachineryKinds], the kinds Quartz's own client, relay, signer
 * and store code tests events for by class, installed when [installsAllKinds] is assumed `false`.
 * Assume it `false` too only when the app installs the ones of those engines it runs.
 */
object KindAutoInstall {
    /** True: [KindRegistry] installs [AllKinds]. Assumed `false` by an app's shrinker rules to install only its own. */
    @JvmStatic
    fun installsAllKinds(): Boolean = true

    /** True: when [installsAllKinds] is `false`, [KindRegistry] still installs [MachineryKinds]. */
    @JvmStatic
    fun installsMachineryKinds(): Boolean = true
}
