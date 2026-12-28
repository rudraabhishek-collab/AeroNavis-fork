# Versioned Regional Pack Builder & Signed Manifest (`tools/pack-builder/`)

Deliverables for **Issue `#23` (`[24/70 P0] Prepare a versioned regional pack and signed manifest`)** under Milestone **M2**.

- **Owner:** `@shahkhushi0307`
- **Reviewer:** `@rudraabhishek-collab`
- **Requirements:** `FR-004`, `NFR-003`, `AN-023`, `M2`
- **Related:** [docs/BACKEND_DATABASE_SCHEMA.md](../../docs/BACKEND_DATABASE_SCHEMA.md) · [docs/coverage/RIGHTS.md](../../docs/coverage/RIGHTS.md) · [tools/routing-evaluation/README.md](../routing-evaluation/README.md)

## 1. Documented Pack Inputs

Every regional pack bundles all 9 required assets from the same dated source snapshot:

| Asset Key | Relative Path | Purpose |
|---|---|---|
| `tiles` | `tiles/region.pmtiles.json` *(or `.mbtiles` in real build)* | Offline vector tiles |
| `style` | `style/style.json` | MapLibre style rules |
| `glyphs` | `glyphs/NotoSans-Regular.pbf` | Bundled offline font glyphs |
| `sprites` | `sprites/sprites.json` | Geometric markers & icons |
| `graph` | `routing/car_graph.json` | Routing graph + turn restrictions |
| `name_index` | `search/names.json` | Local place-name & locality index |
| `car_profile` | `routing/car_profile.json` | Vehicle routing profile parameters |
| `maneuver_text` | `routing/maneuvers_en.json` | Offline maneuver prompt templates |
| `license_credits` | `ATTRIBUTION.txt` | OSM ODbL 1.0, OFL 1.1 & MIT notices |

## 2. Android Reader Compatibility Table

| Manifest Field | Current Contract | Reader Rule |
|---|---|---|
| `schema_version` | `"1.0.0"` | Reject if unsupported |
| `minimum_app_version` | `"0.1.0"` | Reject if `app_version < minimum_app_version` |
| `graph_format` | `"synthetic-car-graph-v1"` *(real engine pending `#14` device trial)* | Reject if reader does not support `graph_format` |
| `release_sequence` | Monotonic integer (`>= 1`) | Reject downgrade (`new_seq < installed_seq`) |
| `manifest.sig` | Detached signature over canonical `manifest.json` | Reject if signature verification fails |

> **Signing Boundary:** Production signing keys must live outside Git and client apps. Synthetic fixtures use an isolated test `ManifestSigner` boundary only.

## 3. Verification Command

```bash
python3 -m unittest discover -s tools/pack-builder -v
```
