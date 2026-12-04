BEGIN;
CREATE TABLE telemetria_viagem (
    viagem_id bigint PRIMARY KEY REFERENCES viagem(id),
    iniciada_em timestamp with time zone NOT NULL,
    inicio_conhecido boolean NOT NULL,
    distancia_prevista_metros double precision CHECK (distancia_prevista_metros >= 0),
    duracao_prevista_segundos double precision CHECK (duracao_prevista_segundos >= 0),
    fonte_estimativa varchar(40),
    distancia_revisada_metros double precision CHECK (distancia_revisada_metros >= 0),
    duracao_revisada_segundos double precision CHECK (duracao_revisada_segundos >= 0),
    distancia_real_metros double precision NOT NULL CHECK (distancia_real_metros >= 0),
    duracao_real_segundos double precision NOT NULL CHECK (duracao_real_segundos >= 0),
    tempo_em_movimento_segundos double precision NOT NULL CHECK (tempo_em_movimento_segundos >= 0),
    tempo_parado_segundos double precision NOT NULL CHECK (tempo_parado_segundos >= 0),
    tempo_sem_gps_segundos double precision NOT NULL CHECK (tempo_sem_gps_segundos >= 0),
    amostras_aceitas bigint NOT NULL CHECK (amostras_aceitas >= 0),
    amostras_rejeitadas bigint NOT NULL CHECK (amostras_rejeitadas >= 0),
    revisoes_roteiro bigint NOT NULL CHECK (revisoes_roteiro >= 0),
    consultas_directions bigint CHECK (consultas_directions >= 0),
    consultas_directions_planejamento bigint CHECK (consultas_directions_planejamento >= 0),
    ultima_amostra_em timestamp with time zone,
    finalizada_em timestamp with time zone,
    estado_final varchar(12) CHECK (estado_final IN ('FINALIZADA','CANCELADA')),
    CHECK ((finalizada_em IS NULL) = (estado_final IS NULL))
);
COMMIT;
