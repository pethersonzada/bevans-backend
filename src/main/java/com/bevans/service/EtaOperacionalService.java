package com.bevans.service;

import com.bevans.dto.*;
import com.bevans.model.*;
import com.bevans.repository.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class EtaOperacionalService {
    private final OperacaoViagemRepository operacoes;
    private final RegistroOperacionalRepository registros;
    private final AlunoTurmaRepository vinculos;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public EtaOperacionalService(OperacaoViagemRepository o,RegistroOperacionalRepository r,AlunoTurmaRepository v,Clock clock){
        operacoes=o;registros=r;vinculos=v;this.clock=clock;
    }
    // Somente chamado dentro da leitura autenticada de PosicaoViagemService.
    @Transactional(propagation=Propagation.MANDATORY,readOnly=true)
    public EtaIndividualDTO minha(Viagem viagem,Usuario usuario,PosicaoDTO fix){
        if(!"PASSAGEIRO".equals(usuario.getTipo())||!"ATUALIZADA".equals(fix.estado()))return null;
        var o=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,viagem.getId()).orElse(null);
        return o==null?null:calcular(o,fix,usuario.getId()).get(usuario.getId());
    }
    /** Batch interno: um snapshot de roteiro e estados, sem consultas por passageiro. */
    @Transactional(propagation=Propagation.MANDATORY,readOnly=true)
    public Map<Long,EtaIndividualDTO> estimativas(OperacaoViagem o,PosicaoDTO fix){return calcular(o,fix,null);}
    private Map<Long,EtaIndividualDTO> calcular(OperacaoViagem o,PosicaoDTO fix,Long somente){
        if(o.viagem==null||o.viagem.getTurma().isExcluido()||!"EM_ANDAMENTO".equals(o.viagem.getStatus())||
            !"ATUALIZADA".equals(fix.estado())||o.getRoteiroEfetivo()==null)return Map.of();
        var viagem=o.viagem;
        List<PontoColetaPrivadaDTO> pontos;
        try{pontos=json.readValue(o.getRoteiroEfetivo(),new TypeReference<List<PontoColetaPrivadaDTO>>(){});}
        catch(Exception e){return Map.of();}
        if(pontos==null||pontos.size()<2)return Map.of();
        var aprovados=new HashSet<>(vinculos.idsAprovados(viagem.getTurma().getId()));
        var rs=registros.resumos(o.id).stream().filter(r->r.getAlunoId()!=null&&aprovados.contains(r.getAlunoId())).toList();
        boolean voltaPrivada="VOLTA".equals(o.sentido)&&"PRIVADA".equals(viagem.getModalidade());
        // Paradas compartilhadas contam uma vez, e somente se ainda há atendimento.
        var pendentes=new TreeSet<Integer>();var resolvidas=new TreeSet<Integer>();
        for(var r:rs){
            int ordem=r.getOrdem();
            if(ordem<0||ordem>=pontos.size())return Map.of();
            boolean pendente=voltaPrivada?ativo(r.getEstado()):r.getEstado()==EstadoOperacional.AGUARDANDO;
            (pendente?pendentes:resolvidas).add(ordem);
        }
        resolvidas.removeAll(pendentes);
        int ultima=resolvidas.isEmpty()?-1:resolvidas.last();
        var resultado=new HashMap<Long,EtaIndividualDTO>();
        for(var proprio:rs){
            if(!ativo(proprio.getEstado())||(somente!=null&&!somente.equals(proprio.getAlunoId())))continue;
            boolean destino=!voltaPrivada&&proprio.getEstado()==EstadoOperacional.EMBARCADO;
            int alvo=destino?pontos.size()-1:proprio.getOrdem();
            if(alvo<=ultima&&!destino)continue;
            var antes=new ArrayList<EtaOperacional.Ponto>();
            for(int i:pendentes)if(i>ultima&&i<alvo)antes.add(ponto(pontos.get(i)));
            String tipo=destino?"DESTINO":voltaPrivada?"DESEMBARQUE":"EMBARQUE";
            var eta=EtaOperacional.calcular(fix,antes,ponto(pontos.get(alvo)),tipo,o.getOrdemRevisao(),clock.instant());
            if(eta!=null)resultado.put(proprio.getAlunoId(),eta);
        }
        return Map.copyOf(resultado);
    }
    private static boolean ativo(EstadoOperacional estado){
        return estado==EstadoOperacional.AGUARDANDO||estado==EstadoOperacional.EMBARCADO;
    }
    private static EtaOperacional.Ponto ponto(PontoColetaPrivadaDTO p){
        return new EtaOperacional.Ponto(p.latitude(),p.longitude());
    }
}
