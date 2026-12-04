package com.bevans.model;

import jakarta.persistence.*;
import java.time.Duration;
import java.time.Instant;

/** Agregados próprios da viagem; não guarda trilha, geometria ou resposta Mapbox. */
@Entity
@Table(name = "telemetria_viagem")
public class TelemetriaViagem {
    @Id private Long viagemId;
    @Column(nullable = false, updatable = false) private Instant iniciadaEm;
    @Column(nullable = false, updatable = false) private boolean inicioConhecido;
    @Column(updatable = false) private Double distanciaPrevistaMetros;
    @Column(updatable = false) private Double duracaoPrevistaSegundos;
    @Column(length = 40, updatable = false) private String fonteEstimativa;
    private Double distanciaRevisadaMetros;
    private Double duracaoRevisadaSegundos;
    @Column(nullable = false) private double distanciaRealMetros;
    @Column(nullable = false) private double duracaoRealSegundos;
    @Column(nullable = false) private double tempoEmMovimentoSegundos;
    @Column(nullable = false) private double tempoParadoSegundos;
    @Column(nullable = false) private double tempoSemGpsSegundos;
    @Column(nullable = false) private long amostrasAceitas;
    @Column(nullable = false) private long amostrasRejeitadas;
    @Column(nullable = false) private long revisoesRoteiro;
    // Reservas de navegação observadas pelo gateway; não inclui clientes legados.
    private Long consultasDirections;
    private Long consultasDirectionsPlanejamento;
    private Instant ultimaAmostraEm;
    private Instant finalizadaEm;
    @Column(length = 12) private String estadoFinal;

    protected TelemetriaViagem() {}
    public TelemetriaViagem(Long id, Instant inicio, boolean conhecido, Double distancia, Double duracao,
                           String fonte, Long consultasPlanejamento) {
        viagemId = id; iniciadaEm = inicio; inicioConhecido = conhecido;
        distanciaPrevistaMetros = distancia; duracaoPrevistaSegundos = duracao;
        fonteEstimativa = fonte; consultasDirectionsPlanejamento = consultasPlanejamento;
    }
    public static double segundos(Instant a, Instant b) {
        return Math.max(0, Duration.between(a,b).toMillis() / 1000.0);
    }
    public void aceitar(Instant observada, Instant recebida, double distancia, boolean continuidade,
                        boolean movimento, boolean parado) {
        if (finalizadaEm != null) return;
        Instant limite = observada.isAfter(recebida) ? recebida : observada;
        Instant anterior = ultimaAmostraEm == null ? iniciadaEm : ultimaAmostraEm;
        if (limite.isBefore(anterior)) limite = anterior;
        double lapso = segundos(anterior,limite);
        if (ultimaAmostraEm != null && continuidade && lapso > 0 && lapso < 30) {
            if (movimento) { tempoEmMovimentoSegundos += lapso; distanciaRealMetros += distancia; }
            else if (parado) tempoParadoSegundos += lapso;
            else tempoSemGpsSegundos += lapso;
        } else tempoSemGpsSegundos += lapso;
        amostrasAceitas++;
        ultimaAmostraEm = limite;
        duracaoRealSegundos = segundos(iniciadaEm,limite);
    }
    public void rejeitar() { if (finalizadaEm == null) amostrasRejeitadas++; }
    public void revisar(long revisao, Double distancia, Double duracao) {
        if (finalizadaEm != null || revisao <= revisoesRoteiro) return;
        revisoesRoteiro = revisao;
        distanciaRevisadaMetros = distancia; duracaoRevisadaSegundos = duracao;
    }
    public void finalizar(Instant instante, String estado) {
        if (finalizadaEm != null) return;
        Instant anterior = ultimaAmostraEm == null ? iniciadaEm : ultimaAmostraEm;
        finalizadaEm = instante.isBefore(anterior) ? anterior : instante;
        duracaoRealSegundos = segundos(iniciadaEm,finalizadaEm);
        tempoSemGpsSegundos = Math.max(0, duracaoRealSegundos - tempoEmMovimentoSegundos - tempoParadoSegundos);
        estadoFinal = estado;
    }
    public Long getViagemId(){return viagemId;}
    public Instant getIniciadaEm(){return iniciadaEm;}
    public boolean isInicioConhecido(){return inicioConhecido;}
    public Double getDistanciaPrevistaMetros(){return distanciaPrevistaMetros;}
    public Double getDuracaoPrevistaSegundos(){return duracaoPrevistaSegundos;}
    public String getFonteEstimativa(){return fonteEstimativa;}
    public Double getDistanciaRevisadaMetros(){return distanciaRevisadaMetros;}
    public Double getDuracaoRevisadaSegundos(){return duracaoRevisadaSegundos;}
    public double getDistanciaRealMetros(){return distanciaRealMetros;}
    public double getDuracaoRealSegundos(){return duracaoRealSegundos;}
    public double getTempoEmMovimentoSegundos(){return tempoEmMovimentoSegundos;}
    public double getTempoParadoSegundos(){return tempoParadoSegundos;}
    public double getTempoSemGpsSegundos(){return tempoSemGpsSegundos;}
    public long getAmostrasAceitas(){return amostrasAceitas;}
    public long getAmostrasRejeitadas(){return amostrasRejeitadas;}
    public long getRevisoesRoteiro(){return revisoesRoteiro;}
    public void registrarConsultasDirections(long total){
        if(finalizadaEm==null)consultasDirections=total;
    }
    public Long getConsultasDirections(){return consultasDirections;}
    public Long getConsultasDirectionsPlanejamento(){return consultasDirectionsPlanejamento;}
    public Instant getUltimaAmostraEm(){return ultimaAmostraEm;}
    public Instant getFinalizadaEm(){return finalizadaEm;}
    public String getEstadoFinal(){return estadoFinal;}
}
