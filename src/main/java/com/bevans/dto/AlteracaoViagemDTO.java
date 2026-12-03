package com.bevans.dto;
import java.time.Instant;
public final class AlteracaoViagemDTO {
    private AlteracaoViagemDTO() {}
    public record Pedido(Long enderecoId) {}
    public record Decisao(Boolean aprovar,Boolean confirmouAusencia) { public Decisao(Boolean aprovar){this(aprovar,false);} }
    public record Item(Long id,String nome,Long enderecoId,String enderecoNome,String estado,Instant criadaEm,boolean novoPassageiro,boolean cancelamento) {
        @Override public String toString(){return "AlteracaoViagem[dados privados]";}
    }
    public record Minha(boolean habilitada,String sentido,String motivo,Item solicitacao,boolean podePlanejarVolta,Long enderecoVoltaPlanejadoId,boolean podeCancelarPresenca) {}
}
