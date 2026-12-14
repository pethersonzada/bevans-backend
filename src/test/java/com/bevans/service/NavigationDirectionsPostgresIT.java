package com.bevans.service;

import com.bevans.controller.MapboxGatewayController;
import com.bevans.dto.OrdemRoteiroDTO;
import com.bevans.dto.PosicaoRequest;
import com.bevans.exception.GlobalExceptionHandler;
import com.bevans.security.AccessPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.*;
import java.nio.file.*;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Exercita o endpoint e os serviços reais, com PostgreSQL descartável e apenas HTTP Mapbox simulado. */
@Testcontainers
class NavigationDirectionsPostgresIT extends OperacaoIntegrationTest {
    @Container static final PostgreSQLContainer<?> PG=new PostgreSQLContainer<>("postgres:16");
    @DynamicPropertySource static void postgres(DynamicPropertyRegistry r)throws Exception{
        String url=PG.getJdbcUrl();
        try(var c=DriverManager.getConnection(url,PG.getUsername(),PG.getPassword())){
            ScriptUtils.executeSqlScript(c,new FileSystemResource("src/test/resources/sql/main-1a24bb3-schema.sql"));
            ScriptUtils.executeSqlScript(c,new FileSystemResource("scripts/sql/001_viagem_ativa_unica.sql"));
            try(var scripts=Files.list(Path.of("docs/migrations"))){
                for(var p:scripts.filter(x->x.toString().endsWith(".sql")).sorted().toList())
                    ScriptUtils.executeSqlScript(c,new FileSystemResource(p));
            }
        }
        r.add("spring.datasource.url",()->url);r.add("spring.datasource.username",PG::getUsername);
        r.add("spring.datasource.password",PG::getPassword);r.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
        r.add("spring.jpa.database-platform",()->"org.hibernate.dialect.PostgreSQLDialect");
        r.add("spring.jpa.hibernate.ddl-auto",()->"validate");
    }

    @Autowired OrcamentoMatrizViaria orcamento;
    @Autowired AccessPolicy access;
    @Autowired JdbcTemplate jdbc;
    private final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    private final Queue<HttpRequest> requests=new ConcurrentLinkedQueue<>();
    private final AtomicInteger statusMapbox=new AtomicInteger(200);
    private final AtomicBoolean timeout=new AtomicBoolean();
    private final CountDownLatch primeiroHttp=new CountDownLatch(1);
    private volatile CountDownLatch entradasHttp=new CountDownLatch(0);
    private volatile CompletableFuture<Void> liberarHttp=CompletableFuture.completedFuture(null);
    private volatile CountDownLatch todosNoFluxoHttp=new CountDownLatch(0);
    private MockMvc mvc;
    private HttpClient httpTeste;
    private boolean ensaioCruzado=false;
    private JsonNode primeiraOrigemCruzada;
    private record ViagemTeste(Long id,String uid,Cenario c){}
    private record Resposta(int status,String retry,String cacheControl,JsonNode corpo){
        String campo(String nome){return corpo.path(nome).asText(null);}
        long espera(){return corpo.path("retryAfterSegundos").asLong(-1);}
    }

