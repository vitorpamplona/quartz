# bitcoind-regtest

Runs `BitcoindRegtestTest` (`quartz/wallet/src/jvmTest/.../nipBCOnchainZaps/regtest/`) against a real
Bitcoin Core node on regtest. The unit tests check the NIP-BC wallet's transactions against test
vectors; this checks them against the consensus and relay rules of the software the network runs.
Each check is built and signed by Quartz and judged by Core: the transaction must pass
`testmempoolaccept`, Core must charge the fee Quartz computed, and the fee must meet the rate asked
for. Then it is mined and a Core wallet that holds the receiving keys spends what arrived.

```bash
tools/bitcoind-regtest/run.sh            # from the repo root; extra arguments go to Gradle
```

The script downloads Bitcoin Core (pinned in the script) into `~/.cache/quartz-bitcoind`
(`BITCOIND_CACHE` moves it) and refuses a tarball whose SHA-256 differs from the pinned one. It
starts a node with a fresh datadir, a random RPC password and its own port, runs the test class
with `-PbitcoindRpc=http://quartz:<password>@127.0.0.1:<port>`, then stops the node and deletes the
datadir. `BITCOIND_KEEP=1` leaves the node running and prints the `bitcoin-cli` line to reach it.
CI's `test-jvm` job runs it after `jvmTest`.

Without `-PbitcoindRpc` (or a `BITCOIND_RPC` environment variable) the test returns at once, so
`./gradlew :quartz:wallet:jvmTest` needs no node. A node of your own works too. Each run makes its own
wallets and keys, so a node can be reused. It needs `-txindex=1`, a wallet, and regtest.

## What it checks

- **Every address type.** One transaction pays P2PKH, P2SH-P2WPKH, P2WPKH and P2TR addresses from a
  Core wallet, plus a P2WSH from a key imported into it. That wallet then sweeps them all, which
  only works if each output is really its own. The change returns to the sender's Taproot key, and
  Quartz spends it again.
- **Dust.** For each type, Quartz's `BitcoinAddress.dustThresholdFor` amount relays. One sat less,
  signed by Core's own wallet since Quartz won't build it, is refused as `dust`.
- **Max.** Sweeping every coin with `maxSpendableSats` leaves no change. Core relays it at its
  minimum relay fee (0.1 sat/vB on 32.x), at 1 sat/vB and at 25 sat/vB.
- **Silent payments.** The wallet pays a BIP-352 address the way the app does: its coins, and the
  ECDH share from a `NostrSignerInternal`. The receiver then scans the mined transaction from its
  inputs alone. That code is BIP-352's receiving side, written in the test from the BIP and not
  taken from Quartz's sender. It must find every output paid to it. A Core wallet holding only the
  keys the scan derived (`rawtr(<key>)`) then spends them.

## Updating Bitcoin Core

1. Pick a final release from <https://bitcoincore.org/bin/>; a `test.rc` folder is a candidate.
2. Download its `SHA256SUMS` and `SHA256SUMS.asc`. Import the signers' keys, by the issuer
   fingerprints in the `.asc` (`gpg --list-packets SHA256SUMS.asc`). They are on keys.openpgp.org,
   and the release builders' keys are listed in Bitcoin Core's `guix.sigs` repository. Then check
   `gpg --verify SHA256SUMS.asc SHA256SUMS` for good signatures from several of them.
3. Copy the four tarball hashes (`x86_64-linux-gnu`, `aarch64-linux-gnu`, `arm64-apple-darwin`,
   `x86_64-apple-darwin`) and the version into `run.sh`. The CI cache key follows the script, so
   the new version downloads once.
4. Run the script.

Bitcoin Core is MIT-licensed. It is downloaded to run the check and is not part of any artifact.
