package com.bevans.controller;

import com.bevans.exception.ConflitoException;

import org.springframework.security.access.AccessDeniedException;

import com.bevans.exception.RecursoNaoEncontradoException;


import org.springframework.security.access.prepost.PreAuthorize;
import java.util.List;
import java.util.Objects;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.bevans.dto.EnderecoRequest;
import com.bevans.dto.PerfilUsuarioDTO;
import com.bevans.model.Usuario;
import com.bevans.repository.PresencaRepository;
import com.bevans.repository.UsuarioRepository;
import com.bevans.service.UsuarioService;
import com.bevans.security.AccessPolicy;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "1. Gestão de Usuários", description = "Operações de Motoristas e Passageiros")
@RestController
@RequestMapping("/usuarios")
public class UsuarioController {

    private final UsuarioRepository usuarioRepository;
    private final PresencaRepository presencaRepository;
    private final UsuarioService usuarioService;
    private final AccessPolicy access;

    @Value("${MOTORISTA_CADASTRO_CODIGO:}")
    private String codigoMotoristaServidor;

    public UsuarioController(UsuarioRepository usuarioRepository, PresencaRepository presencaRepository, UsuarioService usuarioService, AccessPolicy access) {
        this.usuarioRepository = usuarioRepository;
        this.presencaRepository = presencaRepository;
        this.usuarioService = usuarioService;
        this.access = access;
    }

    public static class PassageiroDTO {
        public Long id;
        public String nome;
        public String status;
        public Double latitude;
        public Double longitude;
        public String tipo;

        public PassageiroDTO(Usuario u, String status) {
            this.id = u.getId();
            this.nome = u.getNome();
            this.status = status;
            this.latitude = u.getLatitude();
            this.longitude = u.getLongitude();
            this.tipo = u.getTipo();
        }
    }

@Operation(
    summary = "Listar Passageiros",
    description = "Retorna todos os passageiros cadastrados."
)
@Transactional(readOnly = true)
@GetMapping("/passageiros")
@PreAuthorize("isAuthenticated()")
public ResponseEntity<List<PassageiroDTO>>
listarPassageiros() {

    List<Usuario> passageiros =
            access.passageirosVisiveis();

    return ResponseEntity.ok(
            passageiros.stream()
                    .map(usuario ->
                            new PassageiroDTO(
                                    usuario,
                                    null
                            )
                    )
                    .collect(Collectors.toList())
    );
}


    @Operation(summary = "Buscar Motorista", description = "Busca o perfil do motorista vinculado ao sistema.")
    @GetMapping("/motorista")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Usuario> getMotorista() {
        Usuario motorista = access.motoristaVisivel();
        if (motorista == null) {
            throw new RecursoNaoEncontradoException("Motorista não encontrado.");
        }
        return ResponseEntity.ok(motorista);
    }

    @Operation(summary = "Buscar por Firebase UID", description = "Retorna os dados do usuário com base no UID do Firebase Authentication.")
    @GetMapping("/por-uid/{firebaseUid}")
    @PreAuthorize("@access.ownsUid(#p0)")
    public ResponseEntity<PerfilUsuarioDTO> buscarPorFirebaseUid(@PathVariable String firebaseUid) {
        Usuario usuario = usuarioRepository.findByFirebaseUid(firebaseUid)
                .orElseThrow(() -> new RecursoNaoEncontradoException(
                        "Usuário não encontrado."
                ));
        return ResponseEntity.ok(PerfilUsuarioDTO.proprio(usuario));
    }

