package com.bevans.service;

import com.bevans.dto.PontoColetaPrivadaDTO;
import com.bevans.model.EstadoOperacional;
import java.util.*;

/** Inserção local determinística: mantém a ordem relativa e não faz I/O. */
public final class InsercaoLogisticaAtiva {
    private InsercaoLogisticaAtiva() {}
    private static final double VELOCIDADE_METROS_SEGUNDO = 30_000.0 / 3600;
    private static final double PESO_PASSAGEIRO = 0.20;
    record Resultado(List<PontoColetaPrivadaDTO> pontos, int ordem, double acrescimoMetros, double custo) {}

    static int prefixoProtegido(List<PontoColetaPrivadaDTO> pontos, Map<Long, EstadoOperacional> estados, String sentido) {
        int ultimaResolvida = 0;
        for (int i = 1; i < pontos.size() - 1; i++) {
            var p = pontos.get(i);
            if (p.passageiros().isEmpty() || p.passageiros().stream().anyMatch(a -> !pendente(estados.get(a.getId()), sentido)))
                ultimaResolvida = i;
        }
        // A primeira parada do sufixo é a comprometida. Se não houver outra,
        // o destino já é a próxima parada e não há inserção automática segura.
        return Math.min(ultimaResolvida + 1, pontos.size() - 1);
    }
    private static boolean pendente(EstadoOperacional e, String sentido) {
        return e == EstadoOperacional.AGUARDANDO || ("VOLTA".equals(sentido) && e == EstadoOperacional.EMBARCADO);
    }
    static Resultado inserir(List<PontoColetaPrivadaDTO> original, PontoColetaPrivadaDTO novo,
                              Integer remover, Map<Long, EstadoOperacional> estados, String sentido, Integer capacidade) {
        if (original.size() < 2 || novo.passageiros().size() != 1 || !("IDA".equals(sentido) || "VOLTA".equals(sentido)))
            throw new IllegalArgumentException("Roteiro ou ponto inválido.");
        int protegido = prefixoProtegido(original, estados, sentido);
        Long id = novo.passageiros().getFirst().getId();
        if (remover != null && (remover <= protegido || remover >= original.size() - 1))
            throw new IllegalArgumentException("A parada está no trecho protegido ou é a próxima parada.");
        if (remover != null && (original.get(remover).passageiros().size() != 1 ||
                !Objects.equals(original.get(remover).passageiros().getFirst().getId(), id)))
            throw new IllegalArgumentException("A parada original não corresponde ao passageiro.");
        if (remover == null && original.stream().flatMap(p -> p.passageiros().stream()).anyMatch(p -> Objects.equals(p.getId(),id)))
            throw new IllegalArgumentException("O passageiro já está no roteiro.");
        int total = original.stream().mapToInt(p -> p.passageiros().size()).sum();
        if (remover == null && capacidade != null && total >= capacidade)
            throw new IllegalArgumentException("A viagem atingiu a capacidade de passageiros.");
        var base = new ArrayList<>(original);
        if (remover != null) base.remove(remover.intValue());
        if (protegido >= base.size()-1) throw new IllegalArgumentException("O destino é a próxima parada; não há posição de inserção segura.");

        // Matriz Haversine implícita: somente as três arestas por intervalo elegível.
        int embarcados = (int) estados.values().stream().filter(e -> e == EstadoOperacional.EMBARCADO).count();
        int pendentesAntes = 0;
        int pendentesDepois = 0;
        for (int i = 1; i < base.size()-1; i++) {
            int n = (int) base.get(i).passageiros().stream().filter(a -> pendente(estados.get(a.getId()),sentido)).count();
            if (i <= protegido) pendentesAntes += n; else pendentesDepois += n;
        }
        int melhor = -1;
        double custoMelhor = Double.POSITIVE_INFINITY, deltaMelhor = Double.POSITIVE_INFINITY;
        for (int i = protegido+1; i < base.size(); i++) {
            var a = base.get(i-1); var b = base.get(i);
            double delta = Math.max(0, metros(a,novo)+metros(novo,b)-metros(a,b));
            // Ida: ocupação já a bordo e embarques anteriores à inserção.
            // Volta: passageiros que ainda terão de aguardar o desembarque.
            int afetados = "IDA".equals(sentido) ? embarcados + pendentesAntes : pendentesDepois;
            double custo = delta + PESO_PASSAGEIRO * afetados * (delta / VELOCIDADE_METROS_SEGUNDO + 45) * VELOCIDADE_METROS_SEGUNDO;
            if (custo < custoMelhor - 1e-6 || (Math.abs(custo-custoMelhor) <= 1e-6 && delta < deltaMelhor - 1e-6)) {
                melhor = i; custoMelhor = custo; deltaMelhor = delta;
            }
            int n = (int) b.passageiros().stream().filter(p -> pendente(estados.get(p.getId()),sentido)).count();
            pendentesAntes += n; pendentesDepois -= n;
        }
        if (melhor < 0) throw new IllegalArgumentException("Não há posição de inserção segura.");
        base.add(melhor,novo);
        return new Resultado(List.copyOf(base),melhor,deltaMelhor,custoMelhor);
    }
    private static double metros(PontoColetaPrivadaDTO a, PontoColetaPrivadaDTO b) {
        return FiltroGpsViagem.distanciaMetros(a.latitude(),a.longitude(),b.latitude(),b.longitude());
    }
}
