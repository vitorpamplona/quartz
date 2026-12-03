# NIP-5F: Unix socket signer

Status: implemented in Quartz (`nip5fSocketSigner/`) and Amethyst Desktop (login with a local
signer; Amethyst as the local signer). Spec: [nips#2565](https://github.com/nostr-protocol/nips/pull/2565), draft.

## What Quartz has

| Piece | Where | Notes |
| ----- | ----- | ----- |
| Wire | `Nip5fJson`, `Nip5fMessage`, `Nip5fValue`, `Nip5fError`, `Nip5fPermission` | One JSON object per line, read and written by Kite (`nip5fSocketSigner/kite/`) in one pass. Params and results stay `Nip5fValue` slices of their line until the method decodes them, so a 1 MiB template is never copied into a tree. |
| Client | `client/Nip5fClient`, `client/NostrSignerSocket` | One socket, reopened after it drops; responses matched by id; `onSecret` hands the secret to the app to store. Signed events are verified and must be the template asked for: same account, kind, `created_at`, content and tags (an unsigned private zap, signed by a throwaway key by design, is checked for its kind only). |
| Signer | `server/Nip5fSignerServer`, `server/Nip5fSession`, `server/Nip5fSignerHost` | Validates the wire (lowercase hex keys, exact template, account last, error codes), issues and checks secrets, answers concurrently. Every decision (which account, ask or not, where logins live) is the host's. |
| Socket | `transport/*` (common), `UnixSocketConnector` / `UnixSocketListener` (jvmMain) | JDK 16+ `UnixDomainSocketAddress`: Linux, macOS, Windows 10+. Android and native have no transport yet. Non-blocking channels: a write goes out on the caller's thread when the socket has room and waits on IO only when it doesn't; reads wait in a `Selector` on the read loop's IO thread. See "Latency". |

Secrets never reach the host: a client is named by `sha256(secret)`, so a host stores hashes only.
A client that presents no secret, or an unknown one, is new and gets a fresh secret beside the result
of its first successful login; a known one is never given another.

## Latency

A `ping` round trip was 180-250 us on a 4-core cloud VM where a bare two-thread socket echo takes
31 us. Each `withContext(Dispatchers.IO)` from `Default` costs about 10 us there and each handoff
between threads about 15 us, and a request crossed six or seven. Now (`Nip5fThroughputBench`,
`NIP5F_BENCH=1`):

- Read loops (the session's, the client's) run on IO, so reading a line needs no hop.
- The session answers a request up to 16 KiB on the thread that read it until the answer waits on
  something, but only when no other request is already buffered behind it
  (`Nip5fConnection.hasBufferedInput`). A larger one (CPU-heavy hashing and signing), or one with
  more waiting, goes to `Default`, so requests a client sends together are signed in parallel.
  Answering every small one inline signed a burst one at a time, because a local signature never
  suspends: 16 in flight took 95 us each, now 46-52 us (the in-process floor on 4 cores is 21 us).
- Writes go out on the caller's thread when the socket has room (non-blocking channel), instead of
  hopping to IO and back.

That leaves two socket wake-ups and one handoff back to the caller: 70 us from a `Default`
coroutine, 26 us each with 16 in flight.

The handoff is the expensive part. On that VM waking a sleeping thread costs about 13 us, against
2.5 us for the system calls and copies of a whole round trip (`Nip5fThroughputBench.wakeups`). And
for a caller on `Dispatchers.IO`, which is where Amethyst signs (`launchSigner`), it was far worse:
a reply that the client's reader handed over took 240-260 us, because the reader resumed the
caller from an IO thread that then blocked on the socket again. So the client has no read loop of
its own any more. A request made from IO with nobody else reading reads its own answer, on its own
thread: 38-44 us a ping, 105-116 us a `sign_event` (was 347-361). From any other dispatcher a
caller would only hop to IO to wait and back, so there a reader on IO runs while requests wait, and
stops when none do. That costs a lone `Default` or `runBlocking` request 8-20 us more than a reader
that was always there; with several in flight it is the same as before.

With nothing reading an idle socket, a signer that went away is found by the next request's
write, which failed and never left, so it goes again on a new connection. Since the request that
reads can be cancelled, a cancelled read loses nothing: half a line stays for the next read, and a
whole line taken off the socket as the read was cancelled (`runInterruptible` drops such a result)
waits for the next one, then goes to its request even if the reader is cancelled. A non-blocking
channel also stays open when a cancelled read is interrupted, which a blocking one did not.

Several requests from IO still cost more than from `Default` (about 69 us each against 41 with 16
in flight): the first reads for everyone and resumes the others from a thread that goes back to
block on the socket. The reader yields before blocking again when it just handed answers out, which
took that from 87 to 68 us.

The session's answers stay on `Default`. Answering on IO, beside the read loop, made bursts twice as
slow (16 pings 418 to 925 us, 16 signatures 782 to 1091 us) and did nothing for phones, where the
risk with `Default` is a blocked thread: it has as many threads as cores, two on some phones. So
nothing in NIP-5F blocks there. Socket reads, accepts and full-buffer writes run on IO, the client
never blocks its caller's thread, and `Nip5fSignerHost` says its callbacks must suspend: a host that
reads a disk or waits for the user wraps that in `withContext(Dispatchers.IO)`, or holds back every
other request.

## Concurrency tests

`Nip5fConcurrencyStressTest` runs requests from IO, `Default`, a one-thread `Default`, a single
thread, `Unconfined` and `runBlocking` at once, of every method and size, some timing out, and
checks that each gets its own answer and that every client ends idle. Others cancel half of 24
waiting requests, close the client or restart the signer in the middle of traffic, hold 200 requests
waiting from a one-thread dispatcher while checking that no thread is blocked, and have a signer
sign something other than what was asked. `NIP5F_STRESS_ROUNDS` and `NIP5F_STRESS_SEED` run it
longer or differently. At 10 rounds it found four races, each now pinned by a test in
`Nip5fSocketSignerTest`:

- A read cancelled just as it took a line lost the line (`readsCancelledAtAnyMomentLoseNoLine`).
- A write cancelled after the socket took part of a large line left half of it on the wire, and the
  next request was glued to it (`aWriteCancelledHalfwayStillSendsTheWholeLine`). The rest of a line
  now goes out whatever happens to its caller; only `close()` stops it.
- `close()` while one request read for others left them waiting for a reader that never came
  (`aClientClosedWhileAnAnswerArrivesFailsTheOtherRequests`).
- A signer stopped while it accepted a client left that socket open, and the client waited out the
  greeting (`aSignerStoppedWhileClientsConnectLeavesNoneWaiting`).

Each stress test was also checked against a planted bug: an answer given to the wrong request, a
cancelled reader that hands the socket to nobody, a caller that blocks its thread, and a signer's
event accepted unchecked.

## Several signers on one computer

NIP-5F names one socket per user (`~/.local/share/nostr/signer.sock`, or `$NOSTR_SIGNER_SOCKET`),
and says a signer MUST NOT take over a socket another signer listens on. So at most one signer is
the computer's signer at a time; the rest have to stay off it.

What `UnixSocketListener.bind` does about it:

1. Takes an exclusive `signer.sock.lock` (`FileChannel.tryLock`). Held: another process (or this
   one) that binds through Quartz serves there, so `Nip5fSocketInUseException`. This also orders two
   signers that start at the same moment: without it, both would find a stale socket, both delete it,
   and the second would delete the first's live one.
2. Connects to the socket if the file exists. An answer means some signer, Quartz or not, listens
   there: `Nip5fSocketInUseException`. A refused connection means a signer died without cleaning up;
   the file is removed.
3. Binds, then sets the folder `0700` and the socket `0600` where the file system has POSIX
   permissions. Closing removes the socket.

What that means for users:

- **Amethyst and another signer.** Whichever starts first serves. Amethyst's switch then reads
  "another signer is already running at …" with a Try again button; nothing is taken over. Clients
  keep reaching the first one.
- **Two Amethyst processes** (a second profile, a dev build): the second shows the same notice.
- **A signer elsewhere.** A program started with `NOSTR_SIGNER_SOCKET` reaches a signer at another
  path; everything else keeps the default one. Amethyst honours the variable both to serve and to log
  in, so starting it with the variable makes it serve, or log in, there.
- **Amethyst logging in to itself.** With Amethyst serving, its own "Login with a signer on this
  computer" reaches its own socket. That is harmless: accounts that sign through a local signer are
  never offered to programs (no loop), and a login that hands back an account whose key Amethyst
  already keeps switches to that account instead of saving a socket login over it (which would drop
  the key).
- **Several accounts in one signer** are NIP-5F's own model: `get_public_key` asks which account,
  and every request names it.

Not solved, and not solvable from inside a signer: two signers that each refuse to start leave the
user to pick one; and any program running as the user can read another's secret, so a secret only
tells programs apart, it doesn't authenticate them. The JDK gives a socket's peer user but not its
process, so Amethyst can't show the caller's command line as the spec suggests.

## Amethyst's side

- Login: `AccountSettings.localSignerSocket` / `localSignerSecret` (encrypted account secrets);
  `AccountCacheState` builds a `NostrSignerSocket` per account, with its own client secret.
  Logging the account out sends `disconnect`.
- Signer: `LocalSignerHost` puts programs in the Connected Apps ledger as `nip5f:<account>:<clientId>`,
  with NIP-46's trust levels and consent windows. Login is the `nostrconnect://` consent, asked for
  each eligible account in turn (the one on screen first) until the user connects one. The switch
  lives on the Nostr Signer screen; the app stays in the tray while it serves.

## Interop with older-draft signers (tested against Amber desktop)

Amber desktop implements the closed draft (nips#1862), which differs from PR 2565 in ways a client
hits:

- `get_public_key` takes `[account?]`, so the permissions array is error 3. `Nip5fClient` asks
  again without permissions on error 3, so the login still works and the user grants access in
  the signer's own prompt.
- No `disconnect` (error 2): Amethyst logs it and finishes the logout locally.
- An unknown client gets error 5, not 4, so `ping` throws instead of returning false; callers
  treat it as "keep the login, this request failed".
- npub accounts are accepted; 32-byte secrets.

Verified end to end in Amethyst Desktop: login through Amber's approval, relay AUTHs signed,
a declined request surfacing as `ManuallyUnauthorizedException`, the login kept across a restart,
and logout. amy (`amy signer`) serves PR 2565 as written and passes the same flow.
