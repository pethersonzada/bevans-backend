package com.bevans.service;

import com.bevans.dto.PontoPublicoDTO;
import com.google.ortools.Loader;
import com.google.ortools.constraintsolver.*;
import com.google.protobuf.Duration;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class OtimizadorParadas {
    static final int LIMITE_EXATO = 12;
    private static final Semaphore VAGAS = new Semaphore(2);
    private OtimizadorParadas() {}

    public static List<PontoPublicoDTO> ordenar(List<PontoPublicoDTO> pontos) {
        if (pontos.size() < 4) return List.copyOf(pontos);
        var lat = pontos.stream().mapToDouble(PontoPublicoDTO::latitude).toArray();
        var lon = pontos.stream().mapToDouble(PontoPublicoDTO::longitude).toArray();
        return Arrays.stream(resolver(geodesica(lat, lon), 0, pontos.size() - 1, 2000))
                .mapToObj(pontos::get).toList();
    }

    static long[][] geodesica(double[] lat, double[] lon) {
        int n = lat.length;
        if (n > MatrizViariaMapbox.LIMITE_PONTOS) throw new IllegalArgumentException("O roteiro excede o limite de 200 pontos.");
        var custos = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                double dlat = Math.sin(Math.toRadians(lat[j] - lat[i]) / 2);
                double dlon = Math.sin(Math.toRadians(lon[j] - lon[i]) / 2);
                double h = dlat * dlat + Math.cos(Math.toRadians(lat[i])) * Math.cos(Math.toRadians(lat[j])) * dlon * dlon;
                custos[i][j] = custos[j][i] = Math.round(12_742_000 * Math.asin(Math.min(1, Math.sqrt(h))));
            }
        }
        return custos;
    }

    static int[] resolver(long[][] custos, int origem, int destino, int limiteMs) {
        if (!VAGAS.tryAcquire()) throw indisponivel("Otimizador ocupado. Tente novamente.");
        try {
            if (custos.length - 2 <= LIMITE_EXATO) return exato(custos, origem, destino, limiteMs);
            return orTools(custos, origem, destino, limiteMs);
        } finally {
            VAGAS.release();
        }
    }

    private static int[] exato(long[][] custos, int origem, int destino, int limiteMs) {
        int[] meio = java.util.stream.IntStream.range(0, custos.length)
                .filter(i -> i != origem && i != destino).toArray();
        if (meio.length == 0) return new int[]{origem, destino};
        int n = meio.length, estados = 1 << n;
        long fim = System.nanoTime() + limiteMs * 1_000_000L;
        long[] custo = new long[estados * n];
        byte[] anteriores = new byte[custo.length];
        Arrays.fill(custo, Long.MAX_VALUE);
        Arrays.fill(anteriores, (byte) -1);
        for (int j = 0; j < n; j++) custo[(1 << j) * n + j] = custos[origem][meio[j]];

        for (int mascara = 1; mascara < estados; mascara++) {
            if ((mascara & 63) == 0 && System.nanoTime() >= fim)
                throw indisponivel("Tempo limite do otimizador esgotado.");
            for (int j = 0; j < n; j++) {
                long parcial = custo[mascara * n + j];
                if (parcial == Long.MAX_VALUE) continue;
                for (int k = 0; k < n; k++) {
                    int bit = 1 << k;
                    if ((mascara & bit) != 0) continue;
                    int estado = (mascara | bit) * n + k;
                    long proximo = parcial + custos[meio[j]][meio[k]];
                    if (proximo < custo[estado]) {
                        custo[estado] = proximo;
                        anteriores[estado] = (byte) j;
                    }
                }
            }
        }
        int mascara = estados - 1, ultimo = -1;
        long melhor = Long.MAX_VALUE;
        for (int j = 0; j < n; j++) {
            long total = custo[mascara * n + j] + custos[meio[j]][destino];
            if (total < melhor) {
                melhor = total;
                ultimo = j;
            }
        }
        int[] caminho = new int[n + 2];
        caminho[0] = origem;
        caminho[n + 1] = destino;
        for (int pos = n; pos > 0; pos--) {
            caminho[pos] = meio[ultimo];
            int anterior = anteriores[mascara * n + ultimo];
            mascara ^= 1 << ultimo;
            ultimo = anterior;
        }
        return caminho;
    }

    static int[] orTools(long[][] custos, int origem, int destino, int limiteMs) {
        return orTools(custos, origem, destino, limiteMs, LocalSearchMetaheuristic.Value.GREEDY_DESCENT);
    }

    static int[] orTools(long[][] custos, int origem, int destino, int limiteMs, LocalSearchMetaheuristic.Value estrategia) {
        Loader.loadNativeLibraries();
        var manager = new RoutingIndexManager(custos.length, 1, new int[]{origem}, new int[]{destino});
        try {
            var model = new RoutingModel(manager);
            try {
                int callback = model.registerTransitCallback((a, b) -> custos[manager.indexToNode(a)][manager.indexToNode(b)]);
                model.setArcCostEvaluatorOfAllVehicles(callback);
                var parametros = main.defaultRoutingSearchParameters().toBuilder()
                        .setFirstSolutionStrategy(FirstSolutionStrategy.Value.PATH_CHEAPEST_ARC)
                        .setLocalSearchMetaheuristic(estrategia)
                        .setTimeLimit(Duration.newBuilder().setSeconds(limiteMs / 1000).setNanos(limiteMs % 1000 * 1_000_000))
                        .build();
                var resultado = model.solveWithParameters(parametros);
                if (resultado == null) throw indisponivel("Não foi possível otimizar a sequência de paradas.");
                try {
                    var ordem = new ArrayList<Integer>();
                    long i = model.start(0);
                    while (!model.isEnd(i)) {
                        ordem.add(manager.indexToNode(i));
                        i = resultado.value(model.nextVar(i));
                    }
                    ordem.add(manager.indexToNode(i));
                    return ordem.stream().mapToInt(Integer::intValue).toArray();
                } finally {
                    resultado.delete();
                }
            } finally {
                model.delete();
            }
        } finally {
            manager.delete();
        }
    }

    private static ResponseStatusException indisponivel(String mensagem) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, mensagem);
    }
}
