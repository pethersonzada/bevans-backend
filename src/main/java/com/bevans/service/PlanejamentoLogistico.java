package com.bevans.service;

import com.bevans.dto.PontoColetaPrivadaDTO;
import com.bevans.dto.PassageiroRotaDTO;
import com.bevans.service.OrcamentoMatrizViaria.Modalidade;
import java.util.Arrays;
import java.util.List;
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

    PlanejamentoLogistico(MatrizViariaMapbox matriz, @Value("${APP_ROUTE_SOLVER_TIMEOUT_MS:2000}") int limiteMs) {
        if (limiteMs < 100 || limiteMs > 5000) throw new IllegalArgumentException("Orçamento de processamento de rotas inválido.");
        this.matriz = matriz;
        this.limiteMs = limiteMs;
    }

    record ChavePonto(String tipo, Long parada, double latitude, double longitude, List<Long> passageiros) {}
    public static final class Plano {
        private final List<ChavePonto> entrada;
        private final int[] ordem;
        private Plano(List<ChavePonto> entrada, int[] ordem) {
            this.entrada = entrada;
            this.ordem = ordem;
        }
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
        var entrada = chaves(pontos);
        double[] lat = pontos.stream().mapToDouble(PontoColetaPrivadaDTO::latitude).toArray();
        double[] lon = pontos.stream().mapToDouble(PontoColetaPrivadaDTO::longitude).toArray();
        return new Plano(entrada, ordenar(lat, lon, 0, lat.length - 1, modalidade, viario));
    }

    int[] ordenar(double[] lat, double[] lon, int origem, int destino, Modalidade modalidade, boolean viario) {
        int n = lat.length;
        if (n < 4) {
            log.debug("rota_custo modalidade={} fonte=ORDEM_UNICA pontos={}", modalidade, n);
            return java.util.stream.IntStream.range(0, n).map(i -> origem <= destino ? i : n - 1 - i).toArray();
        }
        boolean usaMatrix = viario && usaMatriz();
        long[][] custos = usaMatrix ? matriz.calcular(lat, lon, modalidade) : OtimizadorParadas.geodesica(lat, lon);
        log.debug("rota_custo modalidade={} fonte={} pontos={} algoritmo={}", modalidade,
                usaMatrix ? "MATRIX_TEMPO" : "HAVERSINE_DISTANCIA", n,
                n - 2 <= OtimizadorParadas.LIMITE_EXATO ? "HELD_KARP" : "OR_TOOLS");
        return OtimizadorParadas.resolver(custos, origem, destino, limiteMs);
    }
}
