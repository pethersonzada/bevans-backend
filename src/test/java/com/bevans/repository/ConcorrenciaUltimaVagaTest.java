package com.bevans.repository;

import com.bevans.config.TempoConfig;
import com.bevans.dto.*;
import com.bevans.exception.CapacidadeException;
import com.bevans.model.*;
import com.bevans.service.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@DataJpaTest(properties = {
    "spring.config.import=", "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
    "spring.sql.init.mode=never", "spring.datasource.hikari.maximum-pool-size=55",
    "spring.datasource.hikari.minimum-idle=1",
    "APP_INSCRICAO_IDEMPOTENCY_SECRET=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
})
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@Import({PlanejamentoLogistico.class, MatrizViariaMapbox.class, OrcamentoMatrizViaria.class,
    RoteiroPublicoOperacional.class, EmbarqueService.class, RotaPublicaService.class,
    TurmaService.class, TempoConfig.class, ViagemService.class, ExcursaoService.class,
    ConviteExcursaoService.class, InscricaoExcursaoService.class, RoteiroExcursaoService.class,
    ExecucaoExcursaoService.class})
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class ConcorrenciaUltimaVagaTest {
    private static final int TOTAL = 50;

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @DynamicPropertySource
    static void banco(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }

    @Autowired UsuarioRepository usuarios;
    @Autowired TurmaService turmas;
    @Autowired RotaPublicaService rotas;
    @Autowired EmbarqueService embarques;
    @Autowired ExcursaoService excursoes;
    @Autowired ConviteExcursaoService convites;
    @Autowired InscricaoExcursaoService inscricoes;
    @Autowired InscricaoExcursaoRepository repositorioInscricoes;
    @Autowired Clock clock;
    @MockitoBean GeocodingService geocoding;

    private Usuario usuario(String tipo) {
        String uid=UUID.randomUUID().toString();
        var u=new Usuario();
        u.setNome("Fixture "+uid);u.setTelefone(uid);u.setEmail(uid+"@test.invalid");
        u.setFirebaseUid(uid);u.setTipo(tipo);
        return usuarios.saveAndFlush(u);
    }

    // Todos os 50 chamadores chegam à barreira antes de qualquer escrita concorrente.
    // Exceções inesperadas, deadlocks e timeouts propagam pelo Future e falham a rodada.
    private static List<Long> corrida(List<Callable<Long>> acoes) throws Exception {
        assertEquals(TOTAL, acoes.size());
        var prontos=new CountDownLatch(TOTAL);
        var inicio=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(TOTAL);
        try {
            List<Future<Long>> futures=new ArrayList<>();
            for(var acao:acoes) futures.add(pool.submit(()->{
                prontos.countDown();
                assertTrue(inicio.await(30,TimeUnit.SECONDS),"Barreira não liberada");
                return acao.call();
            }));
            assertTrue(prontos.await(30,TimeUnit.SECONDS),"Nem todos os 50 chamadores chegaram");
            long prazo=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);
            inicio.countDown();
            List<Long> resultados=new ArrayList<>();
            for(var future:futures) resultados.add(future.get(Math.max(1,prazo-System.nanoTime()),TimeUnit.NANOSECONDS));
            assertEquals(TOTAL,resultados.size());
            return resultados;
        } finally {
            inicio.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(30,TimeUnit.SECONDS),"Chamadores ainda ativos");
        }
    }

    @RepeatedTest(20)
    void rotaPublicaCinquentaAprovacoesPelaUltimaVaga() throws Exception {
        var dono=usuario("MOTORISTA");
        var t=new Turma();t.setNome("Rota teste");t.setTurno("NOITE");t.setMotorista(dono);t.setCapacidade(1);
        var turma=turmas.criarTurma(t);
        var rota=rotas.criar(dono.getId(),new RotaPublicaRequest(turma.getId(),"Campus","Caruaru",
            CategoriaRota.UNIVERSITARIA,ModoRota.FIXA,"Terminal",-8.2,-35.9,"Campus",-8.3,-36.0,
            null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(7,0),LocalTime.of(18,0)));
        rotas.publicar(rota.id(),dono.getId(),true);
        Long parada=rotas.salvarParadas(rota.id(),dono.getId(),
            List.of(new ParadaPublicaDTO(null,"Ponto público",-8.25,-35.95,null))).paradas().get(0).id();
        LocalDate data=LocalDate.now(clock).plusDays(2);
        List<Callable<Long>> acoes=new ArrayList<>();
        for(int i=0;i<TOTAL;i++){
            var pedido=embarques.solicitar(rota.id(),usuario("PASSAGEIRO").getId(),
                new EmbarqueRequest(data,"IDA",parada,null,null,null,null,null));
            assertEquals(StatusEmbarque.PENDENTE,pedido.status());
            acoes.add(()->{
                try {
                    var aprovado=embarques.analisar(pedido.id(),dono.getId(),StatusEmbarque.APROVADO);
                    assertEquals(StatusEmbarque.APROVADO,aprovado.status());
                    return aprovado.id();
                } catch(CapacidadeException esperado) { return null; }
            });
        }
        var resultados=corrida(acoes);
        assertEquals(1,resultados.stream().filter(Objects::nonNull).count());
        assertEquals(49,resultados.stream().filter(Objects::isNull).count());
        assertEquals(1,turmas.consultarVagas(turma.getId()).ocupados());
        assertEquals(1,embarques.daRota(rota.id(),dono.getId(),data,"IDA").stream()
            .filter(e->e.status()==StatusEmbarque.APROVADO).count());
    }

    @RepeatedTest(20)
    void excursaoCinquentaReservasPelaUltimaVaga() throws Exception {
        var dono=usuario("MOTORISTA");
        String uid=dono.getFirebaseUid();
        var e=excursoes.criar(uid,new ExcursaoRequest("Evento teste","Destino",-8.3,-35.3,
            null,null,null,clock.instant().plusSeconds(86400),null,1,null));
        var publicada=excursoes.publicar(e.id(),uid,e.versao());
        var convite=convites.emitir(publicada.id(),uid,clock.instant().plusSeconds(3600));
        List<Callable<Long>> acoes=new ArrayList<>();
        for(int i=0;i<TOTAL;i++){
            String token=inscricoes.emitirCredencial(convite.token()).token();
            String nome="Fixture "+UUID.randomUUID();
            var dados=new InscricaoExcursaoRequest(nome,UUID.randomUUID()+"@test.invalid",
                null,"Pin sintético",-8.12,-35.12,true,true);
            acoes.add(()->{
                try {
                    var inscricao=inscricoes.solicitar(convite.token(),token,dados);
                    assertEquals(StatusInscricaoExcursao.SOLICITADA,inscricao.estado());
                    return inscricao.id();
                } catch(ResponseStatusException esperado) {
                    assertEquals(409,esperado.getStatusCode().value());
                    assertEquals("Excursão sem vagas.",esperado.getReason());
                    return null;
                }
            });
        }
        var resultados=corrida(acoes);
        assertEquals(1,resultados.stream().filter(Objects::nonNull).count());
        assertEquals(49,resultados.stream().filter(Objects::isNull).count());
        assertEquals(1,repositorioInscricoes.ocupacao(publicada.id(),clock.instant()));
        Long ganhador=resultados.stream().filter(Objects::nonNull).findFirst().orElseThrow();
        assertEquals(StatusInscricaoExcursao.CONFIRMADA,inscricoes.confirmar(publicada.id(),ganhador,uid).estado());
        assertEquals(1,inscricoes.vagas(publicada.id(),uid).confirmadas());
        assertEquals(0,inscricoes.vagas(publicada.id(),uid).disponiveis());
    }
}
