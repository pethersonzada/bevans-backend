package com.bevans.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "ordens_roteiro")
public class OrdemRoteiro {
    @Id @Column(length = 180) private String escopo;
    @Column(nullable = false, columnDefinition = "text") private String ordemJson;

    protected OrdemRoteiro() {}
    public OrdemRoteiro(String escopo, String ordemJson) {
        this.escopo = escopo;
        this.ordemJson = ordemJson;
    }
    public String getOrdemJson() { return ordemJson; }
}
