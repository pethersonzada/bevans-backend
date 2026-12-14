package com.bevans.security;

import com.bevans.model.Usuario;
import com.bevans.dto.ExcursaoRequest;
import com.bevans.dto.InscricaoExcursaoRequest;
import com.bevans.service.ExcursaoService;
import com.bevans.service.ExcursaoPassageiroService;
import com.bevans.repository.InscricaoExcursaoRepository;
import java.util.concurrent.*;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

import com.bevans.service.ConviteExcursaoService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;

import com.bevans.repository.UsuarioRepository;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseToken;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.config.import=",
    "app.firebase.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:passageiro-excursoes-http;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.sql.init.mode=never"
})
@AutoConfigureMockMvc
class ExcursaoPassageiroHttpTest {

    @Autowired MockMvc mvc;
    @Autowired UsuarioRepository usuarios;
    @Autowired ExcursaoService excursoes;
    @Autowired ConviteExcursaoService convites;
    @Autowired ObjectMapper json;
    @Autowired ExcursaoPassageiroService passageiroService;
    @Autowired InscricaoExcursaoRepository inscricoes;

    private String criarUsuario(String tipo) {
        String uid = UUID.randomUUID().toString();
        Usuario usuario = new Usuario();
        usuario.setNome("Teste");
        usuario.setTelefone(uid);
        usuario.setEmail(uid + "@test.invalid");
        usuario.setFirebaseUid(uid);
        usuario.setTipo(tipo);
        usuarios.saveAndFlush(usuario);
        return uid;
    }

    private void autenticar(String token, String uid,
                            RunnableTeste teste) throws Exception {
        FirebaseAuth auth = mock(FirebaseAuth.class);
        FirebaseToken decoded = mock(FirebaseToken.class);
        when(decoded.getUid()).thenReturn(uid);
        when(auth.verifyIdToken(token, true)).thenReturn(decoded);

        try (var scope = mockStatic(FirebaseAuth.class)) {
            scope.when(FirebaseAuth::getInstance).thenReturn(auth);
            teste.executar();
        }
    }

    @FunctionalInterface
    interface RunnableTeste {
        void executar() throws Exception;
    }

