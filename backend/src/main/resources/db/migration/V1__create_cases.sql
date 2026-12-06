-- Cases reported by citizens (se.kommunfix.cases.Case). No owner column yet: it comes with login
-- in a later migration. The position is plain WGS84 decimal degrees; a PostGIS geometry column
-- comes later. category and status hold enum names (Category, CaseStatus). The id is generated
-- by the application, not the database.
-- Never edit this file once merged: add a new migration instead (AGENTS.md 4a).
CREATE TABLE cases (
    id          uuid             NOT NULL,
    title       varchar(100)     NOT NULL,
    description varchar(1000)    NOT NULL,
    category    varchar(32)      NOT NULL,
    latitude    double precision NOT NULL,
    longitude   double precision NOT NULL,
    image_key   uuid             NOT NULL,
    status      varchar(32)      NOT NULL,
    created_at  timestamptz      NOT NULL,
    CONSTRAINT cases_pkey PRIMARY KEY (id),
    CONSTRAINT cases_latitude_range CHECK (latitude BETWEEN -90 AND 90),
    CONSTRAINT cases_longitude_range CHECK (longitude BETWEEN -180 AND 180),
    CONSTRAINT cases_status_valid CHECK (status IN ('DRAFT', 'SUBMITTED', 'SENT', 'DELIVERY_FAILED'))
);