    @SuppressWarnings("unchecked")
    private void preparar(int dia){
        ((Relogio)clock).agora=Instant.parse("2027-01-%02dT15:00:00Z".formatted(dia));
        var http=mock(HttpClient.class);
        httpTeste=http;
        when(http.sendAsync(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
            .thenAnswer(inv->{
                HttpRequest req=inv.getArgument(0);
                requests.add(req);primeiroHttp.countDown();entradasHttp.countDown();
                assertTrue(todosNoFluxoHttp.await(30,TimeUnit.SECONDS),"Todos os pedidos devem entrar no fluxo antes da resposta HTTP");
                if(timeout.get())return CompletableFuture.<HttpResponse<String>>failedFuture(new HttpTimeoutException("timeout simulado"));
                HttpResponse<String> resp=mock(HttpResponse.class);
                int status=ensaioCruzado && requests.size()==2 ? 503 : statusMapbox.get();
                when(resp.statusCode()).thenReturn(status);
                when(resp.headers()).thenReturn(HttpHeaders.of(Map.of(),(a,b)->true));
                String path=req.uri().getPath();
                int n=path.substring(path.lastIndexOf('/')+1).split(";").length;
                var body=json.createObjectNode();body.put("code",status==200?"Ok":"InvalidInput");
                var rota=body.putArray("routes").addObject();
                // Stub válido pelo mesmo contrato geométrico do cliente.
                var coordenadasStub=json.createArrayNode();
                for(String par:path.substring(path.lastIndexOf('/')+1).split(";")){
                    var xy=par.split(",");coordenadasStub.addArray().add(Double.parseDouble(xy[0])).add(Double.parseDouble(xy[1]));
                }
                rota.putObject("geometry").put("type","LineString").set("coordinates",coordenadasStub);
                var legs=rota.putArray("legs");var pontos=body.putArray("waypoints");
                for(int i=0;i<n;i++){
                    pontos.addObject().set("location",coordenadasStub.get(i));
                    if(i>0)legs.addObject().put("duration",10);
                }
                if(ensaioCruzado){
                    var coordenadas=json.createArrayNode();
                    for(String par:path.substring(path.lastIndexOf('/')+1).split(";")){
                        var xy=par.split(",");coordenadas.addArray().add(Double.parseDouble(xy[0])).add(Double.parseDouble(xy[1]));
                    }
                    if(requests.size()==1)primeiraOrigemCruzada=coordenadas.get(0).deepCopy();
                    if(requests.size()==3)coordenadas.set(0,primeiraOrigemCruzada);
                    body=json.createObjectNode();body.put("code",status==200?"Ok":"InvalidInput");
                    rota=body.putArray("routes").addObject();rota.putObject("geometry").put("type","LineString").set("coordinates",coordenadas);
                    legs=rota.putArray("legs");pontos=body.putArray("waypoints");
                    for(int i=0;i<coordenadas.size();i++){
                        pontos.addObject().set("location",coordenadas.get(i));
                        if(i>0){
                            var steps=legs.addObject().put("duration",90).putArray("steps");
                            var seguir=steps.addObject();seguir.putObject("geometry").putArray("coordinates").add(coordenadas.get(i-1)).add(coordenadas.get(i));
                            seguir.putObject("maneuver").put("type","depart").put("instruction","Siga").set("location",coordenadas.get(i-1));
                            var chegar=steps.addObject();chegar.putObject("geometry").putArray("coordinates").add(coordenadas.get(i)).add(coordenadas.get(i));
                            chegar.putObject("maneuver").put("type","arrive").put("instruction","Chegue à parada").set("location",coordenadas.get(i));
                        }
                    }
                }
                when(resp.body()).thenReturn(body.toString());
                return liberarHttp.thenApply(ignored->resp);
            });
        var gateway=new MapboxGateway(service,orcamento,true,"token-sintetico",http,clock);
        mvc=MockMvcBuilders.standaloneSetup(new MapboxGatewayController(gateway,access))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();
    }
    private void avancar(long segundos){((Relogio)clock).agora=clock.instant().plusSeconds(segundos);}
    private ViagemTeste viagem(boolean extra){
        var c=cenario();if(extra)passageiroAdicional(c,-8.17);
        var id=iniciar(c,"IDA");String uid=c.dono().getFirebaseUid();
        gpsViagem.enviar(id,uid,new PosicaoRequest("fix-inicial",-8.05,-35.05,clock.instant(),5.0,0.0));
        return new ViagemTeste(id,uid,c);
    }
    private MapboxGatewayController.Origem origem(double lat,double heading){
        return new MapboxGatewayController.Origem(lat,-35.05,5.0,heading,4.0,clock.instant());
    }
    private Resposta chamar(ViagemTeste v,String uid,long revisao,int inicio,int fim,MapboxGatewayController.Origem origem,UUID requestId)throws Exception{
        return chamar(v,uid,revisao,inicio,fim,origem,requestId,MapboxGateway.Tentativa.PADRAO);
    }
    private Resposta chamar(ViagemTeste v,String uid,long revisao,int inicio,int fim,MapboxGatewayController.Origem origem,UUID requestId,
            MapboxGateway.Tentativa tentativa)throws Exception{
        var ctx=SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(uid,null,List.of()));
        SecurityContextHolder.setContext(ctx);
        try{
            var p=json.createObjectNode().put("revisao",revisao).put("inicio",inicio).put("fim",fim).put("tentativa",tentativa.name());
            if(origem!=null)p.set("origem",json.valueToTree(origem));
            if(requestId!=null)p.put("requestId",requestId.toString());
            var r=mvc.perform(post("/viagens/{id}/directions",v.id()).contentType("application/json").content(p.toString())).andReturn().getResponse();
            return new Resposta(r.getStatus(),r.getHeader("Retry-After"),r.getHeader("Cache-Control"),json.readTree(r.getContentAsString()));
        }finally{SecurityContextHolder.clearContext();}
    }
    private Resposta chamar(ViagemTeste v,double heading)throws Exception{
        return chamar(v,v.uid(),0,1,2,origem(-8.05,heading),UUID.randomUUID());
    }
    private long consultas(ViagemTeste v){
        return jdbc.queryForObject("SELECT COALESCE((SELECT consultas FROM mapbox_navegacao WHERE viagem_id=?),0)",Long.class,v.id());
    }
    private long global(){
        return jdbc.queryForObject("SELECT COALESCE((SELECT quantidade FROM consumo_mapbox_diario WHERE dia=? AND produto='DIRECTIONS'),0)",Long.class,java.sql.Date.valueOf(LocalDate.now(clock)));
    }
    private void viaria(Resposta r){assertEquals(200,r.status());assertEquals("VIARIA",r.campo("estado"),"Rota viária esperada");}
    private void bloqueada(Resposta r){
        assertEquals(200,r.status(),"Preservar contrato HTTP LOCAL");
        assertEquals("LOCAL",r.campo("estado"));assertEquals("EmCurso",r.campo("codigo"));
        assertEquals(12L,r.espera(),"Retry-After deve refletir reposição, não cooldown de 15s");
        assertEquals("12",r.retry());
    }

    @Test void t01OrigemClienteEBearingsSemSobrescreverTelemetria()throws Exception{
        preparar(1);var v=viagem(false);avancar(20);
        var r=chamar(v,v.uid(),0,1,2,origem(-8.0501,94),UUID.randomUUID(),MapboxGateway.Tentativa.RAIO);
        viaria(r);assertEquals(1,requests.size());
        var url=requests.element().uri();
        assertAll(
            ()->assertTrue(url.getPath().contains("/-35.05,-8.0501;"),"Origem da chamada deve ser a amostra do cliente"),
            ()->assertTrue(url.getQuery().contains("bearings=94,45;;"),"Bearings deve preencher somente a primeira coordenada"),
            ()->assertEquals("CLIENTE",r.campo("origemUsada")),
            ()->assertEquals("MAPBOX",r.campo("fonte")),
            ()->assertNull(r.campo("motivoFallback")),
            ()->assertTrue(gpsViagem.consultar(v.id(),v.uid()).latitude()==-8.05,"Telemetria oficial deve permanecer intacta"));
    }

    @ParameterizedTest @ValueSource(strings={"EXPIRADA","FUTURA","FORA_TERRITORIO","PRECISAO_BAIXA","PRECISAO_NULA","SALTO_IMPLAUSIVEL","AUSENTE"})
    void t02FallbackOrigemInvalida(String motivo)throws Exception{
        int dia=2+List.of("EXPIRADA","FUTURA","FORA_TERRITORIO","PRECISAO_BAIXA","PRECISAO_NULA","SALTO_IMPLAUSIVEL","AUSENTE").indexOf(motivo);
        preparar(dia);var v=viagem(false);
        var agora=clock.instant();
        var o=switch(motivo){
            case "EXPIRADA"->new MapboxGatewayController.Origem(-8.05,-35.05,5.0,94.0,4.0,agora.minusSeconds(16));
            case "FUTURA"->new MapboxGatewayController.Origem(-8.05,-35.05,5.0,94.0,4.0,agora.plusSeconds(6));
            case "FORA_TERRITORIO"->new MapboxGatewayController.Origem(40.0,-74.0,5.0,94.0,4.0,agora);
            case "PRECISAO_BAIXA"->new MapboxGatewayController.Origem(-8.05,-35.05,56.0,94.0,4.0,agora);
            case "PRECISAO_NULA"->new MapboxGatewayController.Origem(-8.05,-35.05,null,94.0,4.0,agora);
            case "SALTO_IMPLAUSIVEL"->new MapboxGatewayController.Origem(-8.08,-35.05,5.0,94.0,4.0,agora);
            default->null;
        };
        var r=chamar(v,v.uid(),0,1,2,o,UUID.randomUUID());viaria(r);
        assertEquals(1,requests.size());
        assertAll(()->assertEquals("TELEMETRIA",r.campo("origemUsada")),
            ()->assertEquals("PRECISAO_NULA".equals(motivo)?"PRECISAO_BAIXA":motivo,r.campo("motivoFallback")),
            ()->assertTrue(requests.element().uri().getPath().contains("/-35.05,-8.05;"),"Fallback deve usar GPS oficial"),
            ()->assertFalse(requests.element().uri().getQuery().contains("bearings="),"Rumo inválido não deve ser usado"));
    }

    @Test void t03PayloadLegado()throws Exception{
        preparar(9);var v=viagem(false);
        var r=chamar(v,v.uid(),0,1,2,null,null);viaria(r);
        assertEquals("Ok",r.campo("codigo"));assertEquals(0L,r.corpo().path("revisao").asLong());
        assertEquals(1L,r.corpo().path("consultasDirections").asLong());
        assertEquals("Ok",r.corpo().path("dados").path("code").asText());
        assertEquals("no-store",r.cacheControl());assertEquals(1,requests.size());
        assertTrue(requests.element().uri().getPath().contains("/-35.05,-8.05;"),"Contrato legado usa GPS oficial");
        assertFalse(requests.element().uri().getQuery().contains("bearings="));
        if(r.espera()>0)assertEquals(Long.toString(r.espera()),r.retry());
    }

    @Test void t04RajadaEReposicaoExata()throws Exception{
        preparar(10);var v=viagem(false);
        var a=chamar(v,0);var b=chamar(v,40);var c=chamar(v,80);var d=chamar(v,120);
        assertAll(()->viaria(a),()->viaria(b),()->viaria(c),()->bloqueada(d),
            ()->assertEquals(3,requests.size(),"Três requisições distintas chegam ao Mapbox"));
        avancar(12);viaria(chamar(v,120));assertEquals(4,requests.size());
    }

    @Test void t05ConcorrenciaDezThreadsVinteRodadas()throws Exception{
        preparar(11);
        try(var pool=Executors.newFixedThreadPool(10)){
            for(int rodada=0;rodada<20;rodada++){
                var v=viagem(false);int antes=requests.size();Instant congelado=clock.instant();
                var ready=new CountDownLatch(10);var go=new CountDownLatch(1);
                List<Future<Resposta>> fs=new ArrayList<>();
                for(int i=0;i<10;i++){final double heading=i*30;
                    fs.add(pool.submit(()->{ready.countDown();if(!go.await(10,TimeUnit.SECONDS))throw new AssertionError("Barreira");
                        return chamar(v,heading);}));
                }
                assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();
                int ok=0,negadas=0;
                for(var f:fs){var r=f.get(30,TimeUnit.SECONDS);if("VIARIA".equals(r.campo("estado")))ok++;
                    else if("EmCurso".equals(r.campo("codigo")))negadas++;}
                assertEquals(congelado,clock.instant(),"Clock congelado durante a concorrência");
                assertEquals(3,ok,"Exatamente três autorizações concorrentes na rodada "+rodada);
                assertEquals(7,negadas,"Exatamente sete bloqueios na rodada "+rodada);
                assertEquals(3,requests.size()-antes);assertEquals(3,consultas(v));
            }
        }
        assertEquals(60L,global());
    }

    @Test void t06CacheEspacialNaoConsome()throws Exception{
        preparar(12);var v=viagem(false);
        viaria(chamar(v,94));long g=global();
        var r=chamar(v,v.uid(),0,1,2,origem(-8.05001,98),UUID.randomUUID());
        assertAll(()->viaria(r),()->assertEquals("CACHE",r.campo("fonte")),
            ()->assertEquals(1,requests.size()),()->assertEquals(1L,consultas(v)),()->assertEquals(g,global()));
    }


    @Test void origemDeslocadaMesmoRequestIdExigeNovaIdentidade() throws Exception {
        preparar(28);var v=viagem(false);var id=UUID.randomUUID();
        var r1=chamar(v,v.uid(),0,1,2,origem(-8.05,94),id);
        viaria(r1);
        avancar(4);
        var conflito=chamar(v,v.uid(),0,1,2,origem(-8.0505,94),id);
        assertEquals("RequestIdConflitante",conflito.campo("codigo"));
        assertEquals(1,requests.size());assertEquals(1L,consultas(v));
        var novo=UUID.randomUUID();
        var r2=chamar(v,v.uid(),0,1,2,origem(-8.0505,94),novo);
        viaria(r2);
        assertAll(()->assertEquals(2,requests.size()),
            ()->assertEquals(2L,consultas(v)),
            ()->assertEquals(-8.0505,r2.corpo().path("origemEfetiva").path("latitude").asDouble(),0.0000001),
            ()->assertEquals(-8.05,r1.corpo().path("origemEfetiva").path("latitude").asDouble(),0.0000001));
        assertEquals(r2,chamar(v,v.uid(),0,1,2,origem(-8.0505,94),novo));
        assertEquals(2,requests.size());
    }

    @Test void cacheEspacialPreservaOrigemRealDaGeometria() throws Exception {
        preparar(29);var v=viagem(false);
        var original=chamar(v,v.uid(),0,1,2,origem(-8.05,94),UUID.randomUUID());
        viaria(original);
        var cache=chamar(v,v.uid(),0,1,2,origem(-8.05001,98),UUID.randomUUID());
        viaria(cache);
        assertAll(()->assertEquals("CACHE",cache.campo("fonte")),
            ()->assertEquals(original.corpo().path("origemEfetiva"),cache.corpo().path("origemEfetiva")),
            ()->assertEquals(-8.05,cache.corpo().path("origemEfetiva").path("latitude").asDouble(),0.0000001),
            ()->assertEquals(94,cache.corpo().path("origemEfetiva").path("heading").asInt()),
            ()->assertEquals(1,requests.size()));
    }

    @Test void t07IsolamentoViagemTrechoRevisao()throws Exception{
        preparar(13);var a=viagem(true);var b=viagem(true);
        var r1=chamar(a,94);var r2=chamar(b,94);
        var r3=chamar(a,a.uid(),0,1,3,origem(-8.05,94),UUID.randomUUID());
        assertAll(()->viaria(r1),()->viaria(r2),()->viaria(r3),
            ()->assertEquals("MAPBOX",r2.campo("fonte"),"Não reutilizar cache de outra viagem"),
            ()->assertEquals("MAPBOX",r3.campo("fonte"),"Outro trecho exige nova rota"));
        var ordem=service.ordemAtiva(a.id(),a.uid());
        var snap=service.snapshotViagem(a.id(),a.uid());
        var chaves=new ArrayList<>(SequenciaOperacional.chaves(snap.roteiro()));
        Collections.swap(chaves,1,2);
        service.salvarOrdemAtiva(a.id(),a.uid(),new OrdemRoteiroDTO.Pedido(ordem.versao(),chaves,"SALVAR"));
        long revisao=service.snapshotViagem(a.id(),a.uid()).painel().ordemRevisao();
        assertTrue(revisao>0);
        var r4=chamar(a,a.uid(),revisao,1,2,origem(-8.05,94),UUID.randomUUID());
        viaria(r4);assertEquals("MAPBOX",r4.campo("fonte"));assertEquals(4,requests.size());
    }

    @Test void t08SingleFlightEIdempotencia()throws Exception{
        preparar(14);var v=viagem(false);UUID id=UUID.randomUUID();
        int n=5;
        var iniciou=new CountDownLatch(n);
        var todosNoFluxo=new CountDownLatch(n);
        todosNoFluxoHttp=todosNoFluxo;
        liberarHttp=new CompletableFuture<>();
        assertEquals(0,requests.size(),"Cache e HTTP ainda frios");
        assertEquals(0L,consultas(v));
        var threads=new AtomicReferenceArray<Thread>(n);
        List<Future<Resposta>> fs=new ArrayList<>();
        try(var pool=Executors.newFixedThreadPool(n)){
            try{
                for(int i=0;i<n;i++){
                    final int indice=i;
                    fs.add(pool.submit(()->{
                        threads.set(indice,Thread.currentThread());
                        iniciou.countDown();
                        return chamar(v,v.uid(),0,1,2,origem(-8.05,94),id);
                    }));
                }
                assertTrue(primeiroHttp.await(10,TimeUnit.SECONDS));
                assertTrue(iniciou.await(10,TimeUnit.SECONDS));
                // A entrada na tarefa não prova concorrência: a autorização ainda pode
                // estar no PostgreSQL. Observe cada pedido já aguardando no fluxo real.
                // O mock mantém todas as respostas HTTP bloqueadas até essa confirmação.
                boolean[] observados=new boolean[n];
                long limite=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
                while(todosNoFluxo.getCount()>0&&System.nanoTime()<limite){
                    for(int i=0;i<n;i++){
                        if(observados[i])continue;
                        var pilha=Arrays.asList(threads.get(i).getStackTrace());
                        boolean singleFlight=pilha.stream().anyMatch(e->
                            e.getClassName().equals(NavigationRouteCache.class.getName())&&e.getMethodName().equals("singleFlight"));
                        boolean esperaCompartilhada=pilha.stream().anyMatch(e->
                            e.getClassName().equals(CompletableFuture.class.getName())&&e.getMethodName().equals("join"));
                        boolean esperaHttp=pilha.stream().anyMatch(e->
                            e.getClassName().equals(MapboxGateway.class.getName())&&e.getMethodName().equals("enviar"))
                            &&pilha.stream().anyMatch(e->e.getClassName().equals(CountDownLatch.class.getName())&&e.getMethodName().equals("await"));
                        // Sem compartilhamento, pedidos excedentes podem terminar
                        // degradados pelo bucket; as asserções abaixo também os rejeitam.
                        if((singleFlight&&(esperaCompartilhada||esperaHttp))||fs.get(i).isDone()){
                            observados[i]=true;
                            todosNoFluxo.countDown();
                        }
                    }
                    if(todosNoFluxo.getCount()>0)todosNoFluxo.await(1,TimeUnit.MILLISECONDS);
                }
                assertEquals(0L,todosNoFluxo.getCount(),"Todos os cinco pedidos devem alcançar o fluxo antes de liberar HTTP");
                liberarHttp.complete(null);
                var r1=fs.get(0).get(30,TimeUnit.SECONDS);var r2=fs.get(1).get(30,TimeUnit.SECONDS);
                List<Resposta> resultados=new ArrayList<>();
                resultados.add(r1);resultados.add(r2);
                for(int i=2;i<n;i++)resultados.add(fs.get(i).get(30,TimeUnit.SECONDS));
                assertEquals(1,requests.size(),"Single-flight: só uma chamada");
                assertAll(()->viaria(r1),()->viaria(r2),()->assertEquals(1,requests.size(),"Single-flight: só uma chamada"),
                    ()->assertEquals(1L,consultas(v)));
                for(var resultado:resultados){
                    viaria(resultado);
                    assertEquals(r1,resultado,"Todos os pedidos concorrentes devem receber a mesma resposta");
                }
            }finally{
                while(todosNoFluxo.getCount()>0)todosNoFluxo.countDown();
                liberarHttp.complete(null);
            }
        }
        long g=global();var repetida=chamar(v,v.uid(),0,1,2,origem(-8.05,94),id);
        viaria(repetida);assertEquals(1,requests.size());assertEquals(g,global());assertEquals(1L,consultas(v));
        var conflito=chamar(v,v.uid(),0,1,2,origem(-8.05,120),id);
        assertEquals("RequestIdConflitante",conflito.campo("codigo"));
        assertEquals(1,requests.size());assertEquals(g,global());assertEquals(1L,consultas(v));
    }

    @Test void t08FalhaNaoPrendeRequestId()throws Exception{
        preparar(15);var v=viagem(false);UUID id=UUID.randomUUID();
        statusMapbox.set(503);
        assertEquals("Servidor",chamar(v,v.uid(),0,1,2,origem(-8.05,94),id).campo("codigo"));
        statusMapbox.set(200);
        var retry=chamar(v,v.uid(),0,1,2,origem(-8.05,94),id);
        viaria(retry);assertEquals(2,requests.size(),"Falha não pode prender o requestId nem entrar no cache");
    }

    @Test void duasInstanciasCompartilhamLeaseEReciboSemPersistirRota() throws Exception {
        preparar(30);var v=viagem(false);var id=UUID.randomUUID();
        var leaseA=new NavigationDistributedLease(jdbc,true);
        var leaseB=new NavigationDistributedLease(jdbc,true);
        var a=new MapboxGateway(service,orcamento,true,"token-sintetico",httpTeste,clock,leaseA);
        var b=new MapboxGateway(service,orcamento,true,"token-sintetico",httpTeste,clock,leaseB);
        liberarHttp=new CompletableFuture<>();
        var pos=origem(-8.05,94);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            var lider=pool.submit(()->a.navegar(v.id(),v.uid(),0,1,2,MapboxGateway.Tentativa.RAIO,pos,id));
            try{
                assertTrue(primeiroHttp.await(5,TimeUnit.SECONDS));
                var concorrente=b.navegar(v.id(),v.uid(),0,1,2,MapboxGateway.Tentativa.RAIO,pos,id);
                assertEquals("EmCurso",concorrente.codigo());
                assertEquals(1,requests.size());
            }finally{liberarHttp.complete(null);}
            assertEquals("VIARIA",lider.get(10,TimeUnit.SECONDS).estado());
        }
        var replay=b.navegar(v.id(),v.uid(),0,1,2,MapboxGateway.Tentativa.RAIO,pos,id);
        assertEquals("ReplayIndisponivel",replay.codigo());
        assertNull(replay.dados());
        assertEquals(1L,consultas(v));
        assertEquals(1,requests.size());
        assertEquals("VIARIA",a.navegar(v.id(),v.uid(),0,1,2,MapboxGateway.Tentativa.RAIO,pos,id).estado());
        // Processo recém-criado não pode reusar UUID mesmo quando a origem
        // efetiva seria igual. Timestamp e velocidade fazem parte da intenção.
        var reiniciado=new MapboxGateway(service,orcamento,true,"token-sintetico",httpTeste,clock,new NavigationDistributedLease(jdbc,true));
        for(var alterada:List.of(
            new MapboxGatewayController.Origem(pos.latitude(),pos.longitude(),pos.accuracy(),pos.heading(),5.0,pos.observadoEm()),
            new MapboxGatewayController.Origem(pos.latitude(),pos.longitude(),pos.accuracy(),pos.heading(),pos.speed(),pos.observadoEm().plusSeconds(1)))){
            var conflito=reiniciado.navegar(v.id(),v.uid(),0,1,2,MapboxGateway.Tentativa.RAIO,alterada,id);
            assertEquals("RequestIdConflitante",conflito.codigo());
            assertNull(conflito.dados());
            assertEquals(1L,consultas(v));assertEquals(1,requests.size());
        }
        var outra=b.navegar(v.id(),v.uid(),0,1,2,MapboxGateway.Tentativa.RAIO,pos,UUID.randomUUID());
        assertEquals("VIARIA",outra.estado());
        assertEquals(2,requests.size());
        assertEquals(2L,consultas(v));
    }

