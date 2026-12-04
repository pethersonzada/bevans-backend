package com.bevans.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.StringJoiner;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
class RefinamentoIda {
    private static final Logger log = LoggerFactory.getLogger(RefinamentoIda.class);
    private final boolean habilitado;
    private final String token;
    private final int limiteMensal;
    private final OrcamentoMatrizViaria orcamento;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();
    private final Semaphore vagas = new Semaphore(2);

    @org.springframework.beans.factory.annotation.Autowired
    RefinamentoIda(OrcamentoMatrizViaria orcamento,
            @Value("${APP_ROUTE_REFINEMENT_OUTBOUND_ENABLED:false}") boolean habilitado,
            @Value("${APP_MAPBOX_MATRIX_TOKEN:}") String token,
            @Value("${APP_MAPBOX_DIRECTIONS_OUTBOUND_MONTHLY_REQUESTS:150}") int limiteMensal) {
        this(orcamento, habilitado, token, limiteMensal,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
    }

    RefinamentoIda(OrcamentoMatrizViaria orcamento, boolean habilitado, String token, int limiteMensal, HttpClient http) {
        this.http = http;
        if (limiteMensal < 1 || limiteMensal > 100_000) throw new IllegalArgumentException("Orçamento Directions inválido.");
        this.orcamento = orcamento;
        this.habilitado = habilitado;
        this.token = token.trim();
        this.limiteMensal = limiteMensal;
    }

    boolean habilitado() { return habilitado; }

    int[] refinar(double[] lat, double[] lon, long[][] matriz, long[][] distancias, int[] base) {
        if (!habilitado || token.isEmpty() || base.length > RefinamentoSequenciaIda.LIMITE_PONTOS ||
                base.length < 4 || !vagas.tryAcquire()) return base;
        int consultas = 0;
        try {
            var candidatas = RefinamentoSequenciaIda.candidatas(matriz, distancias, base);
            if (candidatas.size() < 2) {
                log.debug("rota_refinamento sentido=IDA resultado=MATRIX_MANTIDA motivo=GANHO_MATRIX_INSUFICIENTE consultas=0");
                return base;
            }
            var medidas = new ArrayList<RefinamentoSequenciaIda.Medida>();
            long prazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
            for (var ordem : candidatas) {
                restante(prazo);
                orcamento.reservarDirectionsIda(limiteMensal);
                ContagemDirectionsPlanejamento.registrar();
                consultas++;
                medidas.add(consultar(lat, lon, ordem, prazo));
                // A primeira alternativa é a menor distância na Matrix.
                // Se já passou todos os limites reais, poupa a terceira chamada.
                if (medidas.size() >= 2 && RefinamentoSequenciaIda.escolher(medidas) != 0) break;
            }
            int escolhida = RefinamentoSequenciaIda.escolher(medidas);
            log.info("rota_refinamento sentido=IDA pontos={} consultas={} resultado={} ganho_total_s={} ganho_medio_s={} ganho_distancia_m={}",
                    base.length, consultas, escolhida == 0 ? "MATRIX_MANTIDA" : "DIRECTIONS",
                    Math.round(medidas.getFirst().total() - medidas.get(escolhida).total()),
                    Math.round(medidas.getFirst().media() - medidas.get(escolhida).media()),
                    Math.round(medidas.getFirst().distancia() - medidas.get(escolhida).distancia()));
            return candidatas.get(escolhida);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.info("rota_refinamento sentido=IDA resultado=MATRIX_MANTIDA motivo=INTERROMPIDO consultas={}", consultas);
            return base;
        } catch (Exception ex) {
            // Nunca imprimir URL, token, coordenadas, resposta externa ou mensagem da exceção.
            log.info("rota_refinamento sentido=IDA resultado=MATRIX_MANTIDA motivo=VALIDACAO_INDISPONIVEL consultas={}", consultas);
            return base;
        } finally {
            vagas.release();
        }
    }

    private static long restante(long prazo) throws java.util.concurrent.TimeoutException {
        long ns = prazo - System.nanoTime();
        if (ns <= 0) throw new java.util.concurrent.TimeoutException();
        return ns;
    }

    private RefinamentoSequenciaIda.Medida consultar(double[] lat, double[] lon, int[] ordem, long prazo) throws Exception {
        var coords = new StringJoiner(";");
        for (int i : ordem) coords.add(lon[i] + "," + lat[i]);
        String url = "https://api.mapbox.com/directions/v5/mapbox/driving/" + coords
                + "?continue_straight=false&overview=false&steps=false&access_token="
                + URLEncoder.encode(token, StandardCharsets.UTF_8);
        long ns = Math.min(restante(prazo), TimeUnit.SECONDS.toNanos(2));
        var req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofNanos(ns)).GET().build();
        var futuro = http.sendAsync(req, HttpResponse.BodyHandlers.ofString());
        try {
            var resp = futuro.get(Math.min(ns, restante(prazo)), TimeUnit.NANOSECONDS);
            if (resp.statusCode() == 429) orcamento.suspender("DIRECTIONS",resp.headers().firstValue("Retry-After").orElse(""));
            if (resp.statusCode() != 200) throw new IllegalStateException("Directions indisponível.");
            return interpretar(json.readTree(resp.body()), ordem.length);
        } finally {
            if (!futuro.isDone()) futuro.cancel(true);
        }
    }

    static RefinamentoSequenciaIda.Medida interpretar(JsonNode resposta, int pontos) {
        if (resposta == null || !"Ok".equals(resposta.path("code").asText()) ||
                !resposta.path("waypoints").isArray() || resposta.path("waypoints").size() != pontos)
            throw new IllegalArgumentException("Directions inválido.");
        var rota = resposta.path("routes").path(0);
        var legs = rota.path("legs");
        if (!legs.isArray() || legs.size() != pontos - 1) throw new IllegalArgumentException("Trechos incompletos.");
        double[] duracoes = new double[legs.size()];
        double[] distancias = new double[legs.size()];
        for (int i = 0; i < duracoes.length; i++) {
            var valor = legs.get(i).path("duration");
            if (!valor.isNumber()) throw new IllegalArgumentException("Duração ausente.");
            duracoes[i] = valor.asDouble();
            var distancia = legs.get(i).path("distance");
            if (!distancia.isNumber()) throw new IllegalArgumentException("Distância ausente.");
            distancias[i] = distancia.asDouble();
        }
        var medida = RefinamentoSequenciaIda.medir(duracoes, distancias);
        var total = rota.path("duration");
        if (!total.isNumber() || !Double.isFinite(total.asDouble()) ||
                Math.abs(total.asDouble() - medida.total()) > Math.max(2, pontos * 0.2))
            throw new IllegalArgumentException("Duração total inconsistente.");
        var distancia = rota.path("distance");
        if (!distancia.isNumber() || !Double.isFinite(distancia.asDouble()) ||
                Math.abs(distancia.asDouble()-medida.distancia()) > Math.max(2,pontos*0.2))
            throw new IllegalArgumentException("Distância total inconsistente.");
        return medida;
    }
}
