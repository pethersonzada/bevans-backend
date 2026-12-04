package com.bevans.service;

import com.bevans.dto.PontoColetaPrivadaDTO;
import com.bevans.dto.PassageiroRotaDTO;
import com.bevans.service.OrcamentoMatrizViaria.Modalidade;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class PlanejamentoIdaTest {
    private static final Modalidade PRIVADA=Modalidade.PRIVADA_PORTA_A_PORTA;
    private final long[][] t={{0,1000,1000,1000},{1000,0,1000,1000},{1000,1000,0,1000},{1000,1000,1000,0}};
    private final long[][] d={{0,10000,1000,10000},{10000,0,10000,1000},{10000,1000,0,10000},{10000,10000,10000,0}};
    private final List<PontoColetaPrivadaDTO> pontos=List.of(
        new PontoColetaPrivadaDTO("ORIGEM",null,"A",1,0,List.of()),
        new PontoColetaPrivadaDTO("INDIVIDUAL",null,"B",2,0,List.of(new PassageiroRotaDTO(1L,"B",2.0,0.0))),
        new PontoColetaPrivadaDTO("INDIVIDUAL",null,"C",3,0,List.of(new PassageiroRotaDTO(2L,"C",3.0,0.0))),
        new PontoColetaPrivadaDTO("DESTINO",null,"D",4,0,List.of()));

    @Test void previaEPartidaCompartilhamRefinamentoEVoltaPermaneceSeparada() {
        var matriz=mock(MatrizViariaMapbox.class);
        var ida=mock(RefinamentoIda.class);
        var volta=mock(RefinamentoVolta.class);
        var planejamento=new PlanejamentoLogistico(matriz,2000);
        ReflectionTestUtils.setField(planejamento,"refinamentoIda",ida);
        ReflectionTestUtils.setField(planejamento,"refinamento",volta);
        when(matriz.habilitada()).thenReturn(true);
        when(ida.habilitado()).thenReturn(true);
        when(volta.habilitado()).thenReturn(true);
        when(matriz.calcularComDistancias(any(),any(),eq(PRIVADA))).thenReturn(new MatrizViariaMapbox.Custos(t,d));
        when(matriz.calcular(any(),any(),eq(PRIVADA))).thenReturn(t);
        when(ida.refinar(any(),any(),same(t),same(d),any())).thenReturn(new int[]{0,2,1,3});
        when(volta.refinar(any(),any(),same(t),any())).thenAnswer(inv -> inv.getArgument(3));
        var previa=planejamento.ordenar(new double[]{1,2,3,4},new double[]{0,0,0,0},0,3,PRIVADA,true,
                List.of("","INDIVIDUAL:null:[1]","INDIVIDUAL:null:[2]",""),false,true);
        assertArrayEquals(new int[]{0,2,1,3},previa);
        var partida=planejamento.planejar(pontos,PRIVADA,true,false).aplicar(pontos);
        assertEquals(pontos.get(2),partida.get(1));
        verify(ida,times(1)).refinar(any(),any(),same(t),same(d),any());
        verify(matriz,times(1)).calcularComDistancias(any(),any(),eq(PRIVADA));
        var inversa=List.of(pontos.get(3),pontos.get(1),pontos.get(2),pontos.get(0));
        planejamento.planejar(inversa,PRIVADA,true,true);
        verify(volta).refinar(any(),any(),same(t),any());
        verify(matriz).calcular(any(),any(),eq(PRIVADA));
    }

    @Test void flagDesligadaOuDistanciaAusenteMantemOrdemBase() {
        var matriz=mock(MatrizViariaMapbox.class);
        var ida=mock(RefinamentoIda.class);
        when(matriz.habilitada()).thenReturn(true);
        when(matriz.calcular(any(),any(),eq(PRIVADA))).thenReturn(t);
        var planejamento=new PlanejamentoLogistico(matriz,2000);
        ReflectionTestUtils.setField(planejamento,"refinamentoIda",ida);
        var base=planejamento.planejar(pontos,PRIVADA,true,false).aplicar(pontos);
        verify(matriz).calcular(any(),any(),eq(PRIVADA));
        when(ida.habilitado()).thenReturn(true);
        when(matriz.calcularComDistancias(any(),any(),eq(PRIVADA))).thenReturn(new MatrizViariaMapbox.Custos(t,null));
        assertEquals(base,planejamento.planejar(pontos,PRIVADA,true,false).aplicar(pontos));
        verify(ida,never()).refinar(any(),any(),any(),any(),any());
    }
}
