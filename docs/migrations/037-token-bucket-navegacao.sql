BEGIN;
-- Bucket persistido por viagem: três créditos fracionários, recarga pelo Clock do serviço.
-- Linhas históricas preservam consultas e recebem três créditos na primeira reserva.
ALTER TABLE mapbox_navegacao
    ADD COLUMN IF NOT EXISTS tokens NUMERIC NOT NULL DEFAULT 3 CHECK (tokens >= 0 AND tokens <= 3),
    ADD COLUMN IF NOT EXISTS tokens_atualizados_em timestamp with time zone;
COMMIT;

-- Rollback: PRIMEIRO reverter o código e somente depois aplicar o SQL abaixo.
-- Mantém consultas históricas e proxima_consulta_em, usados pelo código anterior.
-- BEGIN;
-- ALTER TABLE mapbox_navegacao DROP COLUMN IF EXISTS tokens_atualizados_em;
-- ALTER TABLE mapbox_navegacao DROP COLUMN IF EXISTS tokens;
-- COMMIT;
