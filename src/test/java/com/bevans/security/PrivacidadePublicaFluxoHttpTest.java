package com.bevans.security;

import com.bevans.dto.*;
import com.bevans.model.*;
import com.bevans.repository.*;
import com.bevans.service.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.firebase.auth.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.config.import=","app.firebase.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:privacidade-http;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect","spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.sql.init.mode=never"})
@AutoConfigureMockMvc
class PrivacidadePublicaFluxoHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Clock clock;
    @Autowired UsuarioRepository usuarios;
    @Autowired TurmaService turmas;
    @Autowired RotaPublicaService rotas;
    @Autowired EmbarqueService embarques;
    @Autowired ExcursaoService excursoes;
    @Autowired ConviteExcursaoService convites;
    @Autowired ConviteExcursaoRepository repoConvites;
    @Autowired InscricaoExcursaoService inscricoes;
    @Autowired ExecucaoExcursaoService execucoes;
    @Autowired PosicaoExcursaoService gps;
    @Autowired NotificacaoRepository notificacoes;

    private static final String NOME_A="FIXTURE_PARTICIPANTE_A", PIN_A="FIXTURE_PIN_PRIVADO_A",
        EMAIL_A="privado-a@test.invalid", LAT_A="-8.1234567", LON_A="-35.7654321";
    private static final String NOME_B="FIXTURE_PARTICIPANTE_B", PIN_B="FIXTURE_PIN_PRIVADO_B",
        EMAIL_B="privado-b@test.invalid", LAT_B="-8.2345678", LON_B="-35.8765432";
    private static final String[] PRIVADO_A={NOME_A,PIN_A,EMAIL_A,LAT_A,LON_A};
    private static final String[] PRIVADO_B={NOME_B,PIN_B,EMAIL_B,LAT_B,LON_B};
    private static final Set<String> CAMPOS_PRIVADOS=Set.of("telefone","telefonepessoal","email","cpf",
        "endereco","enderecoexato","enderecoresidencial","enderecocompleto","enderecoida","enderecovolta","contato");

    private Usuario usuario(String tipo) {
        String uid=UUID.randomUUID().toString();
        var u=new Usuario();u.setNome("Fixture "+uid);u.setFirebaseUid(uid);u.setTipo(tipo);
        u.setEmail(uid+"@test.invalid");u.setTelefone("FIXTURE_PHONE_"+uid);return usuarios.saveAndFlush(u);
    }
    private void campos(JsonNode node) {
        if(node.isObject())node.fields().forEachRemaining(e->{
            String campo=e.getKey().toLowerCase(Locale.ROOT).replace("_","");
            assertFalse(CAMPOS_PRIVADOS.contains(campo),"Campo pessoal em resposta: "+campo);
            campos(e.getValue());
        });
        else if(node.isArray())node.forEach(this::campos);
    }
    private JsonNode limpo(MvcResult result,String... marcadores) throws Exception {
        String raw=result.getResponse().getContentAsString();
        assertFalse(raw.isBlank(),"Resposta JSON esperada");
        return limpoRaw(raw,marcadores);
    }
    private JsonNode limpoRaw(String raw,String... marcadores) throws Exception {
        for(String marcador:marcadores)assertFalse(raw.contains(marcador),"Dado privado de fixture presente na resposta");
        JsonNode node=json.readTree(raw);assertNotNull(node);campos(node);return node;
    }
    private JsonNode semTerceiros(MvcResult result) throws Exception {
        limpo(result,PRIVADO_A);return limpo(result,PRIVADO_B);
    }
    private void semDadosSeHouverCorpo(MvcResult result) throws Exception {
        if(!result.getResponse().getContentAsString().isBlank())semTerceiros(result);
    }

    @Test void catalogoDetalheFavoritosENegativasNaoPublicamPinResidencial() throws Exception {
        var dono=usuario("MOTORISTA");var aluno=usuario("PASSAGEIRO");var outro=usuario("PASSAGEIRO");
        var t=new Turma();t.setNome("Fixture turma");t.setTurno("NOITE");t.setMotorista(dono);t.setCapacidade(12);
        var turma=turmas.criarTurma(t);
        var rota=rotas.criar(dono.getId(),new RotaPublicaRequest(turma.getId(),"Fixture rota","Caruaru",CategoriaRota.UNIVERSITARIA,
            ModoRota.FLEXIVEL,"Terminal",-8.2,-35.9,"Campus",-8.3,-36.0,null,null,null,
            EnumSet.allOf(DayOfWeek.class),LocalTime.of(7,0),LocalTime.of(18,0)));
        rotas.publicar(rota.id(),dono.getId(),true);
        var pedido=embarques.solicitar(rota.id(),aluno.getId(),new EmbarqueRequest(LocalDate.now(clock).plusDays(2),"IDA",
            null,PIN_A,Double.valueOf(LAT_A),Double.valueOf(LON_A),true,null));
        String detalhe="/rotas-publicas/"+rota.id();
        String catalogo="/rotas-publicas/catalogo",favoritos="/rotas-publicas/favoritas";
        FirebaseAuth auth=mock(FirebaseAuth.class);FirebaseToken decoded=mock(FirebaseToken.class);
        when(decoded.getUid()).thenReturn(outro.getFirebaseUid());when(auth.verifyIdToken("fixture-valido",true)).thenReturn(decoded);
        try(var scope=mockStatic(FirebaseAuth.class)){
            scope.when(FirebaseAuth::getInstance).thenReturn(auth);
            for(String path:List.of(catalogo,detalhe,favoritos)){
                semTerceiros(mvc.perform(get(path)).andExpect(status().isUnauthorized()).andReturn());
            }
            for(int fase=0;fase<2;fase++){
                if(fase==1)embarques.analisar(pedido.id(),dono.getId(),StatusEmbarque.APROVADO);
                var pagina=semTerceiros(mvc.perform(get(catalogo).param("q","Fixture rota").header("Authorization","Bearer fixture-valido")).andExpect(status().isOk()).andReturn());
                assertTrue(pagina.path("itens").isArray());
                assertTrue(java.util.stream.StreamSupport.stream(pagina.path("itens").spliterator(),false)
                    .anyMatch(n->n.path("id").asLong()==rota.id()));
                assertEquals(rota.id().longValue(),semTerceiros(mvc.perform(get(detalhe).header("Authorization","Bearer fixture-valido")).andExpect(status().isOk()).andReturn()).path("id").asLong());
                semTerceiros(mvc.perform(get("/embarques/minhas").header("Authorization","Bearer fixture-valido")).andExpect(status().isOk()).andReturn());
            }
            mvc.perform(put(detalhe+"/favorito").header("Authorization","Bearer fixture-valido")).andExpect(status().isNoContent());
            var lista=semTerceiros(mvc.perform(get(favoritos).header("Authorization","Bearer fixture-valido")).andExpect(status().isOk()).andReturn());
            assertTrue(java.util.stream.StreamSupport.stream(lista.path("itens").spliterator(),false).anyMatch(n->n.path("id").asLong()==rota.id()));
        }
    }

    private record Cenario(String uid,Long id,String convite){}
    private Cenario excursao(int capacidade){
        var dono=usuario("MOTORISTA");String uid=dono.getFirebaseUid();
        var e=excursoes.criar(uid,new ExcursaoRequest("Fixture excursao","Destino publico",-8.3,-35.3,
            "Origem operacional",-8.0,-35.0,clock.instant().plusSeconds(86400),null,capacidade,null));
        e=excursoes.publicar(e.id(),uid,e.versao());
        var convite=convites.emitir(e.id(),uid,clock.instant().plusSeconds(3600));
        assertEquals(32,Base64.getUrlDecoder().decode(convite.token()).length);
        return new Cenario(uid,e.id(),convite.token());
    }
    private String credencial(Cenario c) throws Exception {
        var res=mvc.perform(post("/publico/excursoes/credenciais").header("X-Convite",c.convite())).andExpect(status().isOk()).andReturn();
        String token=semTerceiros(res).path("token").asText();assertEquals(32,Base64.getUrlDecoder().decode(token).length);return token;
    }
    private record Participante(String token,long id){}
    private Participante inscrever(Cenario c,boolean a) throws Exception {
        String token=credencial(c);
        var dados=new InscricaoExcursaoRequest(a?NOME_A:NOME_B,a?EMAIL_A:EMAIL_B,null,a?PIN_A:PIN_B,
            Double.valueOf(a?LAT_A:LAT_B),Double.valueOf(a?LON_A:LON_B),true,true);
        var res=mvc.perform(post("/publico/excursoes/inscricoes").header("X-Convite",c.convite()).header("X-Inscricao",token)
            .contentType("application/json").content(json.writeValueAsString(dados))).andExpect(status().isOk()).andReturn();
        var body=limpo(res,a?PRIVADO_B:PRIVADO_A);limpo(res,EMAIL_A,EMAIL_B);
        assertEquals(dados.latitude().doubleValue(),body.path("latitude").asDouble());
        assertEquals(dados.longitude().doubleValue(),body.path("longitude").asDouble());
        long id=body.path("id").asLong();assertTrue(id>0);
        inscricoes.confirmar(c.id(),id,c.uid());
        return new Participante(token,id);
    }

    @Test void respostasPublicasDeExcursaoIsolamTitularesERejeitamAnonimos() throws Exception {
        var c=excursao(2);var a=inscrever(c,true);var b=inscrever(c,false);
        var outra=excursao(1);var cruzado=inscrever(outra,false);
        String base="/publico/excursoes";
        semTerceiros(mvc.perform(get(base+"/convite").header("X-Convite",c.convite())).andExpect(status().isOk()).andReturn());
        semTerceiros(mvc.perform(get(base+"/inscricao").param("inscricaoId",String.valueOf(a.id()))).andExpect(status().isNotFound()).andReturn());
        semTerceiros(mvc.perform(delete(base+"/inscricao")).andExpect(status().isNotFound()).andReturn());
        semTerceiros(mvc.perform(post(base+"/inscricoes").header("X-Convite",c.convite()).contentType("application/json")
            .content(json.writeValueAsString(new InscricaoExcursaoRequest(NOME_A,EMAIL_A,null,PIN_A,Double.valueOf(LAT_A),Double.valueOf(LON_A),true,true))))
            .andExpect(status().isNotFound()).andReturn());
        var minha=limpo(mvc.perform(get(base+"/inscricao").header("X-Inscricao",a.token())).andExpect(status().isOk()).andReturn(),PRIVADO_B);
        assertEquals(a.id(),minha.path("id").asLong());
        assertEquals(Double.parseDouble(LAT_A),minha.path("latitude").asDouble());
        var alheia=limpo(mvc.perform(get(base+"/inscricao").param("inscricaoId",String.valueOf(a.id())).header("X-Inscricao",b.token())).andExpect(status().isOk()).andReturn(),PRIVADO_A);
        assertEquals(b.id(),alheia.path("id").asLong());
        assertEquals(Double.parseDouble(LAT_B),alheia.path("latitude").asDouble());

        var x=execucoes.iniciar(c.id(),c.uid(),"IDA",false);
        String op=base+"/operacao/"+x.id();
        for(String endpoint:List.of(op+"/minha",op+"/minha/historico",op+"/localizacao",op+"/localizacao/eventos")){
            semTerceiros(mvc.perform(get(endpoint)).andExpect(status().isNotFound()).andReturn());
            semTerceiros(mvc.perform(get(endpoint).header("X-Inscricao",cruzado.token())).andExpect(status().isNotFound()).andReturn());
        }
        for(String endpoint:List.of(base+"/inscricao/execucoes",base+"/inscricao/notificacoes",base+"/inscricao/contato-motorista"))
            semTerceiros(mvc.perform(get(endpoint)).andExpect(status().isNotFound()).andReturn());
        var execs=semTerceiros(mvc.perform(get(base+"/inscricao/execucoes").header("X-Inscricao",a.token())).andExpect(status().isOk()).andReturn());
        assertEquals(x.id().longValue(),execs.get(0).path("id").asLong());
        assertEquals(0,semTerceiros(mvc.perform(get(base+"/inscricao/execucoes").header("X-Inscricao",cruzado.token())).andExpect(status().isOk()).andReturn()).size());

        var registro=limpo(mvc.perform(get(op+"/minha").header("X-Inscricao",a.token())).andExpect(status().isOk()).andReturn(),PRIVADO_B);
        assertEquals(a.id(),registro.path("inscricaoId").asLong());
        var outroRegistro=limpo(mvc.perform(get(op+"/minha").header("X-Inscricao",b.token())).andExpect(status().isOk()).andReturn(),PRIVADO_A);
        assertEquals(b.id(),outroRegistro.path("inscricaoId").asLong());
        String alteracao=json.writeValueAsString(new OperacaoDTO.Alteracao(EstadoOperacional.EMBARCADO,false,registro.path("versao").asLong(),null));
        for(String token:Arrays.asList(null,cruzado.token())){
            var req=put(op+"/minha/estado").contentType("application/json").content(alteracao);
            if(token!=null)req.header("X-Inscricao",token);
            semTerceiros(mvc.perform(req).andExpect(status().isNotFound()).andReturn());
        }
        var alterada=limpo(mvc.perform(put(op+"/minha/estado").header("X-Inscricao",a.token()).contentType("application/json").content(alteracao)).andExpect(status().isOk()).andReturn(),PRIVADO_B);
        assertEquals("EMBARCADO",alterada.path("estado").asText());
        assertTrue(semTerceiros(mvc.perform(get(op+"/minha/historico").header("X-Inscricao",a.token())).andExpect(status().isOk()).andReturn()).size()>0);
        assertEquals(0,semTerceiros(mvc.perform(get(op+"/minha/historico").header("X-Inscricao",b.token())).andExpect(status().isOk()).andReturn()).size());

        gps.enviar(x.id(),c.uid(),new PosicaoRequest("fixture-gps",-8.3,-35.3,clock.instant(),5.0,null));
        var posicao=semTerceiros(mvc.perform(get(op+"/localizacao").header("X-Inscricao",a.token())).andExpect(status().isOk()).andReturn());
        assertEquals("ATUALIZADA",posicao.path("estado").asText());
        assertEquals(-8.3,posicao.path("latitude").asDouble());
        var sse=mvc.perform(get(op+"/localizacao/eventos").header("X-Inscricao",a.token())).andExpect(status().isOk()).andExpect(request().asyncStarted()).andReturn();
        try{
            String raw=sse.getResponse().getContentAsString();
            String evento=raw.lines().filter(l->l.startsWith("data:")).findFirst().orElseThrow().substring(5).trim();
            limpoRaw(evento,PRIVADO_A);limpoRaw(evento,PRIVADO_B);
            assertEquals(x.id().longValue(),json.readTree(evento).path("execucaoId").asLong());
        }finally{sse.getRequest().getAsyncContext().complete();}

        var n=new Notificacao();n.inscricaoId=a.id();n.tipo="FIXTURE";n.contextoTipo="EXCURSAO";n.contextoId=c.id();
        n.chave=UUID.randomUUID().toString();n.titulo="FIXTURE_NOTIFICACAO_A";n.mensagem="Mensagem sintetica";n.criadaEm=clock.instant();n=notificacoes.saveAndFlush(n);
        var lista=semTerceiros(mvc.perform(get(base+"/inscricao/notificacoes").header("X-Inscricao",a.token())).andExpect(status().isOk()).andReturn());
        assertTrue(java.util.stream.StreamSupport.stream(lista.path("content").spliterator(),false).anyMatch(v->v.path("titulo").asText().equals("FIXTURE_NOTIFICACAO_A")));
        limpo(mvc.perform(get(base+"/inscricao/notificacoes").header("X-Inscricao",b.token())).andExpect(status().isOk()).andReturn(),"FIXTURE_NOTIFICACAO_A");
        String ler=base+"/inscricao/notificacoes/"+n.id+"/leitura";
        semTerceiros(mvc.perform(put(ler)).andExpect(status().isNotFound()).andReturn());
        semTerceiros(mvc.perform(put(ler).header("X-Inscricao",b.token())).andExpect(status().isNotFound()).andReturn());
        semDadosSeHouverCorpo(mvc.perform(put(ler).header("X-Inscricao",a.token())).andExpect(status().isOk()).andReturn());
        semTerceiros(mvc.perform(get(base+"/inscricao/contato-motorista").header("X-Inscricao",a.token())).andExpect(status().isNotFound()).andReturn());
        var cancelada=limpo(mvc.perform(delete(base+"/inscricao").header("X-Inscricao",cruzado.token())).andExpect(status().isOk()).andReturn(),PRIVADO_A);
        assertEquals("CANCELADA",cancelada.path("estado").asText());
        assertEquals(cruzado.id(),cancelada.path("id").asLong());
    }

    @Test void conviteInexistenteExpiradoERevogadoTemRespostaUniforme() throws Exception {
        var c=excursao(2);
        var revogado=convites.emitir(c.id(),c.uid(),clock.instant().plusSeconds(3600));
        convites.revogar(c.id(),revogado.convite().id(),c.uid());
        var exp=convites.emitir(c.id(),c.uid(),clock.instant().plusSeconds(3600));
        var e=repoConvites.findById(exp.convite().id()).orElseThrow();
        e.criar(e.getExcursao(),e.getTokenHash(),clock.instant().minusSeconds(1),e.getCriadoEm());repoConvites.saveAndFlush(e);
        String inexistente=TokensExcursao.gerar();
        for(String endpoint:List.of("/publico/excursoes/convite","/publico/excursoes/credenciais")){
            ObjectNode anterior=null;
            for(String token:List.of(inexistente,exp.token(),revogado.token())){
                var req=endpoint.endsWith("convite")?get(endpoint):post(endpoint);
                var res=mvc.perform(req.header("X-Convite",token)).andExpect(status().isNotFound()).andReturn();
                ObjectNode corpo=(ObjectNode)limpo(res,token);corpo.remove("timestamp");
                if(anterior!=null)assertEquals(anterior,corpo);anterior=corpo;
            }
        }
    }

    @Test void catalogoCursorNaoPulaItensQuandoUmaPublicacaoAnteriorSai() throws Exception {
        var dono=usuario("MOTORISTA");var aluno=usuario("PASSAGEIRO");
        String busca="Cursor fixture "+UUID.randomUUID();
        List<Long> ids=new ArrayList<>();
        for(int i=0;i<4;i++){
            var t=new Turma();t.setNome("Fixture cursor");t.setTurno("NOITE");t.setMotorista(dono);t.setCapacidade(12);
            var turma=turmas.criarTurma(t);
            var rota=rotas.criar(dono.getId(),new RotaPublicaRequest(turma.getId(),busca+" "+i,"Caruaru",CategoriaRota.UNIVERSITARIA,
                ModoRota.FLEXIVEL,i==3?"Outro ponto":"Terminal",-8.2,-35.9,"Campus",-8.3,-36.0,null,null,null,
                EnumSet.allOf(DayOfWeek.class),LocalTime.of(7,0),LocalTime.of(18,0)));
            rotas.publicar(rota.id(),dono.getId(),true);ids.add(rota.id());
        }
        String endpoint="/rotas-publicas/catalogo/cursor";
        semTerceiros(mvc.perform(get(endpoint)).andExpect(status().isUnauthorized()).andReturn());
        FirebaseAuth auth=mock(FirebaseAuth.class);FirebaseToken decoded=mock(FirebaseToken.class);
        when(decoded.getUid()).thenReturn(aluno.getFirebaseUid());when(auth.verifyIdToken("fixture-cursor",true)).thenReturn(decoded);
        try(var scope=mockStatic(FirebaseAuth.class)){
            scope.when(FirebaseAuth::getInstance).thenReturn(auth);
            var primeira=semTerceiros(mvc.perform(get(endpoint).param("q",busca).param("cidade","Caruaru").param("destino","Campus").param("turno","NOITE").param("categoria","UNIVERSITARIA").param("data","2026-12-07").param("somenteComVagas","true").param("origem","terminal").param("modo","FLEXIVEL").param("tamanho","2")
                .header("Authorization","Bearer fixture-cursor")).andExpect(status().isOk()).andReturn());
            assertEquals(2,primeira.path("itens").size());
            assertEquals(ids.get(0).longValue(),primeira.path("itens").get(0).path("id").asLong());
            assertEquals(ids.get(1).longValue(),primeira.path("itens").get(1).path("id").asLong());
            assertEquals("Terminal",primeira.path("itens").get(0).path("origem").asText());
            assertEquals(ids.get(1).longValue(),primeira.path("proximoCursor").asLong());
            rotas.publicar(ids.get(0),dono.getId(),false);
            var segunda=semTerceiros(mvc.perform(get(endpoint).param("q",busca).param("cidade","Caruaru").param("destino","Campus").param("turno","NOITE").param("categoria","UNIVERSITARIA").param("data","2026-12-07").param("somenteComVagas","true").param("origem","terminal").param("modo","FLEXIVEL").param("tamanho","2")
                .param("cursor",primeira.path("proximoCursor").asText()).header("Authorization","Bearer fixture-cursor")).andExpect(status().isOk()).andReturn());
            assertEquals(1,segunda.path("itens").size());
            assertEquals(ids.get(2).longValue(),segunda.path("itens").get(0).path("id").asLong());
            assertTrue(segunda.path("proximoCursor").isNull());
            mvc.perform(get(endpoint).param("cursor","-1").header("Authorization","Bearer fixture-cursor")).andExpect(status().isBadRequest());
            mvc.perform(get(endpoint).param("tamanho","51").header("Authorization","Bearer fixture-cursor")).andExpect(status().isBadRequest());
            var legado=semTerceiros(mvc.perform(get("/rotas-publicas/catalogo").param("q",busca).param("cidade","Caruaru")
                .param("destino","Campus").param("turno","NOITE").param("categoria","UNIVERSITARIA").param("dia","MONDAY")
                .param("somenteComVagas","true").param("pagina","0").param("tamanho","2")
                .header("Authorization","Bearer fixture-cursor")).andExpect(status().isOk()).andReturn());
            assertEquals(3,legado.path("total").asInt());
            assertEquals(0,legado.path("pagina").asInt(-1));
            assertEquals(2,legado.path("tamanho").asInt());
            assertEquals(2,legado.path("totalPaginas").asInt());
            assertFalse(legado.has("proximoCursor"));
            assertEquals(2,legado.path("itens").size());
            assertEquals(ids.get(1).longValue(),legado.path("itens").get(0).path("id").asLong());
            assertEquals(ids.get(2).longValue(),legado.path("itens").get(1).path("id").asLong());
            var ultima=semTerceiros(mvc.perform(get("/rotas-publicas/catalogo").param("q",busca).param("pagina","1").param("tamanho","2")
                .header("Authorization","Bearer fixture-cursor")).andExpect(status().isOk()).andReturn());
            assertEquals(1,ultima.path("itens").size());
            assertEquals(ids.get(3).longValue(),ultima.path("itens").get(0).path("id").asLong());
        }
    }
}
