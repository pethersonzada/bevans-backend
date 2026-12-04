package com.bevans.service;
public final class EventosDeViagem {
    private EventosDeViagem(){}
    public record Viagem(String tipo, Long id, PlanejamentoLogistico.Plano plano) {
        public Viagem(String tipo, Long id) { this(tipo, id, null); }
    }
    public record Excursao(String tipo,Long id){}
    public record Operacao(Long operacaoId,Long registroId,String tipo,String chave){}
    public record Direto(String tipo,String contextoTipo,Long contextoId,Long usuarioId,Long inscricaoId,String chave){}
    public record Radar(Long viagemId){}
    public record Gps(com.bevans.model.TipoOperacao tipo,Long id){}
}
