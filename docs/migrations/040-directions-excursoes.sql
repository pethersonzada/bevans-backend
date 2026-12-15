BEGIN;
-- Numeração provisória desta branch independente. Reconciliar para 040 após #140.
-- Não alterar tabelas de viagens regulares.
CREATE TABLE IF NOT EXISTS mapbox_excursao_navegacao (
    execucao_id bigint PRIMARY KEY REFERENCES execucoes_excursao(id) ON DELETE CASCADE,
    consultas bigint NOT NULL CHECK (consultas>=1),
    proxima_consulta_em timestamptz NOT NULL,
    tokens numeric NOT NULL DEFAULT 3 CHECK(tokens>=0 AND tokens<=3),
    tokens_atualizados_em timestamptz
);
CREATE TABLE IF NOT EXISTS mapbox_excursao_directions_lease (
    execucao_id bigint PRIMARY KEY REFERENCES execucoes_excursao(id) ON DELETE CASCADE,
    titular uuid NOT NULL, vence timestamptz NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_mapbox_excursao_lease_vence ON mapbox_excursao_directions_lease(vence);
CREATE TABLE IF NOT EXISTS mapbox_excursao_directions_recibo (
    execucao_id bigint NOT NULL REFERENCES execucoes_excursao(id) ON DELETE CASCADE,
    request_id uuid NOT NULL, fingerprint char(64) NOT NULL, titular uuid NOT NULL, vence timestamptz NOT NULL,
    PRIMARY KEY(execucao_id,request_id,fingerprint)
);
CREATE INDEX IF NOT EXISTS idx_mapbox_excursao_recibo_vence ON mapbox_excursao_directions_recibo(vence);
CREATE TABLE IF NOT EXISTS mapbox_excursao_directions_identidade (
    execucao_id bigint NOT NULL REFERENCES execucoes_excursao(id) ON DELETE CASCADE,
    request_id uuid NOT NULL, fingerprint char(64) NOT NULL, vence timestamptz NOT NULL,
    PRIMARY KEY(execucao_id,request_id)
);
CREATE INDEX IF NOT EXISTS idx_mapbox_excursao_identidade_vence ON mapbox_excursao_directions_identidade(vence);
COMMIT;
-- Rollback: desativar APP_MAPBOX_EXCURSION_NAVIGATION_GATEWAY_ENABLED e reverter código; preservar contadores.
