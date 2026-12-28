# Local destination search (#32)

FR-005 · NFR-003 · AN-031 · M3

## Preview handoff to #45

The trip coordinator owns one [region lease](../../storage/regions/README.md)
for the session. Open the adapter once after pinning. No location permission,
network, or current pose is required. Keep attribution with the same snapshot.

```kotlin
val search = LocalSearch.open(lease, canDisplay, resolveNode)
val session = SearchSession(scope, search)
val revision = session.submit(query)
// Observe session.state and render only the latest revision.
val destination = search.select(chosenPlace.id) // or search.validate(droppedPin)
val preview = search.manualPreview(manualStart, destination)
```

Use only a ready pair for routing. Keep the accepted start while the driver
corrects a rejected destination. Display the rejection explanation. When
leaving the trip, close the search session, detach readers and release the
lease. A new pin requires a new adapter. Treat a missing or changed manifest
as a region failure. Never switch packs to complete a lookup.

- The name index is checked against the pinned manifest before loading.
  Each row needs a name, locality and stable ID (or unique graph node).
  IDs include the manifest digest to prevent selection across releases.
- Search matches the primary name and optional `name:en` and `name:hi`
  aliases. Unicode NFKC, locale-independent lowercasing and whitespace and
  punctuation normalization preserve Hindi vowel marks. Exact matches rank
  before prefixes and substrings. Ties use name, locality and ID.
- Pass a local font support check as `canDisplay`. Show the first supported
  alias and flag unavailable glyphs. The host handles actual font shaping.
- The [synthetic example](src/test/resources/preview.json) extends the pilot
  with optional WGS84 `point` arrays in longitude, latitude order. For
  node-only records supply a lookup against the same snapshot. The current
  #23 graph has no node coordinates. Without a resolved point, offer a
  manual pin. Never infer coordinates from the region centre.
- Both selection paths use the manifest polygon. The exterior includes its
  edges and corners. Hole interiors and hole edges are excluded. This is a
  local planar test for a single polygon without antimeridian crossings.
  Checking endpoint coverage does not establish route coverage.
- Distinguish Empty, MissingIndex and InvalidIndex. A fully missing required
  asset at installation already fails #31 verification. The index and font
  failure tests simulate loss after pinning, before adapter creation.
- A new query cancels its predecessor. Publication also checks the revision
  under the same lock. Keep timing diagnostics to elapsed time and counts.
  Do not log queries, place labels, paths or endpoint coordinates.

## Verification

From the Android Gradle root, run the JVM tests and, on macOS, repeat them
with network access denied to the entire JUnit process.

```sh
./gradlew --configure-on-demand :core:maps:search:test
./gradlew --configure-on-demand :core:maps:search:offlineTest
```

The tests build signed synthetic packs in memory, stage them through #24
and pin actual #31 Room snapshots. All nine passed in both modes on macOS,
JDK 25.0.3, Gradle 9.1.0. Observations matched the following expectations.

| Scenario | Result |
| --- | --- |
| Duplicate names and Hindi alias | Distinct East and West rows with stable identifiers |
| Missing glyphs | English fallback or missing-glyph flag |
| Empty, missing and modified index | Separate outcomes |
| Pin or selected place in hole | Rejected, manual start retained |
| Concave pilot boundary | All six repository point cases matched |
| Late completion and region update | Latest query retained and stale selection rejected |

The network-denied run measured **17.916 µs p95** across 200 warm lookups
after 20 warmups on five synthetic records. This measures in-memory lookup
only. Session completion also reports elapsed nanoseconds from submission.
The 250 ms p95 target still needs a representative index, Android hardware
and end-to-end measurement. UI rendering and route execution remain with #45.
