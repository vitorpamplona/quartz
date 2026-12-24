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

import com.vitorpamplona.quartz.cyberspace.CyberspaceBagEvent
import com.vitorpamplona.quartz.cyberspace.deck0003Sno.SnoAvatarEvent
import com.vitorpamplona.quartz.cyberspace.deck0003Sno.SnoObjectEvent
import com.vitorpamplona.quartz.cyberspace.deck0003Sno.SnoShardEvent
import com.vitorpamplona.quartz.drss.eventList.DrssEventListEvent
import com.vitorpamplona.quartz.drss.eventList.UnrecognizedKind30102Event
import com.vitorpamplona.quartz.drss.feedList.DrssFeedListEvent
import com.vitorpamplona.quartz.drss.feedList.UnrecognizedKind30100Event
import com.vitorpamplona.quartz.drss.listFolder.DrssListFolderEvent
import com.vitorpamplona.quartz.drss.listFolder.UnrecognizedKind30101Event
import com.vitorpamplona.quartz.drss.listenProgress.DrssListenProgressAppDataEvent
import com.vitorpamplona.quartz.drss.listenProgress.DrssListenProgressEvent
import com.vitorpamplona.quartz.drss.provenance.DrssProvenanceEvent
import com.vitorpamplona.quartz.drss.provenance.DrssProvenanceFolderEvent
import com.vitorpamplona.quartz.drss.provenance.UnrecognizedKind30104Event
import com.vitorpamplona.quartz.drss.provenance.UnrecognizedKind31985Event
import com.vitorpamplona.quartz.drss.readWriteLists.DrssReadWriteListsEvent
import com.vitorpamplona.quartz.drss.show.DrssShowEvent
import com.vitorpamplona.quartz.llamagarden.modelRequest.ModelRequestEvent
import com.vitorpamplona.quartz.llamagarden.modelRequest.UnrecognizedKind30103Event
import com.vitorpamplona.quartz.llamagarden.release.ClientReleaseEvent
import com.vitorpamplona.quartz.llamagarden.seederRequest.SeederRequestEvent
import com.vitorpamplona.quartz.llamagarden.torrent.ModelTorrentEvent
import com.vitorpamplona.quartz.llamagarden.torrent.UnrecognizedKind30099Event
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.Podcasting20EpisodeEvent
import com.vitorpamplona.quartz.nipXXPodcasting20.episode.UnrecognizedKind30054Event
import com.vitorpamplona.quartz.nipXXPodcasting20.trailer.Podcasting20TrailerEvent
import com.vitorpamplona.quartz.openfumes.chargeReport.ChargingPriceReportEvent
import com.vitorpamplona.quartz.openfumes.claim.FuelPledgeClaimEvent
import com.vitorpamplona.quartz.openfumes.move.FuelKeyMoveEvent
import com.vitorpamplona.quartz.openfumes.pledge.FuelPledgeEvent
import com.vitorpamplona.quartz.openfumes.points.FuelPointsAwardEvent
import com.vitorpamplona.quartz.openfumes.priceReport.FuelPriceReportEvent
import com.vitorpamplona.quartz.openfumes.stationName.FuelStationNameEvent
import com.vitorpamplona.quartz.openfumes.stationPrice.FuelStationPriceEvent
import com.vitorpamplona.quartz.routstr.node.RoutstrNodeEvent

