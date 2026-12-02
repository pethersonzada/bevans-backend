package com.bevans.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import com.bevans.service.OrcamentoMatrizViaria.Modalidade;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Matriz direcional de tempos de condução. Envia somente coordenadas, nunca nomes ou IDs. */
@Service
public class MatrizViariaMapbox {
    private final boolean enabled;
    private final String token;
    private final HttpClient client;
    private static final Logger log = LoggerFactory.getLogger(MatrizViariaMapbox.class);
    static final int LIMITE_PONTOS = 200;
    private final ObjectMapper json = new ObjectMapper();
    private final OrcamentoMatrizViaria orcamento;
    private final int cacheSegundos;
    private final Semaphore calculos = new Semaphore(2);
    private final AtomicLong suspensaAte = new AtomicLong(Long.MIN_VALUE);
    private final Map<List<String>, CompletableFuture<long[][]>> emCurso = new HashMap<>();
    private final Map<List<String>, Cache> cache = new LinkedHashMap<>(16, 0.75f, true);
    private record Cache(long[][] custo, long ate) {}

    @Autowired
    public MatrizViariaMapbox(@Value("${APP_MAPBOX_MATRIX_ENABLED:false}") boolean enabled,
                             @Value("${APP_MAPBOX_MATRIX_TOKEN:}") String token,
                             OrcamentoMatrizViaria orcamento,
                             @Value("${APP_MAPBOX_MATRIX_CACHE_SECONDS:0}") int cacheSegundos) {
        this(enabled, token, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(), orcamento, cacheSegundos);
    }

