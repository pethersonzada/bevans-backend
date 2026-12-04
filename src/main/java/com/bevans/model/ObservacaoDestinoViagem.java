package com.bevans.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Continuidade de fixes parados; nenhum histórico de coordenadas. */
@Entity
@Table(name="observacao_destino_viagem")
public class ObservacaoDestinoViagem {
    @Id private Long viagemId;
    private Instant inicioEm;
    private Instant ultimoEm;
    @Column(nullable=false) private long ordemRevisao;
    protected ObservacaoDestinoViagem(){}
    public ObservacaoDestinoViagem(Long id){viagemId=id;}
    public boolean observar(Instant observado,long revisao,boolean qualifica){
        if(!qualifica){inicioEm=null;ultimoEm=null;ordemRevisao=revisao;return false;}
        if(ultimoEm!=null&&!observado.isAfter(ultimoEm))return false;
        if(ultimoEm==null||revisao!=ordemRevisao||observado.isAfter(ultimoEm.plusSeconds(15)))inicioEm=observado;
        ultimoEm=observado;ordemRevisao=revisao;
        return observado.isAfter(inicioEm.plusSeconds(900));
    }
    public boolean vigente(Instant agora,long revisao){
        return inicioEm!=null&&ultimoEm!=null&&revisao==ordemRevisao&&
            !agora.isAfter(ultimoEm.plusSeconds(15))&&ultimoEm.isAfter(inicioEm.plusSeconds(900));
    }
}
