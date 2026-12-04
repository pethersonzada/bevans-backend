BEGIN;
-- Preserva o consumo histórico da 026, inclusive refinamentos.
INSERT INTO consumo_matriz_viaria(mes,modalidade,elementos)
SELECT mes,'DIRECTIONS_TOTAL',SUM(elementos) FROM consumo_matriz_viaria
WHERE modalidade IN ('DIRECTIONS_IDA','DIRECTIONS_VOLTA') GROUP BY mes;
CREATE TABLE consumo_mapbox_diario (
    dia date NOT NULL,
    produto varchar(16) NOT NULL CHECK (produto IN ('MATRIX','DIRECTIONS')),
    quantidade bigint NOT NULL CHECK (quantidade >= 0),
    PRIMARY KEY(dia,produto)
);
-- Não há histórico diário antes da 032: atribuição conservadora do mês
-- corrente ao dia da migração, evitando reabrir uma cota já consumida.
INSERT INTO consumo_mapbox_diario(dia,produto,quantidade)
SELECT (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date,
       CASE WHEN modalidade='TOTAL' THEN 'MATRIX' ELSE 'DIRECTIONS' END,elementos
FROM consumo_matriz_viaria
WHERE mes=date_trunc('month',CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date
AND modalidade IN ('TOTAL','DIRECTIONS_TOTAL');
CREATE TABLE mapbox_suspensao (
    produto varchar(16) PRIMARY KEY CHECK (produto IN ('MATRIX','DIRECTIONS')),
    ate timestamp with time zone NOT NULL
);
CREATE TABLE mapbox_navegacao (
    viagem_id bigint PRIMARY KEY REFERENCES viagem(id),
    consultas bigint NOT NULL CHECK (consultas BETWEEN 1 AND 12),
    proxima_consulta_em timestamp with time zone NOT NULL
);
COMMIT;
