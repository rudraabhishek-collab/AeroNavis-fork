# Atomic region selection (#31)

The commit of the Room transaction determines which version a new trip sees.
File publication precedes that transaction. A previous trip keeps its original
directory until all its readers have detached.

## Integration

Open one `RegionRepository` on a background dispatcher. Pass separate private
catalog and #24 staging roots on the same filesystem. The catalog owns
`regions.db`, `catalog.lock` and `packs/<uuid>`. Exclude them from backup.
The platform supplies a Room builder for the exact file path it receives.
The test uses the JVM Room builder and the bundled SQLite driver.

1. Supply a trusted signature verifier for new releases. If key rotation
   requires a different policy for installed snapshots, pass `localVerifier`.
   It must verify the signed bytes. The stored digest also has to match.
2. Pass `releaseFloor(region)` to #24. Treat absent history as unknown unless
   the caller can establish a first installation or a trusted publisher floor.
3. Call `activate(request, staged)` after #24 returns. After process death
   before pickup, call `activate(request)` with the original trusted request.
   This rechecks the exact verified slot. The repository leaves partial
   downloads and checkpoints to #24. Reject invalid staging before moving it.
4. Use `pin(region)` once per planning session. Pass the same snapshot to
   search (#32), routing (#33) and rendering (#35). Keep attribution with it.
   Null means there is no usable region. Never repin individual components
   during a trip. On stop, detach readers and call `lease.close()` in finally.
5. Remove a version explicitly with `remove(region, version)`. This detaches
   metadata in one transaction. The final lease release reclaims its files.
   Close the repository only after all leases are released.

### Reader lifetime

```text
Trip A        pin v1 ───────── use v1 ─────────────── close
                          │                              │
Catalog      active v1 ───┴─ publish v2 → commit v2 ────┼── active v2
                                           │            │
Trip B                                     pin v2 ──────┼── use v2
                                                        │
Removal                              detach v1 ─────────┴── reclaim v1
```

Activation retains the previous version until explicit removal. A file lock
prevents competing repository owners. A mutex serializes pin, activation,
lease release and removal. Paths are private, read-only by caller contract.
If pinned files disappear, invalidate the trip per the [trip contract](../../../../docs/contracts/trip/README.md).

## Room registration and recovery

The [exported schemas](schemas/org.aeronavis.storage.regions.RegionDatabase)
cover the region catalog only. The first schema implements the composite
active pointer from the [storage reference](../../../../docs/database/DATABASE_SCHEMA.md).
The registered 1→2 migration seeds `region_floor` from the maximum of each
region's prior pointer floor and installed sequences, including quarantined
rows. It survives removal of the pointer and all files. Fresh creation and
migration install the same selection, immutability and quarantine guards.

There is no shared Room history database on this branch. The repository
registers `REGION_MIGRATION_1_2` and `REGION_CALLBACK` on its own builder.
Coordinate any future consolidation with #52 against the shared version
history before applying migrations. No transfer or history table is changed.

On open, scan only UUID directories under the dedicated packs root. Remove
unreferenced directories after reading the catalog successfully. Revalidate
signed content and offline checks before pinning. If the current version is
invalid, select a verified fallback and quarantine bad versions in one
transaction. With no fallback, clear the pointer and preserve the floor.
Missing database files beside a packs directory stop opening the catalog.

## Reproduce

From the repository root with JDK 17+ and Gradle wrapper dependencies available:

```sh
(cd android && ./gradlew --configure-on-demand :core:storage:regions:test :core:storage:transfer:test)
python3 tools/pack-delivery/verify.py -v
```

Observed on macOS with JDK 25.0.3, Java 17 target, Gradle 9.1.0, Room 2.7.2
and bundled SQLite driver 2.5.2. Nine region tests, eleven transfer tests
and the separate #26 HTTPS integration test passed.

| Boundary | Expected and observed |
| --- | --- |
| Kill JVM after atomic move, before transaction | v1 selected, unreferenced v2 directory removed |
| Kill JVM after pointer write, before commit | v1 selected, floor 1, no orphan |
| Kill JVM after commit | v2 selected, floor 2, v1 retained |
| Two leases on v1 while v2 activates | New reader sees v2. Old attribution readable until last release |
| Corrupt v2 search index | v1 restored, v2 quarantined, release 2 replay rejected |
| Remove fallback signature | No active pointer, floor still 2 |
| Seed exported v1 with floor 7 and pack 1 | Readable pack retained or missing pack quarantined. Both preserve floor 7 |
| SQLite checks after migration | No foreign key violations, integrity check returned ok |
| Tamper with staging or reject label check | v1 unchanged. A valid slot survives restart for retry |

The process tests use actual JVM termination, without simulating storage
hardware losing power. The pilot checks inspect label resources, search
Pragati and check the legal A–B–D–C path and forbidden A–B–C turn on the
synthetic graph. Device rendering, Android application wiring and filesystem
durability under physical power loss remain unverified.
