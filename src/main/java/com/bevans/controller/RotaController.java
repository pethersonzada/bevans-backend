
package com.bevans.controller;

import com.bevans.exception.RecursoNaoEncontradoException;

import org.springframework.security.access.AccessDeniedException;


import org.springframework.security.access.prepost.PreAuthorize;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import com.bevans.dto.PassageiroRotaDTO;
import com.bevans.model.Endereco;
import com.bevans.model.Presenca;
import com.bevans.model.Turma;
import com.bevans.model.Usuario;
import com.bevans.repository.AlunoTurmaRepository;
import com.bevans.repository.EnderecoRepository;
import com.bevans.repository.PresencaRepository;
import com.bevans.repository.TurmaRepository;
import com.bevans.repository.UsuarioRepository;
import com.bevans.service.RotaService;
import com.bevans.service.ViagemService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(
        name = "2. Gestão de Rotas",
        description = "Presenças e otimização logística"
)
@RestController
@RequestMapping("/rota")
public class RotaController {

    private final PresencaRepository presencaRepository;
    private final UsuarioRepository usuarioRepository;
    private final EnderecoRepository enderecoRepository;
    private final AlunoTurmaRepository alunoTurmaRepository;
    private final TurmaRepository turmaRepository;
    private final RotaService rotaService;
    private final ViagemService viagemService;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.bevans.service.ColetaPrivadaService coletaPrivada;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.bevans.service.PresencaNotificacaoService avisosPresenca;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private java.time.Clock clock=java.time.Clock.system(ZoneId.of("America/Recife"));

    public RotaController(
            PresencaRepository presencaRepository,
            UsuarioRepository usuarioRepository,
            EnderecoRepository enderecoRepository,
            AlunoTurmaRepository alunoTurmaRepository,
            TurmaRepository turmaRepository,
            RotaService rotaService,
            ViagemService viagemService
    ) {
        this.presencaRepository = presencaRepository;
        this.usuarioRepository = usuarioRepository;
        this.enderecoRepository = enderecoRepository;
        this.alunoTurmaRepository = alunoTurmaRepository;
        this.turmaRepository = turmaRepository;
        this.rotaService = rotaService;
        this.viagemService = viagemService;
    }

    private LocalDate hoje() {
        return LocalDate.now(clock);
    }

    private boolean passageiroAprovado(
            Long usuarioId,
            Long turmaId
    ) {
        if(turmaRepository.excluidaDoParticipante(turmaId,usuarioId))
            throw new RecursoNaoEncontradoException("Recurso indisponível.");
        return alunoTurmaRepository
                .existsByTurmaIdAndAlunoIdAndStatus(
                        turmaId,
                        usuarioId,
                        "APROVADO"
                );
    }

    private boolean coordenadasValidas(Endereco endereco) {
        if (endereco == null) {
            return false;
        }

        Double latitude = endereco.getLatitude();
        Double longitude = endereco.getLongitude();

        return latitude != null
                && longitude != null
                && Double.isFinite(latitude)
                && Double.isFinite(longitude)
                && latitude >= -90
                && latitude <= 90
                && longitude >= -180
                && longitude <= 180
                && !(latitude == 0.0 && longitude == 0.0);
    }

    private Endereco buscarEnderecoDoUsuario(
            Long enderecoId,
            Long usuarioId
    ) {
        Endereco endereco = enderecoRepository
                .findById(enderecoId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Endereço não encontrado."
                        )
                );

        if (endereco.getUsuario() == null
                || !usuarioId.equals(
                        endereco.getUsuario().getId()
                )) {
            throw new IllegalArgumentException(
                    "Endereço não pertence ao passageiro."
            );
        }

        if (!coordenadasValidas(endereco)) {
            throw new IllegalArgumentException(
                    "Endereço sem coordenadas válidas."
            );
        }

