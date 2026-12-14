package com.bevans.security;

import com.bevans.dto.AlteracaoViagemDTO;
import com.bevans.dto.ColetaPrivadaDTO;
import com.bevans.dto.ColetaPrivadaRequest;
import com.bevans.dto.ContratosEntrada;
import com.bevans.dto.OperacaoDTO;
import com.bevans.dto.OrdemRoteiroDTO;
import com.bevans.dto.PosicaoRequest;
import com.bevans.model.AlunoTurma;
import com.bevans.model.Endereco;
import com.bevans.model.EstadoOperacional;
import com.bevans.model.ModoColetaPrivada;
import com.bevans.model.Presenca;
import com.bevans.model.TipoOperacao;
import com.bevans.model.Turma;
import com.bevans.model.Usuario;
import com.bevans.model.Viagem;
import com.bevans.repository.AlunoTurmaRepository;
import com.bevans.repository.ColetaPrivadaRepository;
import com.bevans.repository.EnderecoRepository;
import com.bevans.repository.EscolhaParadaPrivadaRepository;
import com.bevans.repository.OperacaoViagemRepository;
import com.bevans.repository.PresencaRepository;
import com.bevans.repository.RegistroOperacionalRepository;
import com.bevans.repository.TurmaRepository;
import com.bevans.repository.UsuarioRepository;
import com.bevans.repository.ViagemRepository;
import com.bevans.service.ColetaPrivadaService;
import com.bevans.service.OperacaoService;
import com.bevans.service.PosicaoStreamService;
import com.bevans.service.PosicaoViagemService;
import com.bevans.service.ViagemService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseToken;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static com.bevans.security.MatrizPermissoesPrivadas.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

@SpringBootTest(properties = {
        "spring.config.import=", "app.firebase.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:matriz-privada-http;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.sql.init.mode=never",
        "APP_MAPBOX_MATRIX_ENABLED=false", "APP_ALTERACAO_VIAGEM_ATIVA_ENABLED=true"
})
@AutoConfigureMockMvc
class MatrizPermissoesPrivadasHttpTest {
    private static final long ID_AUSENTE = Long.MAX_VALUE - 14;
    private static final long REVALIDACAO_MS = 15_000;
    private static final Set<String> CAMPOS_ERRO = Set.of("timestamp", "erro", "mensagem", "status", "caminho", "codigo");
    private static final Set<String> CAMPOS_PESSOAIS = Set.of("cpf", "email", "telefone", "firebaseuid", "endereco", "rua");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transacao;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsuarioRepository usuarios;
    @Autowired TurmaRepository turmas;
    @Autowired AlunoTurmaRepository vinculos;
    @Autowired EnderecoRepository enderecos;
    @Autowired PresencaRepository presencas;
    @Autowired ViagemRepository viagens;
    @Autowired OperacaoViagemRepository operacoes;
    @Autowired RegistroOperacionalRepository registros;
    @Autowired ColetaPrivadaRepository repoColetas;
    @Autowired EscolhaParadaPrivadaRepository escolhas;
    @Autowired ColetaPrivadaService coletas;
    @Autowired OperacaoService operacao;
    @Autowired ViagemService ciclo;
    @Autowired PosicaoViagemService gps;
    @Autowired PosicaoStreamService streams;

    record Pessoa(Long id, String uid, String nome, Long endereco, double lat, double lon) {}

    record Dados(Long turma, Long outraTurma, String nomeTurma, String nomeOutraTurma, Long viagem, Long registro,
                 long versaoRegistro, Long alteracao, Long coleta, ColetaPrivadaDTO paradas, OrdemRoteiroDTO ordem,
                 Pessoa dono, Pessoa outroMotorista, Pessoa aprovado, Pessoa outroAprovado, Pessoa pendente,
                 Pessoa recusado, Pessoa aprovadoFora, Long enderecoAlternativo, String chaveConclusao) {
        Pessoa ator(Papel papel) {
            return switch (papel) {
                case ANONIMO -> null;
                case DONO, DONO_EXCLUIDA -> dono;
                case OUTRO_MOTORISTA -> outroMotorista;
                case APROVADO -> aprovado;
                case PENDENTE -> pendente;
                case RECUSADO -> recusado;
                case APROVADO_FORA -> aprovadoFora;
            };
        }
    }

    static Stream<Celula> grade() {
        return MatrizPermissoesPrivadas.grade().filter(celula -> celula.status() != 0);
    }

