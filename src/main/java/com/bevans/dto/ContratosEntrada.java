package com.bevans.dto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
/** Schemas dos corpos Map legados, sem alterar seus contratos de execução. */
public final class ContratosEntrada {
    private ContratosEntrada(){}
    public record CadastroUsuario(
        @Schema(requiredMode=Schema.RequiredMode.REQUIRED,example="Pessoa de exemplo")@NotBlank @Size(max=255) String nome,
        @Schema(requiredMode=Schema.RequiredMode.REQUIRED,example="5581999998888")@NotBlank @Size(max=255) String telefone,
        @Schema(requiredMode=Schema.RequiredMode.REQUIRED,example="pessoa@example.invalid",description="Deve corresponder ao token Firebase")@NotBlank @Email @Size(max=255) String email,
        @Schema(requiredMode=Schema.RequiredMode.REQUIRED,example="uid-da-propria-sessao")@NotBlank @Size(max=128) String firebaseUid,
        @Schema(requiredMode=Schema.RequiredMode.REQUIRED,allowableValues={"PASSAGEIRO","MOTORISTA","RESPONSAVEL"})@NotBlank @Size(max=30) String tipo,
        @Schema(accessMode=Schema.AccessMode.WRITE_ONLY,description="Somente cadastro MOTORISTA, verificado contra segredo do servidor; nunca embutir no aplicativo")String codigoAcesso){}
    public record Login(@NotBlank @Email @Size(max=255) @Schema(requiredMode=Schema.RequiredMode.REQUIRED,example="pessoa@example.invalid")String email){}
    public record AtualizarEmail(@NotBlank @Email @Size(max=255) String email){}
    public record InicioViagem(@NotNull @Positive @Schema(requiredMode=Schema.RequiredMode.REQUIRED)Long turmaId,
        @NotBlank @Pattern(regexp="IDA|VOLTA") @Schema(requiredMode=Schema.RequiredMode.REQUIRED,allowableValues={"IDA","VOLTA"})String sentido,
        @NotBlank @Pattern(regexp="PRIVADA") @Schema(requiredMode=Schema.RequiredMode.REQUIRED,allowableValues={"PRIVADA"})String modalidade){}
}
