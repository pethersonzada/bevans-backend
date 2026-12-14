package com.bevans.service;
import java.sql.DriverManager;
import java.nio.file.*;
import java.util.UUID;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
/** Migra schema exclusivo antes de subir o contexto em validate, sem update. */
class OperacaoPostgresIT extends OperacaoIntegrationTest {
    @org.junit.jupiter.api.Test void gatewayValidaTitularRevisaoEGravaContadorNaTelemetria(){
        var c=cenario();Long id=iniciar(c,"IDA");String dono=c.dono().getFirebaseUid();
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.security.access.AccessDeniedException.class,
            ()->service.reservarMapbox(id,c.aluno().getFirebaseUid(),0,1,2,true));
        var outro=usuario("MOTORISTA");
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.security.access.AccessDeniedException.class,
            ()->service.reservarMapbox(id,outro.getFirebaseUid(),0,1,2,true));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->service.reservarMapbox(id,dono,99,1,2,true));
        org.junit.jupiter.api.Assertions.assertEquals("SemGps",org.junit.jupiter.api.Assertions.assertThrows(
            OrcamentoMatrizViaria.Indisponivel.class,()->service.reservarMapbox(id,dono,0,1,2,true)).codigo());
        gpsViagem.enviar(id,dono,new com.bevans.dto.PosicaoRequest("fix-gateway",-8.05,-35.05,clock.instant(),5.0,0.0));
        var reserva=service.reservarMapbox(id,dono,0,1,2,true);
        org.junit.jupiter.api.Assertions.assertEquals(1,reserva.consultas());
        org.junit.jupiter.api.Assertions.assertEquals(3,reserva.pontos().size());
        org.junit.jupiter.api.Assertions.assertEquals(-8.05,reserva.pontos().getFirst().latitude());
        org.junit.jupiter.api.Assertions.assertEquals(-8.1,reserva.pontos().get(1).latitude());
        org.junit.jupiter.api.Assertions.assertEquals(1L,telemetrias.findById(id).orElseThrow().getConsultasDirections());
        org.junit.jupiter.api.Assertions.assertEquals(2L,org.junit.jupiter.api.Assertions.assertDoesNotThrow(
            ()->service.reservarMapbox(id,dono,0,1,2,true),"Segundo token da rajada").consultas());
        org.junit.jupiter.api.Assertions.assertEquals(3L,org.junit.jupiter.api.Assertions.assertDoesNotThrow(
            ()->service.reservarMapbox(id,dono,0,1,2,true),"Terceiro token da rajada").consultas());
        var bloqueio=org.junit.jupiter.api.Assertions.assertThrows(
            OrcamentoMatrizViaria.Indisponivel.class,()->service.reservarMapbox(id,dono,0,1,2,true));
        org.junit.jupiter.api.Assertions.assertEquals("EmCurso",bloqueio.codigo());
        org.junit.jupiter.api.Assertions.assertEquals(12L,bloqueio.espera());
        ((Relogio)clock).agora=clock.instant().plusSeconds(12);
        service.reservarMapbox(id,dono,0,1,2,true);
        org.junit.jupiter.api.Assertions.assertEquals(4L,telemetrias.findById(id).orElseThrow().getConsultasDirections());
        cancelamentoViagem.cancelar(id,dono);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->service.reservarMapbox(id,dono,0,1,2,true));
        org.junit.jupiter.api.Assertions.assertEquals(4L,telemetrias.findById(id).orElseThrow().getConsultasDirections());
    }

    @org.junit.jupiter.api.Test void gatewayAceitaPrimeiroPontoMesmoComAusenciaPosterior(){
        var c=cenario();passageiroAdicional(c,-8.17);
        Long id=iniciar(c,"IDA");String dono=c.dono().getFirebaseUid();
        var painel=service.painel(com.bevans.model.TipoOperacao.VIAGEM,id,dono);
        var ultimo=painel.registros().getLast();
        service.alterarDono(com.bevans.model.TipoOperacao.VIAGEM,id,ultimo.id(),dono,
            new com.bevans.dto.OperacaoDTO.Alteracao(com.bevans.model.EstadoOperacional.NAO_EMBARCOU,false,ultimo.versao(),null));
        gpsViagem.enviar(id,dono,new com.bevans.dto.PosicaoRequest("fix-ausencia",-8.05,-35.05,clock.instant(),5.0,6.0));
        var reserva=service.reservarMapbox(id,dono,0,1,3,true);
        org.junit.jupiter.api.Assertions.assertEquals(4,reserva.pontos().size());
        org.junit.jupiter.api.Assertions.assertEquals(-8.05,reserva.pontos().getFirst().latitude());
        org.junit.jupiter.api.Assertions.assertTrue(reserva.origemGps());
    }

    @DynamicPropertySource static void postgres(DynamicPropertyRegistry r)throws Exception{
        String schema="operacao_"+UUID.randomUUID().toString().replace("-","");String url="jdbc:postgresql://127.0.0.1:55435/bevans_validation?currentSchema="+schema;
        try(var c=DriverManager.getConnection(url,"postgres","local-test-only")){
            try(var s=c.createStatement()){s.execute("create schema "+schema);s.execute("set search_path to "+schema);}
            ScriptUtils.executeSqlScript(c,new FileSystemResource("src/test/resources/sql/main-1a24bb3-schema.sql"));
            ScriptUtils.executeSqlScript(c,new FileSystemResource("scripts/sql/001_viagem_ativa_unica.sql"));
            try(var scripts=Files.list(Path.of("docs/migrations"))){for(var p:scripts.filter(x->x.toString().endsWith(".sql")).sorted().toList())ScriptUtils.executeSqlScript(c,new FileSystemResource(p));}
        }
        r.add("spring.datasource.url",()->url);r.add("spring.datasource.username",()->"postgres");r.add("spring.datasource.password",()->"local-test-only");r.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");r.add("spring.jpa.database-platform",()->"org.hibernate.dialect.PostgreSQLDialect");r.add("spring.jpa.hibernate.ddl-auto",()->"validate");
    }
}
