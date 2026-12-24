# bitcoin-address-vectors

Generates `BitcoinAddressVectors.kt`, the test data behind `BitcoinAddressVectorsTest` and
`PayEveryAddressTypeTest` (`quartz/wallet/src/commonTest/.../nipBCOnchainZaps/`). The data comes from
[embit](https://github.com/diybitcoinhardware/embit), a Bitcoin library written independently of
Quartz. So the tests compare Quartz's addresses, scripts and refusals with another implementation's
reading of BIP-13/16/141/173/350/341, not with Quartz's own reading.

```bash
python3 -m venv /tmp/embit && /tmp/embit/bin/pip install embit==0.8.0
/tmp/embit/bin/python tools/bitcoin-address-vectors/generate.py \
  quartz/wallet/src/commonTest/kotlin/com/vitorpamplona/quartz/nipBCOnchainZaps/address/BitcoinAddressVectors.kt
```

The output is seeded, so running it again yields the same file. Commit it with the change that
needed it, then run `./gradlew :quartz:wallet:jvmTest --tests "com.vitorpamplona.quartz.nipBCOnchainZaps.*"`.

- **Valid vectors.** embit gets only output scripts: four seeded random hashes of each standard
  type (P2PKH, P2SH, P2WPKH, P2WSH, P2TR), plus all-zero and all-0xff hashes. It returns the
  address that pays each script.
- **Invalid vectors.** These are built with embit's bech32 and Base58Check encoders: a valid
  checksum around something a mainnet wallet must not pay. That covers the wrong checksum variant
  for the witness version, a program of the wrong length, witness v2 and v16, testnet and regtest,
  a broken Base58 checksum, and an unknown version byte.
- **When to regenerate.** Adding a `BitcoinAddressType` fails `coversEveryAddressType` until the
  generator emits vectors for the new type.

embit is MIT-licensed. It is used only here, to generate test data, and is not a dependency of
Quartz.
