-- Aplicar após backup e auditoria de códigos duplicados; não altera dados silenciosamente.
BEGIN;
CREATE UNIQUE INDEX IF NOT EXISTS uq_turmas_codigo_convite_ativo
    ON turmas (codigo_convite) WHERE excluido = false AND codigo_convite IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_presencas_turma_data ON presencas (turma_id, data);
CREATE INDEX IF NOT EXISTS idx_aluno_turma_aluno_status ON aluno_turma (aluno_id, status);
CREATE INDEX IF NOT EXISTS idx_viagem_turma_id_desc ON viagem (turma_id, id DESC);
COMMIT;
