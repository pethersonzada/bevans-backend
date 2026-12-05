package com.bevans.service;

import com.bevans.dto.OperacaoDTO;
import com.bevans.dto.PosicaoRequest;
import com.bevans.model.*;
import com.bevans.repository.*;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = {
    "spring.config.import=", "app.firebase.enabled=false",
    "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
    "spring.jpa.hibernate.ddl-auto=create-drop", "spring.sql.init.mode=never",
    "app.viagem.timeout-horas=6"
})
@Import(TimeoutViagemAbandonadaIntegrationTest.Tempo.class)
class TimeoutViagemAbandonadaIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void banco(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    static class Relogio extends Clock {
        final ZoneId zona = ZoneId.of("America/Recife");
        final Instant inicial = Instant.parse("2026-11-30T15:00:00Z");
        volatile Instant agora = inicial;
        @Override public Instant instant() { return agora; }
        @Override public ZoneId getZone() { return zona; }
        @Override public Clock withZone(ZoneId z) { return Clock.fixed(agora, z); }
    }

    @TestConfiguration
    static class Tempo {
        @Bean @Primary Clock testeClock() { return new Relogio(); }
    }

    @Autowired Clock clock;
    @Autowired ApplicationContext context;
    @Autowired ViagemService viagens;
    @Autowired ViagemRepository viagemRepo;
    @Autowired OperacaoService operacao;
    @Autowired OperacaoViagemRepository operacoes;
    @Autowired RegistroOperacionalRepository registros;
    @Autowired UsuarioRepository usuarios;
    @Autowired TurmaRepository turmas;
    @Autowired AlunoTurmaRepository vinculos;
    @Autowired EnderecoRepository enderecos;
    @Autowired PresencaRepository presencas;
    @Autowired PosicaoViagemService gps;
    @Autowired OutboxNotificacaoRepository outbox;
    @Autowired ReservaOutboxService reservas;
    @Autowired NotificacaoService notificacoes;

    record Cenario(Long viagem, Long operacao, Usuario motorista, Usuario aluno) {}

    @BeforeEach
    void reiniciarRelogio() {
        ((Relogio) clock).agora = ((Relogio) clock).inicial;
    }

    private Usuario usuario(String tipo) {
        String id = UUID.randomUUID().toString();
        var u = new Usuario();
        u.setNome(id);
        u.setTelefone(id);
        u.setEmail(id + "@test.invalid");
        u.setFirebaseUid(id);
        u.setTipo(tipo);
        return usuarios.save(u);
    }

    private Cenario iniciar(boolean embarcado) {
        var motorista = usuario("MOTORISTA");
        var aluno = usuario("PASSAGEIRO");
        var t = new Turma();
        t.setNome("Timeout operacional");
        t.setMotorista(motorista);
        t.setCapacidade(12);
        t.setOrigemNome("Garagem");
        t.setOrigemLatitude(-8.0);
        t.setOrigemLongitude(-35.0);
        t.setDestinoNome("Campus");
        t.setDestinoLatitude(-8.3);
        t.setDestinoLongitude(-35.3);
        t = turmas.save(t);
        var vinculo = new AlunoTurma();
        vinculo.setTurma(t);
        vinculo.setAluno(aluno);
        vinculo.setStatus("APROVADO");
        vinculos.save(vinculo);
        var ida = new Endereco();
        ida.setUsuario(aluno);
        ida.setLatitude(-8.1);
        ida.setLongitude(-35.1);
        ida = enderecos.save(ida);
        var volta = new Endereco();
        volta.setUsuario(aluno);
        volta.setLatitude(-8.2);
        volta.setLongitude(-35.2);
        volta = enderecos.save(volta);
        var p = new Presenca();
        p.setTurma(t);
        p.setUsuario(aluno);
        p.setData(LocalDate.now(clock));
        p.setStatus("AMBOS");
        p.setEnderecoIda(ida);
        p.setEnderecoVolta(volta);
        presencas.save(p);
        viagens.iniciarRota(t.getId(), "IDA");
        var v = viagemRepo.findFirstByTurmaIdAndStatus(t.getId(), "EM_ANDAMENTO").orElseThrow();
        assertEquals("PRIVADA", v.getModalidade());
        var op = operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM, v.getId()).orElseThrow();
        var registro = operacao.minha(v.getId(), aluno.getFirebaseUid());
        if (embarcado) {
            operacao.alterarDono(TipoOperacao.VIAGEM, v.getId(), registro.id(),
                motorista.getFirebaseUid(),
                new OperacaoDTO.Alteracao(EstadoOperacional.EMBARCADO, false, registro.versao(), null));
            assertEquals(EstadoOperacional.EMBARCADO, registros.findById(registro.id()).orElseThrow().estado);
        }
        return new Cenario(v.getId(), op.id, motorista, aluno);
    }

    private void avancar(long horas) {
        ((Relogio) clock).agora = clock.instant().plus(Duration.ofHours(horas));
    }

    // Contrato do job a ser implementado no GREEN. Reflexão mantém o RED compilável
    // sem adicionar uma classe de produção vazia apenas para satisfazer o compilador.
    private void executarJob() throws Exception {
        assertTrue(context.containsBean("timeoutViagemAbandonadaJob"),
            "O job de encerramento seguro de viagens abandonadas ainda não existe");
        var job = context.getBean("timeoutViagemAbandonadaJob");
        job.getClass().getMethod("executar").invoke(job);
    }

    private String status(Cenario c) {
        return viagemRepo.findById(c.viagem()).orElseThrow().getStatus();
    }

    private long eventos(Cenario c, String tipo) {
        return outbox.findAll().stream()
            .filter(e -> c.operacao().equals(e.operacaoId) && tipo.equals(e.tipo)).count();
    }

    private void distribuir() {
        for (int i = 0; i < 1000; i++) {
            Long id = reservas.reservar();
            if (id == null) return;
            notificacoes.distribuir(id);
        }
        fail("Fila de notificações não esvaziou");
    }

    private long alertas(Usuario destinatario) {
        return notificacoes.listar(destinatario.getFirebaseUid(), 0, 50).stream()
            .filter(n -> "VIAGEM_ABANDONADA_ALERTA".equals(n.tipo())).count();
    }

    @Test
    void inativaSemEmbarcadosEncerraERegistraEvento() throws Exception {
        var c = iniciar(false);
        avancar(7);
        executarJob();
        assertEquals("FINALIZADA", status(c));
        assertEquals(1, eventos(c, "VIAGEM_ENCERRADA_INATIVIDADE"));
        assertEquals(0, eventos(c, "VIAGEM_ABANDONADA_ALERTA"));
    }

    @Test
    void inativaComEmbarcadoMantemViagemEAlertaMotoristaUmaUnicaVez() throws Exception {
        var c = iniciar(true);
        avancar(7);
        executarJob();
        distribuir();
        assertEquals("EM_ANDAMENTO", status(c));
        assertEquals(EstadoOperacional.EMBARCADO,
            registros.findByOperacaoIdOrderByOrdemAscIdAsc(c.operacao()).getFirst().estado);
        assertEquals(1, eventos(c, "VIAGEM_ABANDONADA_ALERTA"));
        assertEquals(1, alertas(c.motorista()));
        assertEquals(0, alertas(c.aluno()));
        avancar(1);
        executarJob();
        distribuir();
        assertEquals("EM_ANDAMENTO", status(c));
        assertEquals(EstadoOperacional.EMBARCADO,
            registros.findByOperacaoIdOrderByOrdemAscIdAsc(c.operacao()).getFirst().estado);
        assertEquals(1, eventos(c, "VIAGEM_ABANDONADA_ALERTA"));
        assertEquals(1, alertas(c.motorista()));
        assertEquals(0, eventos(c, "VIAGEM_ENCERRADA_INATIVIDADE"));
    }

    @Test
    void gpsRecentePreservaViagemMesmoComInicioAntigo() throws Exception {
        var c = iniciar(false);
        avancar(7);
        gps.enviar(c.viagem(), c.motorista().getFirebaseUid(),
            new PosicaoRequest("timeout-" + UUID.randomUUID(), -8.05, -35.05,
                clock.instant(), 5.0, 0.0));
        avancar(1);
        executarJob();
        distribuir();
        assertEquals("EM_ANDAMENTO", status(c));
        assertEquals(0, eventos(c, "VIAGEM_ENCERRADA_INATIVIDADE"));
        assertEquals(0, eventos(c, "VIAGEM_ABANDONADA_ALERTA"));
        assertEquals(0, alertas(c.motorista()));
    }
}
