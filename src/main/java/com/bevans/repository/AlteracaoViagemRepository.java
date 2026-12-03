package com.bevans.repository;
import com.bevans.model.AlteracaoViagem;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
public interface AlteracaoViagemRepository extends JpaRepository<AlteracaoViagem,Long> {
    List<AlteracaoViagem> findByOperacaoIdAndEstadoOrderByIdAsc(Long operacao,String estado);
    Optional<AlteracaoViagem> findFirstByOperacaoIdAndAlunoIdOrderByIdDesc(Long operacao,Long aluno);
    long countByOperacaoIdAndAlunoId(Long operacao,Long aluno);
    long countByOperacaoIdAndEstado(Long operacao,String estado);
}
