# bip352-vectors

Generates `Bip352Vectors.kt`, the test data behind `SilentPaymentVectorsTest`,
`SilentPaymentAddressTest` and `SilentPaymentBuilderTest`
(`quartz/core/src/commonTest/.../nipBCOnchainZaps/silentpayments/` and `quartz/nips/src/commonTest/.../nipBCOnchainZaps/silentpayments/`, reading the vectors from the shared fixtures, `quartz/testing/`). The data is BIP-352's official
send-and-receive test vectors, as libsecp256k1's `silentpayments` module ships them
(`src/modules/silentpayments/bip352_send_and_receive_test_vectors.json`). So Quartz's silent
payment sender is checked against the BIP's own expected outputs, not against its own reading of
the BIP.

```bash
python3 -m venv /tmp/embit && /tmp/embit/bin/pip install embit==0.8.0
/tmp/embit/bin/python -I tools/bip352-vectors/generate.py \
  <path>/bip352_send_and_receive_test_vectors.json \
  quartz/testing/src/commonMain/kotlin/com/vitorpamplona/quartz/nipBCOnchainZaps/silentpayments/Bip352Vectors.kt
```

The generated file names the sha256 of the JSON it came from. Running the script again on the same
JSON yields the same file. Commit it with the change that needed it, then run
`./gradlew :quartz:core:jvmTest :quartz:nips:jvmTest --tests "com.vitorpamplona.quartz.nipBCOnchainZaps.*"`.

- **Only the sending half is used.** Receiving (scanning) is not in Quartz.
- **Which inputs count.** The script does not parse input scripts. It marks an input eligible when
  its key is one of the vector's own `input_pub_keys`, matched as a multiset (a Taproot key in its
  even-y form). The test then checks the sum of the eligible keys against the vector's
  `input_private_key_sum`, so a wrong mark fails.
- **Every input's outpoint stays.** BIP-352 takes the smallest outpoint over all inputs, eligible
  or not. The NUMS-point vector catches a sender that only looks at the eligible ones.
- **Refused payments.** A vector whose only output set is empty must be refused: keys that sum to
  zero, or more than `K_MAX` outputs to one scan key.

libsecp256k1 and embit are MIT-licensed. They are used only here, to generate test data. Neither
is a dependency of Quartz; embit only computes the inputs' public keys.
