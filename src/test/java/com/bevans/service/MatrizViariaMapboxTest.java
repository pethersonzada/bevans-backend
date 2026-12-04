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
    @Test void reutilizaMatrizCanonicaSemPerderDirecaoOuContabilizarDuasVezes() {
        var cliente = mock(HttpClient.class);
        var orcamento = mock(OrcamentoMatrizViaria.class);
        @SuppressWarnings("unchecked")
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(200);
        when(resposta.body()).thenReturn("{\"code\":\"Ok\",\"durations\":[[0,12],[40,0]]}");
        when(cliente.sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenReturn(CompletableFuture.completedFuture(resposta));
        var matriz = new MatrizViariaMapbox(true, "fixture", cliente, orcamento, 5);
        var modalidade = OrcamentoMatrizViaria.Modalidade.PUBLICA_FLEXIVEL;
        assertArrayEquals(new long[]{0, 12_000}, matriz.calcular(new double[]{1, 2}, new double[]{0, 0}, modalidade)[0]);
        assertArrayEquals(new long[]{0, 40_000, 0}, matriz.calcular(new double[]{2, 1, 2}, new double[]{0, 0, 0}, modalidade)[0]);
        verify(orcamento).reservar(modalidade, 4);
        verify(cliente).sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }

    @Test void consultasSimultaneasCompartilhamRequisicaoMesmoComCacheDesabilitado() throws Exception {
        var cliente = mock(HttpClient.class);
        var contador = mock(OrcamentoMatrizViaria.class);
        var envio = new java.util.concurrent.CountDownLatch(1);
        var pendente = new CompletableFuture<HttpResponse<String>>();
        when(cliente.sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenAnswer(invocacao -> {
                    envio.countDown();
                    return pendente;
                });
        @SuppressWarnings("unchecked")
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(200);
        when(resposta.body()).thenReturn("{\"code\":\"Ok\",\"durations\":[[0,12],[40,0]]}");
        var matriz = new MatrizViariaMapbox(true, "fixture", cliente, contador, 0);
        var modalidade = OrcamentoMatrizViaria.Modalidade.PUBLICA_FLEXIVEL;
        var lider = CompletableFuture.supplyAsync(() -> matriz.calcular(new double[]{1, 2}, new double[]{0, 0}, modalidade));
        try {
            assertTrue(envio.await(3, java.util.concurrent.TimeUnit.SECONDS));
            var seguidor = new java.util.concurrent.FutureTask<>(() ->
                    matriz.calcular(new double[]{2, 1}, new double[]{0, 0}, modalidade));
            var thread = Thread.ofPlatform().start(seguidor);
            long prazo = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
            while (thread.getState() != Thread.State.TIMED_WAITING && thread.isAlive() && System.nanoTime() < prazo)
                Thread.sleep(5);
            assertEquals(Thread.State.TIMED_WAITING, thread.getState());
            pendente.complete(resposta);
            assertArrayEquals(new long[]{0, 12_000}, lider.get(3, java.util.concurrent.TimeUnit.SECONDS)[0]);
            assertArrayEquals(new long[]{0, 40_000}, seguidor.get(3, java.util.concurrent.TimeUnit.SECONDS)[0]);
            verify(contador).reservar(modalidade, 4);
            verify(cliente).sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
        } finally {
            pendente.complete(resposta);
        }
    }

    @Test void contabilizaFalhaERecuaAntesDeEnviarOutraConsulta() {
        var cliente = mock(HttpClient.class);
        var orcamento = mock(OrcamentoMatrizViaria.class);
        @SuppressWarnings("unchecked")
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(429);
        when(resposta.headers()).thenReturn(java.net.http.HttpHeaders.of(
                java.util.Map.of("Retry-After", java.util.List.of("10")), (nome, valor) -> true));
        when(cliente.sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenReturn(CompletableFuture.completedFuture(resposta));
        var matriz = new MatrizViariaMapbox(true, "fixture", cliente, orcamento, 0);
        var modalidade = OrcamentoMatrizViaria.Modalidade.EXCURSAO;
        assertEquals(503, assertThrows(ResponseStatusException.class,
                () -> matriz.calcular(new double[]{1, 2}, new double[]{0, 0}, modalidade)).getStatusCode().value());
        assertTrue(assertThrows(ResponseStatusException.class,
                () -> matriz.calcular(new double[]{1, 3}, new double[]{0, 0}, modalidade)).getReason().contains("recuperação"));
        verify(orcamento).reservar(modalidade, 4);
        verify(cliente).sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }

    @Test void duracaoEDistanciaNaMesmaChamadaPreservamAssimetriaEDeduplicacao() {
        var cliente = mock(HttpClient.class);
        var contador = mock(OrcamentoMatrizViaria.class);
        @SuppressWarnings("unchecked")
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(200);
        when(resposta.body()).thenReturn("""
                {"code":"Ok","durations":[[0,12],[40,0]],"distances":[[0,123.4],[432.1,0]]}
                """);
        when(cliente.sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenReturn(java.util.concurrent.CompletableFuture.completedFuture(resposta));
        var matriz = new MatrizViariaMapbox(true, "token-sintetico", cliente, contador, 0);
        var modalidade = OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA;
        var custo=matriz.calcularComDistancias(new double[]{2,1,2},new double[]{0,0,0},modalidade);
        assertArrayEquals(new long[]{0,40_000,0},custo.tempos()[0]);
        assertArrayEquals(new long[]{0,432_100,0},custo.distancias()[0]);
        verify(cliente).sendAsync(argThat(req -> req.uri().getQuery().contains("annotations=duration,distance")),
                ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
        verify(contador).reservar(modalidade,4);
    }

    @Test void distanciaAusenteMantemTemposValidosSemNovaConsulta() {
        var cliente = mock(HttpClient.class);
        @SuppressWarnings("unchecked")
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(200);
        when(resposta.body()).thenReturn("""
                {"code":"Ok","durations":[[0,12],[40,0]]}
                """);
        when(cliente.sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenReturn(java.util.concurrent.CompletableFuture.completedFuture(resposta));
        var matriz=new MatrizViariaMapbox(true,"token-sintetico",cliente);
        var custo=matriz.calcularComDistancias(new double[]{1,2},new double[]{0,0},
                OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA);
        assertArrayEquals(new long[]{0,12_000},custo.tempos()[0]);
        assertNull(custo.distancias());
        verify(cliente,times(1)).sendAsync(any(HttpRequest.class),ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
    }
}
