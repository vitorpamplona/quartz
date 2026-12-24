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
package com.vitorpamplona.quartz.nip51Lists

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.hints.SubjectReferences
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip51Lists.appCurationSet.AppCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.articleCurationSet.ArticleCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.OldBookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkSet.BookmarkSetEvent
import com.vitorpamplona.quartz.nip51Lists.favoriteAlgoFeedsList.FavoriteAlgoFeedsListEvent
import com.vitorpamplona.quartz.nip51Lists.favoriteFollowSetsList.FavoriteFollowSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.geohashList.GeohashListEvent
import com.vitorpamplona.quartz.nip51Lists.gitAuthorList.GitAuthorListEvent
import com.vitorpamplona.quartz.nip51Lists.gitRepositoryList.GitRepositoryListEvent
import com.vitorpamplona.quartz.nip51Lists.goodWikiAuthorList.GoodWikiAuthorListEvent
import com.vitorpamplona.quartz.nip51Lists.goodWikiRelayList.GoodWikiRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.interestList.InterestListEvent
import com.vitorpamplona.quartz.nip51Lists.interestSet.InterestSetEvent
import com.vitorpamplona.quartz.nip51Lists.kindMuteSet.KindMuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.mediaFollowList.MediaFollowListEvent
import com.vitorpamplona.quartz.nip51Lists.mediaStarterPack.MediaStarterPackEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.pictureCurationSet.PictureCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BlockedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BroadcastRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.FavoriteRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.IndexerRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.ProxyRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.TrustedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relaySets.RelaySetEvent
import com.vitorpamplona.quartz.nip51Lists.releaseArtifactSet.ReleaseArtifactSetEvent
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.videoCurationSet.VideoCurationSetEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip51Lists` for `KindRegistry`:
 * `AppCurationSetEvent` (30267), `ArticleCurationSetEvent` (30004), `BlockedRelayListEvent`
 * (10006), `BroadcastRelayListEvent` (10088), `BookmarkListEvent` (10003), `OldBookmarkListEvent`
 * (30001), `FavoriteRelayListEvent` (10012), `StarterPackEvent` (39089), `GeohashListEvent`
 * (10081), `GitAuthorListEvent` (10017), `GitRepositoryListEvent` (10018),
 * `GoodWikiAuthorListEvent` (10101), `GoodWikiRelayListEvent` (10102),
 * `FavoriteAlgoFeedsListEvent` (10090), `FavoriteFollowSetsListEvent` (10021),
 * `SubscribedMuteSetsListEvent` (10026), `InterestListEvent` (10015), `IndexerRelayListEvent`
 * (10086), `InterestSetEvent` (30015), `KindMuteSetEvent` (30007), `MuteSetEvent` (30029),
 * `BookmarkSetEvent` (30003), `MediaFollowListEvent` (10020), `MediaStarterPackEvent` (39092),
 * `MuteListEvent` (10000), `FollowSetEvent` (30000), `PictureCurationSetEvent` (30006),
 * `PinListEvent` (10001), `ProxyRelayListEvent` (10087), `ReleaseArtifactSetEvent` (30063),
 * `RelaySetEvent` (30002), `SimpleGroupListEvent` (10009), `TrustedRelayListEvent` (10089),
 * `VideoCurationSetEvent` (30005).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip51ListsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(AppCurationSetEvent.KIND, ArticleCurationSetEvent.KIND, BlockedRelayListEvent.KIND, BroadcastRelayListEvent.KIND, BookmarkListEvent.KIND, OldBookmarkListEvent.KIND, FavoriteRelayListEvent.KIND, StarterPackEvent.KIND, GeohashListEvent.KIND, GitAuthorListEvent.KIND, GitRepositoryListEvent.KIND, GoodWikiAuthorListEvent.KIND, GoodWikiRelayListEvent.KIND, FavoriteAlgoFeedsListEvent.KIND, FavoriteFollowSetsListEvent.KIND, SubscribedMuteSetsListEvent.KIND, InterestListEvent.KIND, IndexerRelayListEvent.KIND, InterestSetEvent.KIND, KindMuteSetEvent.KIND, MuteSetEvent.KIND, BookmarkSetEvent.KIND, MediaFollowListEvent.KIND, MediaStarterPackEvent.KIND, MuteListEvent.KIND, FollowSetEvent.KIND, PictureCurationSetEvent.KIND, PinListEvent.KIND, ProxyRelayListEvent.KIND, ReleaseArtifactSetEvent.KIND, RelaySetEvent.KIND, SimpleGroupListEvent.KIND, TrustedRelayListEvent.KIND, VideoCurationSetEvent.KIND)

    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            AppCurationSetEvent.KIND -> {
                AppCurationSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ArticleCurationSetEvent.KIND -> {
                ArticleCurationSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BlockedRelayListEvent.KIND -> {
                BlockedRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BroadcastRelayListEvent.KIND -> {
                BroadcastRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BookmarkListEvent.KIND -> {
                BookmarkListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            OldBookmarkListEvent.KIND -> {
                OldBookmarkListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FavoriteRelayListEvent.KIND -> {
                FavoriteRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StarterPackEvent.KIND -> {
                StarterPackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeohashListEvent.KIND -> {
                GeohashListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitAuthorListEvent.KIND -> {
                GitAuthorListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitRepositoryListEvent.KIND -> {
                GitRepositoryListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GoodWikiAuthorListEvent.KIND -> {
                GoodWikiAuthorListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GoodWikiRelayListEvent.KIND -> {
                GoodWikiRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FavoriteAlgoFeedsListEvent.KIND -> {
                FavoriteAlgoFeedsListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FavoriteFollowSetsListEvent.KIND -> {
                FavoriteFollowSetsListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SubscribedMuteSetsListEvent.KIND -> {
                SubscribedMuteSetsListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            InterestListEvent.KIND -> {
                InterestListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            IndexerRelayListEvent.KIND -> {
                IndexerRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            InterestSetEvent.KIND -> {
                InterestSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            KindMuteSetEvent.KIND -> {
                KindMuteSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MuteSetEvent.KIND -> {
                MuteSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BookmarkSetEvent.KIND -> {
                BookmarkSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MediaFollowListEvent.KIND -> {
                MediaFollowListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MediaStarterPackEvent.KIND -> {
                MediaStarterPackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MuteListEvent.KIND -> {
                MuteListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FollowSetEvent.KIND -> {
                FollowSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PictureCurationSetEvent.KIND -> {
                PictureCurationSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PinListEvent.KIND -> {
                PinListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProxyRelayListEvent.KIND -> {
                ProxyRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ReleaseArtifactSetEvent.KIND -> {
                ReleaseArtifactSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelaySetEvent.KIND -> {
                RelaySetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SimpleGroupListEvent.KIND -> {
                SimpleGroupListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TrustedRelayListEvent.KIND -> {
                TrustedRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VideoCurationSetEvent.KIND -> {
                VideoCurationSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is InterestSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                // kind 30029 -- a mute set's `t` tags are hashtags to MUTE, not its topics, so they skip
                // the hashtag role: a spam list must not be found by searching for the spam it lists.
                is MuteSetEvent -> {
                    markerTaggedTiers(listOf(event.title()), listOf(event.description()), null)
                }

                is StarterPackEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is MediaStarterPackEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is PictureCurationSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is ArticleCurationSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is VideoCurationSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                // kind 30063 -- the body is a NIP-82 release's notes, and nothing for a
                // NIP-51 set (its content may be encrypted private items); the event
                // owns that guard, so both search paths apply the same one.
                is ReleaseArtifactSetEvent -> {
                    tiers(event, event.title(), event.description(), event.searchableReleaseNotes())
                }

                is AppCurationSetEvent -> {
                    tiers(event, event.titleOrName(), event.description(), null)
                }

                is RelaySetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is BookmarkSetEvent -> {
                    tiers(event, event.titleOrName(), event.description(), null)
                }

                is FollowSetEvent -> {
                    tiers(event, event.titleOrName(), event.description(), null)
                }

                is BookmarkListEvent -> {
                    tiers(event, event.titleOrName(), null, null)
                }

                is OldBookmarkListEvent -> {
                    tiers(event, event.title(), null, null)
                }

                else -> {
                    null
                }
            }
        }

    override val subjectKinds: IntArray get() = intArrayOf(FollowSetEvent.KIND, StarterPackEvent.KIND, MediaStarterPackEvent.KIND)

    override fun subjects(event: Event): SubjectReferences? =
        with(SubjectReferences) {
            when (event.kind) {
                FollowSetEvent.KIND, StarterPackEvent.KIND, MediaStarterPackEvent.KIND -> {
                    SubjectReferences(pubKeys = event.tags.mapNotNull { canonicalKey(PTag.parseKey(it)) })
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                BlockedRelayListEvent.KIND to KindName("Blocked Relays", "51"),
                BroadcastRelayListEvent.KIND to KindName("Broadcast Relays", "51"),
                BookmarkListEvent.KIND to KindName("Bookmark List", "51"),
                OldBookmarkListEvent.KIND to KindName("Old Bookmark List", "51"),
                FavoriteRelayListEvent.KIND to KindName("Favorite Relays", "51"),
                StarterPackEvent.KIND to KindName("Follow Packs", "51"),
                GeohashListEvent.KIND to KindName("Geohash Follows", "51"),
                InterestListEvent.KIND to KindName("Hashtag Follows", "51"),
                IndexerRelayListEvent.KIND to KindName("Index Relay List", "51"),
                BookmarkSetEvent.KIND to KindName("Named Bookmarks", "51"),
                MuteListEvent.KIND to KindName("Mute List", "51"),
                FollowSetEvent.KIND to KindName("People Lists", "51"),
                PinListEvent.KIND to KindName("Pins", "51"),
                ProxyRelayListEvent.KIND to KindName("Proxy Relays", "51"),
                RelaySetEvent.KIND to KindName("Relay Set", "51"),
                TrustedRelayListEvent.KIND to KindName("Trusted Relays", "51"),
                SimpleGroupListEvent.KIND to KindName("Group List", "51"),
                GitAuthorListEvent.KIND to KindName("Git Authors", "51"),
                GitRepositoryListEvent.KIND to KindName("Git Repos", "51"),
                MediaFollowListEvent.KIND to KindName("Media Follows", "51"),
                FavoriteAlgoFeedsListEvent.KIND to KindName("Favorite Feeds", "51"),
                FavoriteFollowSetsListEvent.KIND to KindName("Favorite Follow Sets", "51"),
                SubscribedMuteSetsListEvent.KIND to KindName("Subscribed Mute Sets", "51"),
                GoodWikiAuthorListEvent.KIND to KindName("Wiki Authors", "51"),
                GoodWikiRelayListEvent.KIND to KindName("Wiki Relays", "51"),
                ArticleCurationSetEvent.KIND to KindName("Article Sets", "51"),
                VideoCurationSetEvent.KIND to KindName("Video Sets", "51"),
                PictureCurationSetEvent.KIND to KindName("Picture Sets", "51"),
                KindMuteSetEvent.KIND to KindName("Kind Mute Sets", "51"),
                MuteSetEvent.KIND to KindName("Mute Sets", "51"),
                InterestSetEvent.KIND to KindName("Interest Sets", "51"),
                ReleaseArtifactSetEvent.KIND to KindName("Release Artifacts", "51"),
                AppCurationSetEvent.KIND to KindName("App Sets", "51"),
                MediaStarterPackEvent.KIND to KindName("Media Starter Pack", "51"),
            )
}
