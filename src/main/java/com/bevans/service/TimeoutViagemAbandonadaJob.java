package com.bevans.service;

import com.bevans.model.EstadoOperacional;
import com.bevans.model.OutboxNotificacao;
import com.bevans.model.TipoOperacao;
import com.bevans.repository.*;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class TimeoutViagemAbandonadaJob {
    private static final Logger log = LoggerFactory.getLogger(TimeoutViagemAbandonadaJob.class);
    private final EntityManager em;
    private final ViagemRepository viagens;
    private final TurmaRepository turmas;
    private final OperacaoViagemRepository operacoes;
    private final PosicaoViagemRepository posicoes;
    private final OutboxNotificacaoRepository outbox;
    private final ViagemService ciclo;
    private final Clock clock;
    private final Duration timeout;
    private final TransactionTemplate tx;

    public TimeoutViagemAbandonadaJob(EntityManager em, ViagemRepository viagens,
            TurmaRepository turmas, OperacaoViagemRepository operacoes,
            PosicaoViagemRepository posicoes, OutboxNotificacaoRepository outbox,
            ViagemService ciclo, Clock clock, PlatformTransactionManager manager,
            @Value("${app.viagem.timeout-horas:6}") long horas) {
        if (horas <= 0) throw new IllegalArgumentException("Timeout de viagem deve ser positivo.");
        this.em = em;
        this.viagens = viagens;
        this.turmas = turmas;
        this.operacoes = operacoes;
        this.posicoes = posicoes;
        this.outbox = outbox;
        this.ciclo = ciclo;
        this.clock = clock;
        this.timeout = Duration.ofHours(horas);
        this.tx = new TransactionTemplate(manager);
    }

    @Scheduled(initialDelay = 300000, fixedDelay = 300000)
    public void executar() {
        Instant limite = clock.instant().minus(timeout);
        var ids = tx.execute(status -> em.createQuery(
            "select v.id from Viagem v where v.status = 'EM_ANDAMENTO' " +
            "and v.modalidade = 'PRIVADA' and v.iniciadaEm < :limite order by v.id", Long.class)
            .setParameter("limite", limite).getResultList());
        for (Long id : ids) {
            try {
                tx.executeWithoutResult(status -> verificar(id));
            } catch (RuntimeException ex) {
                log.warn("Falha na verificação de inatividade da viagem {}; será reavaliada.", id);
            }
        }
    }

    private void verificar(Long id) {
        var v = viagens.findById(id).orElse(null);
        if (v == null) return;
        // Mesmo lock utilizado pelo GPS, embarque e encerramento manual.
        var turma = turmas.lockById(v.getTurma().getId()).orElse(null);
        if (turma == null) return;
        em.refresh(turma);
        em.refresh(v);
        if (turma.isExcluido() || v.isExcluido() ||
                !"EM_ANDAMENTO".equals(v.getStatus()) || !"PRIVADA".equals(v.getModalidade()) ||
                v.getIniciadaEm() == null) return;
        var ativa = viagens.findFirstByTurmaIdAndStatus(turma.getId(), "EM_ANDAMENTO").orElse(null);
        if (ativa == null || !id.equals(ativa.getId())) return;
        var op = operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM, id).orElse(null);
        // Sem snapshot confiável não é possível garantir ausência de embarcados.
        if (op == null || op.viagem == null || !id.equals(op.viagem.getId()) ||
                !Objects.equals(op.motorista.getId(), turma.getMotorista().getId())) return;
        Instant agora = clock.instant();
        Instant limite = agora.minus(timeout);
        if (!v.getIniciadaEm().isBefore(limite)) return;
        var gps = posicoes.findById(id).orElse(null);
        if (gps != null && recente(gps.getRecebidoEm(), limite)) return;

        // Inclui registros revogados na verificação de segurança e atividade.
        var registros = em.createQuery(
            "select r from RegistroOperacional r where r.operacao.id = :id",
            com.bevans.model.RegistroOperacional.class)
            .setParameter("id", op.id).getResultList();
        if (registros.stream().anyMatch(r -> recente(r.atualizadoEm, limite))) return;
        if (em.createQuery("select count(e) from EventoOperacional e where " +
                "e.registro.operacao.id = :id and e.criadoEm >= :limite", Long.class)
                .setParameter("id", op.id).setParameter("limite", limite).getSingleResult() > 0) return;
        if (em.createQuery("select count(a) from AlteracaoViagem a where a.operacao.id = :id " +
                "and (a.criadaEm >= :limite or a.decididaEm >= :limite)", Long.class)
                .setParameter("id", op.id).setParameter("limite", limite).getSingleResult() > 0) return;
        if (recente(op.getConclusaoEm(), limite)) return;
        if (em.createQuery("select count(o) from OutboxNotificacao o where o.operacaoId = :id " +
                "and o.criadaEm >= :limite and o.tipo not in " +
                "('VIAGEM_ABANDONADA_ALERTA','VIAGEM_ENCERRADA_INATIVIDADE'," +
                "'VAN_APROXIMANDO','VOCE_E_PROXIMO','VAN_CHEGOU')", Long.class)
                .setParameter("id", op.id).setParameter("limite", limite).getSingleResult() > 0) return;

        boolean embarcado = registros.stream().anyMatch(r -> r.estado == EstadoOperacional.EMBARCADO);
        if (embarcado) {
            registrar(op.id, op.motorista.getId(), "VIAGEM_ABANDONADA_ALERTA",
                "Viagem sem atividade recente com passageiros embarcados. Confirme a segurança e os desembarques antes de encerrar.", agora);
        } else {
            // Preserva VALIDAR_FIM, telemetria, limpeza do GPS e eventos de ciclo.
            ciclo.encerrarRota(turma.getId());
            registrar(op.id, op.motorista.getId(), "VIAGEM_ENCERRADA_INATIVIDADE",
                "Viagem encerrada automaticamente por inatividade, sem passageiros embarcados.", agora);
        }
    }

    private static boolean recente(Instant instante, Instant limite) {
        return instante != null && !instante.isBefore(limite);
    }

    private void registrar(Long operacao, Long motorista, String tipo, String mensagem, Instant agora) {
        String chave = "TIMEOUT:" + operacao + ":" + tipo;
        if (outbox.existsByChave(chave)) return;
        // A chave única existente e o lock da turma garantem deduplicação persistente.
        var evento = new OutboxNotificacao();
        evento.chave = chave;
        evento.tipo = tipo;
        evento.operacaoId = operacao;
        evento.usuarioId = motorista;
        evento.mensagem = mensagem;
        evento.criadaEm = agora;
        evento.proximaTentativa = agora;
        outbox.save(evento);
    }
}