    @Test void reciboDeFalhaExternaImpedeReenvioDoMesmoPedidoAposReinicio() throws Exception {
        preparar(26);var v=viagem(false);var id=UUID.randomUUID();var pos=origem(-8.05,94);
        var a=new MapboxGateway(service,orcamento,true,"token-sintetico",httpTeste,clock,new NavigationDistributedLease(jdbc,true));
        statusMapbox.set(503);
        assertEquals("Servidor",a.navegar(v.id(),v.uid(),0,1,2,MapboxGateway.Tentativa.RAIO,pos,id).codigo());
        statusMapbox.set(200);
        var b=new MapboxGateway(service,orcamento,true,"token-sintetico",httpTeste,clock,new NavigationDistributedLease(jdbc,true));
        assertEquals("ReplayIndisponivel",b.navegar(v.id(),v.uid(),0,1,2,MapboxGateway.Tentativa.RAIO,pos,id).codigo());
        assertEquals(1,requests.size());assertEquals(1L,consultas(v));
        assertEquals("VIARIA",b.navegar(v.id(),v.uid(),0,1,2,MapboxGateway.Tentativa.RAIO,pos,UUID.randomUUID()).estado());
        assertEquals(2,requests.size());assertEquals(2L,consultas(v));
    }

    @Test void leaseExpiradoNaoPermiteLiberacaoPorTitularAntigo() throws Exception {
        preparar(27);var v=viagem(false);
        var l1=new NavigationDistributedLease(jdbc,true);
        var l2=new NavigationDistributedLease(jdbc,true);
        var a=l1.adquirir(v.id(),null,"sem-recibo").ticket();
        assertNotNull(a);assertTrue(l1.vigente(a));
        jdbc.update("UPDATE mapbox_directions_lease SET vence=clock_timestamp()-interval '1 second' WHERE viagem_id=?",v.id());
        var b=l2.adquirir(v.id(),null,"sem-recibo").ticket();
        assertNotNull(b);assertFalse(l1.vigente(a));assertTrue(l2.vigente(b));
        l1.liberar(a,false);assertTrue(l2.vigente(b));
        l2.liberar(b,false);
    }

