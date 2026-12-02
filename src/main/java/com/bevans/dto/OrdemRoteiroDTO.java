package com.bevans.dto;

import java.util.List;

public record OrdemRoteiroDTO(String versao, String origem, boolean emMovimento, boolean preferenciaSalva, String fonteSugestao, List<Item> itens, List<String> sugerida) {
    public record Item(String chave, String nome, String identificacao, String estado, boolean editavel) {
        @Override public String toString() { return "Item[dados privados]"; }
    }
    public record Pedido(String versao, List<String> chaves, String acao) {}
}
