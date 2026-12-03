BEGIN;
ALTER TABLE alteracoes_viagem ADD COLUMN cancelamento boolean NOT NULL DEFAULT false;
ALTER TABLE registros_operacionais ADD COLUMN revogado boolean NOT NULL DEFAULT false;
COMMIT;
