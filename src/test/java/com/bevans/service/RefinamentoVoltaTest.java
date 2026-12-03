package com.bevans.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RefinamentoVoltaTest {
    @Test void candidatasPreservamTodosOsPontosEExtremosNosDoisSentidos() {
        long[][] m = new long[12][12];
        for (int i=0; i<12; i++) for (int j=0; j<12; j++) m[i][j] = i==j ? 0 : 60_000;
        for (int origem : new int[]{0,11}) {
            int[] base = java.util.stream.IntStream.range(0,12).map(i -> origem == 0 ? i : 11-i).toArray();
            var opcoes = RefinamentoSequenciaVolta.candidatas(m,base);
            assertEquals(3, opcoes.size());
            assertArrayEquals(base, opcoes.getFirst());
            for (var ordem : opcoes) {
                assertEquals(origem, ordem[0]);
                assertEquals(11-origem, ordem[11]);
                assertEquals(12, Arrays.stream(ordem).distinct().count());
            }
            assertFalse(Arrays.equals(opcoes.get(1),opcoes.get(2)));
        }
    }

    @Test void reproduzComparacaoDaVolta123SemDadosPessoais() {
        var original = new RefinamentoSequenciaVolta.Medida(78.55*60,52.62*60,75.85*60);
        var motorista = new RefinamentoSequenciaVolta.Medida(78.37*60,51.72*60,75.67*60);
        var alternativa = new RefinamentoSequenciaVolta.Medida(83.40*60,55.52*60,80.70*60);
        assertEquals(1, RefinamentoSequenciaVolta.escolher(List.of(original,motorista,alternativa)));
    }

    @Test void preservaBaseComGanhoInsignificanteOuPrejuizo() {
        var base = new RefinamentoSequenciaVolta.Medida(1000,500,900);
        assertEquals(0, RefinamentoSequenciaVolta.escolher(List.of(base,
                new RefinamentoSequenciaVolta.Medida(990,490,890),
                new RefinamentoSequenciaVolta.Medida(1001,400,850),
                new RefinamentoSequenciaVolta.Medida(900,501,850),
                new RefinamentoSequenciaVolta.Medida(990,400,931))));
    }

    @Test void calculaTempoIndividualSemContarRetornoAposUltimoDesembarque() {
        var m = RefinamentoSequenciaVolta.medirDirecoes(new double[]{100,50,80});
        assertEquals(230,m.total(),0.001);
        assertEquals(125,m.media(),0.001);
        assertEquals(150,m.ultimo(),0.001);
    }

    @Test void rejeitaRespostaIncompletaEValidaDuracoes() throws Exception {
        var json = new ObjectMapper();
        var resposta = json.readTree("""
                {"code":"Ok","waypoints":[{},{},{},{}],"routes":[
                  {"duration":230,"legs":[{"duration":100},{"duration":50},{"duration":80}]}]}
                """);
        assertEquals(125, RefinamentoVolta.interpretar(resposta,4).media(),0.001);
        assertThrows(IllegalArgumentException.class, () -> RefinamentoVolta.interpretar(resposta,5));
        assertThrows(IllegalArgumentException.class, () -> RefinamentoVolta.interpretar(
                json.readTree("{\"code\":\"NoRoute\"}"),4));
    }

    @Test void limiteDePontosNaoAmpliaConsultas() {
        int[] base = java.util.stream.IntStream.range(0,15).toArray();
        assertEquals(1,RefinamentoSequenciaVolta.candidatas(new long[15][15],base).size());
    }
}
