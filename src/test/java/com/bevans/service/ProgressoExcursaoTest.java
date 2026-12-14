package com.bevans.service;
import com.bevans.dto.PontoRoteiroExcursaoDTO;
import com.bevans.model.EstadoOperacional;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ProgressoExcursaoTest {
    PontoRoteiroExcursaoDTO ponto(String tipo){return new PontoRoteiroExcursaoDTO(tipo,1L,"Fixture",-8,-35,List.of(new PontoRoteiroExcursaoDTO.Participante(7L,"Fixture")));}
    @Test void exigePrefixoPendenteOficial(){
        var indices=java.util.stream.IntStream.rangeClosed(3,40).boxed().toList();
        assertTrue(OperacaoService.janelaExcursaoValida(indices,3,26));
        assertFalse(OperacaoService.janelaExcursaoValida(indices,3,27));
        assertFalse(OperacaoService.janelaExcursaoValida(indices,2,25));
        assertFalse(OperacaoService.janelaExcursaoValida(indices,4,26));
        assertFalse(OperacaoService.janelaExcursaoValida(List.of(3,5),3,4));
        assertFalse(OperacaoService.janelaExcursaoValida(List.of(),1,1));
        assertTrue(OperacaoService.janelaExcursaoValida(List.of(0,1),0,1));
    }
    @Test void proximidadeNaoConfirmaPassageiros(){
        assertFalse(OperacaoService.paradaExcursaoResolvida(ponto("COLETA"),Map.of(7L,EstadoOperacional.AGUARDANDO)));
        assertFalse(OperacaoService.paradaExcursaoResolvida(ponto("COLETA"),Map.of()));
        assertTrue(OperacaoService.paradaExcursaoResolvida(ponto("COLETA"),Map.of(7L,EstadoOperacional.EMBARCADO)));
        assertFalse(OperacaoService.paradaExcursaoResolvida(ponto("DESEMBARQUE"),Map.of(7L,EstadoOperacional.EMBARCADO)));
        assertTrue(OperacaoService.paradaExcursaoResolvida(ponto("DESEMBARQUE"),Map.of(7L,EstadoOperacional.DESEMBARCADO)));
        assertFalse(OperacaoService.paradaExcursaoResolvida(ponto("DESTINO"),Map.of(7L,EstadoOperacional.DESEMBARCADO,8L,EstadoOperacional.EMBARCADO)));
        assertTrue(OperacaoService.paradaExcursaoResolvida(ponto("DESTINO"),Map.of(7L,EstadoOperacional.DESEMBARCADO,8L,EstadoOperacional.NAO_EMBARCOU)));
    }
}