    @Test void origemComPrecisaoZeroUsaFallbackValidado() throws Exception {
        preparar(26);var v=viagem(false);
        var p=new MapboxGatewayController.Origem(-8.0501,-35.05,0.0,90.0,4.0,clock.instant());
        var r=chamar(v,v.uid(),0,1,2,p,UUID.randomUUID());
        viaria(r);
        assertEquals("TELEMETRIA",r.campo("origemUsada"));
        assertEquals("PRECISAO_BAIXA",r.campo("motivoFallback"));
    }

    @Test void t09IdorComCacheQuente()throws Exception{
        preparar(16);var v=viagem(false);UUID id=UUID.randomUUID();
        viaria(chamar(v,v.uid(),0,1,2,origem(-8.05,94),id));long g=global();
        String intruso=usuario("MOTORISTA").getFirebaseUid();
        var r=chamar(v,intruso,0,1,2,origem(-8.05,94),id);
        assertEquals(403,r.status());assertFalse(r.corpo().has("dados"));
        assertEquals(1,requests.size());assertEquals(g,global());assertEquals(1L,consultas(v));
    }

    @ParameterizedTest @ValueSource(strings={"DIA","MES"})
    void t10TetoGlobalNaoQueimaToken(String teto)throws Exception{
        preparar("DIA".equals(teto)?17:18);var v=viagem(false);
        var dia=java.sql.Date.valueOf(LocalDate.now(clock));var mes=java.sql.Date.valueOf(LocalDate.now(clock).withDayOfMonth(1));
        long totalAnterior=jdbc.queryForObject("SELECT COALESCE((SELECT elementos FROM consumo_matriz_viaria WHERE mes=? AND modalidade='DIRECTIONS_TOTAL'),0)",Long.class,mes);
        if("DIA".equals(teto))jdbc.update("INSERT INTO consumo_mapbox_diario(dia,produto,quantidade) VALUES (?,'DIRECTIONS',600) ON CONFLICT(dia,produto) DO UPDATE SET quantidade=600",dia);
        else jdbc.update("INSERT INTO consumo_matriz_viaria(mes,modalidade,elementos) VALUES (?,'DIRECTIONS_TOTAL',18000) ON CONFLICT(mes,modalidade) DO UPDATE SET elementos=18000",mes);
        try{
            var r=chamar(v,0);assertEquals("OrcamentoGlobal",r.campo("codigo"));
            assertEquals(0,requests.size());assertEquals(0L,consultas(v));
        }finally{
            jdbc.update("DELETE FROM consumo_mapbox_diario WHERE dia=? AND produto='DIRECTIONS'",dia);
            jdbc.update("UPDATE consumo_matriz_viaria SET elementos=? WHERE mes=? AND modalidade='DIRECTIONS_TOTAL'",totalAnterior,mes);
        }
        var a=chamar(v,0);var b=chamar(v,40);var c=chamar(v,80);
        assertAll(()->viaria(a),()->viaria(b),()->viaria(c),()->assertEquals(3,requests.size(),"O teto global não consumiu os tokens"));
    }

