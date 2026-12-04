package com.bevans.service;

import com.bevans.dto.PontoColetaPrivadaDTO;
import com.bevans.model.*;
import com.bevans.repository.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Somente fixes aceitos, sob o lock de turma da ingestão de GPS. */
@Service
public class AlertaEncerramentoService {
    private final OperacaoViagemRepository operacoes;
    private final PosicaoViagemRepository posicoes;
    private final ObservacaoDestinoViagemRepository observacoes;
    private final TurmaRepository turmas;
    private final jakarta.persistence.EntityManager em;
    private final ApplicationEventPublisher eventos;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();

    public AlertaEncerramentoService(OperacaoViagemRepository o,PosicaoViagemRepository p,
        ObservacaoDestinoViagemRepository obs,TurmaRepository t,jakarta.persistence.EntityManager em,
        ApplicationEventPublisher e,Clock c){
        operacoes=o;posicoes=p;observacoes=obs;turmas=t;this.em=em;eventos=e;clock=c;
    }
    private boolean ativa(OperacaoViagem o){
        return o.viagem!=null&&"EM_ANDAMENTO".equals(o.viagem.getStatus())&&
            !o.viagem.getTurma().isExcluido()&&Objects.equals(o.motorista.getId(),o.viagem.getTurma().getMotorista().getId());
    }
    static boolean qualifica(AmostraGps p,double lat,double lon,Instant agora){
        return p!=null&&p.getObservadoEm()!=null&&p.getLatitude()!=null&&p.getLongitude()!=null&&
            !p.getObservadoEm().isBefore(agora.minusSeconds(15))&&!p.getObservadoEm().isAfter(agora)&&
            p.getPrecisao()!=null&&p.getPrecisao()<=35&&p.getVelocidade()!=null&&p.getVelocidade()<=0.5&&
            FiltroGpsViagem.distanciaMetros(p.getLatitude(),p.getLongitude(),lat,lon)+p.getPrecisao()<=150;
    }
    private boolean qualifica(OperacaoViagem o,AmostraGps p){
        if(o.getRoteiroEfetivo()==null)return false;
        try{
            List<PontoColetaPrivadaDTO> pontos=json.readValue(o.getRoteiroEfetivo(),new TypeReference<List<PontoColetaPrivadaDTO>>(){});
            if(pontos==null||pontos.size()<2)return false;
            var destino=pontos.getLast();return qualifica(p,destino.latitude(),destino.longitude(),clock.instant());
        }catch(Exception e){return false;}
    }
    @EventListener @Transactional
    public void gps(EventosDeViagem.Gps e){
        if(e.tipo()!=TipoOperacao.VIAGEM)return;
        var o=operacoes.findByTipoAndReferenciaId(e.tipo(),e.id()).orElse(null);
        if(o==null||!ativa(o))return;
        var p=posicoes.findById(e.id()).orElse(null);
        boolean parada=qualifica(o,p);
        var obs=observacoes.findById(e.id()).orElse(null);
        if(obs==null&&!parada)return;
        if(obs==null)obs=new ObservacaoDestinoViagem(e.id());
        boolean alerta=obs.observar(p==null?clock.instant():p.getObservadoEm(),o.getOrdemRevisao(),parada);
        observacoes.save(obs);
        if(alerta)eventos.publishEvent(new EventosDeViagem.Direto("LEMBRETE_ENCERRAMENTO","VIAGEM_ENCERRAMENTO",
            e.id(),o.motorista.getId(),null,"ENCERRAMENTO:"+e.id()));
    }
    /** Revalida antes de criar inbox e antes de enviar push. */
    @Transactional
    public boolean valido(Long viagem,Long motorista){
        var o=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,viagem).orElse(null);
        if(o==null||!Objects.equals(o.motorista.getId(),motorista))return false;
        var t=turmas.lockById(o.viagem.getTurma().getId()).orElse(null);
        if(t==null)return false;
        em.refresh(t);em.refresh(o.viagem);em.refresh(o);
        return ativa(o)&&observacoes.findById(viagem).map(obs->obs.vigente(clock.instant(),o.getOrdemRevisao())).orElse(false)
            &&qualifica(o,posicoes.findById(viagem).orElse(null));
    }
}
