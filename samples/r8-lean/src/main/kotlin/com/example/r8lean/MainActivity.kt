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
package com.example.r8lean

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import com.vitorpamplona.quartz.kinds.KindRegistry
import com.vitorpamplona.quartz.nip01Core.Nip01CoreKindModule
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip18Reposts.Nip18RepostsKindModule
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip22Comments.Nip22CommentsKindModule
import com.vitorpamplona.quartz.nip25Reactions.Nip25ReactionsKindModule
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip57Zaps.Nip57ZapsKindModule
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip68Picture.Nip68PictureKindModule
import com.vitorpamplona.quartz.nip68Picture.PictureEvent

class LeanApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The lean install: only the kinds this app reads. lean-rules.pro tells R8 that the
        // registry's default install is off, so every other module is dropped.
        if (BuildConfig.LEAN) {
            KindRegistry.install(
                Nip01CoreKindModule,
                Nip18RepostsKindModule,
                Nip22CommentsKindModule,
                Nip25ReactionsKindModule,
                Nip57ZapsKindModule,
                Nip68PictureKindModule,
            )
        }
    }
}

/** A picture feed's worth of Quartz: pictures, comments, reactions, reposts, zaps and profiles, and a like. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extra = intent?.getStringExtra("json")
        val inputs = if (extra != null) listOf(extra) else Samples.ALL
        for (json in inputs) {
            val event = Event.fromJson(json)
            Log.i(TAG, "kind=${event.kind} class=${event.javaClass.name} verified=${event.verify()}")
            when (event) {
                is PictureEvent -> {
                    Log.i(TAG, "picture title=${event.title()} imetas=${event.imetaTags().map { it.url + " " + it.mimeType + " " + it.dimension }}")
                }

                is CommentEvent -> {
                    Log.i(TAG, "comment rootScopes=${event.rootScopes().map { it.joinToString() }} rootKinds=${event.rootKinds().size} roots=${event.rootEventIds()}")
                }

                is ReactionEvent -> {
                    Log.i(TAG, "reaction content=${event.content} to=${event.originalPost()}")
                }

                is RepostEvent -> {
                    Log.i(TAG, "repost of=${event.boostedEventId()} embedded=${event.containedPost()?.id}")
                }

                is ZapReceiptEvent -> {
                    Log.i(TAG, "zap amount=${event.amount} by=${event.zappedRequestAuthor()} post=${event.zappedPost()}")
                }

                is MetadataEvent -> {
                    val md = event.contactMetaData()
                    Log.i(TAG, "profile name=${md?.name} picture=${md?.picture} nip05=${md?.nip05}")
                }

                else -> {
                    Log.i(TAG, "plain event ${event.kind}")
                }
            }
        }

        // Like the picture, signed with a local key.
        val picture = Event.fromJson(Samples.PICTURE)
        val signer = NostrSignerSync()
        val like: ReactionEvent = signer.sign(ReactionEvent.like(EventHintBundle(picture)))
        Log.i(TAG, "signed like ${like.toJson()} verified=${like.verify()}")
    }

    companion object {
        const val TAG = "r8lean"
    }
}

object Samples {
    const val PK = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    const val SIG = "aa9c8e1ab8fd5cfb9b9e0d7bbd3d4c6db1fe8d5cfcf6be8d80fa1a5ed2d62e5d0ac2cbcb1dd0c46c8a7bdb6c6fb8d0d6b2f2f9f4a5e2f8c3a1c3b9e5e2f8d4c1"
    const val ID = "c8f0d6a2a0b1e4f5d9c7b3a1e2f4d6c8b0a9e7f5d3c1b2a4e6f8d0c2b4a6e8f0"

    const val PICTURE = """{"id":"$ID","pubkey":"$PK","created_at":1735000000,"kind":20,"tags":[["title","Sunset"],["imeta","url https://example.com/a.jpg","m image/jpeg","dim 1024x768","alt a sunset","x 0000000000000000000000000000000000000000000000000000000000000000"],["t","sunset"]],"content":"Look at this","sig":"$SIG"}"""
    const val COMMENT = """{"id":"$ID","pubkey":"$PK","created_at":1735000001,"kind":1111,"tags":[["E","$ID","wss://relay.example.com","$PK"],["K","20"],["P","$PK"],["e","$ID","wss://relay.example.com","$PK"],["k","20"],["p","$PK"]],"content":"Gorgeous!","sig":"$SIG"}"""
    const val REACTION = """{"id":"$ID","pubkey":"$PK","created_at":1735000002,"kind":7,"tags":[["e","$ID"],["p","$PK"],["k","20"]],"content":"+","sig":"$SIG"}"""
    const val REPOST = """{"id":"$ID","pubkey":"$PK","created_at":1735000003,"kind":6,"tags":[["e","$ID","wss://relay.example.com"],["p","$PK"]],"content":"","sig":"$SIG"}"""
    const val ZAP = """{"id":"$ID","pubkey":"$PK","created_at":1735000004,"kind":9735,"tags":[["p","$PK"],["e","$ID"],["bolt11","lnbc10u1p0"],["description","{\"kind\":9734,\"content\":\"\",\"tags\":[[\"p\",\"$PK\"]],\"pubkey\":\"$PK\",\"created_at\":1735000004,\"id\":\"$ID\",\"sig\":\"$SIG\"}"]],"content":"","sig":"$SIG"}"""
    const val PROFILE = """{"id":"$ID","pubkey":"$PK","created_at":1735000005,"kind":0,"tags":[],"content":"{\"name\":\"alice\",\"picture\":\"https://example.com/p.jpg\",\"nip05\":\"alice@example.com\"}","sig":"$SIG"}"""

    val ALL = listOf(PICTURE, COMMENT, REACTION, REPOST, ZAP, PROFILE)
}
