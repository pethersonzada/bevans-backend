BEGIN;
CREATE TABLE consumo_matriz_viaria (
    mes date NOT NULL,
    modalidade varchar(32) NOT NULL,
    elementos bigint NOT NULL CHECK (elementos >= 0),
    PRIMARY KEY (mes, modalidade)
);
COMMIT;
