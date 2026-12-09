"""Reads Lantmäteriet's "Kommun, län och rike" GeoPackage and prints SQL that loads it unchanged.

Used by generate-migration.sh; not part of the build. Python standard library only.

Usage: python3 -I gpkg_to_sql.py <file.gpkg> <metadata-out>

Prints to stdout: SQL creating the table lm_raw (code, name, geom) with every municipality's
original geometry (WKB, EPSG:3006). Writes "<rows>\t<newest version date>" to <metadata-out>.
Stops with an error unless the table "kommun" has exactly 290 rows with distinct four-digit codes,
a short name, and a non-empty geometry in SWEREF 99 TM (EPSG:3006).
"""

import re
import sqlite3
import struct
import sys

EXPECTED_ROWS = 290
SWEREF99_TM = 3006
# GeoPackage geometry header: envelope size by the envelope indicator in bits 1-3 of the flags.
ENVELOPE_BYTES = {0: 0, 1: 32, 2: 48, 3: 48, 4: 64}


def fail(message):
    sys.exit("gpkg_to_sql: " + message)


def wkb_of(code, blob):
    """The standard WKB inside a GeoPackage geometry blob, checked to be in EPSG:3006."""
    if blob is None or blob[:2] != b"GP":
        fail(f"{code}: not a GeoPackage geometry")
    flags = blob[3]
    if flags & 0b100000:
        fail(f"{code}: extended GeoPackage geometries are not supported")
    if flags & 0b10000:
        fail(f"{code}: empty geometry")
    byte_order = "<" if flags & 1 else ">"
    srs_id = struct.unpack(byte_order + "i", blob[4:8])[0]
    if srs_id != SWEREF99_TM:
        fail(f"{code}: SRS {srs_id}, expected {SWEREF99_TM}")
    envelope = (flags >> 1) & 0b111
    if envelope not in ENVELOPE_BYTES:
        fail(f"{code}: unknown envelope indicator {envelope}")
    return blob[8 + ENVELOPE_BYTES[envelope]:]


def main():
    if len(sys.argv) != 3:
        fail("usage: gpkg_to_sql.py <file.gpkg> <metadata-out>")
    connection = sqlite3.connect("file:" + sys.argv[1] + "?mode=ro", uri=True)
    rows = connection.execute(
        "SELECT kommunkod, namnkortform, geometri FROM kommun ORDER BY kommunkod"
    ).fetchall()
    codes = [code for code, _, _ in rows]
    if len(rows) != EXPECTED_ROWS or len(set(codes)) != EXPECTED_ROWS:
        fail(f"expected {EXPECTED_ROWS} rows with distinct codes, got {len(rows)}")

    print("DROP TABLE IF EXISTS lm_raw;")
    print("CREATE TABLE lm_raw (code text PRIMARY KEY, name text NOT NULL, geom geometry NOT NULL);")
    for code, name, blob in rows:
        if not re.fullmatch(r"[0-9]{4}", code or ""):
            fail(f"invalid municipality code {code!r}")
        if not name or len(name) > 64:
            fail(f"{code}: missing or too long name")
        wkb = wkb_of(code, blob).hex()
        quoted_name = name.replace("'", "''")
        print(
            f"INSERT INTO lm_raw VALUES ('{code}', '{quoted_name}', "
            f"ST_SetSRID(ST_GeomFromWKB(decode('{wkb}', 'hex')), {SWEREF99_TM}));"
        )

    newest = connection.execute("SELECT max(versiongiltigfran) FROM kommun").fetchone()[0]
    with open(sys.argv[2], "w", encoding="utf-8") as metadata:
        metadata.write(f"{len(rows)}\t{newest}\n")


if __name__ == "__main__":
    main()
