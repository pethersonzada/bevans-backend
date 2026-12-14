BEGIN;
CREATE TABLE conclusoes_paradas (
    operacao_id bigint NOT NULL REFERENCES operacoes_viagem(id) ON DELETE CASCADE,
    chave varchar(120) NOT NULL,
    revisao bigint NOT NULL CHECK (revisao >= 0),
    PRIMARY KEY (operacao_id, chave)
);
COMMIT;
