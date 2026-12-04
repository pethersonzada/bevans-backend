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
    public boolean direto(String contexto,Long referencia,String tipo,Long usuario,Long inscricao){
        if(inscricao!=null)return "EXCURSAO".equals(contexto)&&inscricoes.findById(inscricao).filter(i->i.getExcursao().getId().equals(referencia)).map(i->"INSCRICAO_CANCELADA".equals(tipo)||"VIAGEM_CANCELADA".equals(tipo)?i.getEstado()==StatusInscricaoExcursao.CANCELADA:i.getEstado()==StatusInscricaoExcursao.CONFIRMADA).orElse(false);
        if(usuario==null)return false;
        return switch(contexto){
            case "PRESENCA_TURMA"->"PRESENCA_ALTERADA".equals(tipo)&&vinculos.findById(referencia).map(v->!v.getTurma().isExcluido()&&v.getTurma().getMotorista().getId().equals(usuario)&&"APROVADO".equals(v.getStatus())).orElse(false);
            case "ALTERACAO_VIAGEM"->alteracao(referencia,tipo,usuario);
            case "VIAGEM_ENCERRAMENTO"->"LEMBRETE_ENCERRAMENTO".equals(tipo)&&encerramento.valido(referencia,usuario);
            case "TURMA"->vinculos.existsByTurmaIdAndAlunoIdAndStatus(referencia,usuario,"APROVADO");
            case "ROTA_PUBLICA"->rotas.findById(referencia).map(r->vinculos.existsByTurmaIdAndAlunoIdAndStatus(r.getTurma().getId(),usuario,"APROVADO")).orElse(false);
            case "SOLICITACAO_VAGA"->vinculos.findById(referencia).map(v->"NOVA_SOLICITACAO".equals(tipo)?v.getTurma().getMotorista().getId().equals(usuario)&&"PENDENTE".equals(v.getStatus()):v.getAluno().getId().equals(usuario)&&("SOLICITACAO_APROVADA".equals(tipo)?"APROVADO":"REJEITADO").equals(v.getStatus())).orElse(false);
            case "EMBARQUE"->embarques.findById(referencia).map(v->"NOVA_SOLICITACAO".equals(tipo)?v.getRota().getTurma().getMotorista().getId().equals(usuario)&&v.getStatus()==StatusEmbarque.PENDENTE:v.getAluno().getId().equals(usuario)&&("SOLICITACAO_APROVADA".equals(tipo)?StatusEmbarque.APROVADO:StatusEmbarque.REJEITADO)==v.getStatus()).orElse(false);
            case "EXCURSAO"->excursoes.findById(referencia).map(v->v.getOrganizador().getId().equals(usuario)).orElse(false);
            default->false;
        };
    }
    private boolean alteracao(Long id,String tipo,Long usuario){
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
