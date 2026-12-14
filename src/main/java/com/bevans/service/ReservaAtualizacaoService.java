package com.bevans.service;

import java.time.Instant;
import java.util.UUID;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Locks are transaction-scoped, per authenticated account, never per fleet. PostgreSQL clock is authoritative. */
@Service
@ConditionalOnProperty(name="app.update-maintenance.enabled",havingValue="true")
public class ReservaAtualizacaoService {
    private final JdbcTemplate db;
    public ReservaAtualizacaoService(JdbcTemplate db){this.db=db;}
    public record Reserva(UUID id,Instant expiresAt,Instant serverNow,String phase){}
    public record Escrita(long usuario,UUID pedido){}
    private ResponseStatusException conflito(){return new ResponseStatusException(HttpStatus.CONFLICT,"Operação ou atualização em andamento. Tente novamente depois.");}
    private ResponseStatusException indisponivel(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Reserva indisponível.");}
    private long usuario(String uid){
        if(uid==null||uid.isBlank())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Autenticação obrigatória.");
        var ids=db.queryForList("select id from usuarios where firebase_uid=?",Long.class,uid);
        if(ids.size()!=1)throw indisponivel();
        return ids.getFirst();
    }
    // Use a namespace independent of existing locks. Try-lock avoids holding a request or a pool slot indefinitely.
    private void lock(long id){
        if(!Boolean.TRUE.equals(db.queryForObject("select pg_try_advisory_xact_lock(hashtextextended('bevans:update:' || cast(? as text), 0))",Boolean.class,id)))throw conflito();
    }
    private void limpar(long id){
        db.update("delete from reservas_atualizacao where usuario_id=? and expira_em<=clock_timestamp()",id);
        db.update("delete from escritas_atualizacao where usuario_id=? and expira_em<=clock_timestamp()",id);
    }
    private boolean ativa(long id){
        return Boolean.TRUE.equals(db.queryForObject("""
            select exists(
              select 1 from viagem v join turmas t on t.id=v.turma_id
              where v.status='EM_ANDAMENTO' and not v.excluido and (
                t.motorista_id=? or exists(select 1 from aluno_turma a where a.turma_id=t.id and a.aluno_id=? and a.status='APROVADO' and not a.excluido)
                or exists(select 1 from operacoes_viagem o join registros_operacionais r on r.operacao_id=o.id where o.viagem_id=v.id and r.aluno_id=?)
                or exists(select 1 from solicitacoes_embarque s where s.rota_id=v.rota_publica_id and s.aluno_id=? and s.status='APROVADO')
              )
            ) or exists(
              select 1 from execucoes_excursao x join excursoes e on e.id=x.excursao_id
              where x.estado='EM_ANDAMENTO' and (e.organizador_id=? or exists(
                select 1 from inscricoes_excursao i where i.excursao_id=e.id and i.passageiro_id=? and i.estado='CONFIRMADA'
              ) or exists(select 1 from operacoes_viagem o join registros_operacionais r on r.operacao_id=o.id join inscricoes_excursao i on i.id=r.inscricao_id where o.execucao_excursao_id=x.id and i.passageiro_id=?))
            )
            """,Boolean.class,id,id,id,id,id,id,id));
    }
    private List<Reserva> ler(long usuario){
        return db.query("select pedido,expira_em,clock_timestamp() as agora,fase from reservas_atualizacao where usuario_id=? and expira_em>clock_timestamp()",
            (rs,n)->new Reserva(rs.getObject("pedido",UUID.class),rs.getTimestamp("expira_em").toInstant(),rs.getTimestamp("agora").toInstant(),rs.getString("fase")),usuario);
    }
    private boolean escritas(long id){
        return Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from escritas_atualizacao where usuario_id=? and expira_em>clock_timestamp())",Boolean.class,id));
    }
    private Reserva propria(long id,UUID pedido){
        return ler(id).stream().filter(r->r.id().equals(pedido)).findFirst().orElseThrow(this::indisponivel);
    }
    @Transactional
    public Reserva reservar(String uid,UUID pedido){
        if(pedido==null)throw new IllegalArgumentException("Pedido obrigatório.");
        long id=usuario(uid);lock(id);limpar(id);
        var atual=ler(id);
        if(!atual.isEmpty()){
            if(!atual.getFirst().id().equals(pedido))throw conflito();
            var mesma=propria(id,pedido);
            if(ativa(id))throw conflito();
            return mesma; // retry idempotente; não estende a validade
        }
        if(ativa(id)||escritas(id))throw conflito();
        db.update("insert into reservas_atualizacao(usuario_id,pedido,expira_em,fase) values(?,?,clock_timestamp()+interval '15 minutes','PREPARACAO')",id,pedido);
        return propria(id,pedido);
    }
    @Transactional
    public Reserva consultar(String uid,UUID pedido){
        long id=usuario(uid);lock(id);limpar(id);var r=propria(id,pedido);if(ativa(id)||escritas(id))throw conflito();return r;
    }
    @Transactional
    public Reserva confirmar(String uid,UUID pedido){
        long id=usuario(uid);lock(id);limpar(id);
        var reserva=propria(id,pedido);
        if(ativa(id)||escritas(id)||reserva.expiresAt().isBefore(reserva.serverNow().plusSeconds(120)))throw conflito();
        db.update("update reservas_atualizacao set fase='CONFIRMACAO' where usuario_id=? and pedido=?",id,pedido);
        return propria(id,pedido);
    }
    @Transactional
    public void cancelar(String uid,UUID pedido){
        long id=usuario(uid);lock(id);
        db.update("delete from reservas_atualizacao where usuario_id=? and pedido=?",id,pedido);
    }
    /** Admission of a mutating HTTP request. A crashed request's marker expires; final starts are also fenced in their own transaction. */
    @Transactional
    public Escrita entrarEscrita(String uid){
        var ids=db.queryForList("select id from usuarios where firebase_uid=?",Long.class,uid);
        // Unregistered identities still need the existing registration flow.
        if(ids.isEmpty())return null;
        if(ids.size()!=1)throw conflito();
        long id=ids.getFirst();lock(id);limpar(id);
        if(!ler(id).isEmpty())throw conflito();
        UUID pedido=UUID.randomUUID();
        db.update("insert into escritas_atualizacao(usuario_id,pedido,expira_em) values(?,?,clock_timestamp()+interval '15 minutes')",id,pedido);
        return new Escrita(id,pedido);
    }
    @Transactional
    public void sairEscrita(Escrita e){
        if(e!=null)db.update("delete from escritas_atualizacao where usuario_id=? and pedido=?",e.usuario(),e.pedido());
    }
    /** Called inside the existing start transaction, before saving the operation. Even delayed work cannot bypass a new lease. */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void conferirInicio(long usuario){
        lock(usuario);limpar(usuario);
        if(!ler(usuario).isEmpty())throw conflito();
    }
}
