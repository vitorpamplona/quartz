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
package com.vitorpamplona.quartz.docs

import android.app.Application
import com.vitorpamplona.quartz.kinds.KindRegistry
import com.vitorpamplona.quartz.nip01Core.Nip01CoreKindModule
import com.vitorpamplona.quartz.nip10Notes.Nip10NotesKindModule
import com.vitorpamplona.quartz.nip18Reposts.Nip18RepostsKindModule
import com.vitorpamplona.quartz.nip25Reactions.Nip25ReactionsKindModule
import com.vitorpamplona.quartz.nip57Zaps.Nip57ZapsKindModule

/**
 * The lean install of quartz/CLIENT.md › Lean Android install and the agent skill's section of
 * the same name, compiled. DocSnippetsTest fails when the docs' block is not found here verbatim.
 */
@Suppress("unused")
private object LeanInstallSamples {
    class FeedApp : Application() {
        override fun onCreate() {
            super.onCreate()
            // Before the first event is parsed: the kinds this app reads, signs or stores.
            KindRegistry.install(
                Nip01CoreKindModule,
                Nip10NotesKindModule,
                Nip18RepostsKindModule,
                Nip25ReactionsKindModule,
                Nip57ZapsKindModule,
            )
        }
    }
}
