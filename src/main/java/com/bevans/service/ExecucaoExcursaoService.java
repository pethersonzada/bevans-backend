package com.bevans.service;
import com.bevans.model.*;
import com.bevans.repository.*;
import com.bevans.dto.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.persistence.*;
import java.time.Clock;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
@Service
public class ExecucaoExcursaoService {
    @org.springframework.beans.factory.annotation.Autowired(required=false) private ReservaAtualizacaoService reservasAtualizacao;
    private final ExecucaoExcursaoRepository execucoes;private final ExcursaoRepository excursoes;
    private final ExcursaoService administracao;private final RoteiroExcursaoService roteiros;private final EntityManager em;private final Clock clock;
    // Snapshot interno versionado, sem desserialização polimórfica nem datas nos pontos.
    private final ObjectMapper json=new ObjectMapper();
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.context.ApplicationEventPublisher publisher;
    public ExecucaoExcursaoService(ExecucaoExcursaoRepository x,ExcursaoRepository e,ExcursaoService a,RoteiroExcursaoService r,EntityManager em,Clock c){execucoes=x;excursoes=e;administracao=a;roteiros=r;this.em=em;clock=c;}
    private ResponseStatusException conflito(String texto){return new ResponseStatusException(HttpStatus.CONFLICT,texto);}
    private Excursao lock(Long id,String uid){
        administracao.consultar(id,uid);var e=excursoes.lockById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Excursão não encontrada."));
        em.refresh(e,LockModeType.PESSIMISTIC_WRITE);return e;
    }
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.beans.factory.ObjectProvider<ExecucaoExcursaoService> transacional;
    @org.springframework.beans.factory.annotation.Autowired private PlanejamentoLogistico planejamento;

    record Plano(List<PontoRoteiroExcursaoDTO> entrada, List<PontoRoteiroExcursaoDTO> ordem) {}

    public ExecucaoExcursaoDTO iniciar(Long id, String uid, String sentido, boolean otimizar) {
        Plano plano = null;
        if (otimizar && planejamento.usaMatriz()) {
            var excursao = administracao.consultar(id, uid);
            if (!"IDA".equals(sentido) && !"VOLTA".equals(sentido))
                throw new IllegalArgumentException("Informe IDA ou VOLTA.");
            var execucoesConhecidas = execucoes.findByExcursaoIdOrderByIdAsc(id);
            boolean elegivel = excursao.estado() == EstadoExcursao.PUBLICADA
                    && execucoesConhecidas.stream().noneMatch(x -> sentido.equals(x.getSentido())
                            || x.getEstado() == EstadoExecucaoExcursao.EM_ANDAMENTO)
                    && ("IDA".equals(sentido) || execucoesConhecidas.stream().anyMatch(
                            x -> "IDA".equals(x.getSentido()) && x.getEstado() == EstadoExecucaoExcursao.FINALIZADA));
            if (elegivel) {
                var entrada = roteiros.paraInicio(id, uid, sentido, false);
                if (entrada.isEmpty() || !"ORIGEM".equals(entrada.getFirst().tipo()))
                    throw new IllegalArgumentException("Configure origem operacional antes de otimizar.");
                plano = new Plano(entrada, roteiros.ordenar(entrada, true));
            }
        }
        return transacional.getObject().iniciarComPlano(id, uid, sentido, otimizar, plano);
    }

