package com.bevans.dto;
import java.time.Instant;
public record PosicaoRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=80) String amostraId, @jakarta.validation.constraints.NotNull Double latitude, @jakarta.validation.constraints.NotNull Double longitude, @jakarta.validation.constraints.NotNull Instant observadoEm, @jakarta.validation.constraints.NotNull Double precisao, Double velocidade) {}
