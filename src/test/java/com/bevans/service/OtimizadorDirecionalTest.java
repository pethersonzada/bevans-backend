package com.bevans.service;

import com.bevans.dto.PontoColetaPrivadaDTO;
import com.bevans.dto.PassageiroRotaDTO;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OtimizadorDirecionalTest {
    private static long custo(long[][] matriz, int[] ordem) {
        long custo = 0;
        for (int i = 1; i < ordem.length; i++) custo += matriz[ordem[i - 1]][ordem[i]];
        return custo;
    }

    private static long enumerar(long[][] matriz, int ponto, int fim, int visitados) {
        long melhor = Long.MAX_VALUE;
        for (int i = 0; i < matriz.length; i++) {
            if ((visitados & (1 << i)) != 0) continue;
            melhor = Math.min(melhor, matriz[ponto][i] + enumerar(matriz, i, fim, visitados | 1 << i));
        }
        return melhor == Long.MAX_VALUE ? matriz[ponto][fim] : melhor;
    }

    private static long[][] fixture(int n, Random random) {
        var matriz = new long[n][n];
        for(int i=0;i<n;i++) for(int j=0;j<n;j++) matriz[i][j]=i==j?0:random.nextInt(1, 1000);
        return matriz;
    }

    @Test void extremosFixosCustoExatoNosDoisSentidosERepetibilidade() {
        var random = new Random(42);
        for (int n=4;n<=9;n++) {
            var matriz = fixture(n, random);
            for (int origem : new int[]{0, n - 1}) {
                int destino = n - 1 - origem;
                var ordem = OtimizadorParadas.resolver(matriz, origem, destino, 2000);
                assertEquals(origem, ordem[0]);
                assertEquals(destino, ordem[n - 1]);
                assertEquals(n, Arrays.stream(ordem).distinct().count());
                assertEquals(enumerar(matriz, origem, destino, 1 << origem | 1 << destino), custo(matriz, ordem));
                assertArrayEquals(ordem, OtimizadorParadas.resolver(matriz, origem, destino, 2000));
            }
        }
    }

    @Test void comparaExatoEstrategiaAnteriorEmMatrizesDirecionaisComDozeIntermediarios() {
        var random = new Random(2451);
        long somaExata=0,somaAnterior=0,nsExato=0,nsAnterior=0;
        OtimizadorParadas.orTools(fixture(4, new Random(7)), 0, 3, 2000);
        OtimizadorParadas.resolver(fixture(14, new Random(99)), 0, 13, 2000);
        for (int i=0;i<12;i++) {
            var matriz = fixture(14, random);
            long antes=System.nanoTime();
            var exato = OtimizadorParadas.resolver(matriz, 0, 13, 2000);
            nsExato+=System.nanoTime()-antes;
            antes=System.nanoTime();
            var anterior = OtimizadorParadas.orTools(matriz, 0, 13, 2000);
            nsAnterior+=System.nanoTime()-antes;
            assertTrue(custo(matriz, exato)<=custo(matriz, anterior));
            somaExata+=custo(matriz, exato);
            somaAnterior+=custo(matriz, anterior);
        }
        System.out.printf("14 pontos, 12 amostras, custo exato=%d anterior=%d, médias ns exato=%d anterior=%d, buffers exato=%d bytes%n",
                somaExata,somaAnterior,nsExato/12,nsAnterior/12,(1<<12)*12*(Long.BYTES+Byte.BYTES));
    }

    @Test void comparaEstrategiasNativasAcimaDoLimiteExato() {
        var random = new Random(918);
        long custosGreedy = 0, custosGuiada = 0, tempoGreedy = 0, tempoGuiada = 0;
        for (int amostra = 0; amostra < 6; amostra++) {
            var matriz = fixture(26, random);
            long tempo = System.nanoTime();
            var greedy = OtimizadorParadas.orTools(matriz, 0, 25, 200);
            tempoGreedy += System.nanoTime() - tempo;
            tempo = System.nanoTime();
            var guiada = OtimizadorParadas.orTools(matriz, 0, 25, 200,
                    com.google.ortools.constraintsolver.LocalSearchMetaheuristic.Value.GUIDED_LOCAL_SEARCH);
            tempoGuiada += System.nanoTime() - tempo;
            for (var ordem : List.of(greedy, guiada)) {
                assertEquals(0, ordem[0]);
                assertEquals(25, ordem[25]);
                assertEquals(26, Arrays.stream(ordem).distinct().count());
            }
            custosGreedy += custo(matriz, greedy);
            custosGuiada += custo(matriz, guiada);
        }
        System.out.printf("26 pontos, 6 amostras, custo greedy=%d guiada=%d, médias ns greedy=%d guiada=%d%n",
                custosGreedy, custosGuiada, tempoGreedy / 6, tempoGuiada / 6);
    }

    @Test void planoRevalidaPontosEIdentidadesPreservandoPassageirosNoMesmoPin() {
        var matriz = mock(MatrizViariaMapbox.class);
        when(matriz.habilitada()).thenReturn(true);
        var planejamento = new PlanejamentoLogistico(matriz, 2000);
        var pontos = List.of(ponto("ORIGEM", -35.1, null), ponto("INDIVIDUAL", -35.2, 7L),
                ponto("INDIVIDUAL", -35.2, 8L), ponto("DESTINO", -35.3, null));
        when(matriz.calcular(any(), any(), eq(OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA)))
                .thenReturn(new long[][]{{0,50,1,50},{50,0,50,1},{50,1,0,50},{50,50,50,0}});
        var plano = planejamento.planejar(pontos, OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA, true);
        assertEquals(List.of(8L,7L), plano.aplicar(pontos).stream().flatMap(p->p.passageiros().stream()).map(PassageiroRotaDTO::getId).toList());
        var mudou = List.of(pontos.get(0), pontos.get(1), ponto("INDIVIDUAL", -35.2, 9L), pontos.get(3));
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> plano.aplicar(mudou)).getStatusCode().value());
    }

    @Test void refinaSomenteVoltaPrivadaEReutilizaProposta() {
        var matriz = mock(MatrizViariaMapbox.class);
        when(matriz.habilitada()).thenReturn(true);
        var refinamento = mock(RefinamentoVolta.class);
        when(refinamento.habilitado()).thenReturn(true);
        when(refinamento.refinar(any(),any(),any(),any())).thenReturn(new int[]{0,2,1,3});
        var planejamento = new PlanejamentoLogistico(matriz,2000);
        org.springframework.test.util.ReflectionTestUtils.setField(planejamento,"refinamento",refinamento);
        var pontos = List.of(ponto("ORIGEM",-35.1,null),ponto("INDIVIDUAL",-35.2,7L),
                ponto("INDIVIDUAL",-35.25,8L),ponto("DESTINO",-35.3,null));
        when(matriz.calcular(any(),any(),any())).thenReturn(new long[][]{
                {0,1,50,50},{50,0,1,50},{50,50,0,1},{50,50,50,0}});
        var privada = OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA;
        assertEquals(7L,planejamento.planejar(pontos,privada,true,false).aplicar(pontos).get(1).passageiros().getFirst().getId());
        verifyNoInteractions(refinamento);
        assertEquals(8L,planejamento.planejar(pontos,privada,true,true).aplicar(pontos).get(1).passageiros().getFirst().getId());
        assertEquals(8L,planejamento.sugerir(pontos,privada,true).aplicar(pontos).get(1).passageiros().getFirst().getId());
        verify(refinamento,times(1)).refinar(any(),any(),any(),any());
        planejamento.planejar(pontos,OrcamentoMatrizViaria.Modalidade.EXCURSAO,true,true);
        verify(refinamento,times(1)).refinar(any(),any(),any(),any());
    }

    private PontoColetaPrivadaDTO ponto(String tipo, double lon, Long aluno) {
        return new PontoColetaPrivadaDTO(tipo, null, "Sintético", -8.3, lon,
                aluno == null ? List.of() : List.of(new PassageiroRotaDTO(aluno, "Pessoa", -8.3, lon)));
    }
}
