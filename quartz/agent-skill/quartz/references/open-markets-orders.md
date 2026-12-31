# Open Markets listings, orders and payments in Quartz

Package `com.vitorpamplona.quartz.nip99Classifieds`
([source](https://github.com/vitorpamplona/quartz/tree/main/quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/nip99Classifieds)).
Read it before selling, buying or showing a payment over Nostr.

## What is public and what is not

| Kind | Class | Where |
|---|---|---|
| 30402 | `ClassifiedsEvent` | relays: a product or a classified |
| 30405 | `collection/ProductCollectionEvent` | relays: products sold together |
| 30406 | `shipping/ShippingOptionEvent` | relays: what shipping costs and where it goes |
| 31555 | `review/ProductReviewEvent` | relays: a review of a product or of a merchant |
| 16 | `orders/OrderCreationEvent`, `PaymentRequestEvent`, `OrderStatusEvent`, `ShippingUpdateEvent` | an unsigned rumor in a NIP-17 gift wrap |
| 17 | `orders/PaymentReceiptEvent` | an unsigned rumor in a NIP-17 gift wrap |

On relays kinds 16 and 17 are NIP-18 reposts and NIP-25 reactions. Only an event with no signature
and the order tags parses as an `OrderMessageEvent`. Orders hold names, street addresses, invoices
and ecash: never sign, publish, log or index one.

## Placing an order and reading the messages about it

```kotlin
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag

suspend fun order(
    client: NostrClient,
    signer: NostrSigner,
    listing: ClassifiedsEvent,
    totalInSats: Long,
    dmRelays: suspend (HexKey) -> Set<NormalizedRelayUrl>,
) {
    if (!listing.isPurchasable()) return

    val order = OrderCreationEvent.build(PTag(listing.pubKey), listOf(OrderItemTag(listing.address(), 1)), totalInSats)

    // Wrapped, never signed: `signer.sign(order)` would publish a repost with the buyer's address in it.
    NIP17Factory().createOrderNIP17(order, signer).wraps.forEach { wrap ->
        wrap.recipientPubKey()?.let { client.publish(wrap, dmRelays(it)) }
    }
}

fun read(
    rumor: Event,
    amountsAsked: Map<OrderKey, Long>,
) {
    if (rumor !is OrderMessageEvent) return
    val order = rumor.orderKeysIn { it in amountsAsked }.singleOrNull() ?: return
    if (!rumor.isAuthorizedIn(order) || rumor.problems().isNotEmpty()) return

    when (rumor) {
        is PaymentRequestEvent -> {
            val payable = rumor.paymentOptions().filter { rumor.optionProblems(it).isEmpty() }
            println("ask the user to approve one of ${payable.size}")
        }

        is PaymentReceiptEvent -> {
            rumor.paymentProofs().forEach { proof ->
                println("${proof.identity()}: ${rumor.proofProblems(proof, amountsAsked.getValue(order))}")
            }
        }

        else -> {
            println(rumor.content)
        }
    }
}
```

## Rules that keep people's money

- **An order is its `OrderKey`**: buyer, merchant and id. An id alone names nobody's order. Look one
  up with `orderKeysIn`, and let a message change an order only when `isAuthorizedIn(order)`.
- **Two matches change nothing.** Both parties can use the same id. Refuse a new order when you
  already know its `orderKey()?.swapped()`.
- **Offer to pay only an option with no `optionProblems`**, and pay it only once the user approves.
  `NOT_CHECKABLE` means Quartz could not tell, so a person decides.
- **Check a receipt against the amount the merchant asked**, never the one the buyer wrote, and
  still look in the merchant's own wallet or mint. Count each `PaymentProofTag.identity()` once.
- **An invoice's `description` and expiry are the first ones it carries**, as in lnd. One longer than
  7089 characters is not read.
- `isPurchasable()` says whether a listing can be ordered; `problems()` lists what breaks the spec.
  Null means unknown (a shipping cost, a stock, a unit), never zero or free.
- The writers throw `IllegalArgumentException` for what the readers refuse, such as the wrong kind of
  address or a key in capitals: check an address you did not make before you pass it on.

## Opening a merchant's shop

`AppDefinitionEvent.linkTo(address, platform)` fills a NIP-89 handler's link. Anybody can publish a
handler, so web links are `http(s)` only, and schemes that run code, install, call, write or open
files and settings are refused everywhere. Narrow it to what your app opens with a predicate:
`linkTo(address, PlatformType.IOS) { scheme -> scheme == "https" }`.
