# OpenFumes (`com.vitorpamplona.quartz.openfumes`)

[OpenFumes](https://openfumes.org) ([source](https://github.com/ww4/openfumes), AGPL; event spec
CC0) is an open map of US gas prices built on Nostr. Drivers sign price reports; a scorer service
checks them, publishes each station's current price and the points it awarded, and settles sats
pledged on stations through ordinary NIP-57 zaps. These classes follow `docs/spec/openfumes-v1.md`
as of 2026-12-10, whose kind numbers the project still calls provisional. The project's relay is
private while it is in beta, so the tests use the spec's examples.

| Kind | Class | Signed by | Shape |
|---|---|---|---|
| 1573 | `priceReport/FuelPriceReportEvent` | reporter | `station`, `g`, `observed_at`, a `price` per fuel (`cash` 4th), `currency` USD, `unit` gal, `evidence`, optional `pump` |
| 1574 | `points/FuelPointsAwardEvent` | scorer | `p` reporter, `e` report, `station` + `fuel` or `charger` + `speed`, `points`, `reason`, `rules`, `payment` cash |
| 1575 | `pledge/FuelPledgeEvent` | pledger | `station`, `g`, optional `fuel`, `amount` sats, `expires_at`; content a note (searchable) |
| 1576 | `claim/FuelPledgeClaimEvent` | scorer | `e` marked `pledge` and `report`, `p` marked `pledger` and `reporter`, `station`, `amount`, `rules` |
| 1577 | `stationName/FuelStationNameEvent` | driver | `station`, `g`, `name` (searchable), `evidence` sign / receipt / link + https URL |
| 1578 | `move/FuelKeyMoveEvent` | old key and new key | one `p` marked `to` (old key's half) or `from` (new key's half) |
| 1579 | `chargeReport/ChargingPriceReportEvent` | reporter | `charger` (`afdc:<id>`), `g`, `observed_at`, `speed`, `cost`, optional `["cost", "session", fee]`, `currency` |
| 31573 | `stationPrice/FuelStationPriceEvent` | scorer | addressable, `d` = station id, `g`, a 7- or 8-slot `price` per fuel and payment, `pump` warnings, `rules` |

- Amounts are decimal strings with one to nine whole digits and up to three decimals. `UsdAmount`
  reads them into thousandths of a dollar ("mills") and writes them back, so no price goes through
  floating point. Two fuel prices match within `UsdAmount.PUMP_MATCH_TOLERANCE_MILLS` ($0.011);
  `FuelPriceReportEvent.pumpMismatches()` uses it to find a pump that charged other than it showed.
- Readers follow OpenFumes' reference parser: a tag that does not read (a bad amount, a whole number
  with a sign or a leading zero, an unknown payment or evidence slot) is null, never a default, and
  no reader throws. `FuelPriceReportEvent.isWellFormed()` checks a whole report the same way.
  Builders throw `IllegalArgumentException` rather than sign a tag no reader takes back.
- Station ids are OpenStreetMap elements (`osm:node/<id>`, `osm:way/<id>`, `osm:relation/<id>`);
  `OsmStationId.osmUrl` links one. A station name's `link` evidence keeps only `https` addresses
  with a plain host; `NameEvidenceTag.host()` gives the host to show beside it. Charger ids are the Department of Energy's.
- `PriceFreshness` gives the spec's labels: a gas price is fresh under a day, aging under 3 days,
  stale under 14, then expired; a charging price fresh under 7 days, aging under 30, stale under 90.
- Trust is the app's call: 1574, 1576 and 31573 mean something only from the scorer key a reader
  chose (OpenFumes' relay refuses them from any other key). Quartz parses them from anyone.
- The relay takes reports only when `created_at` is within 10 minutes of arrival. A builder dates
  an award or claim like its report and writes the scorer's tag order, so republishing gives the
  same id; the overloads that take hint bundles add relay hints, and so a different id.
- Pledges are cancelled with a NIP-09 deletion (`k` = 1575); claims are paid with a NIP-57 zap that
  tags the claim (`e`) and the reporter (`p`).