    @Test void t11MigrationIdempotente()throws Exception{
        var p=Path.of("docs/migrations/037-token-bucket-navegacao.sql");
        assertTrue(Files.isRegularFile(p),"Migration 037-token-bucket-navegacao.sql deve existir");
        try(var c=DriverManager.getConnection(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword())){
            assertDoesNotThrow(()->ScriptUtils.executeSqlScript(c,new FileSystemResource(p)));
            assertDoesNotThrow(()->ScriptUtils.executeSqlScript(c,new FileSystemResource(p)),"Segunda aplicação deve ser idempotente");
        }
    }

    @ParameterizedTest @ValueSource(strings={"TIMEOUT","5XX","4XX"})
    void t12DevolucaoTokenSomenteTimeoutE5xx(String falha)throws Exception{
        preparar(19+List.of("TIMEOUT","5XX","4XX").indexOf(falha));var v=viagem(false);
        timeout.set("TIMEOUT".equals(falha));statusMapbox.set("4XX".equals(falha)?400:503);
        var erro=chamar(v,0);assertEquals("LOCAL",erro.campo("estado"));
        timeout.set(false);statusMapbox.set(200);
        var a=chamar(v,40);var b=chamar(v,80);var c=chamar(v,120);
        assertAll(()->viaria(a),()->viaria(b),()->{if("4XX".equals(falha))bloqueada(c);else viaria(c);},
            ()->assertEquals("4XX".equals(falha)?3:4,requests.size()),
            ()->assertEquals((long)requests.size(),global(),"Cota global contabiliza todas as chamadas externas"));
    }

    @ParameterizedTest @ValueSource(strings={"SEM_HEADING","HEADING_360","LENTO"})
    void t13BearingsOmitidoSemRumoConfiavel(String caso)throws Exception{
        preparar(22+List.of("SEM_HEADING","HEADING_360","LENTO").indexOf(caso));var v=viagem(false);
        Double rumo="SEM_HEADING".equals(caso)?null:Double.valueOf("HEADING_360".equals(caso)?360.0:94.0);
        var o=new MapboxGatewayController.Origem(-8.05,-35.05,5.0,rumo,"LENTO".equals(caso)?1.99:4.0,clock.instant());
        var r=chamar(v,v.uid(),0,1,2,o,UUID.randomUUID());viaria(r);
        assertAll(()->assertEquals("CLIENTE",r.campo("origemUsada")),
            ()->assertFalse(requests.element().uri().getQuery().contains("bearings="),"Sem rumo confiável, omitir bearings"));
    }

    @Test void payloadInvalidoDoTitularNaoAlteraEstadoDaNavegacao()throws Exception{
        preparar(25);var v=viagem(false);UUID id=UUID.randomUUID();
        var invalid=chamar(v,v.uid(),-1,0,2,origem(-8.05,94),id);
        assertEquals(400,invalid.status());
        assertEquals(0,requests.size());assertEquals(0L,consultas(v));assertEquals(0L,global());
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM mapbox_navegacao WHERE viagem_id=?",Long.class,v.id()));
        var valido=chamar(v,v.uid(),0,1,2,origem(-8.05,94),id);
        viaria(valido);assertEquals("MAPBOX",valido.campo("fonte"));assertEquals(1,requests.size());
        var segundoInvalido=chamar(v,v.uid(),-1,0,2,origem(-8.05,94),id);
        assertEquals(400,segundoInvalido.status());
        assertEquals(1,requests.size());assertEquals(1L,consultas(v));assertEquals(1L,global());
    }

