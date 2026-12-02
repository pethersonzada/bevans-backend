package com.bevans.repository;

import com.bevans.model.OrdemRoteiro;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrdemRoteiroRepository extends JpaRepository<OrdemRoteiro, String> {
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("""
            delete from OrdemRoteiro o where o.escopo like concat(:prefixo, '%')
            and o.escopo <> :dia and o.escopo <> :preferida and o.escopo <> :automatica
            """)
    void limparRascunhos(String prefixo, String dia, String preferida, String automatica);
}