    MatrizViariaMapbox(boolean enabled, String token) {
        this(enabled, token, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
    }

    MatrizViariaMapbox(boolean enabled, String token, HttpClient client) {
        this(enabled, token, client, null, 0);
    }

    MatrizViariaMapbox(boolean enabled, String token, HttpClient client, OrcamentoMatrizViaria orcamento, int cacheSegundos) {
        if (cacheSegundos < 0 || cacheSegundos > 300) throw new IllegalArgumentException("Duração de cache Matrix inválida.");
        this.orcamento = orcamento;
        this.cacheSegundos = cacheSegundos;
        this.enabled = enabled;
        this.token = token.trim();
        this.client = client;
    }
    public boolean habilitada(){return enabled;}

    public long[][] calcular(double[] lats, double[] lons) {
        return calcular(lats, lons, Modalidade.PRIVADA_PORTA_A_PORTA);
    }

    public long[][] calcular(double[] lats,double[] lons, Modalidade modalidade){
        if(token.isEmpty())throw indisponivel("Configure a matriz viária no servidor.");
        if(lats.length!=lons.length||lats.length<2||lats.length>LIMITE_PONTOS)throw new IllegalArgumentException("Pontos inválidos.");
        // Coordenadas idênticas (ex.: vários moradores do mesmo residencial) compartilham custo.
        var unicos=new ArrayList<String>();var indices=new LinkedHashMap<String,Integer>();int[] mapa=new int[lats.length];
        for(int i=0;i<lats.length;i++){
            if(!Double.isFinite(lats[i])||!Double.isFinite(lons[i])||Math.abs(lats[i])>90||Math.abs(lons[i])>180)
                throw new IllegalArgumentException("Coordenadas inválidas.");
            String ponto=lons[i]+","+lats[i];
            if(!indices.containsKey(ponto)){indices.put(ponto,unicos.size());unicos.add(ponto);}
            mapa[i]=indices.get(ponto);
        }
        // A ordem de entrada não interfere na identidade dos pares direcionais.
        var chave = unicos.stream().sorted().toList();
        var posicoes = new HashMap<String, Integer>();
        for (int i = 0; i < chave.size(); i++) posicoes.put(chave.get(i), i);
        for (int i = 0; i < mapa.length; i++) mapa[i] = posicoes.get(unicos.get(mapa[i]));
        long[][] custo = chave.size() == 1 ? new long[1][1] : obterCusto(chave, modalidade);
        long[][] resultado=new long[lats.length][lats.length];
        for(int i=0;i<mapa.length;i++)for(int j=0;j<mapa.length;j++)resultado[i][j]=custo[mapa[i]][mapa[j]];
        return resultado;
    }

    private long[][] obterCusto(List<String> chave, Modalidade modalidade) {
        CompletableFuture<long[][]> futuro;
        boolean lider;
        long prazo = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        synchronized (emCurso) {
            long agora = System.nanoTime();
            var salvo = cache.get(chave);
            if (salvo != null && agora < salvo.ate()) return salvo.custo();
            cache.remove(chave);
            futuro = emCurso.get(chave);
            lider = futuro == null;
            if (lider) {
                if (agora < suspensaAte.get()) throw indisponivel("Matriz viária em intervalo de recuperação.");
                if (!calculos.tryAcquire()) throw indisponivel("Matriz viária ocupada. Tente novamente.");
                futuro = new CompletableFuture<>();
                emCurso.put(chave, futuro);
            }
        }
        if (!lider) {
            try {
                return futuro.get(tempoRestante(prazo), TimeUnit.NANOSECONDS);
            } catch (ExecutionException ex) {
                if (ex.getCause() instanceof ResponseStatusException status) throw status;
                throw indisponivel("Matriz viária indisponível.");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw indisponivel("Cálculo de rota interrompido.");
            } catch (TimeoutException ex) {
                throw indisponivel("Tempo limite ao calcular a rota pelas ruas.");
            }
        }
        try {
            var custo = new long[chave.size()][chave.size()];
            preencherCusto(chave, custo, prazo, modalidade);
            synchronized (emCurso) {
                if (cacheSegundos > 0) {
                    cache.put(chave, new Cache(custo, System.nanoTime() + TimeUnit.SECONDS.toNanos(cacheSegundos)));
                    if (cache.size() > 12) cache.remove(cache.keySet().iterator().next());
                }
            }
            futuro.complete(custo);
            return custo;
        } catch (RuntimeException ex) {
            futuro.completeExceptionally(ex);
            throw ex;
        } finally {
            synchronized (emCurso) {
                emCurso.remove(chave);
                calculos.release();
            }
        }
    }

    private record Bloco(int linha, int coluna, int linhas, int colunas,
            CompletableFuture<HttpResponse<String>> resposta) {}

    private void preencherCusto(List<String> unicos, long[][] custo, long prazo, Modalidade modalidade) {
        int n = unicos.size();
        int tamanho = n <= 25 ? n : 12;
        // Duas requisições em voo por cálculo, com o mesmo orçamento de tempo
        // da matriz inteira. Preserva o número de blocos e os custos direcionais.
        var emVoo = new ArrayList<Bloco>(2);
        try {
            for (int i = 0; i < n; i += tamanho) {
                for (int j = 0; j < n; j += tamanho) {
                    var origens = unicos.subList(i, Math.min(i + tamanho, n));
                    var destinos = unicos.subList(j, Math.min(j + tamanho, n));
                    var pontos = new ArrayList<>(new LinkedHashSet<>(origens));
                    for (String ponto : destinos) if (!pontos.contains(ponto)) pontos.add(ponto);
                    if (pontos.size() == 1) continue;
                    String src = indices(origens, pontos);
                    String dst = indices(destinos, pontos);
                    String url = "https://api.mapbox.com/directions-matrix/v1/mapbox/driving/" + String.join(";", pontos)
                        + "?annotations=duration&sources=" + src + "&destinations=" + dst
                        + "&access_token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
                    if (System.nanoTime() < suspensaAte.get()) throw indisponivel("Matriz viária em intervalo de recuperação.");
                    int elementos = origens.size() * destinos.size();
                    if (orcamento != null) {
                        try {
                            orcamento.reservar(modalidade, elementos);
                        } catch (DataAccessException ex) {
                            throw indisponivel("Contador da matriz viária indisponível. Confira a migração 026.");
                        }
                    }
                    var req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofNanos(tempoRestante(prazo))).GET().build();
                    log.debug("matrix_envio modalidade={} elementos_reservados={}", modalidade, elementos);
                    emVoo.add(new Bloco(i, j, origens.size(), destinos.size(),
                        client.sendAsync(req, HttpResponse.BodyHandlers.ofString())));
                    if (emVoo.size() == 2) receberBloco(emVoo.removeFirst(), custo, prazo);
                }
            }
            if (!emVoo.isEmpty()) receberBloco(emVoo.removeFirst(), custo, prazo);
        } finally {
            emVoo.forEach(bloco -> bloco.resposta().cancel(true));
        }
    }

