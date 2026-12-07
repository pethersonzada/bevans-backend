package com.bevans.service;

import com.bevans.dto.PosicaoRequest;
import com.bevans.model.AmostraGps;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Filtro físico de GPS, chamado sob o lock do agregado proprietário.
 * Cada serviço mantém sua própria instância, isolando os espaços de IDs.
 * A âncora é sempre a última posição persistida; candidatos de recuperação
 * são efêmeros, limitados e nunca publicados ou usados para proximidade.
 */
public final class FiltroGpsViagem {
    static final double PRECISAO_MAXIMA_M = 65;
    static final double PRECISAO_RECUPERACAO_M = 35;
    static final double VELOCIDADE_MAXIMA_MS = 50;
    static final double MARGEM_M = 10;
    static final long LACUNA_S = 30;
    private static final int MAX_CANDIDATOS = 1024;
    private record Candidato(PosicaoRequest dados, Instant recebido, String ancoraId, Instant ancoraEm) {}
    private final Map<Long, Candidato> candidatos = new LinkedHashMap<>();

    public synchronized void descartar(Long execucaoId) { candidatos.remove(execucaoId); }

    // RegrasGps já normalizou e validou a estrutura, idade e frequência da amostra.
    // O lock local protege o mapa também entre execuções de agregados diferentes.
    public synchronized void exigirAceitavel(Long viagemId, AmostraGps ancora, RegrasGps.Validada amostra) {
        if (!amostra.nova()) return;
        var d = amostra.dados();
        var agora = amostra.recebida();
        candidatos.values().removeIf(c -> !agora.isBefore(c.recebido().plusSeconds(LACUNA_S)));
        var candidato = candidatos.get(viagemId);
        if (candidato != null && (!Objects.equals(candidato.ancoraId(), ancora.getAmostraId()) ||
                !Objects.equals(candidato.ancoraEm(), ancora.getObservadoEm()))) {
            candidatos.remove(viagemId);
            candidato = null;
        }
        if (candidato != null) {
            if (d.amostraId().equals(candidato.dados().amostraId())) {
                if (!d.equals(candidato.dados())) throw conflito("Identificador de amostra reutilizado com outros dados.");
                throw rejeitada("Aguardando confirmação de uma posição GPS confiável.");
            }
            if (!d.observadoEm().isAfter(candidato.dados().observadoEm()))
                throw conflito("Amostra fora de ordem.");
            if (agora.isBefore(candidato.recebido().plusSeconds(5)))
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Envie no máximo uma amostra a cada 5 segundos.");
        }
        if (d.precisao() > PRECISAO_MAXIMA_M ||
                (d.velocidade() != null && d.velocidade() > VELOCIDADE_MAXIMA_MS)) {
            candidatos.remove(viagemId);
            throw rejeitada("Amostra GPS sem precisão ou velocidade confiável.");
        }
        if (ancora.getObservadoEm() == null) {
            candidatos.remove(viagemId);
            return;
        }
        double intervalo = segundos(ancora.getObservadoEm(), d.observadoEm());
        boolean lacuna = intervalo >= LACUNA_S || !agora.isBefore(ancora.getObservadoEm().plusSeconds(LACUNA_S));
        boolean plausivel = plausivel(ancora.getLatitude(), ancora.getLongitude(), ancora.getPrecisao(),
                d, intervalo);
        if (!lacuna && plausivel) {
            candidatos.remove(viagemId);
            return;
        }

        // Um salto enquanto a âncora é recente nunca é promovido por duas
        // amostras deslocadas. Só reancorar após expirar a continuidade anterior.
        // A recuperação exige duas leituras precisas, distintas e coerentes.
        if (d.precisao() <= PRECISAO_RECUPERACAO_M) {
            if (lacuna && candidato != null) {
                var anterior = candidato.dados();
                double lapso = segundos(anterior.observadoEm(), d.observadoEm());
                if (lapso >= 1 && lapso < LACUNA_S &&
                        plausivel(anterior.latitude(), anterior.longitude(), anterior.precisao(), d, lapso)) {
                    candidatos.remove(viagemId);
                    return;
                }
            }
            candidatos.put(viagemId, new Candidato(d, agora, ancora.getAmostraId(), ancora.getObservadoEm()));
            while (candidatos.size() > MAX_CANDIDATOS)
                candidatos.remove(candidatos.keySet().iterator().next());
        } else {
            candidatos.remove(viagemId);
        }
        throw rejeitada(lacuna ? "Aguardando confirmação de uma posição GPS confiável." :
                "Deslocamento GPS incompatível com o movimento do veículo.");
    }

    private static boolean plausivel(double lat, double lon, double precisao, PosicaoRequest nova, double segundos) {
        return segundos > 0 && distanciaMetros(lat, lon, nova.latitude(), nova.longitude()) <=
                VELOCIDADE_MAXIMA_MS * segundos + Math.min(precisao, PRECISAO_MAXIMA_M) +
                nova.precisao() + MARGEM_M;
    }
    private static double segundos(Instant a, Instant b) {
        return Duration.between(a, b).toNanos() / 1_000_000_000.0;
    }
    static double distanciaMetros(double lat1, double lon1, double lat2, double lon2) {
        double a = Math.pow(Math.sin(Math.toRadians(lat2 - lat1) / 2), 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                Math.pow(Math.sin(Math.toRadians(lon2 - lon1) / 2), 2);
        return 2 * 6_371_000 * Math.asin(Math.sqrt(Math.max(0, Math.min(1, a))));
    }
    private static ResponseStatusException rejeitada(String mensagem) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, mensagem);
    }
    private static ResponseStatusException conflito(String mensagem) {
        return new ResponseStatusException(HttpStatus.CONFLICT, mensagem);
    }
}
