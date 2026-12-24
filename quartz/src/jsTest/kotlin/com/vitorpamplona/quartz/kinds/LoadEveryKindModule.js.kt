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

import kotlin.js.EagerInitialization

/**
 * Loads every Quartz module's code before the tests run, so the registry sweeps here see every
 * module's kinds. On the web a module's code loads only once code that runs references it
 * (Kotlin/JS requires a module's file only from code that uses it), and its KindModule hook runs
 * when it loads. These tests reference few modules directly, and an app that parses a module's
 * kinds without using its classes is in the same place: see [KindRegistry].
 */
@OptIn(ExperimentalStdlibApi::class)
@Suppress("DEPRECATION")
@EagerInitialization
private val everyKindModuleLoaded =
    listOf(
        CoreKindModule::class,
        NipsKindModule::class,
        MarmotKindModule::class,
        OpenAgentsKindModule::class,
        CashuKindModule::class,
        ConcordKindModule::class,
        BuzzKindModule::class,
        ContextVmKindModule::class,
        SignerKindModule::class,
        CommunityKindModule::class,
        ExperimentalKindModule::class,
    )
