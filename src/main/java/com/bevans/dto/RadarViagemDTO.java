package com.bevans.dto;

import java.time.Instant;

/** Extensão aditiva do evento localizacao, compatível com os campos de PosicaoDTO. */
public record RadarViagemDTO(Long viagemId,String estado,Double latitude,Double longitude,
        Instant observadoEm,Instant recebidoEm,Double precisao,Double velocidade,int consultarAposSegundos,
        Instant expiraEm,EtaIndividualDTO eta) {
    public static RadarViagemDTO de(PosicaoDTO p,EtaIndividualDTO eta){
        return new RadarViagemDTO(p.viagemId(),p.estado(),p.latitude(),p.longitude(),p.observadoEm(),
                p.recebidoEm(),p.precisao(),p.velocidade(),p.consultarAposSegundos(),
                "ATUALIZADA".equals(p.estado())&&p.observadoEm()!=null?p.observadoEm().plusSeconds(30):null,eta);
    }
    @Override public String toString(){return "RadarViagemDTO[dados privados]";}
}
