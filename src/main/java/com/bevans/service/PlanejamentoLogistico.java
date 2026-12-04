package com.bevans.service;

import com.bevans.dto.PontoColetaPrivadaDTO;
import com.bevans.dto.PassageiroRotaDTO;
import com.bevans.service.OrcamentoMatrizViaria.Modalidade;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PlanejamentoLogistico {
    private static final Logger log = LoggerFactory.getLogger(PlanejamentoLogistico.class);
    private final MatrizViariaMapbox matriz;
    private final int limiteMs;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private RefinamentoVolta refinamento;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private RefinamentoIda refinamentoIda;
    private static final int LIMITE_PROPOSTAS = 64;
    private static final int LIMITE_EM_CURSO = 4;
    private static final long VALIDADE_PROPOSTA = Duration.ofMinutes(5).toNanos();

    enum Fonte { VIARIA, APROXIMADA, ORDEM_UNICA }
    private record Proposta(int[] ordem, long validade) {}
    private final LinkedHashMap<String, Proposta> propostas = new LinkedHashMap<>(16, .75f, true);
    private final Map<String, CompletableFuture<int[]>> emCurso = new HashMap<>();

    PlanejamentoLogistico(MatrizViariaMapbox matriz, @Value("${APP_ROUTE_SOLVER_TIMEOUT_MS:2000}") int limiteMs) {
        if (limiteMs < 100 || limiteMs > 5000) throw new IllegalArgumentException("Orçamento de processamento de rotas inválido.");
        this.matriz = matriz;
        this.limiteMs = limiteMs;
    }

    record ChavePonto(String tipo, Long parada, double latitude, double longitude, List<Long> passageiros) {}
    public static final class Plano {
        private final List<ChavePonto> entrada;
        private final int[] ordem;
        private final Fonte fonte;
        private final long consultasDirectionsPlanejamento;
        private Plano(List<ChavePonto> entrada, int[] ordem, Fonte fonte, long consultasDirectionsPlanejamento) {
            this.entrada = entrada;
            this.ordem = ordem;
            this.fonte = fonte;
            this.consultasDirectionsPlanejamento = consultasDirectionsPlanejamento;
        }
        Fonte fonte() { return fonte; }
        public long consultasDirectionsPlanejamento() { return consultasDirectionsPlanejamento; }
        public List<PontoColetaPrivadaDTO> aplicar(List<PontoColetaPrivadaDTO> atual) {
            if (!entrada.equals(chaves(atual))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Os pontos mudaram durante o planejamento. Revise a rota antes de iniciar.");
            }
            return Arrays.stream(ordem).mapToObj(atual::get).toList();
        }
    }

    private static List<ChavePonto> chaves(List<PontoColetaPrivadaDTO> pontos) {
        return pontos.stream().map(p -> new ChavePonto(p.tipo(), p.paradaId(), p.latitude(), p.longitude(),
                p.passageiros().stream().map(PassageiroRotaDTO::getId).sorted().toList())).toList();
    }

    public boolean usaMatriz() { return matriz.habilitada(); }

    public Plano planejar(List<PontoColetaPrivadaDTO> pontos, Modalidade modalidade, boolean viario) {
        return planejar(pontos, modalidade, viario, false);
    }

    public Plano planejar(List<PontoColetaPrivadaDTO> pontos, Modalidade modalidade, boolean viario, boolean volta) {
        var entrada = chaves(pontos);
        double[] lat = pontos.stream().mapToDouble(PontoColetaPrivadaDTO::latitude).toArray();
        double[] lon = pontos.stream().mapToDouble(PontoColetaPrivadaDTO::longitude).toArray();
        boolean usaMatrix = viario && usaMatriz();
        var fonte = lat.length < 4 ? Fonte.ORDEM_UNICA : usaMatrix ? Fonte.VIARIA : Fonte.APROXIMADA;
        var ids = entrada.stream().map(p -> p.tipo() + ":" + p.parada() + ":" + p.passageiros()).toList();
        boolean individuais = pontos.size() >= 4 && pontos.getFirst().passageiros().isEmpty()
                && pontos.getLast().passageiros().isEmpty()
                && pontos.subList(1, pontos.size()-1).stream().allMatch(p -> p.passageiros().size() == 1);
        var contagem = new long[1];
        ContagemDirectionsPlanejamento.iniciar(contagem);
        try {
            var ordem = ordenar(lat, lon, 0, lat.length - 1, modalidade, usaMatrix, ids, volta, individuais);
            return new Plano(entrada, ordem, fonte, contagem[0]);
        } finally { ContagemDirectionsPlanejamento.encerrar(); }
    }

    Plano sugerir(List<PontoColetaPrivadaDTO> pontos, Modalidade modalidade) {
        return sugerir(pontos, modalidade, false);
    }

    Plano sugerir(List<PontoColetaPrivadaDTO> pontos, Modalidade modalidade, boolean volta) {
        try {
            return planejar(pontos, modalidade, true, volta);
        } catch (ResponseStatusException ex) {
            if (ex.getStatusCode() != HttpStatus.SERVICE_UNAVAILABLE || !usaMatriz()) throw ex;
            log.debug("rota_custo modalidade={} fonte=HAVERSINE_DISTANCIA motivo=custo_viario_indisponivel", modalidade);
            return planejar(pontos, modalidade, false, volta);
        }
    }

    int[] ordenar(double[] lat, double[] lon, int origem, int destino, Modalidade modalidade, boolean viario) {
        return ordenar(lat, lon, origem, destino, modalidade, viario, null);
    }

    int[] ordenar(double[] lat, double[] lon, int origem, int destino, Modalidade modalidade, boolean viario,
            List<String> identidades) {
        return ordenar(lat, lon, origem, destino, modalidade, viario, identidades, false);
    }

    int[] ordenar(double[] lat, double[] lon, int origem, int destino, Modalidade modalidade, boolean viario,
            List<String> identidades, boolean volta) {
        return ordenar(lat, lon, origem, destino, modalidade, viario, identidades, volta, false);
    }

    int[] ordenar(double[] lat, double[] lon, int origem, int destino, Modalidade modalidade, boolean viario,
            List<String> identidades, boolean volta, boolean individuais) {
        int n = lat.length;
        if (n < 4) {
            log.debug("rota_custo modalidade={} fonte=ORDEM_UNICA pontos={}", modalidade, n);
            return java.util.stream.IntStream.range(0, n).map(i -> origem <= destino ? i : n - 1 - i).toArray();
        }
        boolean usaMatrix = viario && usaMatriz();
        if (!usaMatrix) return resolver(OtimizadorParadas.geodesica(lat, lon), origem, destino, modalidade, Fonte.APROXIMADA);
        if (identidades == null) return resolver(matriz.calcular(lat, lon, modalidade), origem, destino, modalidade, Fonte.VIARIA);

        // Normaliza só os extremos. As posições intermediárias seguem a ordem
        // de entrada, inclusive quando dois passageiros têm o mesmo pin.
        var indices = new int[n];
        indices[0] = origem;
        indices[n - 1] = destino;
        for (int i = 0, pos = 1; i < n; i++) if (i != origem && i != destino) indices[pos++] = i;
        boolean refinar = volta && modalidade == Modalidade.PRIVADA_PORTA_A_PORTA &&
                refinamento != null && refinamento.habilitado() && n <= RefinamentoSequenciaVolta.LIMITE_PONTOS;
        boolean refinarIda = !volta && individuais && modalidade == Modalidade.PRIVADA_PORTA_A_PORTA &&
                refinamentoIda != null && refinamentoIda.habilitado() && n <= RefinamentoSequenciaIda.LIMITE_PONTOS;
        var identidade = new StringBuilder(modalidade.name());
        if (refinar) identidade.append(":REFINO_VOLTA");
        if (refinarIda) identidade.append(":REFINO_IDA");
        for (int i : indices) {
            identidade.append('|').append(lat[i]).append(',').append(lon[i]);
            if (i != origem && i != destino) identidade.append(':').append(identidades.get(i));
        }
        String chave = SequenciaOperacional.versao(identidade.toString());
        var ordem = propostaViaria(chave, () -> {
            var canonico = new int[n];
            for (int i = 0; i < n; i++) canonico[indices[i]] = i;
            var duplo = refinarIda ? matriz.calcularComDistancias(lat, lon, modalidade) : null;
            var custos = duplo == null ? matriz.calcular(lat, lon, modalidade) : duplo.tempos();
            int[] base = resolver(custos, origem, destino, modalidade, Fonte.VIARIA);
            int[] escolhida = refinar ? refinamento.refinar(lat, lon, custos, base) :
                    duplo != null && duplo.distancias() != null ?
                    refinamentoIda.refinar(lat, lon, custos, duplo.distancias(), base) : base;
            return Arrays.stream(escolhida).map(i -> canonico[i]).toArray();
        });
        return Arrays.stream(ordem).map(i -> indices[i]).toArray();
    }

    private int[] propostaViaria(String chave, java.util.function.Supplier<int[]> calcular) {
        CompletableFuture<int[]> futuro;
        boolean lider;
        synchronized (propostas) {
            long agora = System.nanoTime();
            propostas.values().removeIf(p -> agora - p.validade() >= 0);
            var pronta = propostas.get(chave);
            if (pronta != null) return pronta.ordem();
            futuro = emCurso.get(chave);
            lider = futuro == null;
            if (lider) {
                if (emCurso.size() >= LIMITE_EM_CURSO) {
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "O planejamento viário está ocupado.");
                }
                futuro = new CompletableFuture<>();
                emCurso.put(chave, futuro);
            }
        }
        if (!lider) {
            try { return futuro.join(); }
            catch (CompletionException ex) {
                if (ex.getCause() instanceof RuntimeException falha) throw falha;
                throw ex;
            }
        }
        try {
            var ordem = calcular.get();
            synchronized (propostas) {
                // Reutiliza apenas a permutação calculada pelo BeVans. A
                // resposta da Matrix nunca integra este cache de propostas.
                propostas.put(chave, new Proposta(ordem, System.nanoTime() + VALIDADE_PROPOSTA));
                if (propostas.size() > LIMITE_PROPOSTAS) propostas.pollFirstEntry();
            }
            futuro.complete(ordem);
            return ordem;
        } catch (RuntimeException | Error ex) {
            futuro.completeExceptionally(ex);
            throw ex;
        } finally {
            synchronized (propostas) { emCurso.remove(chave); }
        }
    }

    private int[] resolver(long[][] custos, int origem, int destino, Modalidade modalidade, Fonte fonte) {
        log.debug("rota_custo modalidade={} fonte={} pontos={} algoritmo={}", modalidade,
                fonte == Fonte.VIARIA ? "MATRIX_TEMPO" : "HAVERSINE_DISTANCIA", custos.length,
                custos.length - 2 <= OtimizadorParadas.LIMITE_EXATO ? "HELD_KARP" : "OR_TOOLS");
        return OtimizadorParadas.resolver(custos, origem, destino, limiteMs);
    }
}
