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
        if(o==null||o.getRoteiroEfetivo()==null)return null;
        List<PontoColetaPrivadaDTO> pontos;
        try{pontos=json.readValue(o.getRoteiroEfetivo(),new TypeReference<List<PontoColetaPrivadaDTO>>(){});}
        catch(Exception e){return null;}
        if(pontos==null||pontos.size()<2)return null;
        var aprovados=new HashSet<>(vinculos.idsAprovados(viagem.getTurma().getId()));
        var rs=registros.resumos(o.id).stream().filter(r->r.getAlunoId()!=null&&aprovados.contains(r.getAlunoId())).toList();
        var proprio=rs.stream().filter(r->Objects.equals(r.getAlunoId(),usuario.getId())).findFirst().orElse(null);
        if(proprio==null||!ativo(proprio.getEstado()))return null;
        boolean voltaPrivada="VOLTA".equals(o.sentido)&&"PRIVADA".equals(viagem.getModalidade());
        boolean destino=!voltaPrivada&&proprio.getEstado()==EstadoOperacional.EMBARCADO;
        int alvo=destino?pontos.size()-1:proprio.getOrdem();
        if(alvo<0||alvo>=pontos.size())return null;
        // Paradas compartilhadas contam uma vez, e somente se ainda há atendimento.
        var pendentes=new TreeSet<Integer>();var resolvidas=new TreeSet<Integer>();
        for(var r:rs){
            int ordem=r.getOrdem();
            if(ordem<0||ordem>=pontos.size())return null;
            boolean pendente=voltaPrivada?ativo(r.getEstado()):r.getEstado()==EstadoOperacional.AGUARDANDO;
            (pendente?pendentes:resolvidas).add(ordem);
        }
        resolvidas.removeAll(pendentes);
        int ultima=resolvidas.isEmpty()?-1:resolvidas.last();
        // Não prevê retorno para uma parada anterior a uma já concluída.
        if(alvo<=ultima&&!destino)return null;
        var antes=new ArrayList<EtaOperacional.Ponto>();
        for(int i:pendentes)if(i>ultima&&i<alvo)antes.add(ponto(pontos.get(i)));
        String tipo=destino?"DESTINO":voltaPrivada?"DESEMBARQUE":"EMBARQUE";
        return EtaOperacional.calcular(fix,antes,ponto(pontos.get(alvo)),tipo,o.getOrdemRevisao(),clock.instant());
    }
    private static boolean ativo(EstadoOperacional estado){
        return estado==EstadoOperacional.AGUARDANDO||estado==EstadoOperacional.EMBARCADO;
    }
    private static EtaOperacional.Ponto ponto(PontoColetaPrivadaDTO p){
        return new EtaOperacional.Ponto(p.latitude(),p.longitude());
    }
}
