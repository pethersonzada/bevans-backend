package com.bevans.repository;
import com.bevans.model.ConviteExcursao;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ConviteExcursaoRepository extends JpaRepository<ConviteExcursao,Long> {
    Optional<ConviteExcursao> findByTokenHash(String hash);
    @org.springframework.data.jpa.repository.Query("select c.excursao.id from ConviteExcursao c where c.tokenHash=:hash and c.expiraEm>:agora and c.revogadoEm is null")
    Optional<Long> escopoVigente(@org.springframework.data.repository.query.Param("hash") String hash, @org.springframework.data.repository.query.Param("agora") java.time.Instant agora);
    List<ConviteExcursao> findByExcursaoIdOrderByIdDesc(Long id);
}
