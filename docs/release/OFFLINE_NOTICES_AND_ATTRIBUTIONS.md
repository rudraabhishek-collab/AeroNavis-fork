# Offline Notices & Attribution Source List (`#62`)

**Issue:** `#62` (`[P0 · 32/47] Prepare offline notices and evidence-backed support guide`)

---

## 1. Packaged Offline Notice Resources

The offline notice reader in `:feature:summary` ([NoticeRepository.kt](../../android/feature/summary/src/main/kotlin/org/aeronavis/summary/NoticeRepository.kt)) loads three replaceable plain-text resources directly from the application package with zero network dependency:

| Notice | Packaged Resource | Purpose |
| --- | --- | --- |
| Privacy Notice | [privacy.txt](../../android/feature/summary/src/main/resources/notices/privacy.txt) | Local-first processing, default-off trip summaries, 30-day retention, deletion, and backup exclusion. |
| Terms of Use | [terms.txt](../../android/feature/summary/src/main/resources/notices/terms.txt) | Driver safety responsibility, uncertainty/pause behavior, and offline-first scope. |
| Open-Source & Map Attributions | [attribution.txt](../../android/feature/summary/src/main/resources/notices/attribution.txt) | OpenStreetMap (ODbL), MapLibre Native, GraphHopper, AndroidX Room / SQLite, Kotlin / Jetpack Compose, and MIT License. |

---

## 2. Attribution Source List

| Component / Dataset | License | Notes |
| --- | --- | --- |
| OpenStreetMap map & road data | ODbL 1.0 | Required attribution for offline vector tiles and routing graphs. |
| MapLibre Native | BSD-2-Clause | Offline map rendering engine. |
| GraphHopper | Apache-2.0 | Offline road-network routing engine. |
| AndroidX Room & SQLite Bundled | Apache-2.0 | Local region pack and optional trip summary persistence. |
| Kotlin & Jetpack Compose | Apache-2.0 | Application language and declarative UI toolkit. |
| AeroNavis | MIT | Repository license ([LICENSE](../../LICENSE)). |

---

## 3. Policy & Attribution Review Record

- **Bundled text verification (`#57`):** All three notice documents loaded and scrolled cleanly in 12 direct-load desktop trials ([notices.csv](../validation/device-audit/evidence/notices.csv)).
- **Pending approvals:** Final legal/policy text review, in-app Settings button layout fix at 160% portrait (`#57` P0), and operator support contact publication details remain open in [PUBLICATION_BLOCKERS.md](PUBLICATION_BLOCKERS.md).
