package com.bevans.repository;
import com.bevans.model.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.*;
public interface EmbarqueRepository extends JpaRepository<SolicitacaoEmbarque,Long> {
    @Query("select e from SolicitacaoEmbarque e where e.rota.id=:rota and e.aluno.id=:aluno and e.dataOperacao=:data and e.sentido=:sentido and e.status in :status order by e.id")
    List<SolicitacaoEmbarque> abertos(@Param("rota") Long rota,@Param("aluno") Long aluno,@Param("data") LocalDate data,
            @Param("sentido") String sentido,@Param("status") Collection<StatusEmbarque> status);
    @Query(value="select rota_id from solicitacoes_embarque where id=:id",nativeQuery=true)
    Optional<Long> rotaIdEscalar(@Param("id") Long id);

    // Leitura do pedido próprio, inclusive cancelado, sem hidratar a turma excluída.
    @Query("""
        select new com.bevans.dto.EmbarqueDTO(e.id,e.rota.id,e.aluno.id,e.dataOperacao,e.sentido,
            p.id,e.nomePonto,e.latitude,e.longitude,e.observacao,e.status,e.criadoEm,e.analisadoEm)
        from SolicitacaoEmbarque e left join e.parada p
        where e.aluno.id=:aluno order by e.id desc
        """)
    List<com.bevans.dto.EmbarqueDTO> meusPedidos(@Param("aluno") Long alunoId);
    List<SolicitacaoEmbarque> findByAlunoIdOrderByIdDesc(Long alunoId);
    List<SolicitacaoEmbarque> findByRotaIdAndDataOperacaoAndSentidoOrderByIdAsc(Long rotaId,LocalDate data,String sentido);
    List<SolicitacaoEmbarque> findByRotaIdAndStatusAndDataOperacaoGreaterThanEqual(Long rotaId,StatusEmbarque status,LocalDate data);
}
