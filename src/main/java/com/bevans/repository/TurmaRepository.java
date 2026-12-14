package com.bevans.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import com.bevans.model.Turma;
import java.util.List;
import java.util.Optional;

public interface TurmaRepository extends JpaRepository<Turma, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Turma t WHERE t.id = :id")
    Optional<Turma> findByIdForUpdate(@Param("id") Long id);

    List<Turma> findByMotoristaId(Long motoristaId);
    Optional<Turma> findByCodigoConvite(String codigoConvite);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Turma t where t.id = :id")
    Optional<Turma> lockById(@Param("id") Long id);

    // Consulta escalar do tombstone; não carrega nem autoriza a entidade excluída.
    @Query(value="select count(*) > 0 from turmas where id=:id and excluido=true and motorista_id=:usuario",nativeQuery=true)
    boolean excluidaDoMotorista(@Param("id") Long id,@Param("usuario") Long usuario);

    @Query(value="select count(*) > 0 from turmas t join aluno_turma a on a.turma_id=t.id where t.id=:id and t.excluido=true and a.aluno_id=:usuario and a.excluido=false and a.status='APROVADO'",nativeQuery=true)
    boolean excluidaDoParticipante(@Param("id") Long id,@Param("usuario") Long usuario);

    @Query("select t.capacidade from Turma t where t.id = :id")
    Integer capacidadeAtual(@Param("id") Long id);
}
