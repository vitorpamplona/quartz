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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip39ExtIdentities.ExternalIdentitiesEvent
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcInfoEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcNotificationEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcRequestEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip62RequestToVanish.RequestToVanishEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent

/**
 * The kinds of the protocol's own kinds: profiles, follow lists, deletions, gift wraps, relay lists, auth, zap requests and the rest `quartz-core` holds. Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class CoreKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            AdvertisedRelayListEvent.KIND,
            ContactListEvent.KIND,
            DeletionRequestEvent.KIND,
            ExternalIdentitiesEvent.KIND,
            GiftWrapEvent.KIND,
            EphemeralGiftWrapEvent.KIND,
            HTTPAuthorizationEvent.KIND,
            ZapReceiptEvent.KIND,
            NwcRequestEvent.KIND,
            NwcResponseEvent.KIND,
            NwcInfoEvent.KIND,
            NwcNotificationEvent.KIND,
            NwcNotificationEvent.LEGACY_KIND,
            PrivateZapEvent.KIND,
            ZapRequestEvent.KIND,
            MetadataEvent.KIND,
            NostrConnectEvent.KIND,
            RelayAuthEvent.KIND,
            RequestToVanishEvent.KIND,
            SealEvent.KIND,
        )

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
            AdvertisedRelayListEvent.KIND -> {
                AdvertisedRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ContactListEvent.KIND -> {
                ContactListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DeletionRequestEvent.KIND -> {
                DeletionRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExternalIdentitiesEvent.KIND -> {
                ExternalIdentitiesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GiftWrapEvent.KIND -> {
                GiftWrapEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EphemeralGiftWrapEvent.KIND -> {
                EphemeralGiftWrapEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HTTPAuthorizationEvent.KIND -> {
                HTTPAuthorizationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ZapReceiptEvent.KIND -> {
                ZapReceiptEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcRequestEvent.KIND -> {
                NwcRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcResponseEvent.KIND -> {
                NwcResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcInfoEvent.KIND -> {
                NwcInfoEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcNotificationEvent.KIND -> {
                NwcNotificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcNotificationEvent.LEGACY_KIND -> {
                NwcNotificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PrivateZapEvent.KIND -> {
                PrivateZapEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ZapRequestEvent.KIND -> {
                ZapRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MetadataEvent.KIND -> {
                MetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NostrConnectEvent.KIND -> {
                NostrConnectEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayAuthEvent.KIND -> {
                RelayAuthEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RequestToVanishEvent.KIND -> {
                RequestToVanishEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SealEvent.KIND -> {
                SealEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    // The fields each searchable class splits into for NIP-50 search: what SearchFieldExtractor
    // used to hold for every kind. Keep a branch in step with its class's indexableContent().
    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 0 -> the profile fields, each in its own role.
                is MetadataEvent -> {
                    val md = event.contactMetaData()
                    if (md == null) {
                        IndexableFields.Profile()
                    } else {
                        IndexableFields.Profile(
                            name = clean(md.name),
                            displayName = clean(md.displayName),
                            about = clean(md.about),
                            nip05 = clean(md.nip05),
                            lud16 = clean(md.lud16),
                            website = clean(md.website),
                        )
                    }
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName> get() = NAMES

    companion object {
        private val NAMES: Map<Int, KindName> by lazy {
            mapOf(
                AdvertisedRelayListEvent.KIND to KindName("Outbox Relays", "65"),
                ContactListEvent.KIND to KindName("Follow List", "02"),
                DeletionRequestEvent.KIND to KindName("Deletions", "09"),
                GiftWrapEvent.KIND to KindName("GiftWraps", "59"),
                EphemeralGiftWrapEvent.KIND to KindName("GiftWraps", "59"),
                HTTPAuthorizationEvent.KIND to KindName("Http Auth", "98"),
                ZapReceiptEvent.KIND to KindName("Zaps", "57"),
                NwcRequestEvent.KIND to KindName("NWC Request", "47"),
                NwcResponseEvent.KIND to KindName("NWC Response", "47"),
                PrivateZapEvent.KIND to KindName("Private Zaps", "57"),
                ZapRequestEvent.KIND to KindName("Zap Req", "57"),
                MetadataEvent.KIND to KindName("Profile", "01"),
                NostrConnectEvent.KIND to KindName("Nostr Connect", "46"),
                RelayAuthEvent.KIND to KindName("Relay Auth", "42"),
                RequestToVanishEvent.KIND to KindName("User Delete", "62"),
                SealEvent.KIND to KindName("Seals", "59"),
                ExternalIdentitiesEvent.KIND to KindName("External Identities", "39"),
                NwcInfoEvent.KIND to KindName("NWC Info", "47"),
                NwcNotificationEvent.KIND to KindName("NWC Notification", "47"),
                NwcNotificationEvent.LEGACY_KIND to KindName("NWC Notification (legacy NIP-04)", "47"),
            )
        }
    }
}
