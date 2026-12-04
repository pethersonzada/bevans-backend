package com.bevans.service;

import com.bevans.repository.*;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** O registro é feito sob o lock da turma, na mesma transação da presença. */
@Service
public class PresencaNotificacaoService {
    private final AlunoTurmaRepository vinculos;
    private final PresencaRepository presencas;
    private final ApplicationEventPublisher eventos;
    public PresencaNotificacaoService(AlunoTurmaRepository v,PresencaRepository p,ApplicationEventPublisher e){
        vinculos=v;presencas=p;eventos=e;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void alterada(Long turma,Long aluno,LocalDate dia,String anterior,String novo){
        boolean idaAntes=PresencasEsperadas.inclui(anterior,"IDA"),voltaAntes=PresencasEsperadas.inclui(anterior,"VOLTA");
        boolean ida=PresencasEsperadas.inclui(novo,"IDA"),volta=PresencasEsperadas.inclui(novo,"VOLTA");
        if(idaAntes==ida&&voltaAntes==volta)return;
        var v=vinculos.findByTurmaIdAndAlunoId(turma,aluno).orElse(null);
        if(v==null||!"APROVADO".equals(v.getStatus())||v.getTurma().isExcluido())return;
        var lista=presencas.findByDataAndTurmaId(dia,turma);
        long totalIda=lista.stream().filter(p->PresencasEsperadas.inclui(p.getStatus(),"IDA")).map(p->p.getUsuario().getId()).distinct().count();
        long totalVolta=lista.stream().filter(p->PresencasEsperadas.inclui(p.getStatus(),"VOLTA")).map(p->p.getUsuario().getId()).distinct().count();
        String nome=v.getAluno().getNome();
        if(nome==null||nome.isBlank())nome="Passageiro";
        nome=nome.replaceAll("[\\p{Cntrl}]"," ").trim();
        if(nome.length()>100)nome=nome.substring(0,100);
        String acao=ida&&volta?"confirmou ida e volta":ida?"confirmou ida":volta?"confirmou volta":"retirou a confirmação";
        String mensagem=nome+" "+acao+". Confirmados: ida "+totalIda+", volta "+totalVolta+".";
        eventos.publishEvent(new EventosDeViagem.Direto("PRESENCA_ALTERADA","PRESENCA_TURMA",v.getId(),
            v.getTurma().getMotorista().getId(),null,"PRESENCA:"+v.getId()+":"+UUID.randomUUID(),mensagem));
    }
}
