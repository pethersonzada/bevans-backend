BEGIN;
-- Coordenação entre instâncias, sem persistir coordenadas ou geometria de rota.
CREATE TABLE IF NOT EXISTS mapbox_directions_lease (
    viagem_id bigint PRIMARY KEY REFERENCES viagem(id) ON DELETE CASCADE,
    titular uuid NOT NULL,
    vence timestamptz NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_mapbox_directions_lease_vence ON mapbox_directions_lease(vence);
CREATE TABLE IF NOT EXISTS mapbox_directions_recibo (
    viagem_id bigint NOT NULL REFERENCES viagem(id) ON DELETE CASCADE,
    request_id uuid NOT NULL,
    fingerprint char(64) NOT NULL,
    titular uuid NOT NULL,
    vence timestamptz NOT NULL,
    PRIMARY KEY (viagem_id,request_id,fingerprint)
);
CREATE INDEX IF NOT EXISTS idx_mapbox_directions_recibo_vence ON mapbox_directions_recibo(vence);
CREATE TABLE IF NOT EXISTS mapbox_directions_identidade (
    viagem_id bigint NOT NULL REFERENCES viagem(id) ON DELETE CASCADE,
    request_id uuid NOT NULL,
    fingerprint char(64) NOT NULL,
    vence timestamptz NOT NULL,
    PRIMARY KEY (viagem_id,request_id)
);
CREATE INDEX IF NOT EXISTS idx_mapbox_directions_identidade_vence ON mapbox_directions_identidade(vence);
COMMIT;
-- Rollback: desligar APP_MAPBOX_DIRECTIONS_DISTRIBUTED_LEASE_ENABLED, reverter código.
-- Somente depois, e em janela autorizada, DROP TABLE mapbox_directions_identidade, mapbox_directions_recibo, mapbox_directions_lease;
