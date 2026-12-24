"""Planned module graph (DEPS) and the rule table that assigns each source file to a module (RULES, most specific prefix wins)."""
# Module DAG and assignment rules. A rule is a path prefix under com/vitorpamplona/quartz/ (package dirs, or a file).
import re
DEPS = {
  'core':   [],
  'nips':   ['core'],
  'store':  ['core'],
  'store-sqlite': ['core','store'],
  'store-fs': ['core','store'],
  'client': ['core','store'],
  'relay':  ['core','store'],
  'signer': ['core','store','client'],
  'wallet': ['core','nips','store','client','signer'],
  'monitor':['core','nips','store','client'],
  'trust':  ['core','nips','store','client'],
  'git':    ['core','nips','store','client'],
  'namecoin': ['core','nips'],
  'okhttp': ['core','nips'],
  'concord':['core','nips'],
  'buzz':   ['core','nips','store','relay'],
  'contextvm':['core','nips','store','client'],
}
# The tests' shared fixtures (quartz/testing): main code, not published; every module's tests may use
# it. Its dependencies must have no KindModule, so it installs no kinds in a module's tests.
FIXTURES = 'testing'
FIXTURE_DEPS = ['core','store','store-sqlite','client','relay']
# What a module's tests reach beyond its own closure (its build.gradle.kts's commonTest block),
# besides the fixtures. Core takes none: its tests run with only CoreKindModule installed.
TEST_DEPS = {
  'client': ['nips','relay','store-sqlite'],
   'git':    ['relay','store-sqlite'],
  'monitor':['store-sqlite'],
  'nips':   ['store','store-sqlite','client','relay'],
  'okhttp': ['client'],
  'relay':  ['nips','store-sqlite'],
  'signer': ['nips','relay','store-sqlite'],
  'store':  ['nips'],
  'store-fs': ['nips','store-sqlite'],
  'store-sqlite': ['nips'],
  'trust':  ['store-sqlite'],
}
# Core is the machinery (what the signers, the relay protocol and the store, client and relay on
# top of it use) plus the two kinds every app reads: kind 0 profiles and NIP-65 relay lists. Other
# app kinds (follow lists, notes, reactions, lists) are nips'.
CORE_PKGS = """nip01Core/core nip01Core/metadata nip31Alts nip39ExtIdentities nip01Core/crypto nip01Core/diff nip01Core/hints nip01Core/kite nip01Core/kotlinSerialization
nip01Core/signers nip01Core/tags nip01Core/relay/commands nip01Core/relay/filters nip01Core/relay/normalizer
utils kinds nip04Dm nip09Deletions nip11RelayInfo nip19Bech32 nip21UriScheme
nip40Expiration nip42RelayAuth nip44Encryption nip45Count
nip50Search nip59Giftwrap nip62RequestToVanish nip65RelayList nip70ProtectedEvts nip77Negentropy nip98HttpAuth lightning
nip46RemoteSigner nip43RelayMembers nip86RelayManagement""".split()
RULES = []  # (prefix, module) — most specific wins
for p in CORE_PKGS: RULES.append((p+'/','core'))
RULES += [
  ('nip01Core/relay/client/','client'), ('nip01Core/relay/sockets/okhttp/','client'), ('nip01Core/relay/sockets/','core'),
  ('nip01Core/relay/server/','relay'),
  ('nip01Core/relay/','core'),
  ('nip01Core/store/','store'), ('nip01Core/cache/','store'),
  ('nip01Core/store/sqlite/','store-sqlite'), ('nip01Core/store/fs/','store-fs'),
  # The tag indexing both stores share, in the SQLite package since before the split.
  ('nip01Core/store/sqlite/IndexingStrategy.kt','store'), ('nip01Core/store/sqlite/TagNameValueHasher.kt','store'),
  # Cashu's mint client is the wallet's; NIP-60/61/87's kinds and codecs are the catalogue's
  ('nip60Cashu/mintApi/','wallet'), ('nip60Cashu/mintApi/MintApiDtos.kt','nips'), ('nip60Cashu/bdhke/','wallet'),
  ('nip60Cashu/p2pk/','wallet'), ('nip60Cashu/seed/','wallet'),
  ('marmot/','nips'), ('concord/','concord'), ('buzz/','buzz'), ('contextvm/','contextvm'), ('openagents/','nips'),
  ('experimental/graperank/','trust'),
  # engine files inside event packages
  # signing: NIP-46's bunker, remote signer, its results and the messages' kotlinx codecs (the
  # messages, kind 24133, the URIs and Kite's reader and writer stay in core: KiteWriter's public
  # toJson names BunkerRequest and BunkerResponse, NostrConnectEvent's members name BunkerMessage,
  # and nips' NIP-05 reads NostrConnectURI), NIP-55, NIP-5F, keys
  ('nip46RemoteSigner/signer/','signer'), ('nip46RemoteSigner/kotlinSerialization/','signer'),
  ('nip46RemoteSigner/server/','signer'), ('nip55AndroidSigner/','signer'), ('nip5fSocketSigner/','signer'),
  ('nip49PrivKeyEnc/','signer'), ('nip06KeyDerivation/','signer'),
  # paying: NWC's client, service and URI (its kinds and RPC codecs stay in the catalogue)
  ('nip47WalletConnect/Nip47Client.kt','wallet'), ('nip47WalletConnect/Nip47Server.kt','wallet'),
  ('nip47WalletConnect/Nip47WalletConnect.kt','wallet'), ('nip47WalletConnect/Nip47DeepLink.kt','wallet'),
  ('nip47WalletConnect/cache/','wallet'),
  # NIP-BC's engines: addresses and BIP-21 URIs, the zap builder and its silent-payment variant,
  # the Esplora client and its OkHttp transport, the zap verifier. OnchainZapEvent and its tags
  # are the catalogue's; the PSBT, Taproot and BIP-352 code NostrSigner's members name is core's.
  ('nipBCOnchainZaps/address/','wallet'), ('nipBCOnchainZaps/builder/','wallet'), ('nipBCOnchainZaps/chain/','wallet'),
  ('nipBCOnchainZaps/verify/','wallet'), ('nipBCOnchainZaps/silentpayments/SilentPaymentBuilder.kt','wallet'),
  ('nip66RelayMonitor/reachability/','monitor'),
  ('nip77Negentropy/NegentropyManager.kt','client'), ('nip77Negentropy/LiveNegentropyIndex.kt','store'),
  ('nip77Negentropy/NegentropyServerSession.kt','store'), ('nip77Negentropy/NegentropySync.kt','store'),
  ('nip85TrustedAssertions/users/index/','trust'),
  ('nipBEBle/','client'), ('nipFERelayOverHttp/','client'), ('nipFERelayOverHttp/HttpRelayHandler.kt','relay'),
  ('nip34Git/git/','git'), ('nip34Git/merge/','git'),
  ('nip05DnsIdentifiers/namecoin/ElectrumXClient.kt','namecoin'), ('nip05DnsIdentifiers/namecoin/NamecoinCoreRpcClient.kt','namecoin'),
  ('nip05DnsIdentifiers/namecoin/NetworkElectrumXConnectionFactory.kt','namecoin'), ('nip05DnsIdentifiers/namecoin/AppleCertificateSupport.kt','namecoin'),
  # NIP-05 over Namecoin: Nip05Client's hook, and what only the transports use. The resolver
  # (NamecoinNameResolver, its traversal, IElectrumXClient, ElectrumXServer.kt) follows at 3.0.0,
  # once Nip05Client's deprecated constructor no longer names it.
  ('nip05DnsIdentifiers/namecoin/NamecoinNip05Resolver.kt','namecoin'), ('nip05DnsIdentifiers/namecoin/ElectrumXProtocol.kt','namecoin'),
  ('nip05DnsIdentifiers/namecoin/CompositeNamecoinBackend.kt','namecoin'), ('nip05DnsIdentifiers/namecoin/NamecoinBackend.kt','namecoin'),
  ('nip05DnsIdentifiers/namecoin/NamecoinLookupCache.kt','namecoin'),
  ('nip03Timestamp/okhttp/','okhttp'), ('nip05DnsIdentifiers/OkHttpNip05Fetcher.kt','okhttp'),
  ('nip11RelayInfo/Nip11RelayInformationBuilder.kt','relay'),
  ('nip43RelayMembers/server/','relay'), ('nip86RelayManagement/server/','relay'),
  ('buzz/relay/BuzzMembershipPolicy.kt','buzz'),
  # the drafts' tags core's zap API names
  ('experimental/zapPolls/tags/','core'),
  # the tags kind 0's public members name: its picture meta
  ('nip36SensitiveContent/ContentWarningTag.kt','core'), ('nip92IMeta/IMetaTag.kt','core'),
  ('nip92IMeta/IMetaTagBuilder.kt','core'), ('nip92IMeta/TagArrayBuilderExt.kt','core'),
  ('nip68Picture/PictureMeta.kt','core'), ('nip68Picture/IMetaTagExt.kt','core'), ('nip68Picture/IMetaTagBuilderExt.kt','core'),
  ('nip68Picture/tags/UserAnnotationTag.kt','core'), ('nip94FileMetadata/tags/','core'), ('nip94FileMetadata/tags/UrlTag.kt','nips'),
  # core needs these until 3.0: NostrSigner's zap API names them
  ('nip57Zaps/','core'), ('nip57Zaps/splits/','nips'), ('nip57Zaps/validate/','nips'), ('nip57Zaps/zapraiser/','nips'),
  ('nip57Zaps/tags/','core'), ('nipBCOnchainZaps/psbt/','core'), ('nipBCOnchainZaps/taproot/','core'),
  # NostrSigner's BIP-352 ECDH share, as for PSBT signing: the key never leaves the signer.
  ('nipBCOnchainZaps/silentpayments/SilentPayments.kt','core'), ('nipBCOnchainZaps/silentpayments/SilentPaymentAddress.kt','core'),
  ('nipBCOnchainZaps/silentpayments/NostrSignerSilentPaymentExt.kt','core'),
  ('experimental/decoupling/EncryptionKeyDerivation.kt','core'), ('experimental/decoupling/NostrSignerKeyDerivationExt.kt','core'),
  ('nip29RelayGroups/tags/GroupIdTag.kt','core'),
  ('nipFERelayOverHttp/HttpRelayStatus.kt','core'), ('nipFERelayOverHttp/HttpRelayCommand.kt','core'),
  ('nip01Core/store/RejectionReason.kt','core'), ('nip77Negentropy/NegentropySettings.kt','store'),
  # core files only one module's job uses: the Cantor pairing's big integers (cyberspace) and the
  # pool's dedup decoder, with the lookup it takes
  ('utils/bigint/','nips'),
  ('nip01Core/relay/commands/toClient/CachingEventDecoder.kt','client'),
  ('nip01Core/relay/commands/toClient/KnownEventLookup.kt','client'),
  # kinds and extensions core would otherwise reach up for
  ('nip04Dm/messages/','nips'), ('nip04Dm/PrivateDMCache.kt','nips'), ('nip01Core/tags/geohash/EventExt.kt','nips'),
  ('nip50Search/SearchRelayListEvent.kt','nips'),
  # the Buzz dialect NIP-29's own parsing reads
  ('buzz/workspace/BuzzChannelLabels.kt','nips'), ('buzz/workspace/BuzzChannelMetadata.kt','nips'),
  ('buzz/membershipAuthority/MembershipAuthority.kt','nips'),  # NIP-29's events read its tags (NIP-MA)
  # one KindModule per Gradle module
  ('kinds/NipsKindModule.kt','nips'), ('kinds/CashuKindModule.kt','nips'), ('kinds/CommunityKindModule.kt','nips'),
  ('kinds/BuzzKindModule.kt','buzz'), ('kinds/ConcordKindModule.kt','concord'), ('kinds/MarmotKindModule.kt','nips'),
  ('kinds/ContextVmKindModule.kt','contextvm'), ('kinds/OpenAgentsKindModule.kt','nips'), ('kinds/ExperimentalKindModule.kt','nips'),
  ('kinds/SignerKindModule','signer'),  # NIP-46's codecs; it has no kinds
  ('kinds/NipsKindModuleHook','nips'), ('kinds/CashuKindModuleHook','nips'), ('kinds/CommunityKindModuleHook','nips'),
  ('kinds/BuzzKindModuleHook','buzz'), ('kinds/ConcordKindModuleHook','concord'), ('kinds/MarmotKindModuleHook','nips'),
  ('kinds/ContextVmKindModuleHook','contextvm'), ('kinds/OpenAgentsKindModuleHook','nips'), ('kinds/ExperimentalKindModuleHook','nips'),
  # OkHttp stays out of core: its guard and NIP-11 fetcher are the client's
  ('utils/okhttp/','client'), ('utils/okhttp/NonPublicAddressException.kt','core'), ('nip11RelayInfo/OkHttpNip11Fetcher.kt','client'),
  ('','nips'),
]
def rule_of(path):
    # The module RULES name for a path under com/vitorpamplona/quartz/: the most specific prefix.
    best=None
    for pre,m in RULES:
        if path.startswith(pre) and (best is None or len(pre)>len(best[0])): best=(pre,m)
    return best[1]
def module_of(rel):
    # Where the file lives decides, once it has moved into quartz/<module>/src; RULES place the
    # files still in quartz/src (the split's input, and the umbrella's tests).
    parts=rel.split('/')
    if len(parts)>3 and parts[0]=='quartz' and parts[2]=='src' and (parts[1] in DEPS or parts[1]==FIXTURES): return parts[1]
    return rule_of(re.split(r'/(?:kotlin|java)/com/vitorpamplona/quartz/',rel,maxsplit=1)[1])
def closure(m):
    s={m}; st=[m]
    while st:
        x=st.pop()
        for d in (FIXTURE_DEPS if x==FIXTURES else DEPS[x]):
            if d not in s: s.add(d); st.append(d)
    return s
def test_closure(m):
    # What m's tests may reach: m's closure and its TEST_DEPS' (the fixtures come on top, checked
    # through what they need themselves).
    s=closure(m)
    for d in TEST_DEPS.get(m,[]): s|=closure(d)
    return s
