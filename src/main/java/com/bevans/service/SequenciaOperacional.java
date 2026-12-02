package com.bevans.service;

import com.bevans.dto.PontoColetaPrivadaDTO;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class SequenciaOperacional {
    private SequenciaOperacional() {}

    static String chave(PontoColetaPrivadaDTO p) {
        if ("ORIGEM".equals(p.tipo()) || "DESTINO".equals(p.tipo())) return p.tipo();
        if (p.paradaId() != null) return "PARADA:" + p.paradaId();
        if (p.passageiros().size() == 1) return "PASSAGEIRO:" + p.passageiros().getFirst().getId();
        throw conflito("O roteiro contém um ponto sem identificador de edição.");
    }

    static List<String> chaves(List<PontoColetaPrivadaDTO> pontos) {
        var chaves = pontos.stream().map(SequenciaOperacional::chave).toList();
        if (new HashSet<>(chaves).size() != chaves.size()) throw conflito("Identificadores de paradas ambíguos.");
        return chaves;
    }

    static List<PontoColetaPrivadaDTO> aplicar(List<PontoColetaPrivadaDTO> atuais, List<String> ordem, Set<String> fixas) {
        var chaves = chaves(atuais);
        if (ordem == null || ordem.size() != chaves.size() || !new HashSet<>(ordem).equals(new HashSet<>(chaves)))
            throw conflito("Envie cada parada do roteiro atual exatamente uma vez.");
        var mapa = new HashMap<String,PontoColetaPrivadaDTO>();
        for (int i = 0; i < chaves.size(); i++) {
            String chave = chaves.get(i);
            if (fixas.contains(chave) && !chave.equals(ordem.get(i))) throw conflito("Uma parada bloqueada mudou de posição.");
            mapa.put(chave, atuais.get(i));
        }
        return ordem.stream().map(mapa::get).toList();
    }

    static List<PontoColetaPrivadaDTO> preferida(List<PontoColetaPrivadaDTO> pontos, List<String> preferencia) {
        var porChave = new LinkedHashMap<String,PontoColetaPrivadaDTO>();
        pontos.forEach(p -> porChave.put(chave(p), p));
        var origem = porChave.remove("ORIGEM");
        var destino = porChave.remove("DESTINO");
        var resultado = new ArrayList<PontoColetaPrivadaDTO>();
        resultado.add(origem);
        for (var id : preferencia) {
            var p = porChave.remove(id);
            if (p != null) resultado.add(p);
        }
        resultado.add(destino);
        for (var novo : porChave.values()) {
            int melhor = 1;
            double custo = Double.POSITIVE_INFINITY;
            for (int i = 1; i < resultado.size(); i++) {
                var a = resultado.get(i-1); var b = resultado.get(i);
                double extra = distancia(a, novo) + distancia(novo, b) - distancia(a, b);
                if (extra < custo) { custo = extra; melhor = i; }
            }
            resultado.add(melhor, novo);
        }
        return List.copyOf(resultado);
    }

    private static double distancia(PontoColetaPrivadaDTO a, PontoColetaPrivadaDTO b) {
        double dlat = Math.sin(Math.toRadians(b.latitude() - a.latitude()) / 2);
        double dlon = Math.sin(Math.toRadians(b.longitude() - a.longitude()) / 2);
        double h = dlat*dlat + Math.cos(Math.toRadians(a.latitude())) * Math.cos(Math.toRadians(b.latitude())) * dlon*dlon;
        return 2 * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    static String versao(String dados) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dados.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    static ResponseStatusException conflito(String motivo) {
        return new ResponseStatusException(HttpStatus.CONFLICT, motivo);
    }
}