    @Test void quintaConsultaRespondeEmMenosDeUmSegundoSemReservarCota() throws Exception {
        preparar(26);
        var a=viagem(false);
        var b=viagem(false);
        entradasHttp=new CountDownLatch(4);
        todosNoFluxoHttp=new CountDownLatch(1);
        var viagens=List.of(a,a,b,b);
        var emExecucao=new ArrayList<Future<Resposta>>();
        try (var pool=Executors.newFixedThreadPool(5)) {
            try {
                for (int i=0;i<viagens.size();i++) {
                    var v=viagens.get(i);
                    double heading=i*40;
                    emExecucao.add(pool.submit(()->chamar(v,heading)));
                }
                assertTrue(entradasHttp.await(10,TimeUnit.SECONDS),"As quatro vagas devem estar ocupadas");
                long mensal=globalMensal();
                long inicio=System.nanoTime();
                var quinta=pool.submit(()->chamar(a,160));
                assertAll(
                    ()->{
                        bloqueioSaturacao(respostaEm(quinta,1,"A quinta consulta deve responder em menos de 1 s"));
                        assertTrue(System.nanoTime()-inicio<TimeUnit.SECONDS.toNanos(1));
                    },
                    ()->assertEquals(2,consultas(a),"A consulta recusada não pode incrementar a viagem"),
                    ()->assertEquals(1,tokens(a),"A consulta recusada não pode gastar o último token"),
                    ()->assertEquals(4,global(),"A consulta recusada não pode gastar cota diária"),
                    ()->assertEquals(mensal,globalMensal(),"A consulta recusada não pode gastar cota mensal"),
                    ()->assertEquals(4,requests.size()));
            } finally {
                todosNoFluxoHttp.countDown();
            }
            for (var pedido:emExecucao) viaria(pedido.get(10,TimeUnit.SECONDS));
        }
    }

