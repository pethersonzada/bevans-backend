BEGIN;
ALTER TABLE operacoes_viagem ADD COLUMN ordem_roteiro_json text;
ALTER TABLE operacoes_viagem ADD COLUMN ordem_revisao bigint NOT NULL DEFAULT 0;
CREATE TABLE ordens_roteiro (
    escopo varchar(180) PRIMARY KEY,
    ordem_json text NOT NULL
);
COMMIT;