    @Test
    void bloqueiaRequisicoesSemAutenticacao() throws Exception {
        mvc.perform(get("/passageiro/excursoes"))
            .andExpect(status().isUnauthorized());

        mvc.perform(post("/passageiro/excursoes/vincular"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void motoristaNaoAcessaExcursaoDePassageiro() throws Exception {
        String uid = criarUsuario("MOTORISTA");

        autenticar("motorista-http", uid, () -> {
            mvc.perform(get("/passageiro/excursoes")
                    .header("Authorization", "Bearer motorista-http"))
                .andExpect(status().isForbidden());

            mvc.perform(post("/passageiro/excursoes/vincular")
                    .header("Authorization", "Bearer motorista-http"))
                .andExpect(status().isForbidden());
        });
    }

    @Test
    void passageiroAutenticadoConsultaListaVazia() throws Exception {
        String uid = criarUsuario("PASSAGEIRO");

        autenticar("passageiro-http", uid, () -> {
            mvc.perform(get("/passageiro/excursoes")
                    .header("Authorization", "Bearer passageiro-http"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.itens").isEmpty());
        });
    }

    @Test
    void passageiroNaoVinculaCredencialInvalida() throws Exception {
        String uid = criarUsuario("PASSAGEIRO");

        autenticar("passageiro-invalido", uid, () -> {
            mvc.perform(post("/passageiro/excursoes/vincular")
                    .header("Authorization", "Bearer passageiro-invalido")
                    .header("X-Inscricao", "invalida"))
                .andExpect(status().isNotFound());
        });
    }

    @Test
    void passageiroNaoConsultaInscricaoDeOutraConta() throws Exception {
        String uid = criarUsuario("PASSAGEIRO");

        autenticar("passageiro-isolamento", uid, () -> {
            mvc.perform(get("/passageiro/excursoes/999999")
                    .header("Authorization", "Bearer passageiro-isolamento"))
                .andExpect(status().isNotFound());
        });
    }

    @Test
    void motoristaNaoConsultaDetalhesDeInscricao() throws Exception {
        String uid = criarUsuario("MOTORISTA");

        autenticar("motorista-detalhes", uid, () -> {
            mvc.perform(get("/passageiro/excursoes/999999")
                    .header("Authorization", "Bearer motorista-detalhes"))
                .andExpect(status().isForbidden());
        });
    }


    @Test
    void inscricaoRealFicaIsoladaEntrePassageiros() throws Exception {
        String motorista = criarUsuario("MOTORISTA");
        String passageiroA = criarUsuario("PASSAGEIRO");
        String passageiroB = criarUsuario("PASSAGEIRO");

        var excursao = excursoes.criar(
            motorista,
            new ExcursaoRequest(
                "Teste isolamento", "Destino",
                -8.3, -35.3,
                null, null, null,
                Instant.now().plusSeconds(86400),
                null, 2, null
            )
        );

        excursao = excursoes.publicar(
            excursao.id(), motorista, excursao.versao()
        );

        var convite = convites.emitir(
            excursao.id(), motorista,
            Instant.now().plusSeconds(3600)
        );

        var credencial = mvc.perform(
            post("/publico/excursoes/credenciais")
                .header("X-Convite", convite.token())
        ).andExpect(status().isOk()).andReturn();

        String token = json.readTree(
            credencial.getResponse().getContentAsString()
        ).get("token").asText();

        var dados = new InscricaoExcursaoRequest(
            "Participante", "contato@test.invalid",
            null, "Meu pin", -8.12, -35.12,
            true, true
        );

        var resposta = mvc.perform(
            post("/publico/excursoes/inscricoes")
                .header("X-Convite", convite.token())
                .header("X-Inscricao", token)
                .contentType("application/json")
                .content(json.writeValueAsString(dados))
        ).andExpect(status().isOk()).andReturn();

        long inscricaoId = json.readTree(
            resposta.getResponse().getContentAsString()
        ).get("id").asLong();

        autenticar("token-passageiro-a", passageiroA, () -> {
            mvc.perform(post("/passageiro/excursoes/vincular")
                    .header("Authorization", "Bearer token-passageiro-a")
                    .header("X-Inscricao", token))
                .andExpect(status().isNoContent());

            mvc.perform(get("/passageiro/excursoes/" + inscricaoId)
                    .header("Authorization", "Bearer token-passageiro-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inscricaoId").value(inscricaoId));

            mvc.perform(get("/passageiro/excursoes")
                    .header("Authorization", "Bearer token-passageiro-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
        });

        autenticar("token-passageiro-b", passageiroB, () -> {
            mvc.perform(get("/passageiro/excursoes/" + inscricaoId)
                    .header("Authorization", "Bearer token-passageiro-b"))
                .andExpect(status().isNotFound());

            mvc.perform(get("/passageiro/excursoes")
                    .header("Authorization", "Bearer token-passageiro-b"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));

            mvc.perform(post("/passageiro/excursoes/vincular")
                    .header("Authorization", "Bearer token-passageiro-b")
                    .header("X-Inscricao", token))
                .andExpect(status().isConflict());
        });
    }


    @Test
    void vinculacoesSimultaneasNaoTrocamProprietario() throws Exception {
        String motorista = criarUsuario("MOTORISTA");
        String passageiroA = criarUsuario("PASSAGEIRO");
        String passageiroB = criarUsuario("PASSAGEIRO");

        var excursao = excursoes.criar(
            motorista,
            new ExcursaoRequest(
                "Concorrencia", "Destino", -8.3, -35.3,
                null, null, null,
                Instant.now().plusSeconds(86400),
                null, 2, null
            )
        );
        excursao = excursoes.publicar(
            excursao.id(), motorista, excursao.versao()
        );

        var convite = convites.emitir(
            excursao.id(), motorista,
            Instant.now().plusSeconds(3600)
        );

        var credencial = mvc.perform(
            post("/publico/excursoes/credenciais")
                .header("X-Convite", convite.token())
        ).andExpect(status().isOk()).andReturn();

        String token = json.readTree(
            credencial.getResponse().getContentAsString()
        ).get("token").asText();

        var dados = new InscricaoExcursaoRequest(
            "Concorrente", "concorrente@test.invalid",
            null, "Meu pin", -8.12, -35.12,
            true, true
        );

        var resposta = mvc.perform(
            post("/publico/excursoes/inscricoes")
                .header("X-Convite", convite.token())
                .header("X-Inscricao", token)
                .contentType("application/json")
                .content(json.writeValueAsString(dados))
        ).andExpect(status().isOk()).andReturn();

        long inscricaoId = json.readTree(
            resposta.getResponse().getContentAsString()
        ).get("id").asLong();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch preparados = new CountDownLatch(2);
        CountDownLatch largada = new CountDownLatch(1);

        try {
            java.util.function.Function<String, Callable<String>> tarefa =
                uid -> () -> {
                    preparados.countDown();
                    if (!largada.await(10, TimeUnit.SECONDS)) {
                        throw new AssertionError("Timeout na largada");
                    }
                    try {
                        passageiroService.vincular(uid, token);
                        return "VINCULADO";
                    } catch (ResponseStatusException ex) {
                        if (ex.getStatusCode().value() == 409) {
                            return "CONFLITO";
                        }
                        throw ex;
                    }
                };

            Future<String> a = executor.submit(tarefa.apply(passageiroA));
            Future<String> b = executor.submit(tarefa.apply(passageiroB));

            assertTrue(preparados.await(10, TimeUnit.SECONDS));
            largada.countDown();

            String resultadoA = a.get(30, TimeUnit.SECONDS);
            String resultadoB = b.get(30, TimeUnit.SECONDS);

            assertEquals(1, java.util.stream.Stream.of(resultadoA, resultadoB)
                .filter("VINCULADO"::equals).count());

            assertEquals(1, java.util.stream.Stream.of(resultadoA, resultadoB)
                .filter("CONFLITO"::equals).count());

            var inscricao = inscricoes.findById(inscricaoId).orElseThrow();
            assertNotNull(inscricao.getPassageiro());

            String vencedor = "VINCULADO".equals(resultadoA)
                ? passageiroA : passageiroB;

            assertEquals(
                usuarios.findByFirebaseUid(vencedor).orElseThrow().getId(),
                inscricao.getPassageiro().getId()
            );
        } finally {
            largada.countDown();
            executor.shutdownNow();
        }
    }


    static final java.util.Set<String> COBERTURA = java.util.Set.of(
        "GET /operacoes/EXCURSAO/{id}/progresso", "PUT /operacoes/EXCURSAO/{id}/paradas/conclusao",
        "GET /operacoes/EXCURSAO/inscricao/{id}/minhas", "GET /operacoes/EXCURSAO/{id}/minha", "GET /operacoes/EXCURSAO/{id}/minha/historico",
        "PUT /operacoes/EXCURSAO/{id}/minha/estado");
    @Autowired com.bevans.service.InscricaoExcursaoService servicoInscricao;
    @Autowired com.bevans.service.ExecucaoExcursaoService execucoes;

    @Test void matrizProgressaoOficialEPassageiroVinculado() throws Exception {
        String motorista=criarUsuario("MOTORISTA"), passageiro=criarUsuario("PASSAGEIRO"),
            estranho=criarUsuario("PASSAGEIRO"), outroMotorista=criarUsuario("MOTORISTA");
        var e=excursoes.criar(motorista,new ExcursaoRequest("Sintetica","Destino",-8.3,-35.3,
            "Origem",-8.0,-35.0,Instant.now().plusSeconds(86400),null,4,null));
        e=excursoes.publicar(e.id(),motorista,e.versao());
        var convite=convites.emitir(e.id(),motorista,Instant.now().plusSeconds(3600));
        var token=servicoInscricao.emitirCredencial(convite.token()).token();
        var i=servicoInscricao.solicitar(convite.token(),token,new InscricaoExcursaoRequest(
            "Sintetico","sintetico@test.invalid",null,"Pin",-8.12,-35.12,true,true));
        passageiroService.vincular(passageiro,token);
        servicoInscricao.confirmar(e.id(),i.id(),motorista);
        var x=execucoes.iniciar(e.id(),motorista,"IDA",false);
        String p="/operacoes/EXCURSAO/"+x.id();
        String lista="/operacoes/EXCURSAO/inscricao/"+i.id()+"/minhas";
        var fixture=new java.util.LinkedHashMap<String,Object>();fixture.put("inscricaoId",i.id());fixture.put("execucaoId",x.id());
        mvc.perform(get(lista)).andExpect(status().isUnauthorized());
        autenticar("estranho-lista",estranho,()->mvc.perform(get(lista).header("Authorization","Bearer estranho-lista"))
            .andExpect(status().isNotFound()));
        autenticar("dono-lista",motorista,()->mvc.perform(get(lista).header("Authorization","Bearer dono-lista"))
            .andExpect(status().isNotFound()));
        autenticar("passageiro-lista",passageiro,()->fixture.put("lista",json.readTree(mvc.perform(get(lista).header("Authorization","Bearer passageiro-lista"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].execucaoId").value(x.id())).andExpect(jsonPath("$[0].sentido").value("IDA"))
            .andExpect(jsonPath("$[0].estado").value("EM_ANDAMENTO")).andReturn().getResponse().getContentAsString())));
        for(String endpoint:java.util.List.of("/progresso","/minha","/minha/historico"))
            mvc.perform(get(p+endpoint)).andExpect(status().isUnauthorized());
        for(String endpoint:java.util.List.of("/paradas/conclusao","/minha/estado"))
            mvc.perform(put(p+endpoint).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        autenticar("outro",outroMotorista,()->{
            mvc.perform(get(p+"/progresso").header("Authorization","Bearer outro")).andExpect(status().isForbidden());
            mvc.perform(put(p+"/paradas/conclusao").header("Authorization","Bearer outro").contentType("application/json")
                .content("{\"revisao\":0,\"indice\":1}")).andExpect(status().isForbidden());
        });
        autenticar("estranho",estranho,()->{
            for(String endpoint:java.util.List.of("/minha","/minha/historico"))
                mvc.perform(get(p+endpoint).header("Authorization","Bearer estranho")).andExpect(status().isNotFound());
            mvc.perform(put(p+"/minha/estado").header("Authorization","Bearer estranho").contentType("application/json")
                .content("{\"estado\":\"EMBARCADO\",\"versao\":0}")).andExpect(status().isNotFound());
        });
        autenticar("dono",motorista,()->{
            var r=json.readTree(mvc.perform(get(p+"/progresso").header("Authorization","Bearer dono"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            long revisao=r.get("revisao").asLong();
            assertEquals(1,r.get("indicesPendentes").get(0).asInt());
            mvc.perform(put(p+"/paradas/conclusao").header("Authorization","Bearer dono").contentType("application/json")
                .content("{\"revisao\":"+revisao+",\"indice\":1}")).andExpect(status().isConflict());
        });
        autenticar("passageiro",passageiro,()->{
            var r=json.readTree(mvc.perform(get(p+"/minha").header("Authorization","Bearer passageiro"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            fixture.put("registro",r);
            mvc.perform(get(p+"/minha/historico").header("Authorization","Bearer passageiro")).andExpect(status().isOk());
            var embarque=json.readTree(mvc.perform(put(p+"/minha/estado").header("Authorization","Bearer passageiro").contentType("application/json")
                .content("{\"estado\":\"EMBARCADO\",\"versao\":"+r.get("versao").asLong()+"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("EMBARCADO")).andReturn().getResponse().getContentAsString());
            fixture.put("embarque",embarque);
            mvc.perform(put(p+"/minha/estado").header("Authorization","Bearer passageiro").contentType("application/json")
                .content("{\"estado\":\"NAO_EMBARCOU\",\"versao\":"+r.get("versao").asLong()+"}")).andExpect(status().isConflict());
        });
        autenticar("dono",motorista,()->{
            var r=json.readTree(mvc.perform(get(p+"/progresso").header("Authorization","Bearer dono"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            long revisao=r.get("revisao").asLong();
            mvc.perform(put(p+"/paradas/conclusao").header("Authorization","Bearer dono").contentType("application/json")
                .content("{\"revisao\":"+revisao+",\"indice\":1}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.indicesPendentes[0]").value(2));
            mvc.perform(put(p+"/paradas/conclusao").header("Authorization","Bearer dono").contentType("application/json")
                .content("{\"revisao\":"+revisao+",\"indice\":1}")).andExpect(status().isConflict());
            mvc.perform(get(p+"/progresso").header("Authorization","Bearer dono")).andExpect(status().isOk())
                .andExpect(jsonPath("$.indicesPendentes[0]").value(2));
        });
        autenticar("passageiro",passageiro,()->{
            var embarque=(com.fasterxml.jackson.databind.JsonNode)fixture.get("embarque");
            var desembarque=json.readTree(mvc.perform(put(p+"/minha/estado").header("Authorization","Bearer passageiro").contentType("application/json")
                .content("{\"estado\":\"DESEMBARCADO\",\"versao\":"+embarque.get("versao").asLong()+"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DESEMBARCADO")).andReturn().getResponse().getContentAsString());
            fixture.put("desembarque",desembarque);
            fixture.put("historico",json.readTree(mvc.perform(get(p+"/minha/historico").header("Authorization","Bearer passageiro"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()));
        });
        // Só em CI de contrato; todos os dados desta execução são sintéticos.
        // Não exportar tokens, grants, UID Firebase ou credenciais.
        String destino=System.getenv("BEVANS_PASSAGEIRO_FIXTURE");
        if(destino!=null&&!destino.isBlank())json.writeValue(java.nio.file.Path.of(destino).toFile(),fixture);
    }
}
