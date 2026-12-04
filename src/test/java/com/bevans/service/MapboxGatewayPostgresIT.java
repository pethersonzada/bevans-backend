package com.bevans.service;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;

class MapboxGatewayPostgresIT {
    static class Relogio extends Clock {
        volatile Instant agora=Instant.parse("2026-12-02T12:00:00Z");
        public Instant instant(){return agora;}
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId z){return Clock.fixed(agora,z);}
        void avancar(long segundos){agora=agora.plusSeconds(segundos);}
    }
    @Test void concorrenciaReinicioTetoDiarioMensalESuspensao() throws Exception {
        String schema="gateway_"+UUID.randomUUID().toString().replace("-","");
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:55435/bevans_validation?currentSchema="+schema,
            "postgres","local-test-only");
        var jdbc=new JdbcTemplate(ds);
        jdbc.execute("CREATE SCHEMA "+schema);
        var logger=(Logger)LoggerFactory.getLogger(OrcamentoMatrizViaria.class);
        var alertas=new ListAppender<ILoggingEvent>();alertas.start();logger.addAppender(alertas);
        try{
            jdbc.execute("CREATE TABLE viagem(id bigint PRIMARY KEY)");
            jdbc.execute("INSERT INTO viagem(id) VALUES (1),(2),(3),(4),(5)");
            try(var c=ds.getConnection()){
                ScriptUtils.executeSqlScript(c,new FileSystemResource("docs/migrations/026-orcamento-matriz.sql"));
                jdbc.update("INSERT INTO consumo_matriz_viaria VALUES (DATE '2025-01-01','DIRECTIONS_IDA',2),(DATE '2025-01-01','DIRECTIONS_VOLTA',3)");
                ScriptUtils.executeSqlScript(c,new FileSystemResource("docs/migrations/032-gateway-mapbox.sql"));
                ScriptUtils.executeSqlScript(c,new FileSystemResource("docs/migrations/034-limite-directions-viagem.sql"));
            }
            assertEquals(5L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE mes=DATE '2025-01-01' AND modalidade='DIRECTIONS_TOTAL'",Long.class));
            var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
            var clock=new Relogio();
            var orcamento=new OrcamentoMatrizViaria(jdbc,clock,20,80);
            var largada=new CountDownLatch(1);
            Callable<Boolean> pedido=()->{
                assertTrue(largada.await(5,TimeUnit.SECONDS));
                try{tx.execute(s->orcamento.reservarNavegacao(1L));return true;}
                catch(OrcamentoMatrizViaria.Indisponivel e){assertEquals("EmCurso",e.codigo());return false;}
            };
            try(var pool=Executors.newFixedThreadPool(2)){
                var a=pool.submit(pedido);var b=pool.submit(pedido);largada.countDown();
                assertNotEquals(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));
            }
            var reiniciado=new OrcamentoMatrizViaria(jdbc,clock,20,80);
            for(long n=2;n<=300;n++){
                clock.avancar(15);
                if(n==101){
                    // Falha global na primeira reserva bônus não consome nem gera alerta.
                    ReflectionTestUtils.setField(reiniciado,"directionsDia",100L);
                    assertEquals("OrcamentoGlobal",assertThrows(OrcamentoMatrizViaria.Indisponivel.class,
                        ()->tx.execute(s->reiniciado.reservarNavegacao(1L))).codigo());
                    assertEquals(100L,jdbc.queryForObject("SELECT consultas FROM mapbox_navegacao WHERE viagem_id=1",Long.class));
                    assertEquals(0L,alertas.list.stream().filter(e->e.getFormattedMessage().startsWith("directions_bonus viagem_id=1 ")).count());
                    ReflectionTestUtils.setField(reiniciado,"directionsDia",600L);
                }
                assertEquals(n,tx.<Long>execute(s->reiniciado.reservarNavegacao(1L)).longValue());
                if(n==48||n==100||n==101||n==299){
                    var espera=assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.execute(s->reiniciado.reservarNavegacao(1L)));
                    assertEquals("EmCurso",espera.codigo());assertEquals(15L,espera.espera());
                }
                if(n==100||n==101||n==300){
                    assertEquals(n<=100?0L:1L,alertas.list.stream().filter(e->e.getFormattedMessage().startsWith("directions_bonus viagem_id=1 ")).count());
                }
            }
            clock.avancar(15);
            var teto=assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.execute(s->reiniciado.reservarNavegacao(1L)));
            assertEquals("Orcamento",teto.codigo());assertEquals(0L,teto.espera());
            assertEquals(300L,jdbc.queryForObject("SELECT consultas FROM mapbox_navegacao WHERE viagem_id=1",Long.class));
            assertEquals(300L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE mes=DATE '2026-12-01' AND modalidade='DIRECTIONS_TOTAL'",Long.class));
            // Outra viagem dispõe das outras 300 reservas no mesmo dia.
            for(long n=1;n<=300;n++){
                clock.avancar(15);
                assertEquals(n,tx.<Long>execute(s->reiniciado.reservarNavegacao(2L)).longValue());
            }
            assertEquals("OrcamentoGlobal",assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.execute(s->reiniciado.reservarNavegacao(3L))).codigo());
            assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM mapbox_navegacao WHERE viagem_id=3",Long.class));
            assertEquals(600L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE mes=DATE '2026-12-01' AND modalidade='DIRECTIONS_TOTAL'",Long.class));
            ReflectionTestUtils.setField(reiniciado,"directionsMes",601L);
            clock.avancar(86400);
            assertEquals(1L,tx.<Long>execute(s->reiniciado.reservarNavegacao(3L)).longValue());
            assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.executeWithoutResult(s->reiniciado.reservarDirectionsVolta(10)));
            // Isola a suspensão do provedor do cooldown da reserva anterior.
            clock.avancar(15);
            tx.executeWithoutResult(s->reiniciado.suspender("DIRECTIONS","90"));
            var novo=new OrcamentoMatrizViaria(jdbc,clock,20,80);
            var bloqueio=assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.execute(s->novo.reservarNavegacao(3L)));
            assertEquals("Limite",bloqueio.codigo());assertTrue(bloqueio.espera()>=90);
            clock.avancar(90);
            assertEquals(2L,tx.<Long>execute(s->novo.reservarNavegacao(3L)).longValue());
            // Configuração menor, sem permitir ultrapassar o teto absoluto.
            ReflectionTestUtils.setField(novo,"directionsViagem",1L);
            ReflectionTestUtils.setField(novo,"directionsBonus",1L);
            assertEquals(1L,tx.<Long>execute(s->novo.reservarNavegacao(4L)).longValue());
            clock.avancar(15);
            assertEquals(2L,tx.<Long>execute(s->novo.reservarNavegacao(4L)).longValue());
            clock.avancar(15);
            assertEquals("Orcamento",assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.execute(s->novo.reservarNavegacao(4L))).codigo());
            ReflectionTestUtils.setField(novo,"directionsBonus",300L);
            assertEquals("ContadorIndisponivel",assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.execute(s->novo.reservarNavegacao(5L))).codigo());
            assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM mapbox_navegacao WHERE viagem_id=5",Long.class));
            ReflectionTestUtils.setField(novo,"matrixDia",6L);
            tx.executeWithoutResult(s->novo.reservar(OrcamentoMatrizViaria.Modalidade.EXCURSAO,4));
            assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.executeWithoutResult(s->novo.reservar(OrcamentoMatrizViaria.Modalidade.EXCURSAO,4)));
            assertEquals(4L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE mes=DATE '2026-12-01' AND modalidade='TOTAL'",Long.class));
            tx.executeWithoutResult(s->novo.suspender("MATRIX","120"));
            assertEquals("Limite",assertThrows(OrcamentoMatrizViaria.Indisponivel.class,
                ()->tx.executeWithoutResult(s->novo.reservar(OrcamentoMatrizViaria.Modalidade.EXCURSAO,2))).codigo());
        }finally{logger.detachAppender(alertas);alertas.stop();jdbc.execute("DROP SCHEMA "+schema+" CASCADE");}
    }
}
