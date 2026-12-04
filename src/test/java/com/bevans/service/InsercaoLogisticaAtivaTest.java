package com.bevans.service;

import com.bevans.dto.*;
import com.bevans.model.EstadoOperacional;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.bevans.model.EstadoOperacional.*;
import static org.junit.jupiter.api.Assertions.*;

class InsercaoLogisticaAtivaTest {
    private PontoColetaPrivadaDTO p(long id,double lon){
        return new PontoColetaPrivadaDTO(id==0?"ORIGEM":id==-1?"DESTINO":"INDIVIDUAL",null,"P",-8.0,lon,
            id>0?List.of(new PassageiroRotaDTO(id,"P",-8.0,lon)):List.of());
    }
    private final List<PontoColetaPrivadaDTO> rota=List.of(p(0,-35),p(1,-35.01),p(2,-35.02),p(3,-35.03),p(-1,-35.04));
    private final Map<Long,EstadoOperacional> aguardando=Map.of(1L,AGUARDANDO,2L,AGUARDANDO,3L,AGUARDANDO);
    @Test void insereNoMeioOuFimPeloMenorCustoSemAlterarDemais(){
        var novo=p(4,-35.015);
        var meio=InsercaoLogisticaAtiva.inserir(rota,novo,null,aguardando,"IDA",4);
        assertEquals(2,meio.ordem());assertTrue(meio.acrescimoMetros()<0.01);
        assertEquals(List.of(rota.get(0),rota.get(1),novo,rota.get(2),rota.get(3),rota.get(4)),meio.pontos());
        assertEquals(4,InsercaoLogisticaAtiva.inserir(rota,p(4,-35.035),null,aguardando,"IDA",4).ordem());
        assertEquals(5,rota.size());
    }
    @Test void prefixoAtendidoEProximaParadaFicamFixos(){
        var estados=Map.of(1L,EMBARCADO,2L,AGUARDANDO,3L,AGUARDANDO);
        assertEquals(2,InsercaoLogisticaAtiva.prefixoProtegido(rota,estados,"IDA"));
        var resultado=InsercaoLogisticaAtiva.inserir(rota,p(4,-35.005),null,estados,"IDA",4);
        assertEquals(rota.subList(0,3),resultado.pontos().subList(0,3));
        assertThrows(IllegalArgumentException.class,()->InsercaoLogisticaAtiva.inserir(rota,p(2,-35.035),2,estados,"IDA",4));
        assertThrows(IllegalArgumentException.class,()->InsercaoLogisticaAtiva.inserir(rota,p(1,-35.035),1,estados,"IDA",4));
    }
    @Test void protegeAteUltimaResolvidaMesmoComEstadoForaDeOrdem(){
        var estados=Map.of(1L,AGUARDANDO,2L,NAO_EMBARCOU,3L,AGUARDANDO);
        assertEquals(3,InsercaoLogisticaAtiva.prefixoProtegido(rota,estados,"IDA"));
        assertEquals(4,InsercaoLogisticaAtiva.inserir(rota,p(4,-35.005),null,estados,"IDA",4).ordem());
        assertThrows(IllegalArgumentException.class,()->InsercaoLogisticaAtiva.inserir(rota,p(4,-35.035),null,
            Map.of(1L,EMBARCADO,2L,EMBARCADO,3L,EMBARCADO),"IDA",4));
    }
    @Test void capacidadeEDuplicidadeBloqueiamInclusaoMasNaoMudanca(){
        assertThrows(IllegalArgumentException.class,()->InsercaoLogisticaAtiva.inserir(rota,p(4,-35.015),null,aguardando,"IDA",3));
        assertThrows(IllegalArgumentException.class,()->InsercaoLogisticaAtiva.inserir(rota,p(2,-35.015),null,aguardando,"IDA",4));
        assertThrows(IllegalArgumentException.class,()->InsercaoLogisticaAtiva.inserir(rota,p(4,-35.015),2,aguardando,"IDA",4));
        var novo=p(2,-35.035);
        var revisada=InsercaoLogisticaAtiva.inserir(rota,novo,2,aguardando,"IDA",3);
        assertEquals(List.of(rota.get(0),rota.get(1),rota.get(3),novo,rota.get(4)),revisada.pontos());
        assertEquals(3,revisada.ordem());
    }
    @Test void sentidoPenalizaPassageirosAfetados(){
        var iguais=List.of(p(0,-35),p(1,-35),p(2,-35),p(3,-35),p(-1,-35));
        assertEquals(2,InsercaoLogisticaAtiva.inserir(iguais,p(4,-35),null,aguardando,"IDA",4).ordem());
        assertEquals(4,InsercaoLogisticaAtiva.inserir(iguais,p(4,-35),null,aguardando,"VOLTA",4).ordem());
        var bordo=Map.of(1L,EMBARCADO,2L,AGUARDANDO,3L,AGUARDANDO);
        var ausente=Map.of(1L,NAO_EMBARCOU,2L,AGUARDANDO,3L,AGUARDANDO);
        assertTrue(InsercaoLogisticaAtiva.inserir(rota,p(4,-35.025),null,bordo,"IDA",4).custo()>
            InsercaoLogisticaAtiva.inserir(rota,p(4,-35.025),null,ausente,"IDA",4).custo());
        assertEquals(1,InsercaoLogisticaAtiva.prefixoProtegido(rota,bordo,"VOLTA"));
    }
}
