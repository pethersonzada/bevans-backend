package com.bevans.repository;
import com.bevans.model.RotaPublica;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.*;
import java.util.List;
import java.util.Optional;
public interface RotaPublicaRepository extends JpaRepository<RotaPublica,Long>, JpaSpecificationExecutor<RotaPublica> {
    @Override
    @EntityGraph(attributePaths={"turma","turma.motorista"})
    Page<RotaPublica> findAll(Specification<RotaPublica> filtro,Pageable pagina);
    @org.springframework.data.jpa.repository.Query(value="select turma_id from rotas_publicas where id=:id",nativeQuery=true)
    Optional<Long> turmaIdEscalar(@org.springframework.data.repository.query.Param("id") Long id);
    // Rotas operacionais exigem turma visível; a leitura escalar acima preserva o tombstone.
    @Override
    @org.springframework.data.jpa.repository.Query("select r from RotaPublica r join fetch r.turma t where r.id=:id and t.excluido=false")
    Optional<RotaPublica> findById(@org.springframework.data.repository.query.Param("id") Long id);
    Optional<RotaPublica> findByTurmaId(Long turmaId);
    List<RotaPublica> findByTurmaMotoristaId(Long motoristaId);

    interface DiaRota { Long getRotaId(); java.time.DayOfWeek getDia(); }
    @org.springframework.data.jpa.repository.Query("select r.id as rotaId, d as dia from RotaPublica r join r.dias d where r.id in :ids")
    List<DiaRota> diasDasRotas(@org.springframework.data.repository.query.Param("ids") List<Long> ids);
}
