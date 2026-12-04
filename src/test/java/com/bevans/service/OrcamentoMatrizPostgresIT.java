package com.bevans.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

class OrcamentoMatrizPostgresIT {
    @Test void reservasConcorrentesSaoAtomicasEIndependentesDaTransacaoOperacional() throws Exception {
        String schema = "matrix_" + UUID.randomUUID().toString().replace("-", "");
        var fonte = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:55435/bevans_validation?currentSchema="
                + schema, "postgres", "local-test-only");
        var jdbc = new JdbcTemplate(fonte);
        jdbc.execute("CREATE SCHEMA " + schema);
        try {
            try (var conexao = fonte.getConnection()) {
                ScriptUtils.executeSqlScript(conexao, new FileSystemResource("docs/migrations/026-orcamento-matriz.sql"));
                jdbc.execute("CREATE TABLE viagem(id bigint PRIMARY KEY)");
                ScriptUtils.executeSqlScript(conexao, new FileSystemResource("docs/migrations/032-gateway-mapbox.sql"));
            }
            var tx = new TransactionTemplate(new DataSourceTransactionManager(fonte));
            var reserva = new TransactionTemplate(tx.getTransactionManager());
            reserva.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            var relogio = Clock.fixed(Instant.parse("2026-12-01T01:00:00Z"), ZoneOffset.UTC);
            var contador = new OrcamentoMatrizViaria(jdbc, relogio, 10, 80);
            tx.executeWithoutResult(status -> {
                reserva.executeWithoutResult(ignorado -> contador.reservar(OrcamentoMatrizViaria.Modalidade.EXCURSAO, 4));
                status.setRollbackOnly();
            });
            var largada = new CountDownLatch(1);
            Callable<Boolean> tentativa = () -> {
                assertTrue(largada.await(5, TimeUnit.SECONDS));
                try {
                    reserva.executeWithoutResult(status -> contador.reservar(OrcamentoMatrizViaria.Modalidade.PUBLICA_FLEXIVEL, 4));
                    return true;
                } catch (ResponseStatusException ex) {
                    assertEquals(503, ex.getStatusCode().value());
                    return false;
                }
            };
            try (var threads = Executors.newFixedThreadPool(2)) {
                var primeira = threads.submit(tentativa);
                var segunda = threads.submit(tentativa);
                largada.countDown();
                assertNotEquals(primeira.get(10, TimeUnit.SECONDS), segunda.get(10, TimeUnit.SECONDS));
            }
            assertEquals(List.of(4L, 4L, 8L), jdbc.queryForList(
                    "SELECT elementos FROM consumo_matriz_viaria WHERE mes = DATE '2026-12-01' ORDER BY modalidade",
                    Long.class));
            reserva.executeWithoutResult(ignorado -> contador.reservarDirectionsVolta(2));
            reserva.executeWithoutResult(ignorado -> contador.reservarDirectionsVolta(2));
            assertEquals(503,assertThrows(ResponseStatusException.class, () ->
                    reserva.executeWithoutResult(ignorado -> contador.reservarDirectionsVolta(2))).getStatusCode().value());
            assertEquals(2L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE modalidade='DIRECTIONS_VOLTA'",Long.class));
            reserva.executeWithoutResult(ignorado -> contador.reservarDirectionsIda(1));
            assertEquals(503,assertThrows(ResponseStatusException.class, () ->
                    reserva.executeWithoutResult(ignorado -> contador.reservarDirectionsIda(1))).getStatusCode().value());
            assertEquals(1L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE modalidade='DIRECTIONS_IDA'",Long.class));
            assertEquals(2L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE modalidade='DIRECTIONS_VOLTA'",Long.class));
            assertEquals(8L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE modalidade='TOTAL'",Long.class));
        } finally {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }
}
