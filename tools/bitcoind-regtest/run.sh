#!/usr/bin/env bash
# Runs quartz's NIP-BC wallet transactions against a real Bitcoin Core node on regtest
# (BitcoindRegtestTest): downloads a pinned Bitcoin Core release, checks its SHA-256 against the
# hashes below, starts a throwaway regtest node, runs the test class against it and stops the node.
#
#   tools/bitcoind-regtest/run.sh                 # from the repo root
#   tools/bitcoind-regtest/run.sh --info          # extra arguments go to Gradle
#
# Env: BITCOIND_CACHE (default ~/.cache/quartz-bitcoind) keeps the download between runs;
# BITCOIND_KEEP=1 leaves the node running afterwards and prints how to reach it.
set -euo pipefail

VERSION=32.1
# The SHA-256 of each platform's tarball, from the release's SHA256SUMS, whose signatures from
# Bitcoin Core's release builders were checked when this version was pinned (README.md,
# "Updating Bitcoin Core").

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# macOS still ships bash 3.2, which has no associative arrays: one case per platform.
case "$(uname -s)-$(uname -m)" in
  Linux-x86_64) PLATFORM=x86_64-linux-gnu SHA256=61545c17c3120fb7412f896d248b11993af04ec8817aad3649c55b2afb044963 ;;
  Linux-aarch64 | Linux-arm64) PLATFORM=aarch64-linux-gnu SHA256=7ed37c7373eb6aa3e3f72842596a1afeba1b223717033cade9842b25773e1922 ;;
  Darwin-arm64) PLATFORM=arm64-apple-darwin SHA256=cd3dcdacb4ff861e862b2d7df4786ecef66472e2468dca1673a70dd761e064e7 ;;
  Darwin-x86_64) PLATFORM=x86_64-apple-darwin SHA256=53b1e6ffd92843ca82ef4a737d7a53cb0a9fab15816a417a41f12fc954071447 ;;
  *) echo "no pinned Bitcoin Core build for $(uname -s) $(uname -m)" >&2; exit 2 ;;
esac

CACHE="${BITCOIND_CACHE:-$HOME/.cache/quartz-bitcoind}"
TARBALL="bitcoin-$VERSION-$PLATFORM.tar.gz"
BIN="$CACHE/bitcoin-$VERSION/bin"

sha256_of() {
  if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

if [[ ! -x "$BIN/bitcoind" ]]; then
  mkdir -p "$CACHE"
  echo "Downloading Bitcoin Core $VERSION ($PLATFORM)..."
  curl -fsSL --retry 3 -o "$CACHE/$TARBALL.part" "https://bitcoincore.org/bin/bitcoin-core-$VERSION/$TARBALL"
  actual="$(sha256_of "$CACHE/$TARBALL.part")"
  if [[ "$actual" != "$SHA256" ]]; then
    rm -f "$CACHE/$TARBALL.part"
    echo "SHA-256 mismatch for $TARBALL: got $actual, pinned $SHA256" >&2
    exit 1
  fi
  mv "$CACHE/$TARBALL.part" "$CACHE/$TARBALL"
  tar -xzf "$CACHE/$TARBALL" -C "$CACHE"
  rm -f "$CACHE/$TARBALL"
fi

DATADIR="$(mktemp -d "${TMPDIR:-/tmp}/quartz-regtest.XXXXXX")"
PASSWORD="$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')"
# A port of its own, so a node already on regtest's default (18443) is left alone.
RPCPORT=$((20000 + RANDOM % 20000))
CLI=("$BIN/bitcoin-cli" -regtest -datadir="$DATADIR" -rpcuser=quartz -rpcpassword="$PASSWORD" -rpcport="$RPCPORT")

stop_node() {
  if [[ "${BITCOIND_KEEP:-}" == "1" ]]; then
    echo "Node left running: ${CLI[*]} <command>   (datadir $DATADIR)"
    return
  fi
  "${CLI[@]}" stop >/dev/null 2>&1 || true
  # bitcoind takes a moment to release the datadir.
  for _ in $(seq 1 30); do [[ -f "$DATADIR/regtest/bitcoind.pid" ]] || break; sleep 1; done
  rm -rf "$DATADIR"
}
trap stop_node EXIT

# -txindex: the test reads mined transactions that are not the node's own wallet's.
"$BIN/bitcoind" -regtest -daemon -datadir="$DATADIR" -rpcuser=quartz -rpcpassword="$PASSWORD" \
  -rpcport="$RPCPORT" -port=$((RPCPORT + 1)) -listen=0 -txindex=1 -printtoconsole=0 >/dev/null
"${CLI[@]}" -rpcwait -rpcwaittimeout=60 getblockchaininfo >/dev/null
echo "Bitcoin Core $VERSION on regtest, RPC port $RPCPORT"

cd "$ROOT"
./gradlew :quartz:wallet:jvmTest --tests "com.vitorpamplona.quartz.nipBCOnchainZaps.regtest.BitcoindRegtestTest" \
  "-PbitcoindRpc=http://quartz:$PASSWORD@127.0.0.1:$RPCPORT" "$@"
