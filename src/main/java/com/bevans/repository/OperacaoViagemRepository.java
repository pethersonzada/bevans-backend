package com.bevans.repository;
import com.bevans.model.*;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
public interface OperacaoViagemRepository extends JpaRepository<OperacaoViagem,Long>{
    Optional<OperacaoViagem> findByTipoAndReferenciaId(TipoOperacao tipo,Long id);

    // Identifica o agregado sem materializar a associação filtrada pelo Hibernate.
    interface ContextoNotificacao {
        String getTipo();
        Long getTurmaId();
        Long getMotoristaId();
    }
    @org.springframework.data.jpa.repository.Query(value="""
        select o.tipo as "tipo", v.turma_id as "turmaId", o.motorista_id as "motoristaId"
        from operacoes_viagem o left join viagem v on v.id=o.viagem_id and v.excluido=false
        where o.id=:id
        """,nativeQuery=true)
    Optional<ContextoNotificacao> contextoNotificacao(@org.springframework.data.repository.query.Param("id") Long id);

    @org.springframework.data.jpa.repository.Query("select o.id from OperacaoViagem o where o.tipo=com.bevans.model.TipoOperacao.VIAGEM and o.referenciaId=:id")
    Optional<Long> findByTipoAndReferenciaIdSeguro(@org.springframework.data.repository.query.Param("id") Long id);
}
