package com.bevans.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class OrcamentoMatrizViaria {
    public enum Modalidade { PRIVADA_PORTA_A_PORTA, PUBLICA_FLEXIVEL, EXCURSAO }
    private static final Logger log = LoggerFactory.getLogger(OrcamentoMatrizViaria.class);
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final long limite;
    private final long alerta;

    OrcamentoMatrizViaria(JdbcTemplate jdbc, Clock clock,
            @Value("${APP_MAPBOX_MATRIX_MONTHLY_ELEMENTS:90000}") long limite,
            @Value("${APP_MAPBOX_MATRIX_ALERT_PERCENT:80}") int percentual) {
        if (limite < 1 || limite > 100_000_000 || percentual < 1 || percentual > 100)
            throw new IllegalArgumentException("Configuração de orçamento Matrix inválida.");
        this.jdbc = jdbc;
        this.clock = clock;
        this.limite = limite;
        this.alerta = (limite * percentual + 99) / 100;
    }

    /** Contador separado: nesta chave, elementos representa requisições Directions. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 2)
    public void reservarDirectionsVolta(int limiteMensal) {
        reservarDirections("DIRECTIONS_VOLTA", limiteMensal);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 2)
    public void reservarDirectionsIda(int limiteMensal) {
        reservarDirections("DIRECTIONS_IDA", limiteMensal);
    }

    private void reservarDirections(String chave, int limiteMensal) {
        if (limiteMensal < 1) throw new IllegalArgumentException("Orçamento Directions inválido.");
        var mes = java.sql.Date.valueOf(LocalDate.now(clock.withZone(ZoneOffset.UTC)).withDayOfMonth(1));
        var totais = jdbc.queryForList("""
                INSERT INTO consumo_matriz_viaria AS consumo (mes, modalidade, elementos)
                VALUES (?, ?, 1)
                ON CONFLICT (mes, modalidade) DO UPDATE SET elementos = consumo.elementos + 1
                WHERE consumo.elementos < ?
                RETURNING elementos
                """, Long.class, mes, chave, limiteMensal);
        if (totais.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Orçamento mensal de refinamento atingido.");
    }

    // A reserva precisa sobreviver a cancelamento, falha HTTP e rollback da viagem.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reservar(Modalidade modalidade, int elementos) {
        if (elementos < 2 || elementos > 625) throw new IllegalArgumentException("Quantidade de elementos inválida.");
        var mes = java.sql.Date.valueOf(LocalDate.now(clock.withZone(ZoneOffset.UTC)).withDayOfMonth(1));
        var totais = jdbc.queryForList("""
                INSERT INTO consumo_matriz_viaria AS consumo (mes, modalidade, elementos)
                SELECT ?, 'TOTAL', ? WHERE ? <= ?
                ON CONFLICT (mes, modalidade) DO UPDATE SET elementos = consumo.elementos + EXCLUDED.elementos
                WHERE consumo.elementos + EXCLUDED.elementos <= ?
                RETURNING elementos
                """, Long.class, mes, elementos, elementos, limite, limite);
        if (totais.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Orçamento mensal da matriz viária atingido.");
        jdbc.update("""
                INSERT INTO consumo_matriz_viaria AS consumo (mes, modalidade, elementos) VALUES (?, ?, ?)
                ON CONFLICT (mes, modalidade) DO UPDATE SET elementos = consumo.elementos + EXCLUDED.elementos
                """, mes, modalidade.name(), elementos);
        long total = totais.getFirst();
        if (total >= alerta && total - elementos < alerta) {
            log.warn("matrix_orcamento mes={} elementos_reservados={} limite={}", mes, total, limite);
        }
    }
}
