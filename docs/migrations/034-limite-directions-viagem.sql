BEGIN;
-- Preserva as reservas já realizadas. O teto passa a ser controlado pelo serviço,
-- com a mesma reserva atômica, cooldown e orçamentos globais da 032.
ALTER TABLE mapbox_navegacao DROP CONSTRAINT mapbox_navegacao_consultas_check;
ALTER TABLE mapbox_navegacao ADD CONSTRAINT mapbox_navegacao_consultas_check CHECK (consultas >= 1);
COMMIT;
