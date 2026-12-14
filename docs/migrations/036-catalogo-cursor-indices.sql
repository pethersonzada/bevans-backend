-- Índices aditivos, sem extensões nem alteração de dados.
BEGIN;
CREATE INDEX IF NOT EXISTS idx_catalogo_cidade_normalizada_id
    ON rotas_publicas(lower(translate(cidade,'áàâãäéèêëíìîïóòôõöúùûüçñýÿÁÀÂÃÄÉÊËÍÌÎÏÓÒÔÕÖÚÙÛÜÇÑÝŸ','aaaaaeeeeiiiiooooouuuucnyyaaaaaeeeeiiiiooooouuuucnyy')),id)
    WHERE publicada AND ativa;
CREATE INDEX IF NOT EXISTS idx_catalogo_categoria_modo_id ON rotas_publicas(categoria,modo,id) WHERE publicada AND ativa;
CREATE INDEX IF NOT EXISTS idx_catalogo_modo_id ON rotas_publicas(modo,id) WHERE publicada AND ativa;
CREATE INDEX IF NOT EXISTS idx_catalogo_turno_normalizado_id
    ON turmas(lower(translate(turno,'áàâãäéèêëíìîïóòôõöúùûüçñýÿÁÀÂÃÄÉÈÊËÍÌÎÏÓÒÔÕÖÚÙÛÜÇÑÝŸ','aaaaaeeeeiiiiooooouuuucnyyaaaaaeeeeiiiiooooouuuucnyy')),id)
    WHERE NOT excluido AND capacidade IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_catalogo_dia_rota ON rota_publica_dias(dia,rota_id);
CREATE INDEX IF NOT EXISTS idx_catalogo_ocupacao_turma ON aluno_turma(turma_id) WHERE status='APROVADO' AND NOT excluido;
COMMIT;
-- Recuperação: manter índices ao voltar a aplicação; não há mudança de contrato legado.
