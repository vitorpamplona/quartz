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
package com.vitorpamplona.quartz.utils.concurrent

import com.vitorpamplona.quartz.utils.InternalQuartzApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.SendChannel

/**
 * The dispatcher for blocking I/O and long CPU work: Dispatchers.IO where threads can block (JVM,
 * Android, native), Dispatchers.Default on the web, which has one thread and no Dispatchers.IO.
 */
@InternalQuartzApi
expect val ioDispatcher: CoroutineDispatcher

/**
 * False on the web: its one thread must never block, so code that waits by blocking a thread
 * (backpressure from a non-suspending call) has to buffer instead.
 */
@InternalQuartzApi
expect val threadsCanBlock: Boolean

/**
 * Sends [element] from code that can't suspend: blocks the thread while the channel is full
 * where [threadsCanBlock], and elsewhere fails unless the channel has room, so give it an
 * unlimited buffer there.
 */
@InternalQuartzApi
expect fun <E> SendChannel<E>.sendBlocking(element: E)
