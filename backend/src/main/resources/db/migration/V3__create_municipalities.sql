-- Municipality registry (se.kommunfix.municipality): Sweden's 290 municipalities, each with its
-- boundary and the address that cases are sent to. This migration only creates the table. The
-- rows come in a later migration, generated from official boundary data.
-- Never edit this file once merged: add a new migration instead (AGENTS.md 4a).

-- V1 and V2 did not need PostGIS. The postgis/postgis image happens to create the extension;
-- this line makes the dependency explicit for every other PostgreSQL server.
CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE municipalities (
    code          varchar(4)                   NOT NULL,  -- kommunkod, e.g. '1480'
    name          varchar(64)                  NOT NULL,  -- e.g. 'Göteborg'
    contact_email varchar(254)                 NOT NULL,
    boundary      geometry(MultiPolygon, 3006) NOT NULL,  -- SWEREF 99 TM, metres
    CONSTRAINT municipalities_pkey PRIMARY KEY (code),
    CONSTRAINT municipalities_code_format CHECK (code ~ '^[0-9]{4}$'),
    -- Until real contact data exists, no row may hold an address that can be delivered to.
    -- Allowing real addresses needs a new migration: a deliberate, approved decision.
    CONSTRAINT municipalities_contact_email_placeholder
        CHECK (contact_email LIKE '%@kommunfix.example'),
    CONSTRAINT municipalities_boundary_valid CHECK (ST_IsValid(boundary))
);

-- Finds the municipality that covers a point without reading every boundary.
CREATE INDEX municipalities_boundary_gix ON municipalities USING gist (boundary);
