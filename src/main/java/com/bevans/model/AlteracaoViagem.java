package com.bevans.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Solicitação auditável; nunca substitui o roteiro até a decisão do motorista. */
@Entity
@Table(name="alteracoes_viagem", indexes=@Index(name="idx_alteracoes_operacao_estado",columnList="operacao_id,estado"))
public class AlteracaoViagem {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @ManyToOne(optional=false) @JoinColumn(name="operacao_id",nullable=false) public OperacaoViagem operacao;
    @ManyToOne(optional=false) @JoinColumn(name="aluno_id",nullable=false) public Usuario aluno;
    @Column(nullable=false) public Long enderecoId;
    @Column(nullable=false,length=500) public String enderecoNome;
    @Column(nullable=false) public double latitude;
    @Column(nullable=false) public double longitude;
    @Column(nullable=false) public boolean cancelamento=false;
    @Column(nullable=false,length=12) public String estado="PENDENTE";
    @Column(nullable=false) public Instant criadaEm;
    public Instant decididaEm;
    @Column(length=80) public String decisor;
}
