package com.bevans.repository;
import com.bevans.model.CredencialInscricaoExcursao;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
public interface CredencialInscricaoExcursaoRepository extends JpaRepository<CredencialInscricaoExcursao,Long>{
    Optional<CredencialInscricaoExcursao> findByTokenHash(String hash);
    @org.springframework.data.jpa.repository.Query("select c.excursao.id from CredencialInscricaoExcursao c where c.tokenHash=:hash and c.expiraEm>:agora")
    Optional<Long> escopoVigente(@org.springframework.data.repository.query.Param("hash") String hash, @org.springframework.data.repository.query.Param("agora") java.time.Instant agora);
    long countByExcursaoId(Long id);
    long countByExcursaoIdAndExpiraEmAfter(Long id, java.time.Instant agora);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from CredencialInscricaoExcursao c where c.excursao.id=:id and c.expiraEm<=:agora and not exists (select i.id from InscricaoExcursao i where i.credencial.id=c.id)")
    int expurgarSemInscricao(@org.springframework.data.repository.query.Param("id") Long id,
            @org.springframework.data.repository.query.Param("agora") java.time.Instant agora);
}