    @Transactional
    public ExecucaoExcursaoDTO iniciarComPlano(Long id, String uid, String sentido, boolean otimizar, Plano plano) {
        var e=lock(id,uid);
        if(reservasAtualizacao!=null)reservasAtualizacao.conferirInicio(e.getOrganizador().getId());
        if(!"IDA".equals(sentido)&&!"VOLTA".equals(sentido))throw new IllegalArgumentException("Informe IDA ou VOLTA.");
        var existente=execucoes.findByExcursaoIdAndSentido(id,sentido).orElse(null);
        if(existente!=null){em.refresh(existente);if(existente.getEstado()==EstadoExecucaoExcursao.EM_ANDAMENTO)return dto(existente);throw new com.bevans.exception.ConflitoOperacionalException("EXECUCAO_EXISTENTE","Este sentido já foi executado ou cancelado.");}
        if(e.getEstado()!=EstadoExcursao.PUBLICADA)throw new com.bevans.exception.ConflitoOperacionalException("ESTADO_INVALIDO","Excursão não está disponível para iniciar.");
        if(execucoes.findByExcursaoIdOrderByIdAsc(id).stream().anyMatch(x->x.getEstado()==EstadoExecucaoExcursao.EM_ANDAMENTO))throw new com.bevans.exception.ConflitoOperacionalException("EXECUCAO_ATIVA","Outra execução está em andamento.");
        if("VOLTA".equals(sentido)&&execucoes.findByExcursaoIdAndSentido(id,"IDA").filter(x->x.getEstado()==EstadoExecucaoExcursao.FINALIZADA).isEmpty())throw new com.bevans.exception.ConflitoOperacionalException("IDA_NAO_FINALIZADA","Finalize a ida antes de iniciar a volta.");
        // Horários são previstos, sem prazo máximo de atraso. A partida tardia é
        // permitida enquanto PUBLICADA, respeitando unicidade e IDA antes da VOLTA.
        var pontos = roteiros.paraInicio(id, uid, sentido, otimizar && plano == null);
        if (plano != null) {
            if (!plano.entrada().equals(pontos)) throw conflito("Os pontos da excursão mudaram. Revise o roteiro.");
            pontos = plano.ordem();
        }
        String snapshot;
        try{snapshot=json.writeValueAsString(pontos);}catch(Exception ex){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível registrar o roteiro.");}
        var x=new ExecucaoExcursao();x.criar(e,sentido,snapshot,clock.instant());execucoes.saveAndFlush(x);
        if(publisher!=null)publisher.publishEvent(new EventosDeViagem.Excursao("INICIADA",x.getId()));return dto(x);
    }
    @Transactional public ExecucaoExcursaoDTO finalizar(Long id,Long execucaoId,String uid){
        var e=lock(id,uid);var x=execucoes.findById(execucaoId).filter(v->v.getExcursao().getId().equals(id)).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Execução não encontrada."));em.refresh(x);
        if(x.getEstado()==EstadoExecucaoExcursao.FINALIZADA)return dto(x);
        if(x.getEstado()!=EstadoExecucaoExcursao.EM_ANDAMENTO||e.getEstado()==EstadoExcursao.CANCELADA)throw conflito("Execução cancelada.");
        if(publisher!=null)publisher.publishEvent(new EventosDeViagem.Excursao("VALIDAR_FIM",x.getId()));x.finalizar(clock.instant());
        if("VOLTA".equals(x.getSentido())||e.getRetornoEm()==null){e.setEstado(EstadoExcursao.CONCLUIDA);excursoes.save(e);}
        execucoes.saveAndFlush(x);if(publisher!=null)publisher.publishEvent(new EventosDeViagem.Excursao("FINALIZADA",x.getId()));return dto(x);
    }
    @Transactional(readOnly=true) public List<ExecucaoExcursaoDTO> listar(Long id,String uid){administracao.consultar(id,uid);return execucoes.findByExcursaoIdOrderByIdAsc(id).stream().map(this::dto).toList();}
    private ExecucaoExcursaoDTO dto(ExecucaoExcursao x){
        try{
            if(x.getSnapshotVersao()!=1)throw new IllegalStateException("Versão de snapshot não suportada");
            List<PontoRoteiroExcursaoDTO> pontos=json.readValue(x.getRoteiroJson(),new TypeReference<List<PontoRoteiroExcursaoDTO>>(){});
            return new ExecucaoExcursaoDTO(x.getId(),x.getExcursao().getId(),x.getSentido(),x.getEstado(),x.getIniciadaEm(),x.getFinalizadaEm(),x.getVersao(),List.copyOf(pontos));
        }catch(Exception ex){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Roteiro da execução indisponível.");}
    }
}
