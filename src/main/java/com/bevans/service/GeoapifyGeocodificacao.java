package com.bevans.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class GeoapifyGeocodificacao implements ProvedorGeocodificacao {
    private final String chave;
    private final HttpClient http;
    private final ObjectMapper json;
    private final Clock clock;

    @Autowired
    GeoapifyGeocodificacao(@Value("${APP_GEOAPIFY_API_KEY:}") String chave, ObjectMapper json, Clock clock) {
        this(chave, json, clock, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
    }

    GeoapifyGeocodificacao(String chave, ObjectMapper json, Clock clock, HttpClient http) {
        this.chave = chave.strip();
        this.http = http;
        this.json = json;
        this.clock = clock;
    }

    @Override public boolean disponivel() { return !chave.isEmpty(); }

    @Override public List<GeocodingService.Resultado> buscar(GeocodingService.Consulta consulta) {
        if (!disponivel()) throw GeocodingService.indisponivel();
        var params = new LinkedHashMap<String, String>();
        params.put("format", "json");
        params.put("lang", "pt");
        params.put("limit", "8");
        params.put("filter", "countrycode:br");
        String caminho;
        if (consulta.modo() == GeocodingService.Modo.NUMBER) {
            caminho = "search";
            params.put("street", consulta.base().rua());
            params.put("housenumber", consulta.base().numero());
            params.put("city", consulta.base().cidade());
            params.put("country", "Brasil");
        } else {
            caminho = "autocomplete";
            params.put("text", consulta.texto());
            if (consulta.proximidade() != null) {
                var p = consulta.proximidade();
                params.put("bias", "proximity:" + p.longitude() + "," + p.latitude());
            }
        }
        params.put("apiKey", chave);
        var req = HttpRequest.newBuilder(URI.create("https://api.geoapify.com/v1/geocode/" + caminho + "?" + query(params)))
                .timeout(Duration.ofSeconds(5)).GET().build();
        var pendente = http.sendAsync(req, HttpResponse.BodyHandlers.ofString());
        try {
            var resposta = pendente.get(5, TimeUnit.SECONDS);
            if (resposta.statusCode() == 429) {
                throw GeocodingService.limite(retryAfter(resposta.headers().firstValue("Retry-After").orElse("")));
            }
            if (resposta.statusCode() != 200 || resposta.body().length() > 262144) {
                throw GeocodingService.indisponivel();
            }
            return interpretar(json.readTree(resposta.body()), consulta.base());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw GeocodingService.indisponivel();
        } catch (java.io.IOException | ExecutionException | TimeoutException ex) {
            throw GeocodingService.indisponivel();
        } finally {
            if (!pendente.isDone()) pendente.cancel(true);
        }
    }

    private String query(Map<String, String> params) {
        return params.entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    static List<GeocodingService.Resultado> interpretar(JsonNode resposta, GeocodingService.Base base) {
        if (resposta == null || !resposta.path("results").isArray()) throw GeocodingService.indisponivel();
        var resultados = new LinkedHashMap<String, GeocodingService.Resultado>();
        for (var item : resposta.path("results")) {
            if (resultados.size() >= 8) break;
            String id = item.path("place_id").asText("");
            String nome = item.path("formatted").asText("");
            var lat = item.path("lat");
            var lon = item.path("lon");
            if (id.isBlank() || id.length() > 256 || nome.isBlank() || nome.length() > 512 || !lat.isNumber() ||
                    !lon.isNumber() || !GeocodingService.coordenadas(lat.asDouble(), lon.asDouble()) ||
                    !"br".equalsIgnoreCase(item.path("country_code").asText())) continue;
            String rua = campo(item, "street");
            String numero = campo(item, "housenumber");
            String cidade = campo(item, "city");
            String bairro = campo(item, "suburb");
            if (bairro.isEmpty()) bairro = campo(item, "district");
            String tipo = item.path("result_type").asText();
            var rank = item.path("rank");
            String match = rank.path("match_type").asText();
            var nivelPredio = rank.path("confidence_building_level");
            double confiancaPredio = nivelPredio.asDouble(0);
            // Alguns resultados documentados retornam apenas confiança geral.
            boolean posicaoConfiavel = nivelPredio.isMissingNode()
                    ? "full_match".equals(match) && rank.path("confidence").asDouble(0) == 1
                    : confiancaPredio >= 0.8 && confiancaPredio <= 1;
            boolean exato = "building".equals(tipo) && !rua.isEmpty() && !cidade.isEmpty() && !numero.isEmpty()
                    && ("full_match".equals(match) || "match_by_building".equals(match)) && posicaoConfiavel;
            if (base != null && (!exato || !igual(base.rua(), rua) || !igual(base.numero(), numero)
                    || !igual(base.cidade(), cidade))) continue;
            resultados.putIfAbsent(id, new GeocodingService.Resultado(id, nome, lat.asDouble(), lon.asDouble(),
                    rua, numero, bairro, cidade, "amenity".equals(tipo) ? "estabelecimento" : "endereco",
                    exato && base != null ? "endereco" : "aproximada"));
        }
        return List.copyOf(resultados.values());
    }

    private static String campo(JsonNode item, String campo) {
        String valor = item.path(campo).asText("").strip();
        return valor.length() <= 180 ? valor : "";
    }

    private static boolean igual(String a, String b) {
        return GeocodingService.comparar(a).equals(GeocodingService.comparar(b));
    }

    long retryAfter(String header) {
        try { return Math.max(1, Math.min(86400, Long.parseLong(header))); }
        catch (NumberFormatException ex) {
            try {
                return Math.max(1, Math.min(86400, ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toEpochSecond() - clock.instant().getEpochSecond()));
            } catch (java.time.format.DateTimeParseException invalido) { return 60; }
        }
    }
}