/**
 * The kinds of one-app protocols: drss.io, llama.garden, OpenFumes, Routstr, Cyberspace, Podcasting 2.0. Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class CommunityKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            DrssFeedListEvent.KIND,
            DrssListFolderEvent.KIND,
            DrssEventListEvent.KIND,
            DrssProvenanceFolderEvent.KIND,
            DrssProvenanceEvent.KIND,
            DrssShowEvent.KIND,
            ModelTorrentEvent.KIND,
            ModelRequestEvent.KIND,
            CyberspaceBagEvent.KIND,
            SnoObjectEvent.KIND,
            SnoAvatarEvent.KIND,
            SnoShardEvent.KIND,
            FuelPriceReportEvent.KIND,
            FuelPointsAwardEvent.KIND,
            FuelPledgeEvent.KIND,
            FuelPledgeClaimEvent.KIND,
            FuelStationNameEvent.KIND,
            FuelKeyMoveEvent.KIND,
            ChargingPriceReportEvent.KIND,
            FuelStationPriceEvent.KIND,
            Podcasting20EpisodeEvent.KIND,
            Podcasting20TrailerEvent.KIND,
            RoutstrNodeEvent.KIND,
        )

    override val claims: IntArray =
        intArrayOf(
            AppSpecificDataEvent.KIND,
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
            DrssFeedListEvent.KIND -> {
                when {
                    DrssFeedListEvent.isFeedList(tags, content) -> DrssFeedListEvent(id, pubKey, createdAt, tags, content, sig)
                    ClientReleaseEvent.isClientRelease(tags) -> ClientReleaseEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> UnrecognizedKind30100Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssListFolderEvent.KIND -> {
                if (DrssListFolderEvent.isListFolder(tags)) {
                    DrssListFolderEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30101Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssEventListEvent.KIND -> {
                when {
                    DrssEventListEvent.isEventList(tags) -> DrssEventListEvent(id, pubKey, createdAt, tags, content, sig)
                    SeederRequestEvent.isSeederRequest(tags) -> SeederRequestEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> UnrecognizedKind30102Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssProvenanceFolderEvent.KIND -> {
                if (DrssProvenanceFolderEvent.isProvenanceFolder(tags)) {
                    DrssProvenanceFolderEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30104Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssProvenanceEvent.KIND -> {
                if (DrssProvenanceEvent.isProvenance(tags)) {
                    DrssProvenanceEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind31985Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            DrssShowEvent.KIND -> {
                DrssShowEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ModelTorrentEvent.KIND -> {
                if (ModelTorrentEvent.isModelTorrent(tags)) {
                    ModelTorrentEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30099Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            ModelRequestEvent.KIND -> {
                if (ModelRequestEvent.isModelRequest(tags)) {
                    ModelRequestEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30103Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            CyberspaceBagEvent.KIND -> {
                CyberspaceBagEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SnoObjectEvent.KIND -> {
                SnoObjectEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SnoAvatarEvent.KIND -> {
                SnoAvatarEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SnoShardEvent.KIND -> {
                SnoShardEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelPriceReportEvent.KIND -> {
                FuelPriceReportEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelPointsAwardEvent.KIND -> {
                FuelPointsAwardEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelPledgeEvent.KIND -> {
                FuelPledgeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelPledgeClaimEvent.KIND -> {
                FuelPledgeClaimEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelStationNameEvent.KIND -> {
                FuelStationNameEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelKeyMoveEvent.KIND -> {
                FuelKeyMoveEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChargingPriceReportEvent.KIND -> {
                ChargingPriceReportEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FuelStationPriceEvent.KIND -> {
                FuelStationPriceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            Podcasting20EpisodeEvent.KIND -> {
                when {
                    Podcasting20EpisodeEvent.isPodcastEpisode(tags) -> Podcasting20EpisodeEvent(id, pubKey, createdAt, tags, content, sig)
                    DrssListenProgressEvent.isListenProgress(tags) -> DrssListenProgressEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> UnrecognizedKind30054Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            Podcasting20TrailerEvent.KIND -> {
                Podcasting20TrailerEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RoutstrNodeEvent.KIND -> {
                RoutstrNodeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun claim(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            AppSpecificDataEvent.KIND -> {
                when {
                    DrssListenProgressAppDataEvent.isListenProgress(tags) -> DrssListenProgressAppDataEvent(id, pubKey, createdAt, tags, content, sig)
                    DrssReadWriteListsEvent.isReadWriteLists(tags) -> DrssReadWriteListsEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> null
                }
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            Podcasting20EpisodeEvent.KIND -> Podcasting20EpisodeEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            ModelTorrentEvent.KIND -> ModelTorrentEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            ModelRequestEvent.KIND -> ModelRequestEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            DrssFeedListEvent.KIND -> DrssFeedListEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            DrssListFolderEvent.KIND -> DrssListFolderEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            DrssEventListEvent.KIND -> DrssEventListEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            DrssProvenanceFolderEvent.KIND -> DrssProvenanceFolderEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            DrssProvenanceEvent.KIND -> DrssProvenanceEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            else -> null
        }

    // The fields each searchable class splits into for NIP-50 search: what SearchFieldExtractor
    // used to hold for every kind. Keep a branch in step with its class's indexableContent().
    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kinds 11333/33331 -- the `name` tag is the shape's only human
                // text; the content is SNO geometry JSON.
                is SnoAvatarEvent -> {
                    tiers(event, event.nameTag(), null, null)
                }

                is SnoObjectEvent -> {
                    tiers(event, event.nameTag(), null, null)
                }

                // kinds 30054/30055 -- the Podcasting 2.0 pair carries the same
                // title/description shape kind 54 does and was falling through:
                // an episode title indexed as body text. topics() is hashtags()
                // under another name, so the funnel carries it once. Host/guest
                // names and soundbite titles are short keywords beside the
                // description, like a music track's artist and album.
                is Podcasting20EpisodeEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.description()) + event.personNames() + event.soundbiteTitles(), event.content)
                }

                is Podcasting20TrailerEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                // drss.io's reader: its folders and lists are named like the NIP-51 sets they hold, a
                // feed list's feed titles are its keywords, a show is found by name, and a provenance
                // record is the reader's note about where a feed came from.
                is DrssListFolderEvent -> {
                    tiers(event, event.title(), null, null)
                }

                is ModelTorrentEvent -> {
                    // A user submission's title is its name: list it once, and nothing twice across tiers.
                    val primary = listOfNotNull(event.title(), event.name()).distinct()
                    val secondary = listOfNotNull(event.modelName(), event.repoId(), event.baseModel(), event.lab(), event.quantDev(), event.quantDetail()).distinct() - primary.toSet()
                    tiers(event, primary, secondary, null)
                }

                is ModelRequestEvent -> {
                    tiers(event, listOf(event.name()), emptyList(), null, websites = event.links())
                }

                is DrssEventListEvent -> {
                    tiers(event, event.title(), null, null)
                }

                is DrssProvenanceFolderEvent -> {
                    tiers(event, event.title(), null, null)
                }

                is DrssFeedListEvent -> {
                    tiers(event, listOf(event.title()), event.feedTitles(), null)
                }

                is DrssShowEvent -> {
                    tiers(event, event.showName(), null, null)
                }

                is DrssProvenanceEvent -> {
                    tiers(event, null, null, event.note(), website = event.source())
                }

                // kind 38421 -- a Routstr AI node, named and described by its content JSON.
                is RoutstrNodeEvent -> {
                    tiers(event, event.name(), event.about(), null)
                }

                // kind 1577 -- an OpenFumes station name: the name is all there is, and it is a title.
                is FuelStationNameEvent -> {
                    tiers(event, event.name(), null, null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName> get() = Names.MAP

    companion object {
        private const val PROBE_ID = "0"

        private object Names {
            val MAP: Map<Int, KindName> =
                mapOf(
                    Podcasting20EpisodeEvent.KIND to KindName("Podcast Episode (Podcasting 2.0)", null),
                    DrssFeedListEvent.KIND to KindName("DRSS Feed List", null),
                    DrssListFolderEvent.KIND to KindName("DRSS List Folder", null),
                    DrssEventListEvent.KIND to KindName("DRSS Event List", null),
                    DrssProvenanceFolderEvent.KIND to KindName("DRSS Provenance Folder", null),
                    DrssProvenanceEvent.KIND to KindName("DRSS Provenance", null),
                    DrssShowEvent.KIND to KindName("DRSS Podcast Show", null),
                    ModelTorrentEvent.KIND to KindName("Model Torrent", null),
                    ModelRequestEvent.KIND to KindName("Model Request", null),
                    Podcasting20TrailerEvent.KIND to KindName("Podcast Trailer (Podcasting 2.0)", null),
                    SnoShardEvent.KIND to KindName("SNO Shard", null),
                    RoutstrNodeEvent.KIND to KindName("Routstr Node", null),
                    FuelPriceReportEvent.KIND to KindName("Fuel Price Report", null),
                    FuelPointsAwardEvent.KIND to KindName("Fuel Points Award", null),
                    FuelPledgeEvent.KIND to KindName("Fuel Price Pledge", null),
                    FuelPledgeClaimEvent.KIND to KindName("Fuel Pledge Claim", null),
                    FuelStationNameEvent.KIND to KindName("Gas Station Name", null),
                    FuelKeyMoveEvent.KIND to KindName("OpenFumes Key Move", null),
                    ChargingPriceReportEvent.KIND to KindName("Charging Price Report", null),
                    FuelStationPriceEvent.KIND to KindName("Gas Station Price", null),
                    SnoAvatarEvent.KIND to KindName("SNO Avatar", null),
                    CyberspaceBagEvent.KIND to KindName("Cyberspace Bag", null),
                    SnoObjectEvent.KIND to KindName("SNO Object", null),
                )
        }
    }
}
