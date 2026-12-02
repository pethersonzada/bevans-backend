package com.bevans.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class GeocodingServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC);
    private static final GeocodingService.Entrada BUSCA =
            new GeocodingService.Entrada("Rua de Exemplo", GeocodingService.Modo.SUGGESTIONS, null, null);

    @Test void consultaEstruturadaNaoEnviaTextoLivreNemProximidadePrivada() throws Exception {
        var http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(200);
        when(resposta.body()).thenReturn("{\"results\":[]}");
        when(http.sendAsync(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenAnswer(invocacao -> {
                    HttpRequest req = invocacao.getArgument(0);
                    assertEquals("api.geoapify.com", req.uri().getHost());
                    assertEquals("/v1/geocode/search", req.uri().getPath());
                    String q = req.uri().getRawQuery();
                    assertTrue(q.contains("housenumber=123"));
                    assertTrue(q.contains("city=Cidade+Exemplo"));
                    assertFalse(q.contains("complemento") || q.contains("proximity"));
                    assertEquals(5, req.timeout().orElseThrow().toSeconds());
                    return CompletableFuture.completedFuture(resposta);
                });
        var service = new GeocodingService(new GeoapifyGeocodificacao("sintetica", new ObjectMapper(), CLOCK, http), CLOCK, 10, 0);
        var base = new GeocodingService.Base("Rua Exemplo", "123", "Cidade Exemplo");
        assertEquals(List.of(), service.buscar("uid-fixture", new GeocodingService.Entrada("123, complemento", GeocodingService.Modo.NUMBER,
                new GeocodingService.Proximidade(-8.26781, -35.71234), base)));
    }

    @Test void rejeitaAproximacaoNumeroErradoECidadeErrada() throws Exception {
        var json = new ObjectMapper();
        var item = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree("""
                {"place_id":"exato","formatted":"Rua Exemplo, 123, Cidade Exemplo","lat":-8.2,"lon":-35.7,
                "country_code":"br","street":"Rua Exemplo","housenumber":"123","city":"Cidade Exemplo",
                "result_type":"building","rank":{"confidence_building_level":0.9,"match_type":"full_match"}}
                """);
        var dados = json.createObjectNode();
        dados.putArray("results").add(item).add(item.deepCopy().put("place_id", "rua").put("result_type", "street"))
                .add(item.deepCopy().put("place_id", "numero").put("housenumber", "124"))
                .add(item.deepCopy().put("place_id", "cidade").put("city", "Outro Município"))
                .add(item.deepCopy().put("place_id", "coordenada").put("lat", 91))
                .add(item.deepCopy().put("place_id", "predio").put("rank", ""));
        var base = new GeocodingService.Base("Rua Exemplo", "123", "Cidade Exemplo");
        var resultados = GeoapifyGeocodificacao.interpretar(dados, base);
        assertEquals(1, resultados.size());
        assertEquals("endereco", resultados.getFirst().precisao());
        assertTrue(GeoapifyGeocodificacao.interpretar(dados, null).stream().allMatch(r -> r.precisao().equals("aproximada")));
    }

    @Test void timeoutDoTransporteViraIndisponibilidadeSemVazarResposta() {
        var http = mock(HttpClient.class);
        when(http.sendAsync(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenReturn(CompletableFuture.failedFuture(new java.net.http.HttpTimeoutException("erro privado")));
        var service = new GeocodingService(new GeoapifyGeocodificacao("sintetica", new ObjectMapper(), CLOCK, http), CLOCK, 10, 0);
        var falha = assertThrows(ResponseStatusException.class, () -> service.buscar("uid-fixture", BUSCA));
        assertEquals(503, falha.getStatusCode().value());
        assertFalse(falha.getReason().contains("erro privado"));
    }

    @Test void protegeEntradaQuotaEBackoff() {
        var provedor = mock(ProvedorGeocodificacao.class);
        var service = new GeocodingService(provedor, CLOCK, 1, 0);
        assertEquals(503, assertThrows(ResponseStatusException.class, () -> service.buscar("uid", BUSCA)).getStatusCode().value());
        when(provedor.disponivel()).thenReturn(true);
        assertThrows(IllegalArgumentException.class, () -> service.buscar("uid", new GeocodingService.Entrada("Rua Exemplo",
                GeocodingService.Modo.SUGGESTIONS, new GeocodingService.Proximidade(91., -35.), null)));
        when(provedor.buscar(any())).thenThrow(GeocodingService.limite(45));
        assertEquals("45", assertThrows(ResponseStatusException.class,
                () -> service.buscar("uid", BUSCA)).getHeaders().getFirst("Retry-After"));
        assertEquals(429, assertThrows(ResponseStatusException.class, () -> service.buscar("outro", BUSCA)).getStatusCode().value());
        verify(provedor, times(1)).buscar(any());
    }

    @Test void deduplicaConsultasSimultaneasEAplicaLimiteDiario() throws Exception {
        var provedor = mock(ProvedorGeocodificacao.class);
        when(provedor.disponivel()).thenReturn(true);
        var iniciou = new CountDownLatch(1);
        var liberar = new CountDownLatch(1);
        when(provedor.buscar(any())).thenAnswer(x -> {
            iniciou.countDown();
            assertTrue(liberar.await(3, TimeUnit.SECONDS));
            return List.of();
        });
        var service = new GeocodingService(provedor, CLOCK, 1, 0);
        var um = CompletableFuture.supplyAsync(() -> service.buscar("um", BUSCA));
        try {
            assertTrue(iniciou.await(2, TimeUnit.SECONDS));
            var outro = new java.util.concurrent.FutureTask<>(() -> service.buscar("dois", BUSCA));
            Thread t = Thread.ofPlatform().start(outro);
            long fim = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (t.getState() != Thread.State.TIMED_WAITING && t.isAlive() && System.nanoTime() < fim) Thread.sleep(5);
            assertEquals(Thread.State.TIMED_WAITING, t.getState());
            liberar.countDown();
            assertEquals(List.of(), outro.get(2, TimeUnit.SECONDS));
            assertEquals(List.of(), um.get(2, TimeUnit.SECONDS));
            assertEquals(429, assertThrows(ResponseStatusException.class, () -> service.buscar("tres",
                    new GeocodingService.Entrada("Outra Rua", GeocodingService.Modo.SUGGESTIONS, null, null))).getStatusCode().value());
            verify(provedor, times(1)).buscar(any());
        } finally {
            liberar.countDown();
        }
    }
}
