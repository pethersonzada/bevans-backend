package com.bevans.dto;

import com.bevans.model.*;
import java.time.*;
import java.util.List;

/** Projeção pública; origem é o nome publicado, nunca o pin de passageiro. */
public record CursorCatalogoDTO(List<Item> itens, Long proximoCursor) {
    public record Item(Long id, Long turmaId, String nome, String motoristaNome, String cidade,
            CategoriaRota categoria, ModoRota modo, String origem, String destino, String campus,
            String regiao, String turno, List<DayOfWeek> dias, LocalTime horarioIda,
            LocalTime horarioVolta, VagasTurmaDTO vagas, boolean favorita) {}
}
