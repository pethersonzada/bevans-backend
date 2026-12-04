package com.bevans.dto;

import java.time.Instant;

/** Apenas agregados da previsão do titular, sem identificar outros pontos ou pessoas. */
public record EtaIndividualDTO(int paradasAntes,long distanciaRestanteMetros,long etaMinSegundos,
        long etaMaxSegundos,String confianca,long ordemRevisao,Instant atualizadoEm,String alvo) {}
