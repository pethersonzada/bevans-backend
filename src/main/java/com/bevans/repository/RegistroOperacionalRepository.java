package com.bevans.repository;
import com.bevans.model.*;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
public interface RegistroOperacionalRepository extends JpaRepository<RegistroOperacional,Long>{
    interface Resumo {
        Long getId();Long getAlunoId();Long getInscricaoId();EstadoOperacional getEstado();
        int getOrdem();double getLatitude();double getLongitude();StatusInscricaoExcursao getInscricaoEstado();
    }
    @org.springframework.data.jpa.repository.Query("select r.id as id,r.aluno.id as alunoId,i.id as inscricaoId,r.estado as estado,r.ordem as ordem,r.latitude as latitude,r.longitude as longitude,i.estado as inscricaoEstado from RegistroOperacional r left join r.inscricao i where r.operacao.id=:operacao and r.revogado=false order by r.ordem,r.id")
    List<Resumo> resumos(@org.springframework.data.repository.query.Param("operacao")Long operacao);
    @org.springframework.data.jpa.repository.Query("select count(r) from RegistroOperacional r where r.operacao.id=:operacao and r.revogado=false")
    long countByOperacaoId(@org.springframework.data.repository.query.Param("operacao") Long operacao);
    @org.springframework.data.jpa.repository.Query("select count(r) from RegistroOperacional r where r.operacao.id=:operacao and r.revogado=false and r.estado in :estados")
    long countByOperacaoIdAndEstadoIn(@org.springframework.data.repository.query.Param("operacao") Long operacao,@org.springframework.data.repository.query.Param("estados") Collection<EstadoOperacional> estados);
    @org.springframework.data.jpa.repository.Query("select r from RegistroOperacional r where r.operacao.id=:id and r.revogado=false order by r.ordem,r.id")
    List<RegistroOperacional> findByOperacaoIdOrderByOrdemAscIdAsc(@org.springframework.data.repository.query.Param("id") Long id);
    @org.springframework.data.jpa.repository.Query("select r from RegistroOperacional r where r.operacao.id=:id and r.aluno.id=:aluno and r.revogado=false")
    Optional<RegistroOperacional> findByOperacaoIdAndAlunoId(@org.springframework.data.repository.query.Param("id") Long id,@org.springframework.data.repository.query.Param("aluno") Long aluno);
    Optional<RegistroOperacional> findByOperacaoIdAndAlunoIdAndRevogadoTrue(Long id,Long aluno);
    Optional<RegistroOperacional> findByOperacaoIdAndInscricaoId(Long id,Long inscricao);
    List<RegistroOperacional> findByInscricaoIdOrderByIdAsc(Long inscricao);
    @org.springframework.data.jpa.repository.Query("select count(r) from RegistroOperacional r where r.operacao.id=:id and r.revogado=false and r.estado=:estado")
    long countByOperacaoIdAndEstado(@org.springframework.data.repository.query.Param("id") Long id,@org.springframework.data.repository.query.Param("estado") EstadoOperacional estado);
    /** Conta pontos de embarque distintos, sem devolver outros passageiros ao cliente. */
    @org.springframework.data.jpa.repository.Query("select count(distinct r.ordem) from RegistroOperacional r where r.operacao.id = :operacao and r.revogado=false and r.estado = :estado and r.ordem < :ordem")
    long contarParadasPendentesAntes(@org.springframework.data.repository.query.Param("operacao") Long operacao,
            @org.springframework.data.repository.query.Param("estado") EstadoOperacional estado,
            @org.springframework.data.repository.query.Param("ordem") int ordem);
}
