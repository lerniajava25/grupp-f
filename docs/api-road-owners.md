# Road owners: road cases on state roads go to Trafikverket

Not every road belongs to the municipality. State roads (E6, E20, road 40, …) are maintained by
Trafikverket, so a pothole there should go to Trafikverket, not the municipality. KommunFix knows
who maintains every road in **Göteborg and Härryda** from Trafikverket's road database NVDB.

Implementation: `se.kommunfix.road` (`RoadOwnerService` → `RoadSegmentRepository`, table
`road_segments`) finds the road; `se.kommunfix.cases` (`CaseService`) decides the recipient.
Migration: `V8__road_owners.sql`.

## The rules

Decided 2026-12-16 (approved, do not change without a new decision):

| | Recipient |
|---|---|
| Category **not** about roads (parks, trees, graffiti, litter, water, other) | The municipality, as before. No road is looked up. |
| Road category (`Gator och vägar`, `Gatubelysning`, `Skyltar och trafiksignaler`, `Snö och halka`) and **no road within 25 m** | The municipality. |
| Road category, nearest road within 25 m is **state** (`STATE`, statlig) | **Trafikverket** (`trafikverket@kommunfix.example`). |
| … **municipal** (`MUNICIPAL`, kommunal) | The municipality. |
| … **private** (`PRIVATE`, enskild, e.g. a road association) | The municipality, with a note in the email that the road is privately maintained, and the user is told in the form and the receipt. |
| … owner **unknown** (a type NVDB may add later) | The municipality. |

- **Nearest road within 25 m** of the case's position, measured in metres along the ground. Of two
  segments at the same distance the one with the lowest id wins, so the answer is always the same.
- The road is looked up **once, when the case is created**, and stored on the case
  (`cases.road_owner`, `cases.road_number`). The recipient shown before sending, in the receipt and
  in the email is therefore always the same, even if the road data is updated later.
- **Outside Göteborg and Härryda there is no road data**: every case goes to its municipality.
- Like every other address, Trafikverket's is a placeholder in the test domain `kommunfix.example`:
  `RecipientGuard` refuses anything else, and the email lands in MailDev.

## What the user sees

Before sending, the form asks `POST /api/recipients/lookup` ([api-cases.md](api-cases.md)) when a
road category and a place are chosen, and shows e.g. **"Skickas till Trafikverket (väg 40)"**. It
asks again when the category or the place changes. The receipt shows the same recipient from the
case object's `recipient`, and the status texts say "Trafikverket" instead of "kommunen".

Road numbers are written as on the signs: `40` becomes "väg 40", a European road stays `E6` or
`E6.20`, and two roads sharing a stretch are joined: "väg 27/40".

## The email

Trafikverket and the municipality get the road in the email (only for a road case with a road
within 25 m; other emails are unchanged):

```
Rubrik: Potthål
Kategori: Gator och vägar
Mottagare: Trafikverket
Kommun: Härryda
Väg: 40
Väghållare: statlig (Trafikverket)
```

On a private road the municipality also gets, right at the top:

```
Obs! Vägen sköts av en enskild väghållare (till exempel en vägförening), inte av kommunen.
Ärendet skickas ändå till er, så att ni kan hänvisa det vidare.
```

## Storage

Table `road_segments` (`V8__road_owners.sql`):

| Column | Type | Rule |
|--------|------|------|
| `id` | `integer` | Primary key, given by the generator in a fixed order. |
| `owner` | `varchar(16)` | `STATE`, `MUNICIPAL` or `PRIVATE` (CHECK); `NULL` = unknown. |
| `road_number` | `varchar(32)` | As on signs: `E6`, `E6.20`, `40`, `574.01`; several numbers on a shared road joined with `/` (`27/40`); `NULL` for most streets. |
| `geom` | `geography(LineString, 4326)` | WGS84, so distances are in metres. Spatial (GiST) index. |

V8 also adds `road_owner` (same CHECK) and `road_number` to `cases`.

The rows are only read by the backend; the application never changes them. In V8: 55,347
segments (3,808 state, 33,486 municipal, 18,053 private), 13 MB.

## Data source and licence

**NVDB (Nationell vägdatabas), © Trafikverket**, downloaded from
[Lastkajen](https://lastkajen.trafikverket.se/) as the county package for Västra Götaland in
GeoPackage format ("Västra_Götalands_län_GeoPackage.zip", data as of 2026-12-15). Licence:
[CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/deed.sv): no conditions, but we name
the source anyway. **The data has been processed:**

- only the layers `NVDB_DK_O_2_Vaghallare` (road owner type) and `NVDB_DK_O_111_Vagnummer` (road
  number) are used, and only the road owner type and the road number are kept: no owner names or
  organisation numbers;
- road segments are cut where the road number changes (both layers are linear references on
  NVDB's road links), and only segments that touch Göteborg or Härryda (borders from V5) are kept;
- coordinates are transformed from SWEREF 99 TM (EPSG:3006) to WGS84 (EPSG:4326) and rounded to 6
  decimals (about 0.1 m).

The raw file (1.4 GB) is never stored in the repository.

## Updating the data

```bash
scripts/road-owners/generate-migration.sh <path>/Västra_Götalands_län_GeoPackage.zip \
  backend/src/main/resources/db/migration/V<next>__update_road_owners.sql
```

Needs Docker (the PostGIS image from `docker-compose.yml` and a pinned GDAL image for `ogr2ogr`).
It takes a few minutes, writes the SHA-256 and the data date into the header, and **refuses to write
the file** unless every segment is valid, all three owner types are present and the known points
in `scripts/road-owners/check-known-points.sql` are right.

A data update is a **new** migration with the next free number, never an edit of V8
(`migration-guard`). The generated file starts with V8's `CREATE TABLE`/`ALTER TABLE` statements:
for an update, replace them by `DELETE FROM road_segments;` and keep the `INSERT`s, and drop the
`CREATE INDEX` at the end (the index already exists). Cases keep the road they were created with.

To cover more municipalities, add them to `MUNICIPALITIES` in the script (and, outside Västra
Götaland, the county packages they are in), add known points for them, and generate a new
migration.

## Checking the data

`RoadOwnerKnownPointsTest` runs the known points of `check-known-points.sql` against the real V8 on
every build: E6.20 and E20 in Göteborg, road 40 and the shared roads 27/40 in Härryda, a municipal
street and a private road in each municipality (all within a metre of the road), and Delsjön and
Stockholm, which have no road in the data within 25 m.
