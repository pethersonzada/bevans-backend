BEGIN;
-- A revisão vigente é operacoes_viagem.ordem_revisao; sua atualização e
-- a reconciliação das decisões ocorrem na mesma transação sob lock da turma.
CREATE TABLE conclusoes_paradas (
    operacao_id bigint NOT NULL REFERENCES operacoes_viagem(id) ON DELETE CASCADE,
    chave varchar(80) NOT NULL,
    concluida boolean NOT NULL,
    PRIMARY KEY (operacao_id,chave),
    CHECK (chave <> 'ORIGEM')
);
COMMIT;
