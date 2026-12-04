package com.bevans.service;

import com.bevans.dto.*;
import java.time.*;
import java.util.List;

/** Heurística geodésica própria. Nenhuma dependência de provedor viário. */
final class EtaOperacional {
    private EtaOperacional(){}
    static final double VELOCIDADE_NOMINAL=30_000.0/3600;
    record Ponto(double latitude,double longitude){
        @Override public String toString(){return "PontoEta[dados privados]";}
    }
    static EtaIndividualDTO calcular(PosicaoDTO fix,List<Ponto> paradasAntes,Ponto alvo,
            String tipo,long revisao,Instant agora){
        if(!"ATUALIZADA".equals(fix.estado())||fix.observadoEm()==null||
            !agora.isBefore(fix.observadoEm().plusSeconds(30))||fix.latitude()==null||fix.longitude()==null||
            fix.precisao()==null||!Double.isFinite(fix.precisao())||fix.precisao()>65||alvo==null)return null;
        var origem=new Ponto(fix.latitude(),fix.longitude());
        var primeiro=paradasAntes.isEmpty()?alvo:paradasAntes.getFirst();
        double atual=metros(origem,primeiro), restante=0;
        var anterior=primeiro;
        for(int i=1;i<paradasAntes.size();i++){
            var p=paradasAntes.get(i);restante+=metros(anterior,p);anterior=p;
        }
        if(!paradasAntes.isEmpty())restante+=metros(anterior,alvo);
        Double v=fix.velocidade();
        boolean movimento=v!=null&&Double.isFinite(v)&&v>=1.7;
        boolean recente=!fix.observadoEm().isBefore(agora.minusSeconds(15));
        boolean media=movimento&&recente&&fix.precisao()<=25;
        // Limita o efeito de velocidade instantânea; parada não significa ETA infinito.
        double velocidade=movimento?Math.max(3,Math.min(18,0.7*v+0.3*VELOCIDADE_NOMINAL)):VELOCIDADE_NOMINAL;
        int n=paradasAntes.size();
        double min=atual/Math.max(4,velocidade*1.20)+restante/11.0+n*25;
        double max=(atual*1.5+fix.precisao())/Math.max(2,velocidade*0.65)+restante*1.5/5.5+n*75;
        if(!movimento)max+=90;
        if(!media)max+=30;
        return new EtaIndividualDTO(n,Math.round(atual+restante),Math.max(0,(long)Math.floor(min)),
                Math.max((long)Math.ceil(min),(long)Math.ceil(max)),media?"MEDIA":"BAIXA",revisao,agora,tipo);
    }
    private static double metros(Ponto a,Ponto b){
        return FiltroGpsViagem.distanciaMetros(a.latitude(),a.longitude(),b.latitude(),b.longitude());
    }
}
