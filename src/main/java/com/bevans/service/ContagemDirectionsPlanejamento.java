package com.bevans.service;

/** Contagem de reservas efetivamente feitas na invocação síncrona de planejamento.
 * Cache hit e seguidor de cálculo compartilhado não recebem o custo do líder.
 * Não atribui a uma viagem chamadas de prévia feitas antes da partida.
 */
final class ContagemDirectionsPlanejamento {
    private ContagemDirectionsPlanejamento() {}
    private static final ThreadLocal<long[]> ATUAL = new ThreadLocal<>();
    static void iniciar(long[] destino) { ATUAL.set(destino); }
    static void registrar() { var c = ATUAL.get(); if (c != null) c[0]++; }
    static void encerrar() { ATUAL.remove(); }
}