    static Stream<Celula> idsAusentes() {
        return MatrizPermissoesPrivadas.idsAusentes();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("grade")
    void celulaHttp(Celula celula) throws Exception {
        var dados = cenario(celula);
        var alvo = celula.papel() == Papel.APROVADO ? dados.aprovado() : dados.outroAprovado();
        var resposta = executar(requisicao(celula, dados, alvo.id()), dados.ator(celula.papel()));
        verificar(celula, dados, resposta);
        if (celula.acao() == Acao.EVENTOS_GPS && celula.status() == 200) {
            assertTrue(resposta.getRequest().isAsyncStarted(), "A rota deve abrir um stream");
            resposta.getRequest().getAsyncContext().complete();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("idsAusentes")
    void idAusente(Celula celula) throws Exception {
        var dados = cenario(celula);
        var resposta = executar(requisicao(celula, dados, dados.outroAprovado().id()), dados.outroMotorista());
        verificar(celula, dados, resposta);
    }

    @Test
    void passageiroNaoAtribuiNemRemoveEscolhaDeOutroPassageiro() throws Exception {
        var dados = cenario(new Celula(Acao.ATRIBUIR, Papel.APROVADO, Situacao.NORMAL));
        var alvo = dados.outroAprovado();
        var original = lerEscolha(dados, alvo);
        assertTrue(original.ativa());
        for (var acao : List.of(Acao.ATRIBUIR, Acao.REMOVER_ATRIBUICAO)) {
            var celula = new Celula(acao, Papel.APROVADO, Situacao.NORMAL);
            var resposta = executar(requisicao(celula, dados, alvo.id()), dados.aprovado());
            verificarErro(403, dados, resposta);
            assertEquals(original, lerEscolha(dados, alvo));
        }
    }

    @Test
    void donoNaoAtribuiParadaAAlunoPendenteNemRecusado() throws Exception {
        var celula = new Celula(Acao.ATRIBUIR, Papel.DONO, Situacao.NORMAL);
        var dados = cenario(celula);
        for (var alvo : List.of(dados.pendente(), dados.recusado())) {
            assertTrue(escolhas.findByColetaIdAndAlunoId(dados.coleta(), alvo.id()).isEmpty());
            verificarErro(403, dados, executar(requisicao(celula, dados, alvo.id()), dados.dono()));
            assertTrue(escolhas.findByColetaIdAndAlunoId(dados.coleta(), alvo.id()).isEmpty());
        }
    }

    @Test
    void statusAtualAceitaVinculoAprovadoMesmoComPapelMotorista() throws Exception {
        var celula = new Celula(Acao.STATUS_ATUAL, Papel.OUTRO_MOTORISTA, Situacao.NORMAL);
        var dados = cenario(celula);
        transacao.executeWithoutResult(s -> vincular(turmas.findById(dados.turma()).orElseThrow(),
                usuarios.findById(dados.outroMotorista().id()).orElseThrow(), "APROVADO"));
        var resposta = executar(requisicao(celula, dados, dados.aprovado().id()), dados.outroMotorista());
        assertEquals(200, resposta.getResponse().getStatus());
        var corpo = json.readTree(texto(resposta));
        assertEquals(dados.turma().longValue(), corpo.path("turmaId").asLong());
        conferirPrivacidade(corpo, List.of(dados.aprovado(), dados.outroAprovado(), dados.aprovadoFora()));
    }

    @Test
    void encerramentoComparaViagemComTurmaSemRevelarDados() throws Exception {
        var celula = new Celula(Acao.ENCERRAR, Papel.DONO, Situacao.NORMAL);
        var dados = cenario(celula);
        verificarErro(404, dados, executar(encerramento(dados.turma(), ID_AUSENTE), dados.dono()));
        Long viagemAlheia = transacao.execute(s -> {
            ciclo.iniciarRota(dados.outraTurma(), "VOLTA");
            return ativa(dados.outraTurma()).getId();
        });
        verificarErro(409, dados, executar(encerramento(dados.turma(), viagemAlheia), dados.dono()));
        assertEquals("EM_ANDAMENTO", viagens.findById(viagemAlheia).orElseThrow().getStatus());
        assertEquals("EM_ANDAMENTO", viagens.findById(dados.viagem()).orElseThrow().getStatus());
    }

    @Test
    void streamEncerradoNaRevalidacaoAposRevogarVinculo() throws Exception {
        var celula = new Celula(Acao.EVENTOS_GPS, Papel.APROVADO, Situacao.NORMAL);
        var dados = cenario(celula);
        var resposta = executar(requisicao(celula, dados, dados.aprovado().id()), dados.aprovado());
        assertTrue(resposta.getRequest().isAsyncStarted());
        var inicio = texto(resposta);
        var eventoInicial = eventos(inicio).findFirst().orElseThrow();
        assertTrue(eventoInicial.path("latitude").isNumber(), "O stream deve começar com posição atual");
        assertEquals(1, jdbc.update("update aluno_turma set status = 'REJEITADO' where turma_id = ? and aluno_id = ?",
                dados.turma(), dados.aprovado().id()));
        streams.atualizar();
        resposta.getAsyncResult(REVALIDACAO_MS);
        var restante = texto(resposta).substring(inicio.length());
        var eventosDepois = eventos(restante).toList();
        assertFalse(eventosDepois.isEmpty(), "A revogação deve ser sinalizada no stream");
        for (var evento : eventosDepois) {
            assertEquals("SEM_AUTORIZACAO", evento.path("estado").asText());
            assertFalse(evento.path("latitude").isNumber());
            assertFalse(evento.path("longitude").isNumber());
            assertFalse(evento.path("eta").isObject());
        }
    }

    @Test
    void documentoCorrespondeAsExpectativasDaSuite() throws Exception {
        assertEquals(documento(), Files.readString(Path.of("docs", "matriz-permissoes.md")));
    }

    @Test
    void directionsDoDonoDeTurmaExcluidaRetorna404Generico() throws Exception {
        var celula = new Celula(Acao.LER_GPS, Papel.DONO_EXCLUIDA, Situacao.NORMAL);
        var dados = cenario(celula);
        var pedido = request(HttpMethod.POST, "/viagens/{id}/directions", dados.viagem());
        corpo(pedido, Map.of("revisao", 0, "inicio", 1, "fim", 1, "tentativa", "PADRAO"));
        var resposta = executar(pedido, dados.ator(celula.papel()));
        verificarErro(404, dados, resposta);
        assertEquals("Operação ou passageiro não encontrado.", json.readTree(texto(resposta)).path("mensagem").asText());
    }

    @Test
    void historicoDoDonoDeTurmaExcluidaRetorna404Generico() throws Exception {
        var celula = new Celula(Acao.HISTORICO, Papel.DONO_EXCLUIDA, Situacao.NORMAL);
        var dados = cenario(celula);
        var resposta = executar(requisicao(celula, dados, dados.aprovado().id()), dados.ator(celula.papel()));
        verificarErro(404, dados, resposta);
        assertEquals("Operação ou passageiro não encontrado.", json.readTree(texto(resposta)).path("mensagem").asText());
    }


    @Test
    void exclusaoHttpMantemNegacoesESeparaHistoricoSomenteLeitura() throws Exception {
        var dados=cenario(new Celula(Acao.HISTORICO,Papel.DONO,Situacao.NORMAL));
        var excluir=request(HttpMethod.DELETE,"/turmas/{id}",dados.turma());
        verificarErro(403,dados,executar(excluir,dados.outroMotorista()));
        verificarErro(409,dados,executar(excluir,dados.dono()));
        transacao.executeWithoutResult(s->{
            var op=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,dados.viagem()).orElseThrow();
            for(var reg:registros.findByOperacaoIdOrderByOrdemAscIdAsc(op.id))reg.estado=EstadoOperacional.NAO_EMBARCOU;
        });
        ciclo.encerrarRota(dados.turma());
        assertEquals(200,executar(excluir,dados.dono()).getResponse().getStatus());
        verificarErro(404,dados,executar(excluir,dados.dono()));
        verificarErro(403,dados,executar(excluir,dados.outroMotorista()));
        for(var ator:List.of(dados.dono(),dados.aprovado())){
            var status=executar(request(HttpMethod.GET,"/rota/status-atual").param("turmaId",dados.turma().toString()),ator);
            verificarErro(404,dados,status);
            assertEquals("Recurso indisponível.",json.readTree(texto(status)).path("mensagem").asText());
            var h=executar(request(HttpMethod.GET,"/turmas/{id}/historico",dados.turma()),ator);
            assertEquals(200,h.getResponse().getStatus());
            var corpo=json.readTree(texto(h));
            assertEquals(1,corpo.size());assertEquals(dados.viagem().longValue(),corpo.get(0).path("viagemId").asLong());
            assertEquals("FINALIZADA",corpo.get(0).path("status").asText());
            conferirPrivacidade(corpo,List.of(dados.outroMotorista(),dados.aprovadoFora(),dados.pendente(),dados.recusado()));
        }
        for(var ator:List.of(dados.outroMotorista(),dados.aprovadoFora(),dados.pendente(),dados.recusado()))
            verificarErro(404,dados,executar(request(HttpMethod.GET,"/turmas/{id}/historico",dados.turma()),ator));
        verificarErro(401,dados,executar(request(HttpMethod.GET,"/turmas/{id}/historico",dados.turma()),null));
        verificarErro(404,dados,executar(request(HttpMethod.POST,"/rota/confirmar")
            .param("turmaId",dados.turma().toString()).param("usuarioId",dados.aprovado().id().toString()).param("status","NAO_VOU"),dados.aprovado()));
        verificarErro(404,dados,executar(request(HttpMethod.GET,"/rota/minha-confirmacao")
            .param("turmaId",dados.turma().toString()).param("usuarioId",dados.aprovado().id().toString()),dados.aprovado()));
        // O contrato operacional anterior permanece fechado, inclusive ao dono.
        verificarErro(404,dados,executar(requisicao(new Celula(Acao.HISTORICO,Papel.DONO,Situacao.NORMAL),dados,dados.aprovado().id()),dados.dono()));
    }

    @Autowired com.bevans.service.RotaPublicaService publicas;
    @Test void rotaPublicaDeTurmaExcluidaNaoPodeSerReabertaNemConsultada() throws Exception{
        var d=cenario(new Celula(Acao.OTIMIZAR,Papel.DONO,Situacao.NORMAL));
        var r=publicas.criar(d.dono().id(),new com.bevans.dto.RotaPublicaRequest(d.turma(),"Rota","Recife",
            com.bevans.model.CategoriaRota.OUTROS,com.bevans.model.ModoRota.FLEXIVEL,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,
            null,null,null,java.util.EnumSet.allOf(java.time.DayOfWeek.class),java.time.LocalTime.of(18,0),null));
        publicas.publicar(r.id(),d.dono().id(),true);
        assertEquals(200,executar(request(HttpMethod.GET,"/rotas-publicas/{id}",r.id()),d.aprovado()).getResponse().getStatus());
        assertEquals(200,executar(request(HttpMethod.DELETE,"/turmas/{id}",d.turma()),d.dono()).getResponse().getStatus());
        for(var ator:List.of(d.dono(),d.aprovado()))
            verificarErro(404,d,executar(request(HttpMethod.GET,"/rotas-publicas/{id}",r.id()),ator));
        verificarErro(403,d,executar(request(HttpMethod.GET,"/rotas-publicas/{id}",r.id()),d.aprovadoFora()));
        verificarErro(404,d,executar(request(HttpMethod.PUT,"/rotas-publicas/{id}/publicacao",r.id())
            .contentType("application/json").content("{\"valor\":true}"),d.dono()));
        verificarErro(403,d,executar(request(HttpMethod.PUT,"/rotas-publicas/{id}/publicacao",r.id())
            .contentType("application/json").content("{\"valor\":true}"),d.outroMotorista()));
        verificarErro(401,d,executar(request(HttpMethod.GET,"/rotas-publicas/{id}",r.id()),null));
    }

    private static MockHttpServletRequestBuilder encerramento(Long turma, long viagem) {
        return request(HttpMethod.POST, "/rota/encerrar")
                .param("turmaId", turma.toString()).param("viagemId", Long.toString(viagem));
    }

    private MockHttpServletRequestBuilder requisicao(Celula celula, Dados d, Long aluno) throws Exception {
        var acao = celula.acao();
        boolean ausente = celula.situacao() == Situacao.ID_AUSENTE;
        long turma = ausente ? ID_AUSENTE : d.turma();
        long viagem = ausente ? ID_AUSENTE : d.viagem();
        var rota = acao.rota.replace("{turma}", Long.toString(turma)).replace("{viagem}", Long.toString(viagem))
                .replace("{registro}", d.registro().toString()).replace("{aluno}", aluno.toString())
                .replace("{alteracao}", d.alteracao().toString());
        var pedido = request(HttpMethod.valueOf(acao.metodo), rota);
        switch (acao) {
            case SALVAR_COLETA -> corpo(pedido, configurarCom(d.paradas()));
            case ESCOLHER, ATRIBUIR -> corpo(pedido, Map.of("paradaId", d.paradas().paradas().getLast().id(),
                    "versao", d.paradas().versao()));
            case REMOVER_ESCOLHA, REMOVER_ATRIBUICAO -> pedido.param("versao", Long.toString(d.paradas().versao()));
            case SALVAR_PREVIA, SALVAR_ORDEM -> corpo(pedido,
                    new OrdemRoteiroDTO.Pedido(d.ordem().versao(), d.ordem().sugerida(), "SALVAR"));
            case CONCLUIR_PARADA -> corpo(pedido, new OperacaoDTO.ConclusaoParadaRequest(0L, d.chaveConclusao(), false));
            case ALTERAR_ESTADO, MEU_ESTADO -> corpo(pedido,
                    new OperacaoDTO.Alteracao(EstadoOperacional.EMBARCADO, false, d.versaoRegistro(), null));
            case DECIDIR_ALTERACAO -> corpo(pedido, new AlteracaoViagemDTO.Decisao(false));
            case SOLICITAR_ALTERACAO, PLANEJAR_VOLTA -> corpo(pedido, new AlteracaoViagemDTO.Pedido(d.enderecoAlternativo()));
            case CONFIRMAR_PRESENCA, MINHA_CONFIRMACAO -> {
                var ator = d.ator(celula.papel());
                var usuarioId = ator == null ? aluno : ator.id();
                pedido.param("turmaId", Long.toString(turma)).param("usuarioId", usuarioId.toString());
                if (acao == Acao.CONFIRMAR_PRESENCA) pedido.param("status", "NAO_VOU");
            }
            case INICIAR -> corpo(pedido, new ContratosEntrada.InicioViagem(turma, "IDA", "PRIVADA"));
            case OTIMIZAR -> pedido.param("turmaId", Long.toString(turma)).param("sentido", "IDA");
            case ENCERRAR -> pedido.param("turmaId", Long.toString(turma)).param("viagemId", Long.toString(viagem));
            case STATUS_ATUAL, LER_LEGADO -> pedido.param("turmaId", Long.toString(turma));
            case ENVIAR_LEGADO -> pedido.param("turmaId", Long.toString(turma)).param("latitude", "-8.021")
                    .param("longitude", "-35.038");
            case CONCLUIR_IDA -> corpo(pedido, new OperacaoDTO.ConclusaoIdaRequest("Fixture de encerramento manual"));
            case ENVIAR_GPS -> corpo(pedido, amostra(-8.0297, -35.0397));
            default -> { }
        }
        return pedido;
    }

    private void corpo(MockHttpServletRequestBuilder pedido, Object valor) throws Exception {
        pedido.contentType("application/json").content(json.writeValueAsBytes(valor));
    }

    private MvcResult executar(MockHttpServletRequestBuilder pedido, Pessoa pessoa) throws Exception {
        if (pessoa == null) return mvc.perform(pedido).andReturn();
        var auth = mock(FirebaseAuth.class);
        var token = mock(FirebaseToken.class);
        when(token.getUid()).thenReturn(pessoa.uid());
        when(token.getClaims()).thenReturn(Map.of("exp", clock.instant().plusSeconds(240).getEpochSecond()));
        when(auth.verifyIdToken("credencial-teste", true)).thenReturn(token);
        try (var escopo = mockStatic(FirebaseAuth.class)) {
            escopo.when(FirebaseAuth::getInstance).thenReturn(auth);
            var resultado = mvc.perform(pedido.header("Authorization", "Bearer credencial-teste")).andReturn();
            if (resultado.getRequest().isAsyncStarted() && resultado.getRequest().getRequestURI().equals("/rota/otimizar")) {
                return mvc.perform(asyncDispatch(resultado)).andReturn();
            }
            return resultado;
        }
    }

    private void verificar(Celula celula, Dados d, MvcResult resposta) throws Exception {
        if (celula.status() >= 400) {
            verificarErro(celula.status(), d, resposta);
            return;
        }
        assertEquals(celula.status(), resposta.getResponse().getStatus(), celula.toString());
        var proibidos = new ArrayList<>(List.of(d.pendente(), d.recusado(), d.aprovadoFora(), d.outroMotorista()));
        if (celula.papel() == Papel.APROVADO
                || Set.of(Acao.LER_COLETA, Acao.SALVAR_COLETA, Acao.LER_GPS, Acao.ENVIAR_GPS, Acao.RADAR, Acao.EVENTOS_GPS,
                Acao.STATUS_ATUAL).contains(celula.acao())) {
            proibidos.add(d.outroAprovado());
        }
        var corpo = texto(resposta);
        assertFalse(corpo.contains(d.nomeOutraTurma()), "O corpo contém nome da turma externa");
        if (corpo.isBlank()) return;
        if (celula.acao() == Acao.EVENTOS_GPS) {
            var dados = eventos(corpo).toList();
            assertFalse(dados.isEmpty());
            dados.forEach(evento -> conferirPrivacidade(evento, proibidos));
        } else if (corpo.stripLeading().startsWith("{") || corpo.stripLeading().startsWith("[")) {
            conferirPrivacidade(json.readTree(corpo), proibidos);
        }
    }

    private void verificarErro(int esperado, Dados dados, MvcResult resultado) throws Exception {
        assertEquals(esperado, resultado.getResponse().getStatus(), "Status de " + resultado.getRequest().getRequestURI()
                .replaceAll("/[0-9]+", "/{id}"));
        var corpo = json.readTree(texto(resultado));
        assertNotNull(corpo);
        assertTrue(corpo.isObject());
        assertEquals(esperado, corpo.path("status").intValue());
        assertTrue(corpo.path("mensagem").isTextual());
        brutoSemDados(corpo);
        conferirPrivacidade(corpo, List.of(dados.dono(), dados.outroMotorista(), dados.aprovado(),
                dados.outroAprovado(), dados.pendente(), dados.recusado(), dados.aprovadoFora()));
        var mensagem = corpo.path("mensagem").asText();
        assertFalse(mensagem.contains(dados.nomeTurma()) || mensagem.contains(dados.nomeOutraTurma()),
                "O erro contém o nome de uma turma");
        if (esperado == 401 || esperado == 403 || esperado == 404) {
            assertEquals(resultado.getRequest().getRequestURI(), corpo.path("caminho").asText());
        }
    }

    private static void brutoSemDados(JsonNode corpo) {
        corpo.fields().forEachRemaining(campo -> {
            assertTrue(CAMPOS_ERRO.contains(campo.getKey()), "O erro trouxe dados fora do contrato");
            assertTrue(campo.getValue().isValueNode() || campo.getKey().equals("timestamp"),
                    "O erro trouxe dados estruturados do recurso");
        });
    }

    private static String texto(MvcResult resposta) {
        return new String(resposta.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    private Stream<JsonNode> eventos(String conteudo) {
        return conteudo.lines().filter(linha -> linha.startsWith("data:")).map(linha -> {
            try {
                return json.readTree(linha.substring("data:".length()).stripLeading());
            } catch (Exception ex) {
                throw new AssertionError("Evento de localização sem JSON", ex);
            }
        });
    }

    private static void conferirPrivacidade(JsonNode no, List<Pessoa> proibidos) {
        if (no.isTextual()) {
            assertTrue(proibidos.stream().noneMatch(p -> no.asText().contains(p.nome())), "O corpo contém nome de terceiro");
        } else if (no.isObject()) {
            no.fields().forEachRemaining(campo -> {
                var chave = campo.getKey().toLowerCase(java.util.Locale.ROOT).replace("_", "");
                var valor = campo.getValue();
                assertFalse(CAMPOS_PESSOAIS.contains(chave) && !valor.isNull(), "O corpo contém campo pessoal");
                if (valor.isIntegralNumber() && Set.of("alunoid", "usuarioid", "enderecoid", "enderecoida",
                        "enderecovolta", "enderecoidaplanejadoid", "enderecovoltaplanejadoid").contains(chave)) {
                    assertTrue(proibidos.stream().noneMatch(p -> valor.longValue() ==
                            (chave.startsWith("endereco") ? p.endereco() : p.id())), "O corpo contém ID de terceiro");
                }
                if (valor.isNumber() && (chave.equals("latitude") || chave.equals("longitude"))) {
                    assertTrue(proibidos.stream().noneMatch(p -> Math.abs(valor.doubleValue()
                            - (chave.equals("latitude") ? p.lat() : p.lon())) < 1e-9), "O corpo contém coordenada de terceiro");
                }
                conferirPrivacidade(valor, proibidos);
            });
        } else if (no.isArray()) {
            no.forEach(item -> conferirPrivacidade(item, proibidos));
        }
    }

    private record Escolha(Long id, Long parada, boolean ativa) {}

    private Escolha lerEscolha(Dados d, Pessoa aluno) {
        return transacao.execute(s -> {
            var e = escolhas.findByColetaIdAndAlunoId(d.coleta(), aluno.id()).orElseThrow();
            return new Escolha(e.getId(), e.getParada().getId(), e.isAtiva());
        });
    }

    private Dados cenario(Celula celula) {
        return transacao.execute(s -> criarDados(celula));
    }

    private Dados criarDados(Celula celula) {
        var chave = UUID.randomUUID().toString();
        var dono = usuario("MOTORISTA", chave + "_dono");
        var outroMotorista = usuario("MOTORISTA", chave + "_motorista_fora");
        var aprovado = usuario("PASSAGEIRO", chave + "_aprovado");
        var outroAprovado = usuario("PASSAGEIRO", chave + "_outro_aprovado");
        var pendente = usuario("PASSAGEIRO", chave + "_pendente");
        var recusado = usuario("PASSAGEIRO", chave + "_recusado");
        var fora = usuario("PASSAGEIRO", chave + "_aluno_fora");
        var turma = turma(dono, chave + "_turma");
        var outra = turma(outroMotorista, chave + "_turma_fora");
        vincular(turma, aprovado, "APROVADO");
        vincular(turma, outroAprovado, "APROVADO");
        vincular(turma, pendente, "PENDENTE");
        vincular(turma, recusado, "REJEITADO");
        vincular(outra, fora, "APROVADO");
        var a = endereco(aprovado, -8.15121, -35.15121);
        var b = endereco(outroAprovado, -8.18743, -35.18743);
        var alternativo = endereco(aprovado, -8.18974, -35.18974);
        var externo = endereco(fora, -8.26413, -35.26413);

        ColetaPrivadaDTO paradas = null;
        Long coleta = ID_AUSENTE;
        if (celula.acao().cenario == Cenario.COLETA) {
            paradas = coletas.configurar(turma.getId(), "IDA", dono.getFirebaseUid(), new ColetaPrivadaRequest(
                    ModoColetaPrivada.PARADAS_DEFINIDAS, 0L, List.of(
                    new ColetaPrivadaRequest.Parada(null, "Parada de teste um", -8.1234, -35.1234, null, true),
                    new ColetaPrivadaRequest.Parada(null, "Parada de teste dois", -8.2134, -35.2134, null, true))));
            coleta = repoColetas.findByTurmaIdAndSentido(turma.getId(), "IDA").orElseThrow().getId();
            for (var u : List.of(aprovado, outroAprovado)) {
                coletas.escolher(turma.getId(), "IDA", u.getFirebaseUid(), null, paradas.paradas().getFirst().id(), paradas.versao());
            }
        } else {
            presenca(turma, aprovado, a);
            presenca(turma, outroAprovado, b);
        }
        presenca(outra, fora, externo);

        long viagem = ID_AUSENTE;
        long registro = ID_AUSENTE;
        long versaoRegistro = 0;
        long alteracao = ID_AUSENTE;
        String chaveConclusao = "1:EMBARQUE:";
        OrdemRoteiroDTO ordem = null;
        if (celula.acao().cenario == Cenario.IDA || celula.acao().cenario == Cenario.VOLTA) {
            ciclo.iniciarRota(turma.getId(), celula.acao().cenario.name());
            var v = ativa(turma.getId());
            viagem = v.getId();
            var op = operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM, viagem).orElseThrow();
            var r = registros.findByOperacaoIdAndAlunoId(op.id, aprovado.getId()).orElseThrow();
            registro = r.id;
            versaoRegistro = r.versao;
            if (Set.of(Acao.CANCELAR_ALTERACAO, Acao.DECIDIR_ALTERACAO, Acao.ALTERACOES).contains(celula.acao())) {
                alteracao = operacao.solicitarAlteracao(viagem, aprovado.getFirebaseUid(),
                        new AlteracaoViagemDTO.Pedido(alternativo.getId())).id();
            }
            if (celula.acao() == Acao.SALVAR_ORDEM) ordem = operacao.ordemAtiva(viagem, dono.getFirebaseUid());
            if (celula.acao() == Acao.CONCLUIR_PARADA) {
                var ponto = operacao.roteiroViagem(viagem, dono.getFirebaseUid()).get(1);
                chaveConclusao = "1:" + ponto.tipo() + ":" + (ponto.paradaId() == null ? "" : ponto.paradaId());
            }
            if (Set.of(Acao.LER_GPS, Acao.RADAR, Acao.EVENTOS_GPS).contains(celula.acao())) {
                gps.enviar(viagem, dono.getFirebaseUid(), amostra(-8.0297, -35.0397));
            }
            if (celula.acao() == Acao.ENCERRAR || celula.acao() == Acao.CONCLUIR_IDA) {
                for (var valor : registros.findByOperacaoIdOrderByOrdemAscIdAsc(op.id)) {
                    valor.estado = EstadoOperacional.NAO_EMBARCOU;
                }
            }
            if (celula.situacao() == Situacao.ENCERRADA) v.setStatus("FINALIZADA");
        }
        if (celula.acao() == Acao.SALVAR_PREVIA) ordem = operacao.previaOrdem(turma.getId(), "IDA", null, dono.getFirebaseUid());
        if (celula.situacao() == Situacao.EXCLUIDA || celula.papel() == Papel.DONO_EXCLUIDA) turma.setExcluido(true);

        return new Dados(turma.getId(), outra.getId(), turma.getNome(), outra.getNome(), viagem, registro,
                versaoRegistro, alteracao, coleta, paradas, ordem, pessoa(dono, null), pessoa(outroMotorista, null),
                pessoa(aprovado, a), pessoa(outroAprovado, b), pessoa(pendente, null), pessoa(recusado, null),
                pessoa(fora, externo), alternativo.getId(), chaveConclusao);
    }

    private Viagem ativa(Long turma) {
        return viagens.findFirstByTurmaIdAndStatus(turma, "EM_ANDAMENTO").orElseThrow();
    }

    private Usuario usuario(String papel, String nome) {
        var u = new Usuario();
        u.setTipo(papel);
        u.setNome(nome);
        u.setFirebaseUid(nome);
        u.setEmail(nome + "@test.invalid");
        u.setTelefone("fixture-" + nome);
        return usuarios.save(u);
    }

    private Turma turma(Usuario dono, String nome) {
        var t = new Turma();
        t.setNome(nome);
        t.setMotorista(dono);
        t.setCapacidade(12);
        t.setOrigemNome("Origem de teste");
        t.setOrigemLatitude(-8.04327);
        t.setOrigemLongitude(-35.04327);
        t.setDestinoNome("Destino de teste");
        t.setDestinoLatitude(-8.27113);
        t.setDestinoLongitude(-35.27113);
        return turmas.save(t);
    }

    private void vincular(Turma turma, Usuario aluno, String status) {
        var vinculo = new AlunoTurma();
        vinculo.setTurma(turma);
        vinculo.setAluno(aluno);
        vinculo.setStatus(status);
        vinculos.save(vinculo);
    }

    private Endereco endereco(Usuario u, double lat, double lon) {
        var e = new Endereco();
        e.setUsuario(u);
        e.setApelido("Endereco de teste " + u.getNome());
        e.setLatitude(lat);
        e.setLongitude(lon);
        return enderecos.save(e);
    }

    private void presenca(Turma turma, Usuario aluno, Endereco endereco) {
        var p = new Presenca();
        p.setTurma(turma);
        p.setUsuario(aluno);
        p.setData(LocalDate.now(clock));
        p.setStatus("AMBOS");
        p.setEnderecoIda(endereco);
        p.setEnderecoVolta(endereco);
        presencas.save(p);
    }

    private static Pessoa pessoa(Usuario u, Endereco endereco) {
        return new Pessoa(u.getId(), u.getFirebaseUid(), u.getNome(), endereco == null ? ID_AUSENTE : endereco.getId(),
                endereco == null ? 0 : endereco.getLatitude(), endereco == null ? 0 : endereco.getLongitude());
    }

    private PosicaoRequest amostra(double latitude, double longitude) {
        return new PosicaoRequest(UUID.randomUUID().toString(), latitude, longitude, clock.instant(), 5.0, 0.0);
    }

    private static ColetaPrivadaRequest configurarCom(ColetaPrivadaDTO dto) {
        return new ColetaPrivadaRequest(dto.modo(), dto.versao(), dto.paradas().stream().map(p ->
                new ColetaPrivadaRequest.Parada(p.id(), p.nome(), p.latitude(), p.longitude(), p.horario(), true)).toList());
    }
}