        return endereco;
    }

    @Operation(summary = "Confirmar presença por turma")
    @CacheEvict(
            value = "rotasOtimizadas",
            allEntries = true
    )
    @PostMapping("/confirmar")
    @Transactional
    @PreAuthorize("@access.own(#p0)")
    public ResponseEntity<String> confirmarPresenca(
            @RequestParam @jakarta.validation.constraints.Positive Long usuarioId,
            @RequestParam @jakarta.validation.constraints.Positive Long turmaId,
            @RequestParam @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=12) String status,
            @RequestParam(required = false) @jakarta.validation.constraints.Positive Long enderecoIda,
            @RequestParam(required = false) @jakarta.validation.constraints.Positive Long enderecoVolta
    ) {
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("Informe o status.");
        }

        String novoStatus = status.trim().toUpperCase();

        if (!Set.of(
                "IDA",
                "VOLTA",
                "AMBOS",
                "NAO_VOU",
                "LIMPAR"
        ).contains(novoStatus)) {
            throw new IllegalArgumentException("Status inválido.");
        }

        if (!passageiroAprovado(usuarioId, turmaId)) {
            throw new AccessDeniedException("Passageiro não aprovado nesta turma.");
        }
        if(coletaPrivada!=null)coletaPrivada.prepararPresenca(turmaId,usuarioId,novoStatus);
        else turmaRepository.lockById(turmaId).orElseThrow(()->new RecursoNaoEncontradoException("Recurso indisponível."));

        Presenca presenca = presencaRepository
                .findByUsuarioIdAndTurmaIdAndData(
                        usuarioId,
                        turmaId,
                        hoje()
                )
                .orElse(null);

        String statusAnterior=presenca==null?null:presenca.getStatus();
        if ("LIMPAR".equals(novoStatus)) {
            if (presenca != null) {
                presencaRepository.delete(presenca);
                if(avisosPresenca!=null)avisosPresenca.alterada(turmaId,usuarioId,hoje(),statusAnterior,novoStatus);
            }

            return ResponseEntity.ok("SUCESSO");
        }

        boolean temIda =
                "IDA".equals(novoStatus)
                || "AMBOS".equals(novoStatus);

        boolean temVolta =
                "VOLTA".equals(novoStatus)
                || "AMBOS".equals(novoStatus);

        boolean paradaIda=coletaPrivada!=null&&coletaPrivada.usaParadas(turmaId,"IDA");
        boolean paradaVolta=coletaPrivada!=null&&coletaPrivada.usaParadas(turmaId,"VOLTA");
        if (temIda && enderecoIda == null && !paradaIda) {
            throw new IllegalArgumentException("Selecione o endereço da ida.");
        }

        if (temVolta && enderecoVolta == null && !paradaVolta) {
            throw new IllegalArgumentException("Selecione o endereço da volta.");
        }

        Endereco ida = null;
        Endereco volta = null;

        try {
            if (temIda && enderecoIda!=null) {
                ida = buscarEnderecoDoUsuario(
                        enderecoIda,
                        usuarioId
                );
            }

            if (temVolta && enderecoVolta!=null) {
                volta = buscarEnderecoDoUsuario(
                        enderecoVolta,
                        usuarioId
                );
            }
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e.getMessage());
        }

        if (presenca == null) {
            Usuario usuario = usuarioRepository
                    .findById(usuarioId)
                    .orElse(null);

            Turma turma = turmaRepository
                    .findById(turmaId)
                    .orElse(null);

            if (usuario == null || turma == null) {
                throw new RecursoNaoEncontradoException("Usuário ou turma inexistente.");
            }

            presenca = new Presenca();
            presenca.setUsuario(usuario);
            presenca.setTurma(turma);
            presenca.setData(hoje());
        }

        presenca.setStatus(novoStatus);
        if(ida!=null)presenca.setEnderecoIda(ida);
        if(volta!=null)presenca.setEnderecoVolta(volta);

        // Mantém compatibilidade com consumidores antigos.
        if(ida!=null||volta!=null)presenca.setEndereco(ida!=null?ida:volta);

        presencaRepository.save(presenca);
        if(avisosPresenca!=null)avisosPresenca.alterada(turmaId,usuarioId,hoje(),statusAnterior,novoStatus);

        return ResponseEntity.ok("SUCESSO");
    }

    private Map<String, Object> resumirEndereco(
            Endereco endereco
    ) {
        if (endereco == null) {
            return null;
        }

        Map<String, Object> item = new LinkedHashMap<>();

        item.put("id", endereco.getId());
        item.put("apelido", endereco.getApelido());
        item.put("rua", endereco.getRua());
        item.put("numero", endereco.getNumero());
        item.put("bairro", endereco.getBairro());

        return item;
    }

    @Operation(summary = "Consultar minha confirmação na turma")
    @GetMapping("/minha-confirmacao")
    @Transactional(readOnly = true)
    @PreAuthorize("@access.own(#p0)")
    public ResponseEntity<Map<String, Object>> minhaConfirmacao(
            @RequestParam Long usuarioId,
            @RequestParam Long turmaId
    ) {
        if (!passageiroAprovado(usuarioId, turmaId)) {
            throw new AccessDeniedException("Passageiro não aprovado nesta turma.");
        }

        Presenca presenca = presencaRepository
                .findByUsuarioIdAndTurmaIdAndData(
                        usuarioId,
                        turmaId,
                        hoje()
                )
                .orElse(null);

        Map<String, Object> resultado = new HashMap<>();

        if (presenca == null) {
            resultado.put("status", "");
            resultado.put("enderecoIda", null);
            resultado.put("enderecoVolta", null);

            return ResponseEntity.ok(resultado);
        }

        String status = presenca.getStatus();

        Endereco ida = presenca.getEnderecoIda();
        Endereco volta = presenca.getEnderecoVolta();

        // Compatibilidade com presenças antigas.
        if (ida == null
                && ("IDA".equals(status)
                || "AMBOS".equals(status))) {
            ida = presenca.getEndereco();
        }

        if (volta == null
                && ("VOLTA".equals(status)
                || "AMBOS".equals(status))) {
            volta = presenca.getEndereco();
        }

        resultado.put("status", status);
        resultado.put(
                "enderecoIda",
                resumirEndereco(ida)
        );
        resultado.put(
                "enderecoVolta",
                resumirEndereco(volta)
        );

        return ResponseEntity.ok(resultado);
    }

    @Operation(summary = "Iniciar Rota")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required=true,content=@io.swagger.v3.oas.annotations.media.Content(schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=com.bevans.dto.ContratosEntrada.InicioViagem.class)))
    @PostMapping("/iniciar")
    @PreAuthorize("@access.driverOfTurma(#p0.turmaId())")
    public ResponseEntity<Object> iniciarRota(
            @jakarta.validation.Valid @RequestBody com.bevans.dto.ContratosEntrada.InicioViagem payload
    ) {
        Long turmaId = payload.turmaId();
        String sentido = payload.sentido();
        if(!"PRIVADA".equals(payload.modalidade()))
            throw new IllegalArgumentException("Esta operação é privada. Informe modalidade PRIVADA; para rotas públicas use /rotas-publicas/{id}/iniciar.");
        viagemService.iniciarRota(turmaId, sentido,"PRIVADA",null);


        return ResponseEntity.ok(
                Map.of(
                        "mensagem",
                        "Rota iniciada com sucesso."
                )
        );
    }

    @Operation(summary = "Encerrar Rota")
    @PostMapping("/encerrar")
    @PreAuthorize("@access.driverOfTurma(#p0)")
    public ResponseEntity<String> encerrarRota(
            @RequestParam Long turmaId,
            @RequestParam(required=false) Long viagemId
    ) {
        if(viagemId==null||viagemId<=0)throw new IllegalArgumentException("Informe a viagem esperada.");
        viagemService.encerrarRotaEsperada(turmaId,viagemId);


        return ResponseEntity.ok(
                "Rota encerrada com sucesso."
        );
    }

    @Operation(summary = "Status Atual")
    @GetMapping("/status-atual")
    @PreAuthorize("@access.canReadTurma(#p0)")
    public ResponseEntity<Object> getStatusAtual(
            @RequestParam Long turmaId
    ) {
        return ResponseEntity.ok(
                viagemService.verificarStatusAtual(turmaId)
        );
    }

    @Operation(summary = "Otimizar Rota")
    @GetMapping("/otimizar")
    @PreAuthorize("#p1 == null or @access.driverOfTurma(#p1)")
    public CompletableFuture<ResponseEntity<List<PassageiroRotaDTO>>>
    otimizarRota(
            @RequestParam(required = false) String sentido,
            @RequestParam(required = false) Long turmaId
    ) {
        // Impede que parâmetros ausentes cheguem ao serviço.
        if (sentido == null || sentido.isBlank()
                || turmaId == null) {
            throw new IllegalArgumentException(
                    "Parâmetros de otimização inválidos."
            );
        }

        String sentidoNormalizado =
                sentido.trim().toUpperCase();

        if (!sentidoNormalizado.equals("IDA")
                && !sentidoNormalizado.equals("VOLTA")) {
            throw new IllegalArgumentException(
                    "Parâmetros de otimização inválidos."
            );
        }

        // Turma inexistente é 404, não 400.
        if (!turmaRepository.existsById(turmaId)) {
            throw new RecursoNaoEncontradoException(
                    "Turma não encontrada."
            );
        }

        // Exceções inesperadas seguem para o tratamento global.
        return rotaService.otimizarRota(
                sentidoNormalizado,
                turmaId
        ).thenApply(ResponseEntity::ok);
    }

    @Operation(summary = "Atualizar Localização da Van")
    @PostMapping("/localizacao-van")
    @PreAuthorize("@access.driverOfTurma(#p0)")
    public ResponseEntity<String> atualizarLocalizacaoVan(
            @RequestParam Long turmaId,
            @RequestParam Double latitude,
            @RequestParam Double longitude
    ) {
        if(!viagemService.rotaAtiva(turmaId))throw new IllegalArgumentException("Rota inativa para esta turma.");
        if(latitude==null||longitude==null||!Double.isFinite(latitude)||!Double.isFinite(longitude)
                ||Math.abs(latitude)>90||Math.abs(longitude)>180)
            throw new IllegalArgumentException("Coordenadas da van inválidas.");
        throw new com.bevans.exception.EndpointLegadoException("Use PUT /viagens/{viagemId}/localizacao com timestamp e identificador de amostra.");
    }

    @Operation(summary = "Buscar Localização da Van")
    @GetMapping("/localizacao-van")
    @PreAuthorize("@access.canReadTurma(#p0)")
    public ResponseEntity<Object> obterLocalizacaoVan(
            @RequestParam Long turmaId
    ) {
        if(!viagemService.rotaAtiva(turmaId))throw new RecursoNaoEncontradoException("Localização da van não encontrada.");
        throw new com.bevans.exception.EndpointLegadoException("Use GET /viagens/{viagemId}/localizacao; obtenha viagemId em /rota/status-atual.");
    }
}
