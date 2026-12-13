-- La base se crée à part (psql ne peut pas changer de base au milieu d'un script sans \c) :
--   CREATE DATABASE escapin;
--   \c escapin

-- Nécessaire pour le type GEOGRAPHY
CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TYPE visibility_type AS ENUM ('friends', 'private', 'public');
CREATE TYPE provider_type AS ENUM ('google', 'github', 'apple', 'us');
CREATE TYPE media_kind AS ENUM ('avatar', 'banner', 'pin_photo', 'voyage_cover');

CREATE TABLE users (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username text NOT NULL,
    email text,
    password_hash text,
    name text,
    surname text,
    home_city text,
    avatar_media_id uuid,
    banner_media_id uuid,
    terms_accepted_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX users_username_lower_key ON users (lower(username));
CREATE UNIQUE INDEX users_email_lower_key ON users (lower(email)) WHERE email IS NOT NULL;

ALTER TABLE users
    ADD CONSTRAINT users_username_format CHECK (username ~ '^[A-Za-z0-9_.]{3,30}$');

CREATE TABLE auth_provider (
    user_id BIGINT NOT NULL REFERENCES users(id),
    provider provider_type NOT NULL,
    provider_uid text NOT NULL,
    PRIMARY KEY (provider, provider_uid)
);

CREATE TABLE media (
    id uuid NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    owner_user_id BIGINT NOT NULL REFERENCES users(id),
    kind media_kind NOT NULL,
    storage_key text NOT NULL,
    thumbnail_key text,
    width integer NOT NULL CHECK (width > 0),
    height integer NOT NULL CHECK (height > 0),
    size_bytes integer NOT NULL CHECK (size_bytes > 0),
    mime_type text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX media_owner_kind_idx ON media (owner_user_id, kind);

ALTER TABLE users
    ADD CONSTRAINT users_avatar_media_fk FOREIGN KEY (avatar_media_id) REFERENCES media(id) ON DELETE SET NULL,
    ADD CONSTRAINT users_banner_media_fk FOREIGN KEY (banner_media_id) REFERENCES media(id) ON DELETE SET NULL;

-- Créée avant pin car pin la référence
CREATE TABLE trip (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    title text NOT NULL,
    start_date date,
    end_date date,
    cover_media_id uuid REFERENCES media(id) ON DELETE SET NULL
);

CREATE TABLE pin (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    trip_id BIGINT REFERENCES trip(id),
    title text NOT NULL,
    description text,
    place text,
    country_code text,
    latitude double precision NOT NULL,
    longitude double precision NOT NULL,
    -- Point géographique calculé automatiquement depuis lat/long (pour les requêtes de distance PostGIS)
    geom GEOGRAPHY(Point, 4326) GENERATED ALWAYS AS (
        ST_SetSRID(ST_MakePoint(longitude, latitude), 4326)::geography
    ) STORED,
    pin_date date NOT NULL DEFAULT CURRENT_DATE,
    visibility visibility_type NOT NULL,
    favorite boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE pin_media (
    pin_id BIGINT NOT NULL REFERENCES pin(id) ON DELETE CASCADE,
    media_id uuid NOT NULL REFERENCES media(id) ON DELETE CASCADE,
    position smallint NOT NULL DEFAULT 0,
    PRIMARY KEY (pin_id, media_id)
);

CREATE INDEX pin_media_pin_position_idx ON pin_media (pin_id, position);

CREATE TABLE friendship (
    sender_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    receiver_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status varchar(20) NOT NULL DEFAULT 'pending'
                CHECK (status IN ('pending', 'accepted')),
    friendship_start_at timestamptz,
    PRIMARY KEY (sender_id, receiver_id),
    CHECK (sender_id <> receiver_id)
);

CREATE TABLE pin_participant (
    pin_id BIGINT NOT NULL REFERENCES pin(id),
    user_id BIGINT NOT NULL REFERENCES users(id),
    PRIMARY KEY (pin_id, user_id)
);

-- Un refresh token = une session (un appareil). Seul le hash SHA-256 est stocké.
-- Chaque refresh révoque l'ancien jeton (revoked_at) et en crée un nouveau.
CREATE TABLE refresh_token (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash text NOT NULL UNIQUE,
    device_name text,
    expires_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    revoked_at timestamptz
);

-- Pour retrouver vite les sessions d'un utilisateur
CREATE INDEX refresh_token_user_id_idx ON refresh_token (user_id);

-- Cache des réponses Nominatim (GET /geocode). Clé : requête normalisée (+ viewbox).
-- Expiration gérée par l'API : 90 j si résultats, 1 j si vide ; l'entrée expirée est écrasée.
CREATE TABLE geocode_cache (
    query_normalized text PRIMARY KEY,
    results jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
