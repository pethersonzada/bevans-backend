package com.bevans.service;

import com.bevans.dto.PontoColetaPrivadaDTO;
import com.bevans.dto.PosicaoRequest;
import com.bevans.model.PosicaoViagem;
import com.bevans.model.TelemetriaViagem;
import com.bevans.model.Viagem;
import com.bevans.repository.TelemetriaViagemRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Chamadas sob o mesmo lock da turma que protege roteiro, GPS e encerramento. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class TelemetriaViagemService {
    private final TelemetriaViagemRepository repo;
    public TelemetriaViagemService(TelemetriaViagemRepository repo) { this.repo = repo; }

    record Estimativa(double metros, double segundos) {}
    // Referência própria aproximada: distância geodésica, 30 km/h e 45 s por parada.
    // Não é uma previsão viária nem uma resposta do provedor.
    static Estimativa estimar(List<PontoColetaPrivadaDTO> roteiro) {
        if (roteiro == null || roteiro.size() < 2) return null;
        double metros = 0;
        for (int i = 1; i < roteiro.size(); i++) {
            var a = roteiro.get(i-1); var b = roteiro.get(i);
            metros += FiltroGpsViagem.distanciaMetros(a.latitude(),a.longitude(),b.latitude(),b.longitude());
        }
        return new Estimativa(metros, metros / (30_000.0 / 3600) + 45.0 * (roteiro.size()-2));
    }
    public void iniciar(Viagem v, List<PontoColetaPrivadaDTO> roteiro, Long consultasPlanejamento, Instant agora) {
        if (repo.existsById(v.getId())) return;
        var e = estimar(roteiro);
        repo.save(new TelemetriaViagem(v.getId(), v.getIniciadaEm() == null ? agora : v.getIniciadaEm(),
                v.getIniciadaEm() != null, e == null ? null : e.metros(), e == null ? null : e.segundos(),
                e == null ? null : "GEODESICA_LOCAL_V1", consultasPlanejamento));
    }
    private TelemetriaViagem obter(Viagem v, Instant agora) {
        return repo.findById(v.getId()).orElseGet(() -> {
            // Viagem iniciada antes desta versão: não inventa previsão ou distância anterior.
            return repo.save(new TelemetriaViagem(v.getId(), v.getIniciadaEm() == null ? agora : v.getIniciadaEm(),
                    v.getIniciadaEm() != null, null,null,null,null));
        });
    }
    public void aceitar(Viagem v, PosicaoViagem anterior, RegrasGps.Validada amostra) {
        var t = obter(v,amostra.recebida());
        var d = amostra.dados();
        boolean continuidade = t.getUltimaAmostraEm() != null && anterior.getObservadoEm() != null &&
                amostra.recebida().isBefore(anterior.getObservadoEm().plusSeconds(30)) &&
                d.observadoEm().isBefore(anterior.getObservadoEm().plusSeconds(30)) &&
                anterior.getPrecisao() <= 35 && d.precisao() <= 35;
        double distancia = continuidade ? FiltroGpsViagem.distanciaMetros(anterior.getLatitude(),
                anterior.getLongitude(),d.latitude(),d.longitude()) : 0;
        // Evita somar jitter em repouso; movimento inequívoco depende da distância
        // e da incerteza, não só da velocidade declarada pelo dispositivo.
        double margem = continuidade ? Math.max(5, Math.min(20,(anterior.getPrecisao()+d.precisao())/2)) : 5;
        boolean movimento = continuidade && distancia > margem;
        boolean parado = continuidade && !movimento &&
                (d.velocidade() == null || d.velocidade() < 1.7) &&
                (anterior.getVelocidade() == null || anterior.getVelocidade() < 1.7);
        t.aceitar(d.observadoEm(),amostra.recebida(),distancia,continuidade,movimento,parado);
    }
    public void rejeitar(Viagem v, Instant agora) { obter(v,agora).rejeitar(); }
    public void revisar(Viagem v, long revisao, List<PontoColetaPrivadaDTO> roteiro, Instant agora) {
        var e = estimar(roteiro);
        obter(v,agora).revisar(revisao,e == null ? null : e.metros(),e == null ? null : e.segundos());
    }
    public void registrarDirections(Viagem v, Instant agora, long total) { obter(v,agora).registrarConsultasDirections(total); }
    public void finalizar(Viagem v, Instant agora, String estado) {
        obter(v,agora).finalizar(agora,estado);
    }
}
