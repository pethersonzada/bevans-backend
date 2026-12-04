package com.bevans.service;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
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
        try{
            jdbc.execute("CREATE TABLE viagem(id bigint PRIMARY KEY)");
            jdbc.execute("INSERT INTO viagem(id) VALUES (1),(2),(3)");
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
            for(long n=2;n<=100;n++){
                clock.avancar(15);
                assertEquals(n,tx.<Long>execute(s->reiniciado.reservarNavegacao(1L)).longValue());
                if(n==48||n==99){
                    var espera=assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.execute(s->reiniciado.reservarNavegacao(1L)));
                    assertEquals("EmCurso",espera.codigo());assertEquals(15L,espera.espera());
                }
            }
            clock.avancar(15);
            assertEquals("Orcamento",assertThrows(OrcamentoMatrizViaria.Indisponivel.class,
                ()->tx.execute(s->reiniciado.reservarNavegacao(1L))).codigo());
            assertEquals(100L,jdbc.queryForObject("SELECT consultas FROM mapbox_navegacao WHERE viagem_id=1",Long.class));
            assertEquals(100L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE mes=DATE '2026-12-01' AND modalidade='DIRECTIONS_TOTAL'",Long.class));
            ReflectionTestUtils.setField(reiniciado,"directionsViagem",120L);
            assertEquals(101L,tx.<Long>execute(s->reiniciado.reservarNavegacao(1L)).longValue());
            ReflectionTestUtils.setField(reiniciado,"directionsDia",102L);
            ReflectionTestUtils.setField(reiniciado,"directionsMes",103L);
            tx.executeWithoutResult(s->reiniciado.reservarDirectionsIda(10));
            assertEquals("OrcamentoGlobal",assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.execute(s->reiniciado.reservarNavegacao(2L))).codigo());
            assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM mapbox_navegacao WHERE viagem_id=2",Long.class));
            assertEquals(102L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE mes=DATE '2026-12-01' AND modalidade='DIRECTIONS_TOTAL'",Long.class));
            clock.avancar(86400);
            assertEquals(1L,tx.<Long>execute(s->reiniciado.reservarNavegacao(2L)).longValue());
            assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.executeWithoutResult(s->reiniciado.reservarDirectionsVolta(10)));
            ReflectionTestUtils.setField(reiniciado,"directionsMes",200L);
            tx.executeWithoutResult(s->reiniciado.suspender("DIRECTIONS","90"));
            var novo=new OrcamentoMatrizViaria(jdbc,clock,20,80);
            var bloqueio=assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.execute(s->novo.reservarNavegacao(3L)));
            assertEquals("Limite",bloqueio.codigo());assertTrue(bloqueio.espera()>=90);
            clock.avancar(90);
            assertEquals(1L,tx.<Long>execute(s->novo.reservarNavegacao(3L)).longValue());
            ReflectionTestUtils.setField(novo,"matrixDia",6L);
            tx.executeWithoutResult(s->novo.reservar(OrcamentoMatrizViaria.Modalidade.EXCURSAO,4));
            assertThrows(OrcamentoMatrizViaria.Indisponivel.class,()->tx.executeWithoutResult(s->novo.reservar(OrcamentoMatrizViaria.Modalidade.EXCURSAO,4)));
            assertEquals(4L,jdbc.queryForObject("SELECT elementos FROM consumo_matriz_viaria WHERE mes=DATE '2026-12-01' AND modalidade='TOTAL'",Long.class));
            tx.executeWithoutResult(s->novo.suspender("MATRIX","120"));
            assertEquals("Limite",assertThrows(OrcamentoMatrizViaria.Indisponivel.class,
                ()->tx.executeWithoutResult(s->novo.reservar(OrcamentoMatrizViaria.Modalidade.EXCURSAO,2))).codigo());
        }finally{jdbc.execute("DROP SCHEMA "+schema+" CASCADE");}
    }
}
