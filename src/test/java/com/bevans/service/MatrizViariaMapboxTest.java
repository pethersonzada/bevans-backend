package com.bevans.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.mockito.ArgumentMatchers;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MatrizViariaMapboxTest {
    private final ObjectMapper json=new ObjectMapper();
    @Test void preservaTemposDirecionaisSemSimetrizar() throws Exception {
        long[][] m=MatrizViariaMapbox.interpretar(json.readTree("""
            {"code":"Ok","durations":[[0,12.5],[40.1,0]]}
            """),2,2);
        assertArrayEquals(new long[]{0,12500},m[0]);
        assertArrayEquals(new long[]{40100,0},m[1]);
    }
    @Test void retangulosParalelosRespeitamLimiteEReconstroemCustosDirecionais() {
        var cliente = mock(HttpClient.class);
        var primeira = new CompletableFuture<HttpResponse<String>>();
        var inicial = new java.util.concurrent.atomic.AtomicReference<HttpResponse<String>>();
        var chamadas = new java.util.concurrent.atomic.AtomicInteger();
        when(cliente.sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
            .thenAnswer(invocacao -> {
                HttpRequest req = invocacao.getArgument(0);
                String[] pontos = req.uri().getPath().substring(req.uri().getPath().lastIndexOf('/') + 1).split(";");
                assertTrue(pontos.length <= 25);
                String[] parametros = req.uri().getQuery().split("&");
                int[] origens = Arrays.stream(parametros[1].substring("sources=".length()).split(";")).mapToInt(Integer::parseInt).toArray();
                int[] destinos = Arrays.stream(parametros[2].substring("destinations=".length()).split(";")).mapToInt(Integer::parseInt).toArray();
                var matriz = json.createArrayNode();
                for (int origem : origens) {
                    var linha = matriz.addArray();
                    int latOrigem = (int) Double.parseDouble(pontos[origem].split(",")[1]);
                    for (int destino : destinos) {
                        int latDestino = (int) Double.parseDouble(pontos[destino].split(",")[1]);
                        linha.add(latOrigem * 100 + latDestino);
                    }
                }
                @SuppressWarnings("unchecked")
                HttpResponse<String> resposta = mock(HttpResponse.class);
                when(resposta.statusCode()).thenReturn(200);
                when(resposta.body()).thenReturn(json.createObjectNode().put("code", "Ok").set("durations", matriz).toString());
                int chamada = chamadas.incrementAndGet();
                if (chamada == 1) {
                    inicial.set(resposta);
                    return primeira;
                }
                if (chamada == 2) primeira.complete(inicial.get());
                return CompletableFuture.completedFuture(resposta);
            });
        double[] latitudes = IntStream.rangeClosed(1, 26).asDoubleStream().toArray();
        double[] longitudes = new double[26];
        long[][] resultado = new MatrizViariaMapbox(true, "token-sintetico", cliente).calcular(latitudes, longitudes);
        assertEquals(9, chamadas.get());
        assertEquals(126_000, resultado[0][25]);
        assertEquals(2_601_000, resultado[25][0]);
        assertEquals(102_000, resultado[0][1]);
    }
    @Test void rejeitaMatrizIncompletaOuPontoInacessivel() throws Exception {
        assertThrows(ResponseStatusException.class,()->MatrizViariaMapbox.interpretar(json.readTree("{\"code\":\"Ok\",\"durations\":[[0,null],[1,0]]}"),2,2));
        assertThrows(ResponseStatusException.class,()->MatrizViariaMapbox.interpretar(json.readTree("{\"code\":\"Ok\",\"durations\":[[0]]}"),2,2));
    }
    @Test void semTokenFalhaExplicitamente(){
        var matriz=new MatrizViariaMapbox(true,"");
        assertTrue(matriz.habilitada());
        assertThrows(ResponseStatusException.class,()->matriz.calcular(new double[]{-8,-8.1},new double[]{-35,-35.1}));
    }
    @Test void coordenadasIdenticasCompartilhamCustoSemChamadaExterna(){
        var matriz=new MatrizViariaMapbox(true,"token-de-teste");
        var m=matriz.calcular(new double[]{-8,-8,-8},new double[]{-35,-35,-35});
        assertArrayEquals(new long[]{0,0,0},m[1]);
    }
}