    private String indices(List<String> selecionados, List<String> pontos) {
        return selecionados.stream().map(p -> String.valueOf(pontos.indexOf(p))).collect(Collectors.joining(";"));
    }

    private long tempoRestante(long prazo) {
        long restante = prazo - System.nanoTime();
        if (restante <= 0) throw indisponivel("Tempo limite ao calcular a rota pelas ruas.");
        return restante;
    }

    private void receberBloco(Bloco bloco, long[][] custo, long prazo) {
        try {
            var resposta = bloco.resposta().get(tempoRestante(prazo), TimeUnit.NANOSECONDS);
            if (resposta.statusCode() != 200) {
                if (resposta.statusCode() == 429) {
                    suspender(resposta.headers().firstValue("Retry-After").orElse(""), 60);
                } else if (resposta.statusCode() >= 500) {
                    suspender("", 5);
                } else if (resposta.statusCode() == 401 || resposta.statusCode() == 403) {
                    suspender("", 60);
                }
                throw indisponivel("Serviço de matriz viária indisponível (HTTP " + resposta.statusCode() + ").");
            }
            var parte = interpretar(json.readTree(resposta.body()), bloco.linhas(), bloco.colunas());
            for (int i = 0; i < bloco.linhas(); i++) {
                System.arraycopy(parte[i], 0, custo[bloco.linha() + i], bloco.coluna(), bloco.colunas());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw indisponivel("Cálculo de rota interrompido.");
        } catch (TimeoutException e) {
            throw indisponivel("Tempo limite ao calcular a rota pelas ruas.");
        } catch (ExecutionException | java.io.IOException e) {
            throw indisponivel("Não foi possível consultar a matriz viária.");
        } finally {
            if (!bloco.resposta().isDone()) bloco.resposta().cancel(true);
        }
    }

    private void suspender(String retryAfter, long padrao) {
        long segundos = padrao;
        try {
            segundos = Long.parseLong(retryAfter);
        } catch (NumberFormatException ex) {
            try {
                segundos = Duration.between(java.time.Instant.now(),
                        ZonedDateTime.parse(retryAfter, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).toSeconds();
            } catch (java.time.format.DateTimeParseException ignorado) {
                // Sem Retry-After utilizável, mantém o intervalo padrão.
            }
        }
        long nanos = TimeUnit.SECONDS.toNanos(Math.max(1, Math.min(86400, segundos)));
        suspensaAte.accumulateAndGet(System.nanoTime() + nanos, Math::max);
    }

    static long[][] interpretar(JsonNode resposta,int linhas,int colunas){
        if(resposta==null||!"Ok".equals(resposta.path("code").asText()))throw indisponivel("Matriz viária sem rota válida.");
        JsonNode dados=resposta.path("durations");
        if(!dados.isArray()||dados.size()!=linhas)throw indisponivel("Matriz viária incompleta.");
        long[][] custo=new long[linhas][colunas];
        for(int i=0;i<linhas;i++){
            JsonNode linha=dados.get(i);
            if(!linha.isArray()||linha.size()!=colunas)throw indisponivel("Matriz viária incompleta.");
            for(int j=0;j<colunas;j++){
                var v=linha.get(j);
                if(!v.isNumber()||!Double.isFinite(v.asDouble())||v.asDouble()<0||v.asDouble()>1e8)
                    throw indisponivel("Há pontos sem conexão viária válida. Revise os endereços.");
                custo[i][j]=Math.round(v.asDouble()*1000);
            }
        }
        return custo;
    }
    private static ResponseStatusException indisponivel(String msg){return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,msg);}
}
