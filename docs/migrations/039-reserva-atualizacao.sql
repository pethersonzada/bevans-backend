-- Exclusivo BeVans. Aplicar antes de habilitar APP_UPDATE_MAINTENANCE_ENABLED.
BEGIN;
CREATE TABLE reservas_atualizacao (
 usuario_id bigint PRIMARY KEY REFERENCES usuarios(id) ON DELETE CASCADE,
 pedido uuid NOT NULL,
 expira_em timestamptz NOT NULL,
 fase varchar(16) NOT NULL CHECK (fase IN ('PREPARACAO','CONFIRMACAO'))
);
CREATE TABLE escritas_atualizacao (
 usuario_id bigint NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
 pedido uuid NOT NULL,
 expira_em timestamptz NOT NULL,
 PRIMARY KEY(usuario_id,pedido)
);
CREATE INDEX idx_escritas_atualizacao_expira ON escritas_atualizacao(usuario_id,expira_em);
COMMIT;
