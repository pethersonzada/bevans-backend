package com.bevans.service;

import com.bevans.dto.PontoRoteiroExcursaoDTO;
import com.bevans.model.*;
import com.bevans.repository.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Autoriza somente snapshot imutável da execução e posição publicada pelo organizador. */
@Service
public class ExcursaoDirectionsService {
    private final OperacaoService operacoes;
    private final ExcursaoService administracao;
    private final ExcursaoRepository excursoes;
    private final ExecucaoExcursaoRepository execucoes;
    private final PosicaoExcursaoService gps;
    private final OrcamentoMatrizViaria orcamento;
    private final EntityManager em;
    private final boolean habilitado;
    private final ObjectMapper json=new ObjectMapper();

    public ExcursaoDirectionsService(OperacaoService operacoes,ExcursaoService administracao,ExcursaoRepository excursoes,
        ExecucaoExcursaoRepository execucoes,PosicaoExcursaoService gps,OrcamentoMatrizViaria orcamento,
        EntityManager em,@Value("${APP_MAPBOX_EXCURSION_NAVIGATION_GATEWAY_ENABLED:false}") boolean habilitado){
        this.operacoes=operacoes;this.administracao=administracao;this.excursoes=excursoes;this.execucoes=execucoes;this.gps=gps;
        this.orcamento=orcamento;this.em=em;this.habilitado=habilitado;
    }
    private ResponseStatusException ausente(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Execução indisponível.");}
    private ResponseStatusException conflito(){return new ResponseStatusException(HttpStatus.CONFLICT,"Execução encerrada ou revisão desatualizada.");}
    private ExecucaoExcursao autorizar(Long excursao,Long id,String uid,long revisao){
        administracao.consultar(excursao,uid);
        var e=excursoes.lockById(excursao).orElseThrow(this::ausente);
        em.refresh(e,LockModeType.PESSIMISTIC_WRITE);
        administracao.consultar(excursao,uid);
        var x=execucoes.findById(id).filter(v->v.getExcursao().getId().equals(excursao)).orElseThrow(this::ausente);
        em.refresh(x);
        if(x.getEstado()!=EstadoExecucaoExcursao.EM_ANDAMENTO||e.getEstado()!=EstadoExcursao.PUBLICADA||x.getSnapshotVersao()!=1)throw conflito();
        var progresso=operacoes.progressoExcursao(id,uid);
        if(!Objects.equals(progresso.excursaoId(),excursao)||progresso.revisao()!=revisao)throw conflito();
        return x;
    }
    private Optional<OperacaoService.PreparacaoMapbox> prepararAutorizada(ExecucaoExcursao x,String uid,int inicio,int fim){
        var progresso=operacoes.progressoExcursao(x.getId(),uid);
        if(!OperacaoService.janelaExcursaoValida(progresso.indicesPendentes(),inicio,fim))throw conflito();
        List<PontoRoteiroExcursaoDTO> pontos;
        try{pontos=json.readValue(x.getRoteiroJson(),new TypeReference<List<PontoRoteiroExcursaoDTO>>(){});}
        catch(Exception ex){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Snapshot indisponível.");}
        if(pontos==null||inicio<0||fim<inicio||fim>=pontos.size()||fim-inicio>=24)
            throw new OrcamentoMatrizViaria.Indisponivel("TrechoLocal",15);
        var fix=gps.consultar(x.getId(),uid);
        if(!"ATUALIZADA".equals(fix.estado())||fix.latitude()==null||fix.longitude()==null||fix.precisao()==null||
            !Double.isFinite(fix.precisao())||fix.precisao()<=0||fix.precisao()>35||!TerritorioBrasil.contem(fix.latitude(),fix.longitude()))return Optional.empty();
        var coords=new ArrayList<OperacaoService.CoordenadaMapbox>();
        coords.add(new OperacaoService.CoordenadaMapbox(fix.latitude(),fix.longitude()));
        for(int i=inicio;i<=fim;i++){var p=pontos.get(i);
            if(p==null||!TerritorioBrasil.contem(p.latitude(),p.longitude()))throw conflito();
            coords.add(new OperacaoService.CoordenadaMapbox(p.latitude(),p.longitude()));}
        return Optional.of(new OperacaoService.PreparacaoMapbox(List.copyOf(coords),fix.precisao(),"TELEMETRIA",null,null));
    }
    @Transactional(timeout=5)
    public Optional<OperacaoService.PreparacaoMapbox> preparar(Long excursao,Long id,String uid,long revisao,int inicio,int fim,boolean gatewayAtivo){
        var x=autorizar(excursao,id,uid,revisao);
        if(!habilitado||!gatewayAtivo)throw new OrcamentoMatrizViaria.Indisponivel("Desativado",0);
        return prepararAutorizada(x,uid,inicio,fim);
    }
    @Transactional(timeout=5)
    public OperacaoService.ReservaMapbox reservar(Long excursao,Long id,String uid,long revisao,int inicio,int fim,OperacaoService.PreparacaoMapbox anterior){
        var x=autorizar(excursao,id,uid,revisao);
        if(!habilitado)throw new OrcamentoMatrizViaria.Indisponivel("Desativado",0);
        var atual=prepararAutorizada(x,uid,inicio,fim).orElseThrow(()->new OrcamentoMatrizViaria.Indisponivel("SemGps",0));
        if(!atual.equals(anterior))throw new OrcamentoMatrizViaria.Indisponivel("OrigemAlterada",1);
        long consultas=orcamento.reservarNavegacaoExcursao(id);
        return new OperacaoService.ReservaMapbox(revisao,consultas,atual.pontos(),atual.precisao(),true);
    }
    @Transactional(timeout=5)
    public void revalidar(Long excursao,Long id,String uid,long revisao){autorizar(excursao,id,uid,revisao);}
}
