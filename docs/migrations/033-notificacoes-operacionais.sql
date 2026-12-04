BEGIN;
ALTER TABLE outbox_notificacao ADD COLUMN mensagem varchar(255);
CREATE TABLE observacao_destino_viagem (
    viagem_id bigint PRIMARY KEY REFERENCES viagem(id),
    inicio_em timestamp with time zone,
    ultimo_em timestamp with time zone,
    ordem_revisao bigint NOT NULL,
    CHECK ((inicio_em IS NULL) = (ultimo_em IS NULL))
);
COMMIT;
