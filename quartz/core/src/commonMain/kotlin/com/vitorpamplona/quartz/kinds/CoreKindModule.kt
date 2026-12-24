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
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip39ExtIdentities.ExternalIdentitiesEvent
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip43RelayMembers.addMember.RelayAddMemberEvent
import com.vitorpamplona.quartz.nip43RelayMembers.inviteRequest.RelayInviteRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.joinRequest.RelayJoinRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.leaveRequest.RelayLeaveRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.list.RelayMembershipListEvent
import com.vitorpamplona.quartz.nip43RelayMembers.removeMember.RelayRemoveMemberEvent
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRoleEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectEvent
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

// NIP-43 dropped the invite request, whose class is deprecated; it still builds, as EventFactory did.
// The suppressions stay on these lines and the constructor call, so any other deprecated call in
// this file fails the build.
@Suppress("DEPRECATION")
private const val RELAY_INVITE_REQUEST_KIND = RelayInviteRequestEvent.KIND

/**
 * The kinds the protocol's machinery needs (deletions, gift wraps and seals, relay lists, auth, remote signing, vanish requests, the zap kinds `NostrSigner` names, NIP-43's membership kinds `quartz-relay` serves) and kind 0, the profile every app reads. Other app kinds, follow lists among them, are `quartz-nips`'. Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class CoreKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            AdvertisedRelayListEvent.KIND,
            DeletionRequestEvent.KIND,
            ExternalIdentitiesEvent.KIND,
            GiftWrapEvent.KIND,
            EphemeralGiftWrapEvent.KIND,
            HTTPAuthorizationEvent.KIND,
            ZapReceiptEvent.KIND,
            PrivateZapEvent.KIND,
            ZapRequestEvent.KIND,
            MetadataEvent.KIND,
            NostrConnectEvent.KIND,
            RelayAuthEvent.KIND,
            RequestToVanishEvent.KIND,
            SealEvent.KIND,
            RelayAddMemberEvent.KIND,
            RelayRemoveMemberEvent.KIND,
            RelayMembershipListEvent.KIND,
            RelayRoleEvent.KIND,
            RelayJoinRequestEvent.KIND,
            RELAY_INVITE_REQUEST_KIND,
            RelayLeaveRequestEvent.KIND,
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

            RelayAddMemberEvent.KIND -> {
                RelayAddMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayRemoveMemberEvent.KIND -> {
                RelayRemoveMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayMembershipListEvent.KIND -> {
                RelayMembershipListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayRoleEvent.KIND -> {
                RelayRoleEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayJoinRequestEvent.KIND -> {
                RelayJoinRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RELAY_INVITE_REQUEST_KIND -> {
                @Suppress("DEPRECATION")
                RelayInviteRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayLeaveRequestEvent.KIND -> {
                RelayLeaveRequestEvent(id, pubKey, createdAt, tags, content, sig)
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

                // kind 33534 -- a relay role's label is its name; the description explains it.
                is RelayRoleEvent -> {
                    tiers(event, event.label(), event.description(), null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName> get() = Names.MAP

    companion object {
        private object Names {
            val MAP: Map<Int, KindName> =
                mapOf(
                    AdvertisedRelayListEvent.KIND to KindName("Outbox Relays", "65"),
                    DeletionRequestEvent.KIND to KindName("Deletions", "09"),
                    GiftWrapEvent.KIND to KindName("GiftWraps", "59"),
                    EphemeralGiftWrapEvent.KIND to KindName("GiftWraps", "59"),
                    HTTPAuthorizationEvent.KIND to KindName("Http Auth", "98"),
                    ZapReceiptEvent.KIND to KindName("Zaps", "57"),
                    PrivateZapEvent.KIND to KindName("Private Zaps", "57"),
                    ZapRequestEvent.KIND to KindName("Zap Req", "57"),
                    MetadataEvent.KIND to KindName("Profile", "01"),
                    NostrConnectEvent.KIND to KindName("Nostr Connect", "46"),
                    RelayAuthEvent.KIND to KindName("Relay Auth", "42"),
                    RequestToVanishEvent.KIND to KindName("User Delete", "62"),
                    SealEvent.KIND to KindName("Seals", "59"),
                    ExternalIdentitiesEvent.KIND to KindName("External Identities", "39"),
                    RelayAddMemberEvent.KIND to KindName("Relay Add Member", "43"),
                    RelayRemoveMemberEvent.KIND to KindName("Relay Remove Member", "43"),
                    RelayMembershipListEvent.KIND to KindName("Relay Memberships", "43"),
                    RelayRoleEvent.KIND to KindName("Relay Role", "43"),
                    RelayJoinRequestEvent.KIND to KindName("Relay Join Request", "43"),
                    RELAY_INVITE_REQUEST_KIND to KindName("Relay Invite Request", "43"),
                    RelayLeaveRequestEvent.KIND to KindName("Relay Leave Request", "43"),
                )
        }
    }
}
