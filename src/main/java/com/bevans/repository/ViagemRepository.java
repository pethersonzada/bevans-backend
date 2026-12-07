package com.bevans.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.bevans.model.Viagem;

public interface ViagemRepository extends JpaRepository<Viagem, Long> {
    
    Optional<Viagem> findFirstByTurmaIdAndStatus(Long turmaId, String status);
    Optional<Viagem> findFirstByTurmaIdOrderByIdDesc(Long turmaId);
    
    boolean existsByTurmaIdAndStatus(Long turmaId, String status);
    boolean existsByTurmaMotoristaIdAndStatus(Long motoristaId, String status);
    
    // Projeção escalar: não carrega Turma sob SQLRestriction nem expõe dados de terceiros.
    interface HistoricoConcluido {
        Long getViagemId();
        String getSentido();
        java.time.LocalDateTime getDataCriacao();
        String getModalidade();
        String getStatus();
        String getEstadoPassageiro();
    }
    @Query(value="""
        select v.id as "viagemId", v.sentido as "sentido", v.data_criacao as "dataCriacao",
               v.modalidade as "modalidade", v.status as "status", r.estado as "estadoPassageiro"
        from viagem v
        join turmas t on t.id=v.turma_id
        join usuarios u on u.firebase_uid=:uid
        left join operacoes_viagem o on o.viagem_id=v.id and o.tipo='VIAGEM'
        left join registros_operacionais r on r.operacao_id=o.id and r.aluno_id=u.id and r.revogado=false
        where t.id=:turma and v.excluido=false and v.status='FINALIZADA' and v.id<:antes
          and ((u.tipo='MOTORISTA' and t.motorista_id=u.id and (o.id is null or o.motorista_id=u.id))
               or (u.tipo='PASSAGEIRO' and r.id is not null))
        order by v.id desc limit 50
        """,nativeQuery=true)
    java.util.List<HistoricoConcluido> historicoConcluido(@Param("turma") Long turma,
            @Param("uid") String uid,@Param("antes") Long antes);
}