    @Operation(summary = "Cadastrar Usuário autenticado no Firebase")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required=true,content=@io.swagger.v3.oas.annotations.media.Content(schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=com.bevans.dto.ContratosEntrada.CadastroUsuario.class)))
    @PostMapping("/cadastrar")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> cadastrar(
            @jakarta.validation.Valid @RequestBody com.bevans.dto.ContratosEntrada.CadastroUsuario payload,
            HttpServletRequest request
    ) {
        String uid = access.uid();
        String firebaseEmail = (String) request.getAttribute("firebaseEmail");
        String uidInformado = java.util.Objects.toString(payload.firebaseUid(), "").trim();
        String emailInformado = java.util.Objects.toString(payload.email(), "").trim();
        String tipo = java.util.Objects.toString(payload.tipo(), "").trim().toUpperCase(java.util.Locale.ROOT);

        if (uid == null || firebaseEmail == null
                || !Objects.equals(uid, uidInformado)
                || !firebaseEmail.equalsIgnoreCase(emailInformado)) {
            throw new AccessDeniedException("Dados não correspondem ao token Firebase.");
        }

        if (!"PASSAGEIRO".equals(tipo) && !"MOTORISTA".equals(tipo) && !"RESPONSAVEL".equals(tipo)) {
            throw new IllegalArgumentException("Tipo de usuário inválido.");
        }

        // A autorização de motorista deve vir do servidor.
        // Um código presente no aplicativo não é uma credencial segura.
        if ("MOTORISTA".equals(tipo)) {
            String codigoServidor = codigoMotoristaServidor;
            String codigoRecebido = java.util.Objects.toString(payload.codigoAcesso(), "").trim();
            if (codigoServidor == null || codigoServidor.isBlank()
                    || !codigoServidor.equals(codigoRecebido)) {
                throw new AccessDeniedException("Cadastro de motorista não autorizado.");
            }
        }

        if (usuarioRepository.findByFirebaseUid(uid).isPresent()) {
            throw new ConflitoException("Identidade Firebase já cadastrada.");
        }

        Usuario novoUsuario = new Usuario();
        novoUsuario.setNome(java.util.Objects.toString(payload.nome(), "").trim());
        novoUsuario.setEmail(firebaseEmail);
        novoUsuario.setFirebaseUid(uid);
        novoUsuario.setTelefone(java.util.Objects.toString(payload.telefone(), "").trim());
        novoUsuario.setTipo(tipo);
        novoUsuario.setEnderecoCompleto("Endereço Pendente");
        novoUsuario.setLatitude(0.0);
        novoUsuario.setLongitude(0.0);

        if (novoUsuario.getNome().isBlank() || novoUsuario.getTelefone().isBlank()) {
            throw new IllegalArgumentException("Nome e telefone são obrigatórios.");
        }
        return ResponseEntity.ok(PerfilUsuarioDTO.proprio(usuarioService.cadastrarUsuario(novoUsuario)));
    }

    private String valor(Map<String, Object> dados, String chave) {
        if (dados == null || dados.get(chave) == null) return "";
        return dados.get(chave).toString().trim();
    }

    @Operation(summary = "Atualizar Endereço", description = "Atualiza latitude, longitude e endereço completo do passageiro.")
    @PutMapping("/salvar-endereco")
    @PreAuthorize("@access.own(#p0.idUsuario)")
    public ResponseEntity<?> atualizarEndereco(@RequestBody EnderecoRequest request) {
        Long idUsuario = request.getIdUsuario();
        if (idUsuario == null) {
            throw new IllegalArgumentException("idUsuario não pode ser nulo");
        }
        com.bevans.service.EnderecoService.validarCoordenadas(request.getLatitude(), request.getLongitude());
        Usuario usuario = usuarioRepository.findById(idUsuario)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Usuário não encontrado: " + idUsuario));
        usuario.setLatitude(request.getLatitude());
        usuario.setLongitude(request.getLongitude());
        usuario.setEnderecoCompleto(request.getEnderecoCompleto());
        usuarioRepository.save(usuario);
        return ResponseEntity.ok(PerfilUsuarioDTO.proprio(usuario));
    }

    @Operation(summary = "Atualizar E-mail", description = "Atualiza o e-mail do usuário no banco local.")
    @PutMapping("/{id}/email")
    @PreAuthorize("@access.own(#p0)")
    public ResponseEntity<?> atualizarEmail(@PathVariable Long id,
            @jakarta.validation.Valid @RequestBody com.bevans.dto.ContratosEntrada.AtualizarEmail body, HttpServletRequest request) {
        String solicitado = body.email();
        if (solicitado == null || solicitado.isBlank()) {
            throw new IllegalArgumentException("Informe o novo e-mail.");
        }

        // O corpo apenas especifica a intenção. A prova de posse é o email
        // verificado no ID token Firebase, autenticado pelo filtro da API.
        String emailFirebase = (String) request.getAttribute("firebaseEmail");
        boolean verificado = Boolean.TRUE.equals(request.getAttribute("firebaseEmailVerified"));
        if (!verificado || emailFirebase == null
                || !emailFirebase.equalsIgnoreCase(solicitado.trim())) {
            throw new AccessDeniedException(
                    "O novo e-mail deve corresponder ao e-mail verificado no Firebase.");
        }

        Usuario usuarioAtualizado = usuarioService.atualizarEmail(id, emailFirebase.trim());
        return ResponseEntity.ok(PerfilUsuarioDTO.proprio(usuarioAtualizado));
    }

    @Operation(summary = "Solicitar exclusão da própria conta", description = "Somente conta sem dados vinculados; registra tarefa remota após commit, sem apagar histórico em cascata.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="202",description="Remoção local e tarefa remota registradas; Firebase ainda pode estar pendente")
    @DeleteMapping("/{id}")
    @PreAuthorize("@access.own(#p0)")
    public ResponseEntity<?> excluirConta(@PathVariable Long id) {
        usuarioService.excluirUsuario(id);
        return ResponseEntity.accepted().body(Map.of("mensagem", "Remoção local registrada; exclusão no provedor pendente de processamento autorizado."));
    }
}
