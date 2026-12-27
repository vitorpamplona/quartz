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
package com.vitorpamplona.quartz.nip11RelayInfo

import androidx.compose.runtime.Stable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Stable
@Serializable
data class Nip11RelayInformation(
    val id: String? = null,
    val name: String? = null,
    val description: String? = null,
    val banner: String? = null,
    val icon: String? = null,
    val pubkey: HexKey? = null,
    val self: HexKey? = null,
    val contact: String? = null,
    @Serializable(with = FlexibleIntListSerializer::class)
    val supported_nips: List<String>? = null,
    val supported_nip_extensions: List<String>? = null,
    val software: String? = null,
    val version: String? = null,
    val limitation: RelayInformationLimitation? = null,
    val relay_countries: List<String>? = null,
    val language_tags: List<String>? = null,
    val tags: List<String>? = null,
    val posting_policy: String? = null,
    val privacy_policy: String? = null,
    val terms_of_service: String? = null,
    val payments_url: String? = null,
    val retention: List<RelayInformationRetentionData>? = null,
    val fees: RelayInformationFees? = null,
    val nip50: List<String>? = null,
    val supported_grasps: List<String>? = null,
    val nip29: Nip29Support? = null,
    /**
     * Non-NIP capabilities a relay names (block/buzz's `buzz-admin-adds`, `buzz-live-mentions`,
     * `nip-sl`, …). Unlike [supported_nips] these are free-form strings.
     */
    val supported_extensions: List<String>? = null,
    /** block/buzz NIP-LM descriptor, kept raw: `buzz.lmLiveMentions.LiveMentionsDescriptor` reads it. */
    val live_mentions: JsonElement? = null,
    /** block/buzz NIP-SL descriptor, kept raw: `buzz.slSendLater.SendLaterDescriptor` reads it. */
    val send_later: JsonElement? = null,
) {
    /** The constructor this data class had before [supported_extensions], [live_mentions] and [send_later], kept so a caller compiled against it still links. */
    @Deprecated("Use the primary constructor. Removed in 3.0.0.", level = DeprecationLevel.HIDDEN)
    constructor(
        id: String? = null,
        name: String? = null,
        description: String? = null,
        banner: String? = null,
        icon: String? = null,
        pubkey: HexKey? = null,
        self: HexKey? = null,
        contact: String? = null,
        supported_nips: List<String>? = null,
        supported_nip_extensions: List<String>? = null,
        software: String? = null,
        version: String? = null,
        limitation: RelayInformationLimitation? = null,
        relay_countries: List<String>? = null,
        language_tags: List<String>? = null,
        tags: List<String>? = null,
        posting_policy: String? = null,
        privacy_policy: String? = null,
        terms_of_service: String? = null,
        payments_url: String? = null,
        retention: List<RelayInformationRetentionData>? = null,
        fees: RelayInformationFees? = null,
        nip50: List<String>? = null,
        supported_grasps: List<String>? = null,
        nip29: Nip29Support? = null,
    ) : this(id, name, description, banner, icon, pubkey, self, contact, supported_nips, supported_nip_extensions, software, version, limitation, relay_countries, language_tags, tags, posting_policy, privacy_policy, terms_of_service, payments_url, retention, fees, nip50, supported_grasps, nip29, null, null, null)

    /** The `copy` this data class had before [supported_extensions], [live_mentions] and [send_later], kept so a caller compiled against it still links. */
    @Deprecated("Use copy with the extension fields. Removed in 3.0.0.", level = DeprecationLevel.HIDDEN)
    fun copy(
        id: String? = this.id,
        name: String? = this.name,
        description: String? = this.description,
        banner: String? = this.banner,
        icon: String? = this.icon,
        pubkey: HexKey? = this.pubkey,
        self: HexKey? = this.self,
        contact: String? = this.contact,
        supported_nips: List<String>? = this.supported_nips,
        supported_nip_extensions: List<String>? = this.supported_nip_extensions,
        software: String? = this.software,
        version: String? = this.version,
        limitation: RelayInformationLimitation? = this.limitation,
        relay_countries: List<String>? = this.relay_countries,
        language_tags: List<String>? = this.language_tags,
        tags: List<String>? = this.tags,
        posting_policy: String? = this.posting_policy,
        privacy_policy: String? = this.privacy_policy,
        terms_of_service: String? = this.terms_of_service,
        payments_url: String? = this.payments_url,
        retention: List<RelayInformationRetentionData>? = this.retention,
        fees: RelayInformationFees? = this.fees,
        nip50: List<String>? = this.nip50,
        supported_grasps: List<String>? = this.supported_grasps,
        nip29: Nip29Support? = this.nip29,
    ): Nip11RelayInformation = Nip11RelayInformation(id, name, description, banner, icon, pubkey, self, contact, supported_nips, supported_nip_extensions, software, version, limitation, relay_countries, language_tags, tags, posting_policy, privacy_policy, terms_of_service, payments_url, retention, fees, nip50, supported_grasps, nip29, supported_extensions, live_mentions, send_later)

    /** Whether the relay lists [extension] in [supported_extensions]. */
    fun supportsExtension(extension: String): Boolean = supported_extensions?.contains(extension) == true

    /**
     * Serializes this document to JSON for serving at the relay's root over the
     * NIP-11 [CONTENT_TYPE]. Null fields are omitted.
     */
    fun toJson(): String = JsonMapper.toJson(this)

    companion object {
        /** The `Content-Type` (and `Accept`) media type a relay serves its NIP-11 document with. */
        const val CONTENT_TYPE = "application/nostr+json"

        fun fromJson(json: String): Nip11RelayInformation = JsonMapper.fromJson<Nip11RelayInformation>(json)
    }

    /**
     * NIP-29 relay capability advertisement. A relay that supports the subgroup
     * hierarchy sets `nip29: { "subgroups": true }` in its NIP-11 document so
     * clients know they can offer parent/child grouping for this relay's groups.
     */
    @Stable
    @Serializable
    data class Nip29Support(
        val subgroups: Boolean? = null,
    )

    @Stable
    @Serializable
    data class RelayInformationFee(
        // Long: an Int of msats tops out at ~2.1M sats, and a number past it failed the whole
        // document, not just this field.
        val amount: Long? = null,
        val unit: String? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val period: Int? = null,
        val kinds: List<Int>? = null,
    )

    @Stable
    @Serializable
    data class RelayInformationFees(
        val admission: List<RelayInformationFee>? = null,
        val subscription: List<RelayInformationFee>? = null,
        val publication: List<RelayInformationFee>? = null,
    )

    /** A number no `Int` holds is read as the nearest one that does (see [FlexibleIntSerializer]). */
    @Stable
    @Serializable
    data class RelayInformationLimitation(
        @Serializable(with = FlexibleIntSerializer::class)
        val max_message_length: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val max_subscriptions: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val max_filters: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val max_limit: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val default_limit: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val max_subid_length: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val min_prefix: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val max_event_tags: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val max_content_length: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val min_pow_difficulty: Int? = null,
        val auth_required: Boolean? = null,
        val payment_required: Boolean? = null,
        val restricted_writes: Boolean? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val created_at_lower_limit: Int? = null,
        @Serializable(with = FlexibleIntSerializer::class)
        val created_at_upper_limit: Int? = null,
    )

    /**
     * A NIP-11 `retention` entry. On the wire `kinds` mixes plain kinds and `[from, to]`
     * ranges; [kinds] holds the plain ones and [kindRanges] the ranges (see
     * [RetentionDataSerializer]).
     */
    @Stable
    @Serializable(with = RetentionDataSerializer::class)
    data class RelayInformationRetentionData(
        val kinds: ArrayList<Int>? = null,
        val time: Int? = null,
        val count: Int? = null,
        val kindRanges: List<IntRange>? = null,
    )
}
