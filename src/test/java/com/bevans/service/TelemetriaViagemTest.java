package com.bevans.service;

import com.bevans.dto.PontoColetaPrivadaDTO;
import com.bevans.dto.PosicaoRequest;
import com.bevans.model.PosicaoViagem;
import com.bevans.model.TelemetriaViagem;
import com.bevans.model.Viagem;
import com.bevans.repository.TelemetriaViagemRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TelemetriaViagemTest {
    final Instant inicio=Instant.parse("2026-12-04T12:00:00Z");
    private Instant t(long s){return inicio.plusSeconds(s);}
    @Test void agregaMovimentoRepousoLacunasETempoSemFixInicialEFinal(){
        var m=new TelemetriaViagem(1L,inicio,true,1000.0,180.0,"GEODESICA_LOCAL_V1",2L);
        m.aceitar(t(5),t(5),0,false,false,false);
        m.aceitar(t(10),t(10),55,true,true,false);
        m.aceitar(t(15),t(15),1,true,false,true);
        m.rejeitar();
        m.aceitar(t(50),t(50),9000,false,true,false);
        m.aceitar(t(55),t(55),60,true,true,false);
        m.finalizar(t(60),"FINALIZADA");
        assertEquals(115,m.getDistanciaRealMetros(),0.001);
        assertEquals(60,m.getDuracaoRealSegundos(),0.001);
        assertEquals(10,m.getTempoEmMovimentoSegundos(),0.001);
        assertEquals(5,m.getTempoParadoSegundos(),0.001);
        assertEquals(45,m.getTempoSemGpsSegundos(),0.001);
        assertEquals(5,m.getAmostrasAceitas());assertEquals(1,m.getAmostrasRejeitadas());
        assertNull(m.getConsultasDirections());assertEquals(2L,m.getConsultasDirectionsPlanejamento());
        m.finalizar(t(100),"CANCELADA");m.rejeitar();m.aceitar(t(100),t(100),50,true,true,false);
        assertEquals(t(60),m.getFinalizadaEm());assertEquals("FINALIZADA",m.getEstadoFinal());
        assertEquals(5,m.getAmostrasAceitas());assertEquals(1,m.getAmostrasRejeitadas());
    }
    @Test void revisoesPreservamOriginalEIgnoramVersoesAntigas(){
        var m=new TelemetriaViagem(1L,inicio,true,1000.0,180.0,"GEODESICA_LOCAL_V1",0L);
        m.revisar(2,1200.0,210.0);m.revisar(1,900.0,100.0);
        assertEquals(2,m.getRevisoesRoteiro());assertEquals(1000.0,m.getDistanciaPrevistaMetros());
        assertEquals(180.0,m.getDuracaoPrevistaSegundos());assertEquals(1200.0,m.getDistanciaRevisadaMetros());
        assertEquals(210.0,m.getDuracaoRevisadaSegundos());
        m.finalizar(t(10),"CANCELADA");m.revisar(3,200.0,100.0);
        assertEquals(2,m.getRevisoesRoteiro());assertEquals(10,m.getTempoSemGpsSegundos(),0.001);
    }
    @Test void estimativaGeodesicaUsaOrdemEParadaSemAcessoExterno(){
        var pontos=List.of(new PontoColetaPrivadaDTO("ORIGEM",null,"A",-8,-35,List.of()),
                new PontoColetaPrivadaDTO("INDIVIDUAL",null,"B",-8.001,-35,List.of()),
                new PontoColetaPrivadaDTO("DESTINO",null,"C",-8.002,-35,List.of()));
        var e=TelemetriaViagemService.estimar(pontos);
        assertEquals(222.39,e.metros(),0.1);assertEquals(71.69,e.segundos(),0.1);
        assertNull(TelemetriaViagemService.estimar(List.of()));
    }
    @Test void jitterPrecisaoDegradadaEReancoragemNaoSomamDistancia(){
        var repo=mock(TelemetriaViagemRepository.class);
        var servico=new TelemetriaViagemService(repo);
        var v=new Viagem();v.registrarInicio(inicio,ZoneOffset.UTC);v.setId(1L);
        var m=new TelemetriaViagem(1L,inicio,true,null,null,null,null);
        when(repo.findById(1L)).thenReturn(Optional.of(m));
        var anterior=new PosicaoViagem();
        double[] lat={-8,-8.00001,-8.001,-8.002,-7.9,-7.8995};
        long[] instantes={0,5,10,15,50,55};
        double[] precisao={5,5,40,5,5,5};
        for(int i=0;i<lat.length;i++){
            var d=new PosicaoRequest("fix"+i,lat[i],-35.0,t(instantes[i]),precisao[i],null);
            servico.aceitar(v,anterior,new RegrasGps.Validada(d,t(instantes[i]),true));
            anterior.atualizar(1L,d,t(instantes[i]));
        }
        assertEquals(55.6,m.getDistanciaRealMetros(),0.2);
        assertEquals(5,m.getTempoParadoSegundos(),0.01);
        assertEquals(5,m.getTempoEmMovimentoSegundos(),0.01);
        assertEquals(45,m.getTempoSemGpsSegundos(),0.01);
        assertEquals(6,m.getAmostrasAceitas());
    }
    @Test void contagemDeReservasFicaRestritaAoPlanejamentoAtual(){
        long[] primeiro={0},segundo={0};
        ContagemDirectionsPlanejamento.registrar();
        ContagemDirectionsPlanejamento.iniciar(primeiro);
        try {ContagemDirectionsPlanejamento.registrar();ContagemDirectionsPlanejamento.registrar();}
        finally {ContagemDirectionsPlanejamento.encerrar();}
        ContagemDirectionsPlanejamento.registrar();
        ContagemDirectionsPlanejamento.iniciar(segundo);
        try {assertEquals(0,segundo[0]);}finally {ContagemDirectionsPlanejamento.encerrar();}
        assertEquals(2,primeiro[0]);
    }
}
