BEGIN;

ALTER TABLE notificacoes
ADD COLUMN IF NOT EXISTS ocultada_em timestamptz;

CREATE INDEX IF NOT EXISTS idx_notificacoes_usuario_visiveis
ON notificacoes(usuario_id,id DESC)
WHERE ocultada_em IS NULL;

COMMIT;
