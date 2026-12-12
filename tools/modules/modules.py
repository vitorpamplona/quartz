"""Planned module graph (DEPS) and the rule table that assigns each source file to a module (RULES, most specific prefix wins)."""
# Module DAG and assignment rules. A rule is a path prefix under com/vitorpamplona/quartz/ (package dirs, or a file).
DEPS = {
  'core':   [],
  'nips':   ['core'],
  'store':  ['core'],
  'client': ['core','store'],
  'server': ['core','store'],
  'services': ['core','nips','store','client','server'],
  'cashu':  ['core','nips','client'],
  'marmot': ['core','nips'],
  'concord':['core','nips'],
  'buzz':   ['core','nips','client','store','server'],
  'contextvm':['core','nips','client'],
  'openagents':['core','nips'],
  'community':['core','nips','cashu'],
  'experimental':['core','nips','client','store','server','services','cashu','marmot','concord','buzz','contextvm','openagents','community'],
}
CORE_PKGS = """nip01Core/core nip01Core/crypto nip01Core/diff nip01Core/hints nip01Core/kite nip01Core/kotlinSerialization
nip01Core/metadata nip01Core/signers nip01Core/tags nip01Core/relay/commands nip01Core/relay/filters nip01Core/relay/normalizer
utils kinds nip02FollowList nip04Dm nip06KeyDerivation nip09Deletions nip11RelayInfo nip13Pow nip19Bech32 nip21UriScheme
nip31Alts nip36SensitiveContent nip39ExtIdentities nip40Expiration nip42RelayAuth nip44Encryption nip45Count nip49PrivKeyEnc
nip50Search nip59Giftwrap nip62RequestToVanish nip65RelayList nip70ProtectedEvts nip77Negentropy nip92IMeta nip98HttpAuth lightning
nip46RemoteSigner nip47WalletConnect""".split()
RULES = []  # (prefix, module) — most specific wins
for p in CORE_PKGS: RULES.append((p+'/','core'))
RULES += [
  ('nip01Core/relay/client/','client'), ('nip01Core/relay/sockets/','client'),
  ('nip01Core/relay/server/','server'),
  ('nip01Core/relay/','core'),
  ('nip01Core/store/','store'), ('nip01Core/cache/','store'),
  ('nip60Cashu/','cashu'), ('nip61Nutzaps/','cashu'), ('nip87Ecash/','cashu'),
  ('marmot/','marmot'), ('concord/','concord'), ('buzz/','buzz'), ('contextvm/','contextvm'), ('openagents/','openagents'),
  ('drss/','community'), ('llamagarden/','community'), ('openfumes/','community'), ('routstr/','community'), ('cyberspace/','community'),
  ('nipXXPodcasting20/','community'),
  ('experimental/','experimental'),
  # engine files inside event packages
  ('nip46RemoteSigner/signer/NostrSignerRemote.kt','client'), ('nip46RemoteSigner/signer/RemoteSignerManager.kt','client'),
  ('nip46RemoteSigner/server/','client'),
  ('nip66RelayMonitor/reachability/','services'),
  ('nip77Negentropy/NegentropyManager.kt','client'), ('nip77Negentropy/LiveNegentropyIndex.kt','store'),
  ('nip77Negentropy/NegentropyServerSession.kt','store'), ('nip77Negentropy/NegentropySync.kt','store'),
  ('nip85TrustedAssertions/users/index/','services'),
  ('nipBEBle/','client'), ('nipFERelayOverHttp/','client'), ('nipFERelayOverHttp/HttpRelayHandler.kt','server'),
  ('nip34Git/merge/GraspPush.kt','services'),
  ('nip11RelayInfo/Nip11RelayInformationBuilder.kt','server'),
  ('nip43RelayMembers/server/','services'), ('nip86RelayManagement/server/','services'),
  ('buzz/relay/BuzzMembershipPolicy.kt','buzz'),
  # graduated: experimental pieces standard NIPs already use
  ('experimental/forks/','nips'), ('experimental/nipsOnNostr/','nips'), ('experimental/audio/header/tags/WaveformTag.kt','nips'),
  ('experimental/nip82SoftwareApps/','nips'), ('experimental/zapPolls/tags/','nips'), ('experimental/ratings/tags/','nips'),
  # core needs these until 3.0 (NostrSigner's zap API, metadata's picture meta)
  ('nip57Zaps/PrivateZapEvent.kt','core'), ('nip57Zaps/ZapRequestEvent.kt','core'), ('nip57Zaps/PrivateZapRequestBuilder.kt','core'),
  ('nip57Zaps/tags/','core'), ('nipBCOnchainZaps/psbt/','core'), ('experimental/decoupling/','core'),
  ('nip68Picture/PictureMeta.kt','core'),
  ('','nips'),
]
def module_of(rel):
    path=rel.split('/kotlin/com/vitorpamplona/quartz/',1)[1]
    best=None
    for pre,m in RULES:
        if path.startswith(pre) and (best is None or len(pre)>len(best[0])): best=(pre,m)
    return best[1]
def closure(m):
    s={m}; st=[m]
    while st:
        x=st.pop()
        for d in DEPS[x]:
            if d not in s: s.add(d); st.append(d)
    return s
