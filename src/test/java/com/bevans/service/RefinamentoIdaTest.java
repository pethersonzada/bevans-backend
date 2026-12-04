package com.bevans.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RefinamentoIdaTest {
    @Test void calculaTempoAPartirDoEmbarque() {
        var m=RefinamentoSequenciaIda.medir(new double[]{100,50,80},new double[]{1000,500,800});
        assertEquals(230,m.total(),0.001);
        assertEquals(2300,m.distancia(),0.001);
        assertEquals(105,m.media(),0.001);
        assertEquals(130,m.maximo(),0.001);
    }
    @Test void reproduzViagem127SemDadosPessoais() {
        var base=new RefinamentoSequenciaIda.Medida(62.01*60,45780,41.17*60,52.98*60);
        var manual=new RefinamentoSequenciaIda.Medida(62.58*60,42440,42.95*60,53.55*60);
        var equilibrada=new RefinamentoSequenciaIda.Medida(62.61*60,42120,41.53*60,53.58*60);
        assertEquals(2,RefinamentoSequenciaIda.escolher(List.of(base,manual,equilibrada)));
    }
    @Test void rejeitaEconomiaInsuficienteOuPrejuizoAoPassageiro() {
        var base=new RefinamentoSequenciaIda.Medida(1000,10000,500,900);
        assertEquals(0,RefinamentoSequenciaIda.escolher(List.of(base,
                new RefinamentoSequenciaIda.Medida(1000,9800,500,900),
                new RefinamentoSequenciaIda.Medida(1061,9000,500,900),
                new RefinamentoSequenciaIda.Medida(1000,9000,621,900),
                new RefinamentoSequenciaIda.Medida(1000,9000,500,1021))));
    }
    @Test void candidatasPreservamExtremosEOrdemEconomica() {
        long[][] t={{0,1000,1000,1000},{1000,0,1000,1000},{1000,1000,0,1000},{1000,1000,1000,0}};
        long[][] d={{0,10000,1000,10000},{10000,0,10000,1000},{10000,1000,0,10000},{10000,10000,10000,0}};
        int[] base={0,1,2,3};
        var opcoes=RefinamentoSequenciaIda.candidatas(t,d,base);
        assertEquals(2,opcoes.size());
        assertArrayEquals(base,opcoes.getFirst());
        assertArrayEquals(new int[]{0,2,1,3},opcoes.get(1));
        for(var o:opcoes) assertEquals(4,Arrays.stream(o).distinct().count());
    }
    @Test void interpretaDirectionsERejeitaDistanciaAusente() throws Exception {
        var json=new ObjectMapper();
        var r=json.readTree("""
            {"code":"Ok","waypoints":[{},{},{},{}],"routes":[{"duration":230,"distance":2300,
            "legs":[{"duration":100,"distance":1000},{"duration":50,"distance":500},{"duration":80,"distance":800}]}]}
            """);
        assertEquals(105,RefinamentoIda.interpretar(r,4).media(),0.001);
        ((com.fasterxml.jackson.databind.node.ObjectNode)r.path("routes").path(0)).remove("distance");
        assertThrows(IllegalArgumentException.class,()->RefinamentoIda.interpretar(r,4));
    }

    @Test void matrizSemEconomiaEvitaDirectionsInteiramente() {
        long[][] t={{0,1000,1000,1000},{1000,0,1000,1000},{1000,1000,0,1000},{1000,1000,1000,0}};
        int[] base={0,1,2,3};
        assertEquals(1,RefinamentoSequenciaIda.candidatas(t,t,base).size());
        var http=org.mockito.Mockito.mock(java.net.http.HttpClient.class);
        var orcamento=org.mockito.Mockito.mock(OrcamentoMatrizViaria.class);
        var refino=new RefinamentoIda(orcamento,true,"sintetico",150,http);
        assertArrayEquals(base,refino.refinar(new double[4],new double[4],t,t,base));
        org.mockito.Mockito.verifyNoInteractions(http,orcamento);
    }

    @Test void paraAposEconomicaAceitaEConsultaTerceiraSomenteSeNecessario() {
        int[] base={0,1,2,3,4};
        long[][] t=new long[5][5],d=new long[5][5];
        for(int i=0;i<5;i++) for(int j=0;j<5;j++) {
            t[i][j]=i==j?0:60_000;
            d[i][j]=i==j?0:100_000;
        }
        // Alternativa econômica 0,3,2,1,4 e uma alternativa equilibrada distinta.
        d[0][3]=d[3][2]=d[2][1]=d[1][4]=10_000;
        d[0][2]=d[2][3]=d[3][1]=20_000;
        var opcoes=RefinamentoSequenciaIda.candidatas(t,d,base);
        assertEquals(3,opcoes.size());
        for(boolean aceitaPrimeira:new boolean[]{true,false}) {
            var http=org.mockito.Mockito.mock(java.net.http.HttpClient.class);
            var orcamento=org.mockito.Mockito.mock(OrcamentoMatrizViaria.class);
            var chamadas=new java.util.concurrent.atomic.AtomicInteger();
            org.mockito.Mockito.when(http.sendAsync(org.mockito.ArgumentMatchers.any(java.net.http.HttpRequest.class),
                    org.mockito.ArgumentMatchers.<java.net.http.HttpResponse.BodyHandler<String>>any()))
                .thenAnswer(inv -> {
                    int chamada=chamadas.incrementAndGet();
                    double duracao=chamada==2&&!aceitaPrimeira?100:60;
                    double distancia=chamada==1?100:80;
                    var json=new ObjectMapper();
                    var resposta=json.createObjectNode().put("code","Ok");
                    var pontos=resposta.putArray("waypoints");
                    for(int i=0;i<5;i++) pontos.addObject();
                    var rota=resposta.putArray("routes").addObject().put("duration",4*duracao).put("distance",4*distancia);
                    var legs=rota.putArray("legs");
                    for(int i=0;i<4;i++) legs.addObject().put("duration",duracao).put("distance",distancia);
                    @SuppressWarnings("unchecked")
                    java.net.http.HttpResponse<String> resp=org.mockito.Mockito.mock(java.net.http.HttpResponse.class);
                    org.mockito.Mockito.when(resp.statusCode()).thenReturn(200);
                    org.mockito.Mockito.when(resp.body()).thenReturn(resposta.toString());
                    return java.util.concurrent.CompletableFuture.completedFuture(resp);
                });
            var refino=new RefinamentoIda(orcamento,true,"sintetico",150,http);
            var ordem=refino.refinar(new double[5],new double[5],t,d,base);
            int esperado=aceitaPrimeira?2:3;
            assertArrayEquals(opcoes.get(esperado-1),ordem);
            assertEquals(esperado,chamadas.get());
            org.mockito.Mockito.verify(orcamento,org.mockito.Mockito.times(esperado)).reservarDirectionsIda(150);
        }
    }
}
