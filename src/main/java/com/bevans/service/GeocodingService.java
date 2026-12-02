package com.bevans.service;

import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GeocodingService {
    public enum Modo { SUGGESTIONS, NUMBER }
    public record Proximidade(Double latitude, Double longitude) {}
    public record Base(String rua, String numero, String cidade) {}
    public record Entrada(String query, Modo mode, Proximidade proximity, Base base) {}
    public record Consulta(String texto, Modo modo, Proximidade proximidade, Base base) {}
    public record Resultado(String id, String nome, double latitude, double longitude,
            String rua, String numero, String bairro, String cidade, String tipo, String precisao) {}

    private record Cache(List<Resultado> resultados, long expira) {}
    private record Contagem(long janela, int total) {}
    private final ProvedorGeocodificacao provedor;
    private final Clock clock;
    private final int limiteDia;
    private final int cacheSegundos;
    private final Map<Consulta, Cache> cache = new LinkedHashMap<>(32, 0.75f, true);
    private final Map<Consulta, CompletableFuture<List<Resultado>>> emCurso = new LinkedHashMap<>();
    private final Map<String, Contagem> usuarios = new LinkedHashMap<>();
    private final ArrayDeque<Long> ultimosEnvios = new ArrayDeque<>();
    private LocalDate dia;
    private int usados;
    private long bloqueadoAte;

    public GeocodingService(ProvedorGeocodificacao provedor, Clock clock,
            @Value("${APP_GEOCODING_DAILY_REQUESTS:2700}") int limiteDia,
            @Value("${APP_GEOCODING_CACHE_SECONDS:0}") int cacheSegundos) {
        this.provedor = provedor;
        this.clock = clock;
        if (limiteDia < 1 || cacheSegundos < 0 || cacheSegundos > 600) {
            throw new IllegalArgumentException("Configuração de limites de geocodificação inválida.");
        }
        this.limiteDia = limiteDia;
        this.cacheSegundos = cacheSegundos;
    }

    public List<Resultado> buscar(String uid, Entrada entrada) {
        if (uid == null || uid.isBlank()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Autenticação obrigatória.");
        var consulta = validar(entrada);
        if (!provedor.disponivel()) throw indisponivel();
        CompletableFuture<List<Resultado>> futuro;
        boolean lider;
        synchronized (this) {
            long agora = clock.millis();
            limitarUsuario(uid, agora);
            var salvo = cache.get(consulta);
            if (salvo != null && salvo.expira() > agora) return salvo.resultados();
            cache.remove(consulta);
            futuro = emCurso.get(consulta);
            lider = futuro == null;
            if (lider) {
                reservar(agora);
                futuro = new CompletableFuture<>();
                emCurso.put(consulta, futuro);
            }
        }
        if (!lider) return aguardar(futuro);
        try {
            var resultado = List.copyOf(provedor.buscar(consulta));
            synchronized (this) {
                if (cacheSegundos > 0 && !resultado.isEmpty()) {
                    cache.put(consulta, new Cache(resultado, clock.millis() + cacheSegundos * 1000L));
                    if (cache.size() > 256) cache.remove(cache.keySet().iterator().next());
                }
            }
            futuro.complete(resultado);
            return resultado;
        } catch (RuntimeException ex) {
            var falha = ex instanceof ResponseStatusException status ? status : indisponivel();
            synchronized (this) {
                String segundos = falha.getHeaders().getFirst("Retry-After");
                if (segundos != null) {
                    try {
                        bloqueadoAte = Math.max(bloqueadoAte, clock.millis() + Math.min(86_400, Long.parseLong(segundos)) * 1000);
                    } catch (NumberFormatException ignorado) {
                        bloqueadoAte = Math.max(bloqueadoAte, clock.millis() + 60_000);
                    }
                }
            }
            futuro.completeExceptionally(falha);
            throw falha;
        } finally {
            synchronized (this) { emCurso.remove(consulta); }
        }
    }

    private List<Resultado> aguardar(CompletableFuture<List<Resultado>> futuro) {
        try {
            return futuro.get(7, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw indisponivel();
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof ResponseStatusException status) throw status;
            throw indisponivel();
        } catch (TimeoutException ex) {
            throw indisponivel();
        }
    }

    private void limitarUsuario(String uid, long agora) {
        long janela = agora / 30_000;
        var anterior = usuarios.get(uid);
        if (anterior == null || anterior.janela() != janela) {
            if (usuarios.size() >= 2048) usuarios.values().removeIf(c -> c.janela() != janela);
            if (usuarios.size() >= 2048 && anterior == null) throw limite(30);
            usuarios.put(uid, new Contagem(janela, 1));
        } else {
            if (anterior.total() >= 15) throw limite(30 - (agora / 1000) % 30);
            usuarios.put(uid, new Contagem(janela, anterior.total() + 1));
        }
    }

    private void reservar(long agora) {
        if (agora < bloqueadoAte) throw limite((bloqueadoAte - agora + 999) / 1000);
        var hoje = clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        if (!hoje.equals(dia)) { dia = hoje; usados = 0; }
        if (usados >= limiteDia) throw limite(Math.max(1, hoje.plusDays(1).atStartOfDay(ZoneOffset.UTC).toEpochSecond() - agora / 1000));
        while (!ultimosEnvios.isEmpty() && agora - ultimosEnvios.getFirst() >= 1000) ultimosEnvios.removeFirst();
        if (emCurso.size() >= 4 || ultimosEnvios.size() >= 4) throw limite(1);
        ultimosEnvios.addLast(agora);
        usados++;
    }

    private static Consulta validar(Entrada entrada) {
        if (entrada == null || entrada.mode() == null) throw new IllegalArgumentException("Informe o modo de pesquisa.");
        String query = texto(entrada.query(), 3, 180, "consulta");
        if (entrada.mode() == Modo.NUMBER) {
            if (entrada.proximity() != null && !coordenadas(entrada.proximity().latitude(), entrada.proximity().longitude()))
                throw new IllegalArgumentException("Proximidade inválida.");
            if (entrada.base() == null) throw new IllegalArgumentException("Informe rua, número e município.");
            var base = entrada.base();
            String numero = texto(base.numero(), 1, 16, "número");
            if (!numero.matches("[1-9][0-9]{0,8}(?:[ -]?[A-Za-z])?"))
                throw new IllegalArgumentException("Informe um número predial válido.");
            String rua = texto(base.rua(), 3, 120, "rua");
            String cidade = texto(base.cidade(), 2, 100, "município");
            if (!rua.matches(".*\\p{L}.*") || !cidade.matches("[\\p{L}\\p{M} .’'\\-]+"))
                throw new IllegalArgumentException("Informe rua e município válidos.");
            return new Consulta(null, entrada.mode(), null, new Base(rua, numero, cidade));
        }
        var p = entrada.proximity();
        if (p != null) {
            if (!coordenadas(p.latitude(), p.longitude())) throw new IllegalArgumentException("Proximidade inválida.");
            // Viés municipal aproximado. Não repassa a posição exata do aparelho.
            p = new Proximidade(Math.round(p.latitude() * 100) / 100.0, Math.round(p.longitude() * 100) / 100.0);
        }
        return new Consulta(query, entrada.mode(), p, null);
    }

    private static String texto(String valor, int min, int max, String campo) {
        if (valor == null || valor.length() > max || valor.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Valor inválido para " + campo + ".");
        String limpo = Normalizer.normalize(valor.strip().replaceAll("\\s+", " "), Normalizer.Form.NFC);
        if (limpo.length() < min) throw new IllegalArgumentException("Valor inválido para " + campo + ".");
        return limpo;
    }

    static String comparar(String valor) {
        return Normalizer.normalize(valor, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
    static boolean coordenadas(Double lat, Double lon) {
        return lat != null && lon != null && Double.isFinite(lat) && Double.isFinite(lon)
                && Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && (lat != 0 || lon != 0);
    }

    static ResponseStatusException indisponivel() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Geocodificação temporariamente indisponível.");
    }
    static ResponseStatusException limite(long segundos) {
        return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Limite de geocodificação atingido.") {
            @Override public org.springframework.http.HttpHeaders getHeaders() {
                var headers = new org.springframework.http.HttpHeaders();
                headers.set("Retry-After", Long.toString(segundos));
                return headers;
            }
        };
    }
}
