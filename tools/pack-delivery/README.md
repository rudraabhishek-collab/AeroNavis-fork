# Static region delivery and offline recovery

Issue #26 · FR-004 · NFR-003 · AN-060 · M2

## Reproduce

Run from the repository root with Python 3.10+, JDK 17+, OpenSSL with
`req -addext`, and the Android Gradle wrapper. Allow loopback connections.
Gradle may need to fetch dependencies on the first run.

```sh
python3 -u tools/pack-delivery/verify.py -v
```

The command builds the [#24 transfer worker](../../android/core/storage/transfer/README.md)
and compiles a test-only Java caller. Each transfer attempt starts a fresh JVM.
The script creates a temporary certificate with an IP subject alternative name,
trusts it only in the probe, and serves [#23 builder](../pack-builder/README.md)
outputs on an ephemeral port on 127.0.0.1. Hostname checks remain enabled.
Temporary keys, packs and working directories are removed on exit.

## Signed fixture inventory

Every release contains the nine synthetic assets (552 bytes expanded), the
original compact manifest including its final newline, and detached signature.
Each ZIP is 3,498 bytes with fixed entry timestamps. The script prints the
full ZIP SHA-256 values. These prefixes identify the observed fixtures.

| Release | Key ID | ZIP SHA-256 prefix | Purpose |
| --- | --- | --- | --- |
| v1 | old | ae16d60fa5139883 | Local installation and signed stale replay |
| v2 | old | d3fb727a3f686e23 | Resume during overlap and reject after retirement |
| v3 | new | 95b3dfd8e73c6d6c | Rotation, replacement, outage and retry |
| v4 | new | 0a1738b7a1a9f879 | Wrong signing secret for an allowed ID |
| v5 | new | 6d797fcc832f8a6f | Correctly signed obsolete schema 0.9.0 |

Use the synthetic HMAC signer only for tests. For rotation, distribute trust
in the new publisher key before switching signers. Accept both during the
overlap, then remove the retired key from the **new delivery** allowlist.
The test rechecks v1 with its original fixture key under a separate local
recovery policy. Emergency key compromise and production trust provisioning
are outside this exercise.

## HTTPS contract

Use immutable locations under
`https://127.0.0.1:<port>/packs/in-del-pragati-v1/v<N>/`.
The test supplies the expected region, version, size and release floor directly.
Manifest probes check the static origin separately. The worker verifies the
embedded manifest and signature before handing off extracted assets.

| Request | Expected and observed response |
| --- | --- |
| GET manifest.json or manifest.sig | 200, quoted SHA-256 ETag, public max-age 31536000 and immutable |
| Repeat with matching If-None-Match | 304, same validator, empty body |
| GET pack.zip with identity encoding | 200, Content-Length 3498, Accept-Ranges bytes, strong ETag |
| GET pack.zip with Range bytes=731- | 206, Content-Range bytes 731-3497/3498, 2767 remaining bytes |
| Same range with changed ETag | Discard response, issue unconditional GET, receive 200 |
| Origin maintenance | 503 |
| Stopped listener | No HTTP response |

The range handler deliberately supports only the tested offset. A simulated
bad cache changes the first 731 bytes while preserving total length. This is
fault injection. A publisher must never overwrite an immutable version.
The worker checks schema 1.0.0, graph format synthetic-car-graph-v1, minimum
app version against 0.1.0, release order, paths, sizes and asset hashes.

## Recovery matrix

Observed on macOS with Python 3.15.2, OpenSSL 4.1.0, JDK 25.0.3 and Gradle
9.1.0. Every row matched the expected outcome. Each slot is independent
except where the table calls out a retry. All update attempts left the
installed v1 file inventory and hashes unchanged.

| Boundary | Worker outcome | Disk state |
| --- | --- | --- |
| Local v1 import, floor 0 | STAGED 1 without HTTP | Move verified directory to simulated installation |
| Truncate v2 response at byte 731 | INTERRUPTED | Prefix and checkpoint at 731, no verified output |
| Resume v2 with matching validator | STAGED 2 | Exact builder files, partial and checkpoint removed |
| Replace corrupt v3 prefix with new validator | STAGED 3 after fresh GET | Only correct v3 files retained in verified directory |
| Replay v1 at trusted floor 2 | RELEASE | No candidate, partial or checkpoint |
| Retired v2 key or wrong v4 signature | SIGNATURE | No candidate, partial or checkpoint |
| Signed v5 with obsolete schema | INCOMPATIBLE | No candidate, partial or checkpoint |
| Retry interrupted v3 during 503 | RESPONSE | Partial and checkpoint discarded |
| Retry after 503 with new key only | STAGED 3 | Full verified v3, no partial or checkpoint |
| Stop server after another interrupted v3 | INTERRUPTED | Original 731 bytes and checkpoint retained |

No incomplete expansion survived any attempt. The worker may retain an empty
slot and lock file. A fresh isolated Python process blocks socket operations
with an audit hook and confirms socket creation fails. Immediately after local
import, during 503 and after shutdown, it reverified v1, found Pragati,
routed A–B–D–C around the forbidden turn and read ODbL attribution.

**Local recovery** keeps one already verified snapshot pinned for the trip.
Never lower the trusted release floor to reopen local data. **Publisher
rollback** requires republishing corrected or previously good assets under
a new immutable version with a higher signed sequence.

The directory move simulates #31. This test covers the real JVM transfer
worker and Python offline reader. Android activation, device networking,
rendering and performance measurement (#58) remain separate checks.
