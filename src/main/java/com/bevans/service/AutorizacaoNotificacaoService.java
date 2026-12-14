package com.bevans.service;
import com.bevans.model.*;
import com.bevans.repository.*;
import org.springframework.stereotype.Service;
@Service
public class AutorizacaoNotificacaoService {
    @org.springframework.beans.factory.annotation.Autowired private AlteracaoViagemRepository alteracoes;
    @org.springframework.beans.factory.annotation.Autowired private AlertaEncerramentoService encerramento;
    private final AlunoTurmaRepository vinculos;private final EmbarqueRepository embarques;private final ExcursaoRepository excursoes;
    private final RotaPublicaRepository rotas;private final InscricaoExcursaoRepository inscricoes;
    public AutorizacaoNotificacaoService(AlunoTurmaRepository v,EmbarqueRepository e,ExcursaoRepository x,RotaPublicaRepository r,InscricaoExcursaoRepository i){vinculos=v;embarques=e;excursoes=x;rotas=r;inscricoes=i;}
    @org.springframework.beans.factory.annotation.Autowired private jakarta.persistence.EntityManager em;
    @org.springframework.beans.factory.annotation.Autowired private TurmaRepository turmas;
    @org.springframework.beans.factory.annotation.Autowired private OperacaoViagemRepository operacoes;

    /** Consumidores de eventos antigos não devem hidratar uma turma excluída.
     * O lock é o mesmo da exclusão; o chamador mantém a transação até consumir o evento.
     */
    public boolean operacaoDisponivel(Long id){
        var c=operacoes.contextoNotificacao(id).orElse(null);
        if(c==null)return false;
        if("EXCURSAO".equals(c.getTipo()))return true;
        if(!"VIAGEM".equals(c.getTipo())||c.getTurmaId()==null)return false;
        return turmas.lockById(c.getTurmaId()).filter(t->!t.isExcluido()&&t.getMotorista()!=null
            &&c.getMotoristaId().equals(t.getMotorista().getId())).isPresent();
    }
    private boolean existe(String sql,Long referencia,Long usuario){
        return ((Number)em.createNativeQuery(sql).setParameter("id",referencia)
            .setParameter("usuario",usuario).getSingleResult()).longValue()>0;
    }

    public boolean direto(String contexto,Long referencia,String tipo,Long usuario,Long inscricao){
        if(inscricao!=null)return "EXCURSAO".equals(contexto)&&inscricoes.findById(inscricao).filter(i->i.getExcursao().getId().equals(referencia)).map(i->"INSCRICAO_CANCELADA".equals(tipo)||"VIAGEM_CANCELADA".equals(tipo)?i.getEstado()==StatusInscricaoExcursao.CANCELADA:i.getEstado()==StatusInscricaoExcursao.CONFIRMADA).orElse(false);
        if(usuario==null)return false;
        return switch(contexto){
            case "PRESENCA_TURMA"->"PRESENCA_ALTERADA".equals(tipo)&&existe("""
                select count(*) from aluno_turma a join turmas t on t.id=a.turma_id
                where a.id=:id and a.excluido=false and t.excluido=false
                  and t.motorista_id=:usuario and a.status='APROVADO'
                """,referencia,usuario);
            case "ALTERACAO_VIAGEM"->alteracao(referencia,tipo,usuario);
            case "VIAGEM_ENCERRAMENTO"->"LEMBRETE_ENCERRAMENTO".equals(tipo)
                &&operacoes.findByTipoAndReferenciaIdSeguro(referencia).map(this::operacaoDisponivel).orElse(false)
                &&encerramento.valido(referencia,usuario);
            case "TURMA"->existe("""
                select count(*) from aluno_turma a join turmas t on t.id=a.turma_id
                where t.id=:id and t.excluido=false and a.excluido=false
                  and a.aluno_id=:usuario and a.status='APROVADO'
                """,referencia,usuario);
            // Aviso terminal, sem dados pessoais ou permissão de reabrir o recurso.
            case "TURMA_EXCLUIDA"->"TURMA_EXCLUIDA".equals(tipo)
                &&turmas.excluidaDoParticipante(referencia,usuario);
            case "ROTA_PUBLICA"->existe("""
                select count(*) from rotas_publicas r join turmas t on t.id=r.turma_id
                join aluno_turma a on a.turma_id=t.id
                where r.id=:id and t.excluido=false and a.excluido=false
                  and a.aluno_id=:usuario and a.status='APROVADO'
                """,referencia,usuario);
            case "SOLICITACAO_VAGA"->existe("""
                select count(*) from aluno_turma a join turmas t on t.id=a.turma_id
                where a.id=:id and a.excluido=false and t.excluido=false and
                """+("NOVA_SOLICITACAO".equals(tipo)?"t.motorista_id=:usuario and a.status='PENDENTE'":
                "a.aluno_id=:usuario and a.status="+("SOLICITACAO_APROVADA".equals(tipo)?"'APROVADO'":"'REJEITADO'")),referencia,usuario);
            case "EMBARQUE"->existe("""
                select count(*) from solicitacoes_embarque e join rotas_publicas r on r.id=e.rota_id
                join turmas t on t.id=r.turma_id where e.id=:id and t.excluido=false and
                """+("NOVA_SOLICITACAO".equals(tipo)?"t.motorista_id=:usuario and e.status='PENDENTE'":
                "e.aluno_id=:usuario and e.status="+("SOLICITACAO_APROVADA".equals(tipo)?"'APROVADO'":"'REJEITADO'")),referencia,usuario);
            case "EXCURSAO"->excursoes.findById(referencia).map(v->v.getOrganizador().getId().equals(usuario)).orElse(false);
            default->false;
        };
    }
    private boolean alteracao(Long id,String tipo,Long usuario){
        var contexto=em.createNativeQuery("select operacao_id from alteracoes_viagem where id=:id")
            .setParameter("id",id).getResultList();
        if(contexto.isEmpty()||!operacaoDisponivel(((Number)contexto.getFirst()).longValue()))return false;
        return alteracoes.findById(id).map(a->{
            var o=a.operacao;var t=o.viagem.getTurma();
            if(t.isExcluido()||!o.motorista.getId().equals(t.getMotorista().getId())||!vinculos.existsByTurmaIdAndAlunoIdAndStatus(t.getId(),a.aluno.getId(),"APROVADO"))return false;
            return switch(tipo){
                case "ALTERACAO_EMBARQUE_TARDIO","ALTERACAO_ENDERECO","ALTERACAO_CANCELAMENTO"->o.motorista.getId().equals(usuario)&&"EM_ANDAMENTO".equals(o.viagem.getStatus())&&"PENDENTE".equals(a.estado);
                case "ALTERACAO_APROVADA"->a.aluno.getId().equals(usuario)&&"APROVADA".equals(a.estado);
                case "ALTERACAO_RECUSADA"->a.aluno.getId().equals(usuario)&&"RECUSADA".equals(a.estado);
                default->false;
            };
        }).orElse(false);
    }
}
