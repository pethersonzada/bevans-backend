package com.bevans.service;

import com.bevans.dto.NotificacaoDTO;
import com.bevans.model.*;
import com.bevans.repository.*;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** O evento fica na mesma transação do embarque; a distribuição ocorre em outra transação. */
@Service
public class NotificacaoService {
    private final NotificacaoRepository notificacoes;
    private final OutboxNotificacaoRepository outbox;
    private final OperacaoViagemRepository operacoes;
    private final RegistroOperacionalRepository registros;
    private final UsuarioRepository usuarios;
    private final AlunoTurmaRepository vinculos;
    private final EntityManager em;
    private final Clock clock;
    private final DispositivoNotificacaoRepository dispositivos;
    private final PreferenciaNotificacaoRepository preferencias;
    private final EntregaPushRepository entregas;
    private final ContextoProximidadeService proximidade;
    private final AutorizacaoNotificacaoService autorizacao;
    public NotificacaoService(NotificacaoRepository n,OutboxNotificacaoRepository o,OperacaoViagemRepository op,
            RegistroOperacionalRepository r,UsuarioRepository u,AlunoTurmaRepository v,EntityManager em,Clock clock,
            DispositivoNotificacaoRepository dispositivos,PreferenciaNotificacaoRepository preferencias,EntregaPushRepository entregas,ContextoProximidadeService proximidade,AutorizacaoNotificacaoService autorizacao){
        notificacoes=n;outbox=o;operacoes=op;registros=r;usuarios=u;vinculos=v;this.em=em;this.clock=clock;
        this.dispositivos=dispositivos;this.preferencias=preferencias;this.entregas=entregas;
        this.proximidade=proximidade;
        this.autorizacao=autorizacao;
    }
    @EventListener @Transactional
    public void registrar(EventosDeViagem.Operacao evento){
        if(outbox.existsByChave(evento.chave()))return;
        OutboxNotificacao o=new OutboxNotificacao();o.chave=evento.chave();o.tipo=evento.tipo();
        o.operacaoId=evento.operacaoId();o.registroId=evento.registroId();
        if(o.registroId!=null&&!ContextoProximidadeService.TIPOS.contains(evento.tipo()))o.origem=registros.findById(o.registroId).orElseThrow().origem;
        o.criadaEm=clock.instant();o.proximaTentativa=o.criadaEm;outbox.save(o);
        resumo(evento);
    }
    private void resumo(EventosDeViagem.Operacao evento){
        String tipo=null;
        if("VIAGEM_INICIADA".equals(evento.tipo())&&registros.countByOperacaoIdAndEstado(evento.operacaoId(),EstadoOperacional.AGUARDANDO)>0)tipo="PASSAGEIROS_AGUARDANDO";
        if("EMBARQUE_CONFIRMADO".equals(evento.tipo())){
            long total=registros.countByOperacaoId(evento.operacaoId());
            if(total>0&&total==registros.countByOperacaoIdAndEstadoIn(evento.operacaoId(),Set.of(EstadoOperacional.EMBARCADO,EstadoOperacional.DESEMBARCADO)))tipo="TODOS_EMBARCARAM";
        }
        if(tipo==null)return;String chave="RESUMO:"+evento.operacaoId()+":"+tipo;if(outbox.existsByChave(chave))return;
        var o=new OutboxNotificacao();o.chave=chave;o.tipo=tipo;o.operacaoId=evento.operacaoId();o.usuarioId=operacoes.findById(o.operacaoId).orElseThrow().motorista.getId();o.criadaEm=clock.instant();o.proximaTentativa=o.criadaEm;outbox.save(o);
    }
    @EventListener @Transactional public void registrar(EventosDeViagem.Direto evento){
        if(outbox.existsByChave(evento.chave()))return;
        if((evento.usuarioId()==null)==(evento.inscricaoId()==null))throw new IllegalArgumentException("Destinatário único obrigatório");
        var o=new OutboxNotificacao();o.chave=evento.chave();o.tipo=evento.tipo();o.contextoTipo=evento.contextoTipo();o.contextoId=evento.contextoId();
        o.mensagem=evento.mensagem();o.usuarioId=evento.usuarioId();o.inscricaoId=evento.inscricaoId();o.criadaEm=clock.instant();o.proximaTentativa=o.criadaEm;outbox.save(o);
    }
    /** Bloqueio pessimista e distribuição atômica: falha reverte tanto inbox quanto consumo. */
    @Transactional
    public void distribuir(Long eventoId){
        Instant agora=clock.instant();
        OutboxNotificacao evento=outbox.lockById(eventoId).orElseThrow();em.refresh(evento);
        if(!"PROCESSANDO".equals(evento.estado))return;
        if(evento.operacaoId==null){
            if(!autorizacao.direto(evento.contextoTipo,evento.contextoId,evento.tipo,evento.usuarioId,evento.inscricaoId)){evento.estado="DESCARTADA";return;}
            salvar(evento,null,evento.usuarioId,evento.inscricaoId,agora);evento.estado="PROCESSADA";return;
        }
        if(!autorizacao.operacaoDisponivel(evento.operacaoId)){evento.estado="DESCARTADA";return;}
        if(ContextoProximidadeService.TIPOS.contains(evento.tipo)&&!proximidade.valido(evento.operacaoId,evento.registroId,evento.tipo,evento.criadaEm)){evento.estado="DESCARTADA";return;}
        OperacaoViagem op=operacoes.findById(evento.operacaoId).orElseThrow();
        if(op.viagem!=null&&(op.viagem.getTurma().isExcluido()||!Objects.equals(op.motorista.getId(),op.viagem.getTurma().getMotorista().getId()))){evento.estado="DESCARTADA";return;}
        if(evento.usuarioId!=null){salvar(evento,op,evento.usuarioId,null,agora);evento.estado="PROCESSADA";return;}
        var participantes=registros.resumos(op.id);
        Set<Long> aprovados=op.viagem==null?Set.of():new HashSet<>(vinculos.idsAprovados(op.viagem.getTurma().getId()));
        if(evento.registroId!=null){
            var registro=participantes.stream().filter(r->r.getId().equals(evento.registroId)).findFirst().orElseThrow();
            destinatario(evento,registro,aprovados,agora,op);
            if(!ContextoProximidadeService.TIPOS.contains(evento.tipo)&&!"MOTORISTA".equals(evento.origem))salvar(evento,op,op.motorista.getId(),null,agora);
        }else{
            for(var registro:participantes)destinatario(evento,registro,aprovados,agora,op);
            salvar(evento,op,op.motorista.getId(),null,agora);
        }
        evento.estado="PROCESSADA";
    }
    private void destinatario(OutboxNotificacao e,RegistroOperacionalRepository.Resumo r,Set<Long> aprovados,Instant agora,OperacaoViagem op){
        if(r.getAlunoId()!=null){
            if(!aprovados.contains(r.getAlunoId()))return;
            salvar(e,op,r.getAlunoId(),null,agora);
        }else if(r.getInscricaoId()!=null&&(r.getInscricaoEstado()==StatusInscricaoExcursao.CONFIRMADA||"VIAGEM_CANCELADA".equals(e.tipo))){
            salvar(e,op,null,r.getInscricaoId(),agora);
        }
    }
    private void salvar(OutboxNotificacao e,OperacaoViagem op,Long usuario,Long inscricao,Instant agora){
        String chave=e.chave+(usuario!=null?":U:"+usuario:":I:"+inscricao);
        if(notificacoes.existsByChave(chave))return;
        Notificacao n=new Notificacao();n.chave=chave;n.tipo=e.tipo;n.usuarioId=usuario;n.inscricaoId=inscricao;
        n.operacaoId=op==null?null:op.id;n.registroId=e.registroId;n.contextoTipo=op==null?e.contextoTipo:op.tipo==TipoOperacao.EXCURSAO?"EXECUCAO_EXCURSAO":op.tipo.name();n.contextoId=op==null?e.contextoId:op.referenciaId;
        n.titulo="Atualização da viagem";n.mensagem=e.mensagem!=null?e.mensagem:"VIAGEM_INICIADA".equals(e.tipo)&&op!=null&&op.viagem!=null?"A viagem de "+("IDA".equals(op.sentido)?"ida":"volta")+" foi iniciada.":mensagem(e.tipo);n.criadaEm=e.criadaEm;notificacoes.save(n);
        if(usuario!=null&&preferencias.findById(usuario).map(p->p.pushOperacional).orElse(true)){
            for(var dispositivo:dispositivos.findByUsuarioIdAndAtivoTrue(usuario)){
                var entrega=new EntregaPush();entrega.notificacao=n;entrega.dispositivo=dispositivo;entrega.proximaTentativa=agora;entregas.save(entrega);
            }
        }
    }
    private String mensagem(String tipo){return switch(tipo){
        case "ALTERACAO_EMBARQUE_TARDIO"->"Um passageiro solicitou embarque tardio. Consulte os pedidos da viagem.";
        case "ALTERACAO_ENDERECO"->"Um passageiro solicitou mudança de endereço. Consulte os pedidos da viagem.";
        case "ALTERACAO_CANCELAMENTO"->"Um passageiro solicitou cancelamento de última hora. Consulte os pedidos da viagem.";
        case "ALTERACAO_APROVADA"->"Sua solicitação de alteração da viagem foi aprovada.";
        case "ALTERACAO_RECUSADA"->"Sua solicitação de alteração da viagem foi recusada.";
        case "LEMBRETE_ENCERRAMENTO"->"A van está parada próxima ao destino há mais de 15 minutos. Confira se pode encerrar a viagem.";
        case "VIAGEM_INICIADA"->"A viagem foi iniciada.";
        case "VIAGEM_FINALIZADA"->"A viagem foi finalizada.";
        case "VIAGEM_CANCELADA"->"A viagem foi cancelada.";
        case "TURMA_EXCLUIDA"->"A turma foi encerrada. Os compromissos futuros foram cancelados.";
        case "EMBARQUE_CONFIRMADO"->"O embarque foi confirmado.";
        case "DESEMBARQUE_CONFIRMADO"->"O desembarque foi confirmado.";
        case "NAO_EMBARCOU"->"Foi registrada uma ausência de embarque.";
        case "SOLICITACAO_APROVADA"->"Sua solicitação foi aprovada.";
        case "SOLICITACAO_RECUSADA"->"Sua solicitação foi recusada.";
        case "NOVA_INSCRICAO"->"Uma nova inscrição aguarda análise.";
        case "INSCRICAO_CONFIRMADA"->"Sua inscrição foi confirmada.";
        case "INSCRICAO_CANCELADA"->"Uma inscrição foi cancelada.";
        case "NOVA_SOLICITACAO"->"Uma nova solicitação aguarda análise.";
        case "HORARIO_ALTERADO"->"O horário foi alterado. Consulte os detalhes atualizados.";
        case "TRAJETO_ALTERADO"->"O trajeto foi alterado. Consulte os detalhes atualizados.";
        case "PASSAGEIROS_AGUARDANDO"->"Existem passageiros aguardando embarque.";
        case "TODOS_EMBARCARAM"->"Todos os passageiros esperados tiveram embarque confirmado.";
        case "VAN_APROXIMANDO"->"A van se aproxima do seu ponto. Confira a previsão atualizada no radar.";
        case "VOCE_E_PROXIMO"->"Seu ponto está na próxima ordem de embarque.";
        case "VAN_CHEGOU"->"Uma posição recente da van foi registrada junto ao seu ponto. Confirme o embarque ao entrar.";
        default->"O estado operacional foi atualizado. Consulte os detalhes autorizados no aplicativo.";
    };}
    private Long usuario(String uid){return usuarios.findByFirebaseUid(uid).orElseThrow(()->new ResponseStatusException(HttpStatus.FORBIDDEN)).getId();}
    @Transactional(readOnly=true)
    public Page<NotificacaoDTO> listar(String uid,int pagina,int tamanho){
        if(pagina<0||tamanho<1||tamanho>50)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Paginação inválida");
        return notificacoes.findByUsuarioIdAndOcultadaEmIsNull(usuario(uid),PageRequest.of(pagina,tamanho,Sort.by(Sort.Direction.DESC,"id"))).map(this::dto);
    }
    /** Localiza no histórico visível ordenado por ID, sem transferir páginas intermediárias.
     * A leitura usa um snapshot único para a posição e o aviso, inclusive após limpeza concorrente. */
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public NotificacaoDTO.Localizacao localizar(String uid,Long id){
        if(id==null||id<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Identificador inválido.");
        Long usuarioId=usuario(uid);
        var aviso=notificacoes.findByIdAndUsuarioIdAndOcultadaEmIsNull(id,usuarioId)
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        long anteriores=notificacoes.countByUsuarioIdAndOcultadaEmIsNullAndIdGreaterThan(usuarioId,id);
        return new NotificacaoDTO.Localizacao(dto(aviso),Math.toIntExact(anteriores/20));
    }
    @Transactional(readOnly=true) public long naoLidas(String uid){return notificacoes.countByUsuarioIdAndLidaEmIsNullAndOcultadaEmIsNull(usuario(uid));}
    @Transactional public void ler(String uid,Long id){var n=notificacoes.findByIdAndUsuarioIdAndOcultadaEmIsNull(id,usuario(uid)).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));if(n.lidaEm==null)n.lidaEm=clock.instant();}
    @Transactional public void lerTodas(String uid){notificacoes.lerTodas(usuario(uid),clock.instant());}
    @Transactional public void limpar(String uid){notificacoes.ocultarTodas(usuario(uid),clock.instant());}
    private NotificacaoDTO dto(Notificacao n){return new NotificacaoDTO(n.id,n.tipo,n.contextoTipo,n.contextoId,n.titulo,n.mensagem,n.criadaEm,n.lidaEm);}
}
