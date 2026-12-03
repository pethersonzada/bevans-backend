package com.bevans.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Política pura: extremos fixos, até duas alternativas, sem chamadas externas. */
final class RefinamentoSequenciaVolta {
    private RefinamentoSequenciaVolta() {}
    static final int LIMITE_PONTOS = 14;
    static final double GANHO_MINIMO_SEGUNDOS = 30;

    record Medida(double total, double media, double ultimo) {}
    record Candidata(int[] ordem, long total, long acumulado) {}

    static List<int[]> candidatas(long[][] matriz, int[] base) {
        if (base.length < 4 || base.length > LIMITE_PONTOS) return List.of(base);
        var referencia = medir(matriz, base);
        // A Matrix é apenas um filtro barato, não o critério final.
        long teto = referencia.total() + Math.max(120_000L, referencia.total() / 10);
        var opcoes = new ArrayList<Candidata>();
        for (int i = 1; i < base.length - 1; i++) {
            for (int j = 1; j < base.length - 1; j++) {
                if (i == j) continue;
                int[] movida = base.clone();
                int ponto = movida[i];
                if (i < j) System.arraycopy(movida, i + 1, movida, i, j - i);
                else System.arraycopy(movida, j, movida, j + 1, i - j);
                movida[j] = ponto;
                incluir(opcoes, matriz, movida, base, teto);
                if (i < j) {
                    int[] trocada = base.clone();
                    trocada[i] = base[j]; trocada[j] = base[i];
                    incluir(opcoes, matriz, trocada, base, teto);
                }
            }
        }
        var resultado = new ArrayList<int[]>();
        resultado.add(base);
        var porPassageiro = Comparator.comparingLong(Candidata::acumulado).thenComparingLong(Candidata::total);
        var porViagem = Comparator.comparingLong(Candidata::total).thenComparingLong(Candidata::acumulado);
        opcoes.stream().min(porPassageiro).ifPresent(c -> resultado.add(c.ordem()));
        opcoes.stream().filter(c -> resultado.stream().noneMatch(o -> Arrays.equals(o, c.ordem())))
                .min(porViagem).ifPresent(c -> resultado.add(c.ordem()));
        return List.copyOf(resultado);
    }

    private static void incluir(List<Candidata> opcoes, long[][] matriz, int[] ordem, int[] base, long teto) {
        if (Arrays.equals(ordem, base) || opcoes.stream().anyMatch(c -> Arrays.equals(c.ordem(), ordem))) return;
        var medida = medir(matriz, ordem);
        if (medida.total() <= teto) opcoes.add(medida);
    }

    private static Candidata medir(long[][] matriz, int[] ordem) {
        long total = 0, acumulado = 0;
        for (int i = 1; i < ordem.length; i++) {
            total += matriz[ordem[i - 1]][ordem[i]];
            if (i < ordem.length - 1) acumulado += total;
        }
        return new Candidata(ordem, total, acumulado);
    }

    /** Uma pessoa por ponto intermediário: somente privada porta a porta. */
    static Medida medirDirecoes(double[] trechos) {
        if (trechos.length < 3) throw new IllegalArgumentException("Roteiro insuficiente.");
        double total = 0, acumulado = 0, ultimo = 0;
        for (int i = 0; i < trechos.length; i++) {
            if (!Double.isFinite(trechos[i]) || trechos[i] < 0 || trechos[i] > 1e8)
                throw new IllegalArgumentException("Duração inválida.");
            total += trechos[i];
            if (i < trechos.length - 1) { acumulado += total; ultimo = total; }
        }
        return new Medida(total, acumulado / (trechos.length - 1), ultimo);
    }

    // Preserva a referência se a melhora for menor que o ruído estimado.
    static int escolher(List<Medida> medidas) {
        var base = medidas.getFirst();
        int melhor = 0;
        for (int i = 1; i < medidas.size(); i++) {
            var c = medidas.get(i);
            if (c.total() > base.total() || c.ultimo() > base.ultimo() + GANHO_MINIMO_SEGUNDOS) continue;
            if (base.total() - c.total() < GANHO_MINIMO_SEGUNDOS &&
                    base.media() - c.media() < GANHO_MINIMO_SEGUNDOS) continue;
            // Não troca uma economia do motorista por aumento da média dos passageiros.
            if (c.media() > base.media()) continue;
            var atual = medidas.get(melhor);
            if (c.total() + c.media() < atual.total() + atual.media()) melhor = i;
        }
        return melhor;
    }
}