    @Test void seguidorRespondeNoPrazoEnquantoLiderAindaEstaTravado() throws Exception {
        preparar(27);
        var v=viagem(false);
        var id=UUID.randomUUID();
        todosNoFluxoHttp=new CountDownLatch(1);
        var posicao=origem(-8.05,94);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var lider=pool.submit(()->chamar(v,v.uid(),0,1,2,posicao,id));
            try {
                assertTrue(primeiroHttp.await(10,TimeUnit.SECONDS),"O líder deve chegar ao Mapbox");
                long mensal=globalMensal();
                var seguidor=pool.submit(()->chamar(v,v.uid(),0,1,2,posicao,id));
                bloqueioSaturacao(respostaEm(seguidor,10,"O seguidor deve retornar EmCurso enquanto o líder continua bloqueado"));
                assertFalse(lider.isDone(),"O prazo do seguidor não cancela o líder");
                assertAll(
                    ()->assertEquals(1,requests.size()),
                    ()->assertEquals(1,consultas(v)),
                    ()->assertEquals(2,tokens(v)),
                    ()->assertEquals(1,global()),
                    ()->assertEquals(mensal,globalMensal()));
            } finally {
                todosNoFluxoHttp.countDown();
            }
            viaria(lider.get(10,TimeUnit.SECONDS));
        }
        viaria(chamar(v,v.uid(),0,1,2,posicao,id));
        assertEquals(1,requests.size(),"O resultado do líder permanece reutilizável");
    }

    @ParameterizedTest
    @ValueSource(strings={"RAIO","PADRAO"})
    void tentativaDiferenteConsultaMapboxMesmoComCacheQuente(String primeira) throws Exception {
        preparar("RAIO".equals(primeira)?28:29);
        var v=viagem(false);
        var tentativa=MapboxGateway.Tentativa.valueOf(primeira);
        var outra=tentativa==MapboxGateway.Tentativa.RAIO?MapboxGateway.Tentativa.PADRAO:MapboxGateway.Tentativa.RAIO;
        var posicao=origem(-8.05,94);
        var r1=chamar(v,v.uid(),0,1,2,posicao,UUID.randomUUID(),tentativa);
        var r2=chamar(v,v.uid(),0,1,2,posicao,UUID.randomUUID(),outra);
        viaria(r1);viaria(r2);
        assertEquals("MAPBOX",r2.campo("fonte"),"Outra tentativa exige outra consulta");
        assertEquals(2,requests.size());
        String primeiraQuery=requests.remove().uri().getQuery(), segundaQuery=requests.element().uri().getQuery();
        assertEquals("RAIO".equals(primeira),primeiraQuery.contains("radiuses="));
        assertEquals("PADRAO".equals(primeira),segundaQuery.contains("radiuses="));
        assertEquals("RAIO".equals(primeira),primeiraQuery.contains("bearings="));
        assertEquals("PADRAO".equals(primeira),segundaQuery.contains("bearings="));
    }

    @Test void raioEfetivoDiferenteConsultaMapboxMesmoComCacheQuente() throws Exception {
        preparar(30);
        var v=viagem(false);
        var maisPrecisa=origem(-8.05,94);
        var menosPrecisa=new MapboxGatewayController.Origem(-8.05,-35.05,30.0,94.0,4.0,clock.instant());
        var tentativa=MapboxGateway.Tentativa.RAIO;
        viaria(chamar(v,v.uid(),0,1,2,maisPrecisa,UUID.randomUUID(),tentativa));
        var r=chamar(v,v.uid(),0,1,2,menosPrecisa,UUID.randomUUID(),tentativa);
        viaria(r);
        assertEquals("MAPBOX",r.campo("fonte"),"Outro raio efetivo exige outra consulta");
        assertEquals(2,requests.size());
        assertTrue(requests.remove().uri().getQuery().contains("radiuses=25;"));
        assertTrue(requests.element().uri().getQuery().contains("radiuses=66;"));
    }

    private Resposta respostaEm(Future<Resposta> futuro,long segundos,String mensagem) throws Exception {
        try {
            return futuro.get(segundos,TimeUnit.SECONDS);
        } catch (TimeoutException ex) {
            return fail(mensagem);
        }
    }

    private void bloqueioSaturacao(Resposta resposta) {
        assertAll(
            ()->assertEquals(200,resposta.status()),
            ()->assertEquals("LOCAL",resposta.campo("estado")),
            ()->assertEquals("EmCurso",resposta.campo("codigo")),
            ()->assertEquals("15",resposta.retry()),
            ()->assertEquals(15,resposta.espera()));
    }

    private int tokens(ViagemTeste v) {
        return jdbc.queryForObject("SELECT tokens FROM mapbox_navegacao WHERE viagem_id=?",Integer.class,v.id());
    }

    private long globalMensal() {
        return jdbc.queryForObject("SELECT COALESCE((SELECT elementos FROM consumo_matriz_viaria WHERE mes=? AND modalidade='DIRECTIONS_TOTAL'),0)",
            Long.class,java.sql.Date.valueOf(LocalDate.now(clock).withDayOfMonth(1)));
    }

    private final NavigationRouteCache cacheIsolado =
        new NavigationRouteCache(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    private final MapboxGateway.Resultado rotaEmCache =
        new MapboxGateway.Resultado("VIARIA", "Ok", 0, 1L, 15, null);

    @Test void recusaNovoPedidoQuandoAtingeLimiteEmVoo() throws Exception {
        var iniciados = new CountDownLatch(64);
        var liberar = new CountDownLatch(1);
        var pedidos = new ArrayList<Future<MapboxGateway.Resultado>>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                for (int i = 0; i < 64; i++) {
                    var id = new UUID(0, i);
                    pedidos.add(pool.submit(() -> cacheIsolado.singleFlight(1L, id, 0, () -> {
                        iniciados.countDown();
                        aguardar(liberar);
                        return rotaEmCache;
                    })));
                }
                assertTrue(iniciados.await(5, TimeUnit.SECONDS), "As 64 entradas devem estar em voo");
                var excesso = assertTimeout(Duration.ofMillis(500),
                    () -> cacheIsolado.singleFlight(1L, new UUID(0, 64), 0, () -> rotaEmCache));
                assertAll(
                    () -> assertEquals("LOCAL", excesso.estado(), "O 65º pedido deve ser recusado"),
                    () -> assertEquals("EmCurso", excesso.codigo()),
                    () -> assertTrue(excesso.retryAfterSegundos() > 0));
            } finally {
                liberar.countDown();
            }
            for (var pedido : pedidos) {
                assertSame(rotaEmCache, pedido.get(5, TimeUnit.SECONDS));
            }
        }
        assertSame(rotaEmCache, cacheIsolado.singleFlight(1L, new UUID(0, 64), 0, () -> rotaEmCache));
    }

    @Test void cachePorRequestIdRemoveOPrimeiroInseridoAoUltrapassar500() {
        var primeiro = new UUID(0, 0);
        var segundo = new UUID(0, 1);
        var maisNovo = new UUID(0, 500);
        var recalculada = new MapboxGateway.Resultado("VIARIA", "Ok", 0, 2L, 15, null);
        for (int i = 0; i < 500; i++) {
            cacheIsolado.singleFlight(1L, new UUID(0, i), 0, () -> rotaEmCache);
        }
        assertSame(rotaEmCache, cacheIsolado.singleFlight(1L, primeiro, 0, () -> recalculada));
        cacheIsolado.singleFlight(1L, maisNovo, 0, () -> rotaEmCache);
        assertSame(rotaEmCache, cacheIsolado.singleFlight(1L, maisNovo, 0, () -> recalculada));
        assertSame(rotaEmCache, cacheIsolado.singleFlight(1L, segundo, 0, () -> recalculada));
        assertSame(recalculada, cacheIsolado.singleFlight(1L, primeiro, 0, () -> recalculada),
            "A 501ª entrada deve expulsar a primeira, mesmo após leitura");
    }

    private static void aguardar(CountDownLatch liberar) {
        try {
            assertTrue(liberar.await(10, TimeUnit.SECONDS), "Os líderes devem ser liberados pelo teste");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            fail("Líder interrompido", ex);
        }
    }

    @Test void quintoSeguidorDaMesmaChaveRecebeEmCursoSemConsumirCota() throws Exception {
        preparar(31);
        var v=viagem(false);
        var id=UUID.randomUUID();
        var origem=origem(-8.05,94);
        todosNoFluxoHttp=new CountDownLatch(1);
        var threads=new AtomicReferenceArray<Thread>(4);
        var admitidos=new ArrayList<Future<Resposta>>();
        try (var pool=Executors.newFixedThreadPool(6)) {
            var lider=pool.submit(()->chamar(v,v.uid(),0,1,2,origem,id));
            try {
                assertTrue(primeiroHttp.await(5,TimeUnit.SECONDS),"O líder deve estar travado no Mapbox");
                long mensal=globalMensal();
                for (int i=0;i<threads.length();i++) {
                    int indice=i;
                    admitidos.add(pool.submit(()->{
                        threads.set(indice,Thread.currentThread());
                        return chamar(v,v.uid(),0,1,2,origem,id);
                    }));
                }
                aguardarSeguidores(threads);
                var excedente=pool.submit(()->chamar(v,v.uid(),0,1,2,origem,id));
                bloqueioSaturacao(respostaEm(excedente,1,"O quinto seguidor da chave deve receber EmCurso em menos de 1 s"));
                assertFalse(lider.isDone(),"A recusa deve ocorrer enquanto o líder está travado");
                assertAll(
                    ()->assertEquals(1,requests.size()),
                    ()->assertEquals(1,consultas(v)),
                    ()->assertEquals(2,tokens(v)),
                    ()->assertEquals(1,global()),
                    ()->assertEquals(mensal,globalMensal()));
            } finally {
                todosNoFluxoHttp.countDown();
            }
            var resultado=lider.get(5,TimeUnit.SECONDS);
            viaria(resultado);
            for (var seguidor:admitidos) assertEquals(resultado,seguidor.get(5,TimeUnit.SECONDS));
        }
    }

    @Test void decimoSetimoSeguidorRecebeEmCursoMesmoComChaveDisponivel() throws Exception {
        var lideresProntos=new CountDownLatch(5);
        var liberarLideres=new CountDownLatch(1);
        var lideres=new ArrayList<Future<MapboxGateway.Resultado>>();
        var admitidos=new ArrayList<Future<MapboxGateway.Resultado>>();
        var threads=new AtomicReferenceArray<Thread>(16);
        try (var pool=Executors.newFixedThreadPool(22)) {
            try {
                for (int i=0;i<5;i++) {
                    var id=new UUID(1,i);
                    lideres.add(pool.submit(()->cacheIsolado.singleFlight(1L,id,0,()->{
                        lideresProntos.countDown();
                        aguardar(liberarLideres);
                        return rotaEmCache;
                    })));
                }
                assertTrue(lideresProntos.await(5,TimeUnit.SECONDS),"Os líderes devem estar travados");
                for (int i=0;i<threads.length();i++) {
                    int indice=i;
                    var id=new UUID(1,i/4);
                    admitidos.add(pool.submit(()->{
                        threads.set(indice,Thread.currentThread());
                        return cacheIsolado.singleFlight(1L,id,0,()->fail("O seguidor não deve executar a tarefa"));
                    }));
                }
                aguardarSeguidores(threads);
                var excedente=pool.submit(()->cacheIsolado.singleFlight(1L,new UUID(1,4),0,
                    ()->fail("O seguidor excedente não deve executar a tarefa")));
                var resultado=resultadoEmUmSegundo(excedente);
                assertAll(
                    ()->assertEquals("LOCAL",resultado.estado()),
                    ()->assertEquals("EmCurso",resultado.codigo()),
                    ()->assertEquals(15,resultado.retryAfterSegundos()),
                    ()->assertNull(resultado.consultasDirections()),
                    ()->assertTrue(lideres.stream().noneMatch(Future::isDone)));
            } finally {
                liberarLideres.countDown();
            }
            for (var lider:lideres) assertSame(rotaEmCache,lider.get(5,TimeUnit.SECONDS));
            for (var seguidor:admitidos) assertSame(rotaEmCache,seguidor.get(5,TimeUnit.SECONDS));
        }
    }

    @ParameterizedTest
    @ValueSource(strings={"INICIO","FIM","TENTATIVA","RAIO"})
    void mesmoRequestIdComParametrosDiferentesExigeNovaIdentidade(String campo) throws Exception {
        preparar(31);
        ((Relogio)clock).agora=Instant.parse("2027-02-%02dT15:00:00Z".formatted(
            1+List.of("INICIO","FIM","TENTATIVA","RAIO").indexOf(campo)));
        var v=viagem(true);
        var id=UUID.randomUUID();
        var primeiraOrigem=origem(-8.05,94);
        var primeira=chamar(v,v.uid(),0,1,"INICIO".equals(campo)?3:2,primeiraOrigem,id,MapboxGateway.Tentativa.RAIO);
        viaria(primeira);
        var segundaOrigem="RAIO".equals(campo)
            ?new MapboxGatewayController.Origem(-8.05,-35.05,30.0,94.0,4.0,clock.instant()):primeiraOrigem;
        int inicio="INICIO".equals(campo)?2:1;
        int fim="INICIO".equals(campo)||"FIM".equals(campo)?3:2;
        var tentativa="TENTATIVA".equals(campo)?MapboxGateway.Tentativa.PADRAO:MapboxGateway.Tentativa.RAIO;
        var conflito=chamar(v,v.uid(),0,inicio,fim,segundaOrigem,id,tentativa);
        assertEquals("RequestIdConflitante",conflito.campo("codigo"),campo);
        assertEquals(1,requests.size());assertEquals(1L,consultas(v));
        var novo=UUID.randomUUID();
        var segunda=chamar(v,v.uid(),0,inicio,fim,segundaOrigem,novo,tentativa);
        viaria(segunda);
        assertEquals(2,segunda.corpo().path("consultasDirections").asLong());
        assertEquals(2,requests.size());
        assertEquals(segunda,chamar(v,v.uid(),0,inicio,fim,segundaOrigem,novo,tentativa));
        assertEquals(2,requests.size(),"O replay com os mesmos campos deve reutilizar a resposta");
    }

    private static MapboxGateway.Resultado resultadoEmUmSegundo(Future<MapboxGateway.Resultado> pedido) throws Exception {
        try {
            return pedido.get(1,TimeUnit.SECONDS);
        } catch (TimeoutException ex) {
            return fail("O 17º seguidor deve receber EmCurso em menos de 1 s");
        }
    }

    private static void aguardarSeguidores(AtomicReferenceArray<Thread> threads) throws InterruptedException {
        var esperando=new CountDownLatch(threads.length());
        boolean[] observados=new boolean[threads.length()];
        long prazo=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while (esperando.getCount()>0&&System.nanoTime()<prazo) {
            for (int i=0;i<threads.length();i++) {
                var thread=threads.get(i);
                if (observados[i]||thread==null) continue;
                var pilha=Arrays.asList(thread.getStackTrace());
                boolean noCache=pilha.stream().anyMatch(e->e.getClassName().equals(NavigationRouteCache.class.getName())
                    &&e.getMethodName().equals("singleFlight"));
                boolean noJoin=pilha.stream().anyMatch(e->e.getClassName().equals(CompletableFuture.class.getName())
                    &&e.getMethodName().equals("join"));
                if (noCache&&noJoin) {
                    observados[i]=true;
                    esperando.countDown();
                }
            }
            if (esperando.getCount()>0) esperando.await(1,TimeUnit.MILLISECONDS);
        }
        assertEquals(0,esperando.getCount(),"Os seguidores admitidos devem aguardar o líder");
    }

    /** Executa tela TS real em Node, com POST HTTP loopback para o controller/gateway/PG reais.
     * Único mock de Directions neste caminho: transporte do fornecedor. Nenhuma rede externa.
     * Chamado exclusivamente pelo workflow cruzado com o checkout frontend fixado.
     */
    protected void executarContratoFrontend() throws Exception {
        ensaioCruzado=true;preparar(31);var v=viagem(false);
        var antes=service.snapshotViagem(v.id(),v.uid());
        var gateway=new MapboxGateway(service,orcamento,true,"token-sintetico",httpTeste,clock,new NavigationDistributedLease(jdbc,true));
        mvc=MockMvcBuilders.standaloneSetup(new MapboxGatewayController(gateway,access))
            .setControllerAdvice(new GlobalExceptionHandler()).setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();
        String frontend=Objects.requireNonNull(System.getenv("BEVANS_FRONTEND_DIR"),"checkout frontend obrigatório");
        Path script=Path.of(frontend,"scripts/ci/navigation-cross-repository.cjs").toAbsolutePath();
        assertTrue(Files.isRegularFile(script),"harness no checkout frontend fixado");
        Path fixture=Files.createTempFile("bevans-nav-sintetico-", ".json");
        var dados=json.createObjectNode().put("viagemId",v.id()).put("agoraInicial",clock.instant().toEpochMilli());
        dados.set("roteiro",json.valueToTree(antes.roteiro()));
        Files.writeString(fixture,dados.toString());
        var falha=new AtomicReference<Throwable>();
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/directions",exchange->{
            try {
                assertEquals("POST",exchange.getRequestMethod());
                var pedido=json.readTree(exchange.getRequestBody());
                var origem=pedido.path("origem");
                var instante=Instant.parse(origem.path("observadoEm").asText());
                assertFalse(instante.isBefore(clock.instant()),"relógio do GPS deve ser crescente");
                ((Relogio)clock).agora=instante;
                var o=json.treeToValue(origem,MapboxGatewayController.Origem.class);
                var r=chamar(v,v.uid(),pedido.path("revisao").asLong(),pedido.path("inicio").asInt(),pedido.path("fim").asInt(),
                    o,UUID.fromString(pedido.path("requestId").asText()),MapboxGateway.Tentativa.valueOf(pedido.path("tentativa").asText()));
                byte[] body=json.writeValueAsBytes(r.corpo());
                exchange.getResponseHeaders().set("Content-Type","application/json");
                if(r.retry()!=null)exchange.getResponseHeaders().set("Retry-After",r.retry());
                exchange.sendResponseHeaders(r.status(),body.length);exchange.getResponseBody().write(body);
            } catch(Throwable e) {
                falha.compareAndSet(null,e);exchange.sendResponseHeaders(500,-1);
            } finally {exchange.close();}
        });
        server.start();
        try {
            var processo=new ProcessBuilder("node",script.toString(),fixture.toString(),
                "http://127.0.0.1:"+server.getAddress().getPort()+"/directions")
                .directory(Path.of(frontend).toFile()).inheritIO();
            processo.environment().put("BEVANS_FRONTEND_DIR",frontend);
            var node=processo.start();
            if(!node.waitFor(90,TimeUnit.SECONDS)){node.destroyForcibly();fail("frontend não concluiu em 90 s");}
            if(falha.get()!=null)throw new AssertionError("falha no controller/gateway",falha.get());
            assertEquals(0,node.exitValue(),"recuperação efetiva do frontend");
            assertEquals(4,requests.size(),"inicial, 503, geometria incompatível, nova geometria válida");
            assertEquals(4L,consultas(v));
            var depois=service.snapshotViagem(v.id(),v.uid());
            assertTrue(json.valueToTree(antes.roteiro()).equals(json.valueToTree(depois.roteiro())),"roteiro oficial serializado inalterado");
            assertTrue(json.valueToTree(antes.painel().registros()).equals(json.valueToTree(depois.painel().registros())),"registros operacionais inalterados");
            assertTrue(json.valueToTree(antes.paradasConcluidas()).equals(json.valueToTree(depois.paradasConcluidas())),"conclusões oficiais inalteradas");
        } finally {server.stop(0);Files.deleteIfExists(fixture);}
    }
}

/** Fora do padrão de descoberta normal: workflow explícito com os dois repositórios. */
class NavigationCrossRepositoryCheck extends NavigationDirectionsPostgresIT {
    @Test void contratoRealComFrontend() throws Exception {executarContratoFrontend();}
}
