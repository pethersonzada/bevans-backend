package com.bevans.service;

import com.bevans.dto.EtaIndividualDTO;
import com.bevans.model.ObservacaoDestinoViagem;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NotificacoesOperacionaisTest {
    final Instant inicio=Instant.parse("2026-12-04T12:00:00Z");
    private EtaIndividualDTO eta(int paradas,long min,String alvo){
        return new EtaIndividualDTO(paradas,1000,min,min+120,"BAIXA",0,inicio,alvo);
    }
    @Test void aproximaComUmaParadaOuCincoMinutosInclusive(){
        assertTrue(ContextoProximidadeService.aproximando(eta(1,900,"EMBARQUE")));
        assertTrue(ContextoProximidadeService.aproximando(eta(2,300,"EMBARQUE")));
        assertTrue(ContextoProximidadeService.aproximando(eta(0,300,"DESEMBARQUE")));
        assertFalse(ContextoProximidadeService.aproximando(eta(0,301,"EMBARQUE")));
        assertFalse(ContextoProximidadeService.aproximando(eta(2,301,"EMBARQUE")));
        assertFalse(ContextoProximidadeService.aproximando(eta(0,1,"DESTINO")));
        assertFalse(ContextoProximidadeService.aproximando(null));
    }
    @Test void paradaExigeContinuidadeERevisaoAtual(){
        var o=new ObservacaoDestinoViagem(1L);
        for(int i=0;i<=60;i++)assertFalse(o.observar(inicio.plusSeconds(i*15L),0,true));
        assertTrue(o.observar(inicio.plusSeconds(905),0,true));
        assertTrue(o.vigente(inicio.plusSeconds(910),0));
        assertFalse(o.vigente(inicio.plusSeconds(921),0));
        assertFalse(o.vigente(inicio.plusSeconds(910),1));
        assertFalse(o.observar(inicio.plusSeconds(930),0,true));
        assertFalse(o.observar(inicio.plusSeconds(935),1,true));
        assertFalse(o.observar(inicio.plusSeconds(940),1,false));
        assertFalse(o.vigente(inicio.plusSeconds(940),1));
    }
}
