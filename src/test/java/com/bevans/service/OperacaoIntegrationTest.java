package com.bevans.service;
import com.bevans.model.*;
import com.bevans.dto.*;
import com.bevans.repository.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(properties={"spring.config.import=","app.firebase.enabled=false","spring.datasource.url=jdbc:h2:mem:operacao;DB_CLOSE_DELAY=-1",
 "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver",
 "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect","spring.jpa.hibernate.ddl-auto=create-drop","spring.sql.init.mode=never","APP_ALTERACAO_VIAGEM_ATIVA_ENABLED=true"})
@Import(OperacaoIntegrationTest.Tempo.class)
class OperacaoIntegrationTest {
    static class Relogio extends Clock {
        final ZoneId zona=ZoneId.of("America/Sao_Paulo");final Instant inicial=LocalDate.now(zona).atTime(12,0).atZone(zona).toInstant();volatile Instant agora=inicial;
        public Instant instant(){return agora;}public ZoneId getZone(){return zona;}public Clock withZone(ZoneId z){return Clock.fixed(agora,z);}
    }
    @TestConfiguration static class Tempo {@Bean @Primary Clock testeClock(){return new Relogio();}}
    @org.junit.jupiter.api.BeforeEach void reiniciarRelogio(){((Relogio)clock).agora=((Relogio)clock).inicial;}
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean MatrizViariaMapbox matrizViaria;
    @Autowired OperacaoService service;@Autowired ViagemService viagens;@Autowired ViagemRepository viagemRepo;
    @Autowired UsuarioRepository usuarios;@Autowired TurmaRepository turmas;@Autowired AlunoTurmaRepository vinculos;
    @Autowired EnderecoRepository enderecos;@Autowired PresencaRepository presencas;@Autowired Clock clock;
    @Autowired ExcursaoService excursoes;@Autowired ConviteExcursaoService convites;@Autowired InscricaoExcursaoService inscricoes;
    @Autowired ExecucaoExcursaoService execucoes;@Autowired RoteiroExcursaoService roteirosExcursao;@Autowired RotaPublicaService publicas;@Autowired EmbarqueService embarques;
    @Autowired ColetaPrivadaService coletas;@Autowired OperacaoViagemRepository operacoes;@Autowired RegistroOperacionalRepository registros;
    @Autowired ParadaPublicaRepository paradasPublicas;
    @Autowired RotaPublicaRepository rotasPublicasRepo;
    @Autowired com.bevans.controller.RotaController rotaController;
    @Autowired NotificacaoService notificacoes;@Autowired NotificacaoRepository notificacaoRepo;
    @Autowired OutboxNotificacaoRepository outbox;@Autowired DispositivoNotificacaoService dispositivos;
    @Autowired DispositivoNotificacaoRepository dispositivoRepo;@Autowired EntregaPushService pushes;
    @Autowired EntregaPushRepository entregaRepo;@Autowired org.springframework.transaction.PlatformTransactionManager tx;
    @Autowired org.springframework.context.ApplicationEventPublisher eventos;
    @Autowired ReservaOutboxService reservas;
    @Autowired NotificacaoInscricaoService avisosWeb;
    @Autowired PosicaoExcursaoService gpsExcursao;@Autowired PosicaoExecucaoExcursaoRepository posicoesExcursao;
    @Autowired CredencialInscricaoExcursaoRepository credenciaisInscricao;
    @Autowired TelemetriaViagemRepository telemetrias;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean PosicaoStreamService streams;
    @Autowired PosicaoViagemService gpsViagem;@Autowired ContextoProximidadeService contextoProximidade;
    @Autowired CancelamentoViagemService cancelamentoViagem;@Autowired TurmaService turmaService;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;
    record Cenario(Turma turma,Usuario dono,Usuario aluno){}
    Usuario usuario(String tipo){String id=UUID.randomUUID().toString();var u=new Usuario();u.setNome(id);u.setTelefone(id);u.setEmail(id+"@test.invalid");u.setFirebaseUid(id);u.setTipo(tipo);return usuarios.save(u);}
    Cenario cenario(){
        var d=usuario("MOTORISTA");var a=usuario("PASSAGEIRO");var t=new Turma();t.setNome("Operação");t.setMotorista(d);t.setCapacidade(12);t.setOrigemNome("Garagem");t.setOrigemLatitude(-8.0);t.setOrigemLongitude(-35.0);t.setDestinoNome("Campus");t.setDestinoLatitude(-8.3);t.setDestinoLongitude(-35.3);t=turmas.save(t);
        var v=new AlunoTurma();v.setTurma(t);v.setAluno(a);v.setStatus("APROVADO");vinculos.save(v);
        var e=new Endereco();e.setUsuario(a);e.setLatitude(-8.1);e.setLongitude(-35.1);e=enderecos.save(e);var f=new Endereco();f.setUsuario(a);f.setLatitude(-8.2);f.setLongitude(-35.2);f=enderecos.save(f);
        var p=new Presenca();p.setTurma(t);p.setUsuario(a);p.setData(LocalDate.now(clock));p.setStatus("AMBOS");p.setEnderecoIda(e);p.setEnderecoVolta(f);presencas.save(p);return new Cenario(t,d,a);
    }
    protected Usuario passageiroAdicional(Cenario c,double latitude){
        var a=usuario("PASSAGEIRO");
        var v=new AlunoTurma();v.setTurma(c.turma());v.setAluno(a);v.setStatus("APROVADO");vinculos.save(v);
        var ida=new Endereco();ida.setUsuario(a);ida.setLatitude(latitude);ida.setLongitude(-35.1);ida=enderecos.save(ida);
        var volta=new Endereco();volta.setUsuario(a);volta.setLatitude(latitude-0.01);volta.setLongitude(-35.2);volta=enderecos.save(volta);
        var p=new Presenca();p.setTurma(c.turma());p.setUsuario(a);p.setData(LocalDate.now(clock));p.setStatus("AMBOS");
        p.setEnderecoIda(ida);p.setEnderecoVolta(volta);presencas.save(p);
        return a;
    }
    Long iniciar(Cenario c,String s){viagens.iniciarRota(c.turma().getId(),s);var v=viagemRepo.findFirstByTurmaIdAndStatus(c.turma().getId(),"EM_ANDAMENTO").orElseThrow();assertEquals(clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS),v.getIniciadaEm());return v.getId();}
    private Long iniciarPublica(Cenario c,String sentido,Long rotaId){
        viagens.iniciarRota(c.turma().getId(),sentido,"PUBLICA",rotaId);
        return viagemRepo.findFirstByTurmaIdAndStatus(c.turma().getId(),"EM_ANDAMENTO").orElseThrow().getId();
    }
    private OperacaoDTO.Alteracao estado(EstadoOperacional e,long versao){return new OperacaoDTO.Alteracao(e,false,versao,null);}
    private void distribuir(){for(int i=0;i<1000;i++){Long id=reservas.reservar();if(id==null)break;notificacoes.distribuir(id);} }


    @Autowired org.springframework.jdbc.core.JdbcTemplate exclusaoJdbc;
    @Test void exclusaoCancelaCompromissosEConservaHistoricoConcluido(){
        var c=cenario();long turma=c.turma().getId();String dono=c.dono().getFirebaseUid();
        var codigo=turmaService.regenerarCodigoConvite(turma).getCodigoConvite();
        var id=iniciar(c,"VOLTA");
        assertThrows(com.bevans.exception.TurmaComRotaAtivaException.class,()->turmaService.deletarTurma(turma));
        assertEquals(codigo,turmas.findById(turma).orElseThrow().getCodigoConvite());
        var reg=service.painel(TipoOperacao.VIAGEM,id,dono).registros().getFirst();
        service.alterarDono(TipoOperacao.VIAGEM,id,reg.id(),dono,estado(EstadoOperacional.NAO_EMBARCOU,reg.versao()));
        viagens.encerrarRota(turma);
        var hoje=LocalDate.now(clock);
        // Presença vinculada ao histórico e outra futura, ainda não executada.
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),turma,hoje).orElseThrow();
        p.setViagem(viagemRepo.findById(id).orElseThrow());presencas.saveAndFlush(p);
        var futura=new Presenca();futura.setTurma(c.turma());futura.setUsuario(c.aluno());
        futura.setData(hoje.plusDays(1));futura.setStatus("AMBOS");futura=presencas.saveAndFlush(futura);
        long futuraId=futura.getId();
        var naoParticipou=usuario("PASSAGEIRO");
        var vinculo=new AlunoTurma();vinculo.setTurma(c.turma());vinculo.setAluno(naoParticipou);vinculo.setStatus("APROVADO");
        vinculos.saveAndFlush(vinculo);
        var novo=usuario("PASSAGEIRO");
        turmaService.solicitarEntradaPorCodigo(novo.getId(),codigo);
        var rota=publicas.criar(c.dono().getId(),new RotaPublicaRequest(turma,"Rota","Recife",CategoriaRota.OUTROS,ModoRota.FLEXIVEL,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),LocalTime.of(23,0)));
        publicas.publicar(rota.id(),c.dono().getId(),true);
        var pedido=embarques.solicitar(rota.id(),c.aluno().getId(),new EmbarqueRequest(hoje.plusDays(1),"IDA",null,"Pin",-8.12,-35.12,true,null));
        embarques.analisar(pedido.id(),c.dono().getId(),StatusEmbarque.APROVADO);
        var pendente=embarques.solicitar(rota.id(),novo.getId(),new EmbarqueRequest(hoje.plusDays(1),"IDA",null,"Pin",-8.13,-35.13,true,null));
        var outra=cenario();
        turmaService.deletarTurma(turma);
        assertTrue(turmas.findById(turma).isEmpty());
        assertEquals(Boolean.TRUE,exclusaoJdbc.queryForObject("select excluido from turmas where id=?",Boolean.class,turma));
        assertNull(exclusaoJdbc.queryForObject("select codigo_convite from turmas where id=?",String.class,turma));
        assertEquals("NAO_VOU",exclusaoJdbc.queryForObject("select status from presencas where id=?",String.class,futuraId));
        assertNotEquals("NAO_VOU",exclusaoJdbc.queryForObject("select status from presencas where id=?",String.class,p.getId()));
        for(var pid:List.of(pedido.id(),pendente.id()))
            assertEquals("CANCELADO",exclusaoJdbc.queryForObject("select status from solicitacoes_embarque where id=?",String.class,pid));
        assertEquals("CANCELADO",exclusaoJdbc.queryForObject("select status from aluno_turma where turma_id=? and aluno_id=?",String.class,turma,novo.getId()));
        assertEquals(Boolean.FALSE,exclusaoJdbc.queryForObject("select publicada from rotas_publicas where id=?",Boolean.class,rota.id()));
        assertEquals(404,assertThrows(ResponseStatusException.class,()->publicas.consultar(rota.id())).getStatusCode().value());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->publicas.publicar(rota.id(),c.dono().getId(),true)).getStatusCode().value());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->embarques.analisar(pendente.id(),c.dono().getId(),StatusEmbarque.APROVADO)).getStatusCode().value());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->embarques.cancelar(pendente.id(),novo.getId())).getStatusCode().value());
        assertEquals(StatusEmbarque.CANCELADO,embarques.minhas(c.aluno().getId()).stream().filter(e->e.id().equals(pedido.id())).findFirst().orElseThrow().status());
        assertTrue(embarques.minhas(outra.aluno().getId()).isEmpty());
        assertTrue(publicas.minhas(c.dono().getId()).isEmpty());
        assertTrue(turmaService.listarTurmasDoAluno(c.aluno().getId()).isEmpty());
        assertTrue(turmas.findById(outra.turma().getId()).isPresent());
        assertThrows(com.bevans.exception.RecursoNaoEncontradoException.class,()->turmaService.deletarTurma(turma));
        assertThrows(com.bevans.exception.RecursoNaoEncontradoException.class,()->turmaService.solicitarEntradaPorCodigo(novo.getId(),codigo));
        assertThrows(com.bevans.exception.RecursoNaoEncontradoException.class,()->viagens.iniciarRota(turma,"IDA"));
        var h=turmaService.historicoConcluido(turma,dono,null);
        assertEquals(List.of(id),h.stream().map(ViagemRepository.HistoricoConcluido::getViagemId).toList());
        assertEquals("FINALIZADA",h.getFirst().getStatus());assertNotNull(h.getFirst().getDataCriacao());
        assertNull(h.getFirst().getEstadoPassageiro());
        assertEquals("NAO_EMBARCOU",turmaService.historicoConcluido(turma,c.aluno().getFirebaseUid(),null).getFirst().getEstadoPassageiro());
        assertTrue(turmaService.historicoConcluido(turma,dono,id).isEmpty());
        for(var intruso:List.of(naoParticipou,novo,outra.dono(),outra.aluno()))
            assertThrows(com.bevans.exception.RecursoNaoEncontradoException.class,()->turmaService.historicoConcluido(turma,intruso.getFirebaseUid(),null));
    }

    @Test void eventosAntigosEEntregaReservadaNaoReabremTurmaExcluida(){
        var c=cenario();var id=iniciar(c,"VOLTA");var uid=c.dono().getFirebaseUid();
        var r=service.painel(TipoOperacao.VIAGEM,id,uid).registros().getFirst();
        service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.NAO_EMBARCOU,r.versao()));
        viagens.encerrarRota(c.turma().getId());
        String token="exclusao-local-"+UUID.randomUUID();
        var d=dispositivos.registrar(c.aluno().getFirebaseUid(),new NotificacaoDTO.Dispositivo(UUID.randomUUID().toString(),token,true));
        distribuir();
        var reserva=pushes.reservar();assertNotNull(reserva);assertEquals(token,reserva.token());
        var vinculo=vinculos.findByTurmaIdAndAlunoId(c.turma().getId(),c.aluno().getId()).orElseThrow();
        var op=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        String antiga="EXCLUSAO-ANTIGA-"+id;
        eventos.publishEvent(new EventosDeViagem.Operacao(op.id,null,"VIAGEM_FINALIZADA",antiga));
        eventos.publishEvent(new EventosDeViagem.Direto("PRESENCA_ALTERADA","PRESENCA_TURMA",vinculo.getId(),c.dono().getId(),null,antiga+":P"));
        turmaService.deletarTurma(c.turma().getId());
        assertFalse(pushes.confirmarEnvio(reserva));
        distribuir();
        assertEquals("DESCARTADA",exclusaoJdbc.queryForObject("select estado from outbox_notificacao where chave=?",String.class,antiga));
        assertEquals("DESCARTADA",exclusaoJdbc.queryForObject("select estado from outbox_notificacao where chave=?",String.class,antiga+":P"));
        assertEquals(1,notificacoes.listar(c.aluno().getFirebaseUid(),0,50).stream().filter(n->"TURMA_EXCLUIDA".equals(n.tipo())).count());
        assertFalse(notificacoes.listar(c.dono().getFirebaseUid(),0,50).stream().anyMatch(n->"TURMA_EXCLUIDA".equals(n.tipo())));
        dispositivos.revogar(c.aluno().getFirebaseUid(),d.instalacaoId());
    }

    @Test void exclusaoReverteIntegralmenteCompromissosQuandoTransacaoFalha(){
        var c=cenario();long id=c.turma().getId();
        String codigo=turmaService.regenerarCodigoConvite(id).getCodigoConvite();
        var rota=publicas.criar(c.dono().getId(),new RotaPublicaRequest(id,"Rota","Recife",CategoriaRota.OUTROS,
            ModoRota.FLEXIVEL,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),null));
        publicas.publicar(rota.id(),c.dono().getId(),true);
        var pedido=embarques.solicitar(rota.id(),c.aluno().getId(),new EmbarqueRequest(LocalDate.now(clock).plusDays(1),
            "IDA",null,"Pin",-8.12,-35.12,true,null));
        assertThrows(IllegalStateException.class,()->new org.springframework.transaction.support.TransactionTemplate(tx).executeWithoutResult(s->{
            turmaService.deletarTurma(id);
            throw new IllegalStateException("Falha antes do commit");
        }));
        assertEquals(codigo,turmas.findById(id).orElseThrow().getCodigoConvite());
        assertEquals(Boolean.TRUE,exclusaoJdbc.queryForObject("select publicada from rotas_publicas where id=?",Boolean.class,rota.id()));
        assertEquals("PENDENTE",exclusaoJdbc.queryForObject("select status from solicitacoes_embarque where id=?",String.class,pedido.id()));
        assertEquals("AMBOS",exclusaoJdbc.queryForObject("select status from presencas where turma_id=?",String.class,id));
        assertFalse(outbox.existsByChave("TURMA_EXCLUIDA:"+id+":"+c.aluno().getId()));
    }

    @Test void exclusaoSerializaComNovosEmbarquesEConvites() throws Exception{
        var c=cenario();long turma=c.turma().getId();
        String codigo=turmaService.regenerarCodigoConvite(turma).getCodigoConvite();
        var visitante=usuario("PASSAGEIRO");
        var rota=publicas.criar(c.dono().getId(),new RotaPublicaRequest(turma,"Rota","Recife",CategoriaRota.OUTROS,
            ModoRota.FLEXIVEL,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),null));
        publicas.publicar(rota.id(),c.dono().getId(),true);
        try(var pool=Executors.newFixedThreadPool(3)){
            var prontos=new CountDownLatch(3);var largada=new CountDownLatch(1);
            var pedido=pool.submit(()->{prontos.countDown();largada.await();
                try{return embarques.solicitar(rota.id(),c.aluno().getId(),new EmbarqueRequest(LocalDate.now(clock).plusDays(1),
                    "IDA",null,"Pin",-8.12,-35.12,true,null)).id();}
                catch(ResponseStatusException ex){assertEquals(404,ex.getStatusCode().value());return null;}});
            var convite=pool.submit(()->{prontos.countDown();largada.await();
                try{turmaService.solicitarEntradaPorCodigo(visitante.getId(),codigo);return true;}
                catch(com.bevans.exception.RecursoNaoEncontradoException ex){return false;}});
            var exclusao=pool.submit(()->{prontos.countDown();largada.await();turmaService.deletarTurma(turma);return true;});
            try{assertTrue(prontos.await(10,TimeUnit.SECONDS));}finally{largada.countDown();}
            Long pid=pedido.get(30,TimeUnit.SECONDS);boolean vinculou=convite.get(30,TimeUnit.SECONDS);
            assertTrue(exclusao.get(30,TimeUnit.SECONDS));assertTrue(turmas.findById(turma).isEmpty());
            assertEquals(0L,exclusaoJdbc.queryForObject("select count(*) from solicitacoes_embarque where rota_id=? and status in ('PENDENTE','APROVADO')",Long.class,rota.id()));
            assertEquals(0L,exclusaoJdbc.queryForObject("select count(*) from aluno_turma where turma_id=? and status='PENDENTE'",Long.class,turma));
            if(pid!=null)assertEquals("CANCELADO",exclusaoJdbc.queryForObject("select status from solicitacoes_embarque where id=?",String.class,pid));
            if(vinculou)assertEquals("CANCELADO",exclusaoJdbc.queryForObject("select status from aluno_turma where turma_id=? and aluno_id=?",String.class,turma,visitante.getId()));
        }
    }

    @Test void exclusaoEInicioConcorrentesSerializamNoMesmoLock() throws Exception {
        var c=cenario();long turma=c.turma().getId();
        try(var pool=Executors.newFixedThreadPool(2)){
            var prontos=new CountDownLatch(2);var largada=new CountDownLatch(1);
            var inicio=pool.submit(()->{prontos.countDown();largada.await();
                try{viagens.iniciarRota(turma,"IDA");return true;}
                catch(com.bevans.exception.RecursoNaoEncontradoException ex){return false;}});
            var exclusao=pool.submit(()->{prontos.countDown();largada.await();
                try{turmaService.deletarTurma(turma);return true;}
                catch(com.bevans.exception.TurmaComRotaAtivaException ex){return false;}});
            try{assertTrue(prontos.await(10,TimeUnit.SECONDS));}finally{largada.countDown();}
            boolean iniciou=inicio.get(30,TimeUnit.SECONDS),excluiu=exclusao.get(30,TimeUnit.SECONDS);
            assertNotEquals(iniciou,excluiu);
            assertEquals(iniciou,viagemRepo.existsByTurmaIdAndStatus(turma,"EM_ANDAMENTO"));
            assertEquals(excluiu,turmas.findById(turma).isEmpty());
        }
    }

    @Test void confirmacaoIndividualConcluiParadaNaMesmaTransacaoSemDuplicarEvento(){
        for(String sentido:List.of("IDA","VOLTA")){
            var c=cenario();var id=iniciar(c,sentido);var uid=c.dono().getFirebaseUid();
            var s=service.snapshotViagem(id,uid);var p=s.roteiro().get(1);
            var r=s.painel().registros().getFirst();
            String chave="1:"+p.tipo()+":"+(p.paradaId()==null?"":p.paradaId());
            var destino="IDA".equals(sentido)?EstadoOperacional.EMBARCADO:EstadoOperacional.DESEMBARCADO;
            var pedido=new OperacaoDTO.Alteracao(destino,false,r.versao(),null,s.painel().ordemRevisao(),chave);
            assertThrows(AccessDeniedException.class,()->service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),c.aluno().getFirebaseUid(),pedido));
            var obsoleto=new OperacaoDTO.Alteracao(destino,false,r.versao(),null,s.painel().ordemRevisao()+1,chave);
            assertThrows(ResponseStatusException.class,()->service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,obsoleto));
            assertEquals(r.estado(),service.snapshotViagem(id,uid).painel().registros().getFirst().estado());
            int eventos=service.historico(TipoOperacao.VIAGEM,id,r.id(),uid).size();
            service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,pedido);
            assertEquals(List.of(chave),service.snapshotViagem(id,uid).paradasConcluidas());
            service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,pedido);
            assertEquals(eventos+1,service.historico(TipoOperacao.VIAGEM,id,r.id(),uid).size());
            service.concluirParada(id,uid,new OperacaoDTO.ConclusaoParadaRequest(s.painel().ordemRevisao(),chave,false));
            service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,pedido);
            assertTrue(service.snapshotViagem(id,uid).paradasConcluidas().isEmpty());
        }
    }

    @Test void paradaCompartilhadaSoAvancaAposConfirmacaoExplicitaDeCadaPessoa(){
        var c=cenario();var outro=passageiroAdicional(c,-8.17);
        var uid=c.dono().getFirebaseUid();
        for(var aluno:List.of(c.aluno(),outro)){
            var p=presencas.findByUsuarioIdAndTurmaIdAndData(aluno.getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
            p.setStatus("NAO_VOU");presencas.saveAndFlush(p);
        }
        var cfg=coletas.configurar(c.turma().getId(),"IDA",uid,new ColetaPrivadaRequest(ModoColetaPrivada.PARADAS_DEFINIDAS,0L,List.of(new ColetaPrivadaRequest.Parada(null,"Compartilhada",-8.1,-35.1,null,true))));
        for(var aluno:List.of(c.aluno(),outro))
            coletas.escolher(c.turma().getId(),"IDA",aluno.getFirebaseUid(),null,cfg.paradas().getFirst().id(),cfg.versao());
        for(var aluno:List.of(c.aluno(),outro)){
            var p=presencas.findByUsuarioIdAndTurmaIdAndData(aluno.getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
            p.setStatus("IDA");presencas.saveAndFlush(p);
        }
        var id=iniciar(c,"IDA");var snap=service.snapshotViagem(id,uid);
        var ponto=snap.roteiro().get(1);assertEquals(2,ponto.passageiros().size());
        var a=snap.painel().registros().get(0);var b=snap.painel().registros().get(1);
        var chave="1:"+ponto.tipo()+":"+ponto.paradaId();
        service.alterarDono(TipoOperacao.VIAGEM,id,a.id(),uid,new OperacaoDTO.Alteracao(EstadoOperacional.EMBARCADO,false,a.versao(),null,snap.painel().ordemRevisao(),chave));
        var parcial=service.snapshotViagem(id,uid);
        assertTrue(parcial.paradasConcluidas().isEmpty());
        assertEquals(EstadoOperacional.AGUARDANDO,parcial.painel().registros().stream().filter(r->r.id().equals(b.id())).findFirst().orElseThrow().estado());
        var ausencia=new OperacaoDTO.Alteracao(EstadoOperacional.NAO_EMBARCOU,false,b.versao(),null,snap.painel().ordemRevisao(),chave);
        int eventos=service.historico(TipoOperacao.VIAGEM,id,b.id(),uid).size();
        service.alterarDono(TipoOperacao.VIAGEM,id,b.id(),uid,ausencia);
        service.alterarDono(TipoOperacao.VIAGEM,id,b.id(),uid,ausencia);
        assertEquals(List.of(chave),service.snapshotViagem(id,uid).paradasConcluidas());
        assertEquals(eventos+1,service.historico(TipoOperacao.VIAGEM,id,b.id(),uid).size());
    }

    @Test void confirmacaoNaParadaNaoPermiteSaltarOrdemOficial(){
        var c=cenario();passageiroAdicional(c,-8.17);var id=iniciar(c,"IDA");var uid=c.dono().getFirebaseUid();
        var s=service.snapshotViagem(id,uid);var p=s.roteiro().get(2);
        var r=s.painel().registros().stream().filter(x->Objects.equals(x.alunoId(),p.passageiros().getFirst().getId())).findFirst().orElseThrow();
        var chave="2:"+p.tipo()+":"+(p.paradaId()==null?"":p.paradaId());
        var pedido=new OperacaoDTO.Alteracao(EstadoOperacional.EMBARCADO,false,r.versao(),null,s.painel().ordemRevisao(),chave);
        assertThrows(ResponseStatusException.class,()->service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,pedido));
        assertTrue(service.snapshotViagem(id,uid).paradasConcluidas().isEmpty());
        assertEquals(r.estado(),service.snapshotViagem(id,uid).painel().registros().stream().filter(x->x.id().equals(r.id())).findFirst().orElseThrow().estado());
    }

    @Test void conclusaoParadasPersisteERevertePrefixoComAutorizacaoERevisao(){
        var c=cenario();passageiroAdicional(c,-8.17);var id=iniciar(c,"IDA");var uid=c.dono().getFirebaseUid();
        var snap=service.snapshotViagem(id,uid);var p=snap.roteiro().get(1);var q=snap.roteiro().get(2);
        String k="1:"+p.tipo()+":"+(p.paradaId()==null?"":p.paradaId());
        String k2="2:"+q.tipo()+":"+(q.paradaId()==null?"":q.paradaId());
        var concluir=new OperacaoDTO.ConclusaoParadaRequest(0L,k,true);
        assertThrows(AccessDeniedException.class,()->service.concluirParada(id,c.aluno().getFirebaseUid(),concluir));
        assertThrows(AccessDeniedException.class,()->service.concluirParada(id,usuario("MOTORISTA").getFirebaseUid(),concluir));
        assertThrows(ResponseStatusException.class,()->service.concluirParada(id,uid,concluir));
        assertThrows(ResponseStatusException.class,()->service.concluirParada(id,uid,new OperacaoDTO.ConclusaoParadaRequest(1L,k,true)));
        assertThrows(ResponseStatusException.class,()->service.concluirParada(id,uid,new OperacaoDTO.ConclusaoParadaRequest(0L,"0:ORIGEM:",true)));
        for(var reg:snap.painel().registros())service.alterarDono(TipoOperacao.VIAGEM,id,reg.id(),uid,estado(EstadoOperacional.NAO_EMBARCOU,reg.versao()));
        assertThrows(ResponseStatusException.class,()->service.concluirParada(id,uid,new OperacaoDTO.ConclusaoParadaRequest(0L,k2,true)));
        assertEquals(List.of(k),service.concluirParada(id,uid,concluir).paradasConcluidas());
        assertEquals(List.of(k),service.concluirParada(id,uid,concluir).paradasConcluidas());
        assertEquals(List.of(k,k2),service.concluirParada(id,uid,new OperacaoDTO.ConclusaoParadaRequest(0L,k2,true)).paradasConcluidas());
        assertEquals(List.of(k,k2),service.snapshotViagem(id,uid).paradasConcluidas());
        var reverter=new OperacaoDTO.ConclusaoParadaRequest(0L,k,false);
        assertEquals(List.of(),service.concluirParada(id,uid,reverter).paradasConcluidas());
        assertEquals(List.of(),service.concluirParada(id,uid,reverter).paradasConcluidas());
        assertEquals(List.of(),service.snapshotViagem(id,uid).paradasConcluidas());
    }

    @Test void snapshotOperacionalIncluiRevisaoEProtegeTitular() throws Exception{
        var c=cenario();passageiroAdicional(c,-8.17);var id=iniciar(c,"IDA");var uid=c.dono().getFirebaseUid();
        var antes=service.snapshotViagem(id,uid);
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        assertEquals(json.valueToTree(service.roteiroViagem(id,uid)),json.valueToTree(antes.roteiro()));
        assertEquals(service.painel(TipoOperacao.VIAGEM,id,uid),antes.painel());
        assertThrows(AccessDeniedException.class,()->service.snapshotViagem(id,c.aluno().getFirebaseUid()));
        assertThrows(AccessDeniedException.class,()->service.snapshotViagem(id,usuario("MOTORISTA").getFirebaseUid()));
        var ordem=service.ordemAtiva(id,uid);
        var chaves=new ArrayList<>(SequenciaOperacional.chaves(antes.roteiro()));
        java.util.Collections.swap(chaves,1,2);
        service.salvarOrdemAtiva(id,uid,new OrdemRoteiroDTO.Pedido(ordem.versao(),chaves,"SALVAR"));
        var depois=service.snapshotViagem(id,uid);
        assertTrue(depois.painel().ordemRevisao()>antes.painel().ordemRevisao());
        assertEquals(chaves,SequenciaOperacional.chaves(depois.roteiro()));
    }
    @Test void presencaNotificaTitularComTotaisENaoRepeteSemMudanca(){
        var c=cenario();var b=passageiroAdicional(c,-8.15);var outra=cenario();
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        var ctx=org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
            c.aluno().getFirebaseUid(),null,List.of()));
        org.springframework.security.core.context.SecurityContextHolder.setContext(ctx);
        try{
            rotaController.confirmarPresenca(c.aluno().getId(),c.turma().getId(),"IDA",p.getEnderecoIda().getId(),null);
            rotaController.confirmarPresenca(c.aluno().getId(),c.turma().getId(),"IDA",p.getEnderecoIda().getId(),null);
            distribuir();
            var avisos=notificacoes.listar(c.dono().getFirebaseUid(),0,50).stream().filter(n->n.tipo().equals("PRESENCA_ALTERADA")).toList();
            assertEquals(1,avisos.size());assertTrue(avisos.getFirst().mensagem().contains(c.aluno().getNome()));
            assertTrue(avisos.getFirst().mensagem().contains("ida 2, volta 1"));
            assertTrue(notificacoes.listar(outra.dono().getFirebaseUid(),0,50).isEmpty());
            assertTrue(notificacoes.listar(b.getFirebaseUid(),0,50).isEmpty());
            rotaController.confirmarPresenca(c.aluno().getId(),c.turma().getId(),"LIMPAR",null,null);
            distribuir();
            var retirada=notificacoes.listar(c.dono().getFirebaseUid(),0,50).getContent().getFirst();
            assertTrue(retirada.mensagem().contains("ida 1, volta 1"));
        }finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
    }
    @Test void pedidosAtivosNotificamSomenteTitularEDecisaoUmaVez(){
        var c=cenario();var b=passageiroAdicional(c,-8.17);var outro=cenario();
        Long id=iniciar(c,"IDA");String dono=c.dono().getFirebaseUid(),uid=b.getFirebaseUid();
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(b.getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        var pedido=service.solicitarAlteracao(id,uid,new AlteracaoViagemDTO.Pedido(p.getEnderecoVolta().getId()));
        assertEquals(pedido.id(),service.solicitarAlteracao(id,uid,new AlteracaoViagemDTO.Pedido(p.getEnderecoVolta().getId())).id());
        distribuir();
        assertEquals(1,notificacoes.listar(dono,0,50).stream().filter(n->n.tipo().equals("ALTERACAO_ENDERECO")).count());
        assertTrue(notificacoes.listar(outro.dono().getFirebaseUid(),0,50).isEmpty());
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(false));
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(false));
        distribuir();
        assertEquals(1,notificacoes.listar(uid,0,50).stream().filter(n->n.tipo().equals("ALTERACAO_RECUSADA")).count());
        assertFalse(notificacoes.listar(c.aluno().getFirebaseUid(),0,50).stream().anyMatch(n->n.tipo().equals("ALTERACAO_RECUSADA")));
        var cancelamento=service.solicitarCancelamentoPresenca(id,uid);
        distribuir();
        assertEquals(1,notificacoes.listar(dono,0,50).stream().filter(n->n.tipo().equals("ALTERACAO_CANCELAMENTO")).count());
        gpsViagem.enviar(id,dono,new PosicaoRequest("cancelar-alerta",-8.05,-35.05,clock.instant(),5.0,0.0));
        service.decidirAlteracao(id,cancelamento.id(),dono,new AlteracaoViagemDTO.Decisao(true,true));
        distribuir();
        assertEquals(1,notificacoes.listar(uid,0,50).stream().filter(n->n.tipo().equals("ALTERACAO_APROVADA")).count());
    }
    @Test void embarqueTardioEInicioVoltaNaoAvisamAusenteAteAprovacao(){
        var c=cenario();var b=passageiroAdicional(c,-8.17);var x=ausenteParaInsercao(c,-8.20);
        Long id=iniciar(c,"VOLTA");String dono=c.dono().getFirebaseUid(),uid=x.getFirebaseUid();
        distribuir();
        assertTrue(notificacoes.listar(b.getFirebaseUid(),0,50).stream().anyMatch(n->n.tipo().equals("VIAGEM_INICIADA")&&n.mensagem().contains("volta")));
        assertTrue(notificacoes.listar(uid,0,50).isEmpty());
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(x.getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        var pedido=service.solicitarAlteracao(id,uid,new AlteracaoViagemDTO.Pedido(p.getEnderecoVolta().getId()));
        distribuir();
        assertEquals(1,notificacoes.listar(dono,0,50).stream().filter(n->n.tipo().equals("ALTERACAO_EMBARQUE_TARDIO")).count());
        assertTrue(notificacoes.listar(uid,0,50).isEmpty());
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(false));
        distribuir();
        assertEquals(1,notificacoes.listar(uid,0,50).stream().filter(n->n.tipo().equals("ALTERACAO_RECUSADA")).count());
    }
    @Test void envioReservadoRevalidaVinculoAntesDeChamarFirebase(){
        var c=cenario();Long id=iniciar(c,"IDA");
        var d=dispositivos.registrar(c.aluno().getFirebaseUid(),new NotificacaoDTO.Dispositivo(UUID.randomUUID().toString(),"token-local-"+UUID.randomUUID(),true));
        distribuir();var pedido=pushes.reservar();assertNotNull(pedido);assertTrue(pushes.confirmarEnvio(pedido));
        var v=vinculos.findByTurmaIdAndAlunoId(c.turma().getId(),c.aluno().getId()).orElseThrow();
        v.setStatus("REJEITADO");vinculos.saveAndFlush(v);
        assertFalse(pushes.confirmarEnvio(pedido));assertEquals("CANCELADA",entregaRepo.findById(pedido.entrega()).orElseThrow().estado);
        dispositivos.revogar(c.aluno().getFirebaseUid(),d.instalacaoId());
    }
    @Test void lembreteDestinoSoAposQuinzeMinutosContinuosSemRepetir(){
        var c=cenario();Long id=iniciar(c,"IDA");String dono=c.dono().getFirebaseUid();
        for(int i=0;i<=181;i++){
            if(i>0)((Relogio)clock).agora=clock.instant().plusSeconds(5);
            gpsViagem.enviar(id,dono,new PosicaoRequest("destino-"+i,-8.3,-35.3,clock.instant(),5.0,0.0));
            if(i==180)assertFalse(outbox.existsByChave("ENCERRAMENTO:"+id));
        }
        assertTrue(outbox.existsByChave("ENCERRAMENTO:"+id));
        distribuir();
        assertEquals(1,notificacoes.listar(dono,0,50).stream().filter(n->n.tipo().equals("LEMBRETE_ENCERRAMENTO")).count());
        assertFalse(notificacoes.listar(c.aluno().getFirebaseUid(),0,50).stream().anyMatch(n->n.tipo().equals("LEMBRETE_ENCERRAMENTO")));
        ((Relogio)clock).agora=clock.instant().plusSeconds(5);
        gpsViagem.enviar(id,dono,new PosicaoRequest("destino-extra",-8.3,-35.3,clock.instant(),5.0,0.0));
        distribuir();
        assertEquals(1,notificacoes.listar(dono,0,50).stream().filter(n->n.tipo().equals("LEMBRETE_ENCERRAMENTO")).count());
    }

    @Test void radarEtaIndividualIdaIsolaTitularesEExpiraSemMapbox() throws Exception {
        var c=cenario();var b=passageiroAdicional(c,-8.17);Long id=iniciar(c,"IDA");String dono=c.dono().getFirebaseUid();
        var pontos=service.roteiroViagem(id,dono);
        var primeiro=usuarios.findById(pontos.get(1).passageiros().getFirst().getId()).orElseThrow();
        var segundo=usuarios.findById(pontos.get(2).passageiros().getFirst().getId()).orElseThrow();
        var uid1=primeiro.getFirebaseUid();var uid2=segundo.getFirebaseUid();
        assertNull(gpsViagem.radar(id,uid1).eta());
        org.mockito.Mockito.clearInvocations(matrizViaria);
        gpsViagem.enviar(id,dono,new PosicaoRequest("eta-ida",-8.02,-35.02,clock.instant(),5.0,10.0));
        var a=gpsViagem.radar(id,uid1);var z=gpsViagem.radar(id,uid2);
        assertEquals(0,a.eta().paradasAntes());assertEquals(1,z.eta().paradasAntes());
        assertEquals("EMBARQUE",a.eta().alvo());assertEquals("EMBARQUE",z.eta().alvo());
        assertTrue(z.eta().distanciaRestanteMetros()>a.eta().distanciaRestanteMetros());
        assertTrue(z.eta().etaMaxSegundos()>a.eta().etaMaxSegundos());
        assertEquals(a.latitude(),z.latitude());assertEquals(clock.instant().plusSeconds(30),a.expiraEm());
        var arvore=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(a);
        assertEquals(8,arvore.path("eta").size());assertFalse(arvore.has("roteiro"));
        assertFalse(arvore.toString().contains(segundo.getNome()));
        assertNull(gpsViagem.radar(id,dono).eta());
        var externo=usuario("PASSAGEIRO");
        assertThrows(AccessDeniedException.class,()->gpsViagem.radar(id,externo.getFirebaseUid()));
        var r=service.minha(id,uid1);
        service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),dono,estado(EstadoOperacional.EMBARCADO,r.versao()));
        assertEquals("DESTINO",gpsViagem.radar(id,uid1).eta().alvo());
        assertEquals(0,gpsViagem.radar(id,uid2).eta().paradasAntes());
        var vinculo=vinculos.findByTurmaIdAndAlunoId(c.turma().getId(),segundo.getId()).orElseThrow();
        vinculo.setStatus("REJEITADO");vinculos.saveAndFlush(vinculo);
        assertThrows(AccessDeniedException.class,()->gpsViagem.radar(id,uid2));
        assertThrows(AccessDeniedException.class,()->gpsViagem.revalidarRadar(id,uid2));
        ((Relogio)clock).agora=clock.instant().plusSeconds(30);
        var expirado=gpsViagem.radar(id,uid1);
        assertEquals("DESATUALIZADA",expirado.estado());assertNull(expirado.latitude());assertNull(expirado.eta());
        org.mockito.Mockito.verifyNoInteractions(matrizViaria);
    }
    @Test void radarVoltaPrivadaDesembarqueERevogacaoDePresenca(){
        var c=cenario();passageiroAdicional(c,-8.15);Long id=iniciar(c,"VOLTA");String dono=c.dono().getFirebaseUid();
        var pontos=service.roteiroViagem(id,dono);
        var primeiro=usuarios.findById(pontos.get(1).passageiros().getFirst().getId()).orElseThrow();
        var segundo=usuarios.findById(pontos.get(2).passageiros().getFirst().getId()).orElseThrow();
        var uid1=primeiro.getFirebaseUid();var uid2=segundo.getFirebaseUid();
        gpsViagem.enviar(id,dono,new PosicaoRequest("eta-volta",-8.28,-35.28,clock.instant(),5.0,0.0));
        assertEquals("DESEMBARQUE",gpsViagem.radar(id,uid1).eta().alvo());
        assertEquals(1,gpsViagem.radar(id,uid2).eta().paradasAntes());
        var r=service.minha(id,uid1);
        service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),dono,estado(EstadoOperacional.DESEMBARCADO,r.versao()));
        assertNull(gpsViagem.radar(id,uid1).eta());
        assertEquals(0,gpsViagem.radar(id,uid2).eta().paradasAntes());
        var pedido=service.solicitarCancelamentoPresenca(id,uid2);
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true,true));
        assertNull(gpsViagem.radar(id,uid2).eta());
        cancelamentoViagem.cancelar(id,dono);
        assertEquals("FINALIZADA",gpsViagem.radar(id,uid1).estado());
        assertNull(gpsViagem.radar(id,uid1).eta());assertFalse(gpsViagem.revalidarRadar(id,uid1));
    }
    @Test void radarSsePublicaGpsERoteiroSomenteDepoisDoCommit() throws Exception {
        var c=cenario();var b=passageiroAdicional(c,-8.17);Long id=iniciar(c,"IDA");String dono=c.dono().getFirebaseUid(),aluno=b.getFirebaseUid();
        var template=new org.springframework.transaction.support.TransactionTemplate(tx);
        var eventoGps=new EventosDeViagem.Gps(TipoOperacao.VIAGEM,id);
        var eventoRota=new EventosDeViagem.Radar(id);
        var fix=new PosicaoRequest("eta-commit",-8.05,-35.05,clock.instant(),5.0,0.0);
        streams.abrir(id,aluno,clock.instant().plusSeconds(120));
        try{
            template.executeWithoutResult(s->{
                gpsViagem.enviar(id,dono,fix);
                eventos.publishEvent(eventoRota);
                org.mockito.Mockito.verify(streams,org.mockito.Mockito.never()).gpsConfirmado(eventoGps);
                org.mockito.Mockito.verify(streams,org.mockito.Mockito.never()).roteiroConfirmado(eventoRota);
                s.setRollbackOnly();
            });
            org.mockito.Mockito.verify(streams,org.mockito.Mockito.never()).gpsConfirmado(eventoGps);
            org.mockito.Mockito.verify(streams,org.mockito.Mockito.never()).roteiroConfirmado(eventoRota);
            assertEquals("SEM_LOCALIZACAO",gpsViagem.radar(id,aluno).estado());
            gpsViagem.enviar(id,dono,fix);
            org.mockito.Mockito.verify(streams).gpsConfirmado(eventoGps);
            gpsViagem.enviar(id,dono,fix);
            org.mockito.Mockito.verify(streams,org.mockito.Mockito.times(1)).gpsConfirmado(eventoGps);
            var endereco=new Endereco();endereco.setUsuario(b);endereco.setLatitude(-8.25);endereco.setLongitude(-35.25);endereco=enderecos.saveAndFlush(endereco);
            var pedido=service.solicitarAlteracao(id,aluno,new AlteracaoViagemDTO.Pedido(endereco.getId()));
            service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true));
            org.mockito.Mockito.verify(streams).roteiroConfirmado(eventoRota);
            assertEquals(1,gpsViagem.radar(id,aluno).eta().ordemRevisao());
            cancelamentoViagem.cancelar(id,dono);
            org.mockito.Mockito.verify(streams).cicloConfirmado(new EventosDeViagem.Viagem("CANCELADA",id));
            long limite=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            while(streams.quantidade()>0&&System.nanoTime()<limite)Thread.sleep(10);
            assertEquals(0,streams.quantidade());
        }finally{
            // Garante limpeza da conexão inclusive se uma asserção falhar.
            ((Relogio)clock).agora=clock.instant().plusSeconds(121);streams.expirar();
        }
    }

    private Usuario ausenteParaInsercao(Cenario c,double latitude){
        var a=passageiroAdicional(c,latitude);
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(a.getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        p.setStatus("NAO_VOU");presencas.saveAndFlush(p);return a;
    }
    @Test void insercaoTardiaNoMeioPreservaProximaERevalidaCapacidadeNaAprovacao(){
        var c=cenario();var b=passageiroAdicional(c,-8.16);var z=passageiroAdicional(c,-8.23);
        var x=ausenteParaInsercao(c,-8.13);var y=ausenteParaInsercao(c,-8.19);
        c.turma().setCapacidade(4);turmas.saveAndFlush(c.turma());
        Long id=iniciar(c,"IDA");String dono=c.dono().getFirebaseUid();
        var original=service.roteiroViagem(id,dono);
        assertEquals(c.aluno().getId(),original.get(1).passageiros().getFirst().getId());
        assertEquals(b.getId(),original.get(2).passageiros().getFirst().getId());
        assertEquals(z.getId(),original.get(3).passageiros().getFirst().getId());
        var px=presencas.findByUsuarioIdAndTurmaIdAndData(x.getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        var py=presencas.findByUsuarioIdAndTurmaIdAndData(y.getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        var pedido=service.solicitarAlteracao(id,x.getFirebaseUid(),new AlteracaoViagemDTO.Pedido(px.getEnderecoIda().getId()));
        var segundo=service.solicitarAlteracao(id,y.getFirebaseUid(),new AlteracaoViagemDTO.Pedido(py.getEnderecoIda().getId()));
        gpsViagem.enviar(id,dono,new PosicaoRequest("parado-insercao",-8.05,-35.05,clock.instant(),5.0,0.0));
        org.mockito.Mockito.clearInvocations(matrizViaria);
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true));
        org.mockito.Mockito.verifyNoInteractions(matrizViaria);
        var atual=service.roteiroViagem(id,dono);
        assertEquals(List.of(c.aluno().getId(),x.getId(),b.getId(),z.getId()),atual.subList(1,atual.size()-1).stream().map(p->p.passageiros().getFirst().getId()).toList());
        assertEquals(original.getFirst(),atual.getFirst());assertEquals(original.getLast(),atual.getLast());
        var op=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(op.id);
        for(int i=0;i<rs.size();i++)assertEquals(i+1,rs.get(i).ordem);
        assertEquals(1,op.getOrdemRevisao());
        assertEquals(1,telemetrias.findById(id).orElseThrow().getRevisoesRoteiro());
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.decidirAlteracao(id,segundo.id(),dono,new AlteracaoViagemDTO.Decisao(true))).getStatusCode().value());
        assertEquals(4,service.painel(TipoOperacao.VIAGEM,id,dono).contadores().esperados());
        assertEquals(1,telemetrias.findById(id).orElseThrow().getRevisoesRoteiro());
    }
    @Test void proximaParadaNaoPodeSerRemovidaParaAlterarEndereco(){
        var c=cenario();passageiroAdicional(c,-8.17);Long id=iniciar(c,"IDA");
        String aluno=c.aluno().getFirebaseUid(),dono=c.dono().getFirebaseUid();
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        var pedido=service.solicitarAlteracao(id,aluno,new AlteracaoViagemDTO.Pedido(p.getEnderecoVolta().getId()));
        gpsViagem.enviar(id,dono,new PosicaoRequest("protegida",-8.05,-35.05,clock.instant(),5.0,0.0));
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true))).getStatusCode().value());
        assertEquals(-8.1,service.roteiroViagem(id,dono).get(1).latitude());
        assertEquals(0,service.painel(TipoOperacao.VIAGEM,id,dono).ordemRevisao());
        assertEquals(0,telemetrias.findById(id).orElseThrow().getRevisoesRoteiro());
        assertEquals("PENDENTE",service.minhaAlteracao(id,aluno).solicitacao().estado());
    }
    @Test void mudancaDeEnderecoReinsereNoSufixoEAtualizaOrdens(){
        var c=cenario();var b=passageiroAdicional(c,-8.16);var z=passageiroAdicional(c,-8.23);Long id=iniciar(c,"IDA");
        String dono=c.dono().getFirebaseUid();
        var endereco=new Endereco();endereco.setUsuario(b);endereco.setLatitude(-8.27);endereco.setLongitude(-35.26);endereco=enderecos.saveAndFlush(endereco);
        var pedido=service.solicitarAlteracao(id,b.getFirebaseUid(),new AlteracaoViagemDTO.Pedido(endereco.getId()));
        gpsViagem.enviar(id,dono,new PosicaoRequest("parado-reinsere",-8.05,-35.05,clock.instant(),5.0,0.0));
        org.mockito.Mockito.clearInvocations(matrizViaria);
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true));
        org.mockito.Mockito.verifyNoInteractions(matrizViaria);
        var atual=service.roteiroViagem(id,dono);
        assertEquals(List.of(c.aluno().getId(),z.getId(),b.getId()),atual.subList(1,atual.size()-1).stream().map(p->p.passageiros().getFirst().getId()).toList());
        assertEquals(-8.27,atual.get(3).latitude());
        assertEquals(2,service.minha(id,z.getFirebaseUid()).ordem());
        assertEquals(3,service.minha(id,b.getFirebaseUid()).ordem());
        assertEquals(1,telemetrias.findById(id).orElseThrow().getRevisoesRoteiro());
    }

    @Test void telemetriaOriginalImutavelRevisaoECancelamentoAtomico(){
        var c=cenario();var comprometido=passageiroAdicional(c,-8.05);Long id=iniciar(c,"IDA");String aluno=c.aluno().getFirebaseUid(),dono=c.dono().getFirebaseUid();
        var original=telemetrias.findById(id).orElseThrow();
        assertTrue(original.getDistanciaPrevistaMetros()>0);
        assertTrue(original.getDuracaoPrevistaSegundos()>0);
        assertEquals("GEODESICA_LOCAL_V1",original.getFonteEstimativa());
        assertEquals(0L,original.getConsultasDirectionsPlanejamento());
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        var pedido=service.solicitarAlteracao(id,aluno,new AlteracaoViagemDTO.Pedido(p.getEnderecoVolta().getId()));
        gpsViagem.enviar(id,dono,new PosicaoRequest("telemetria-parado",-8.05,-35.05,clock.instant(),5.0,0.0));
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true));
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true));
        var revisada=telemetrias.findById(id).orElseThrow();
        assertEquals(original.getDistanciaPrevistaMetros(),revisada.getDistanciaPrevistaMetros());
        assertEquals(original.getDuracaoPrevistaSegundos(),revisada.getDuracaoPrevistaSegundos());
        assertEquals(1,revisada.getRevisoesRoteiro());assertNotNull(revisada.getDistanciaRevisadaMetros());
        assertNotNull(revisada.getDuracaoRevisadaSegundos());
        var reg=service.minha(id,aluno);
        service.alterarDono(TipoOperacao.VIAGEM,id,reg.id(),dono,estado(EstadoOperacional.EMBARCADO,reg.versao()));
        assertThrows(ResponseStatusException.class,()->cancelamentoViagem.cancelar(id,dono));
        assertNull(telemetrias.findById(id).orElseThrow().getFinalizadaEm());
        var embarcado=service.minha(id,aluno);
        service.alterarDono(TipoOperacao.VIAGEM,id,reg.id(),dono,estado(EstadoOperacional.DESEMBARCADO,embarcado.versao()));
        ((Relogio)clock).agora=clock.instant().plusSeconds(20);
        cancelamentoViagem.cancelar(id,dono);
        var fim=telemetrias.findById(id).orElseThrow();
        assertEquals("CANCELADA",fim.getEstadoFinal());assertEquals(20,fim.getDuracaoRealSegundos(),0.01);
        assertEquals(1,fim.getAmostrasAceitas());assertEquals(20,fim.getTempoSemGpsSegundos(),0.01);
        assertNull(gpsViagem.consultar(id,aluno).latitude());
        ((Relogio)clock).agora=clock.instant().plusSeconds(5);cancelamentoViagem.cancelar(id,dono);
        assertEquals(fim.getFinalizadaEm(),telemetrias.findById(id).orElseThrow().getFinalizadaEm());
    }

    @Test void pedidoAtivoExigeMotoristaParadoEAtualizaSnapshotEPresencaSemAlterarOriginal(){
        var c=cenario();var comprometido=passageiroAdicional(c,-8.05);Long id=iniciar(c,"IDA");String aluno=c.aluno().getFirebaseUid(),dono=c.dono().getFirebaseUid();
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        Long novo=p.getEnderecoVolta().getId();
        var pedido=service.solicitarAlteracao(id,aluno,new AlteracaoViagemDTO.Pedido(novo));
        assertEquals(pedido.id(),service.solicitarAlteracao(id,aluno,new AlteracaoViagemDTO.Pedido(novo)).id());
        assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,dono).alteracoesPendentes());
        assertEquals(comprometido.getId(),service.roteiroViagem(id,dono).get(1).passageiros().getFirst().getId());
        assertEquals(-8.1,service.roteiroViagem(id,dono).get(2).latitude());
        assertThrows(AccessDeniedException.class,()->service.decidirAlteracao(id,pedido.id(),aluno,new AlteracaoViagemDTO.Decisao(true)));
        assertThrows(ResponseStatusException.class,()->service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true)));
        gpsViagem.enviar(id,dono,new PosicaoRequest("parado-alteracao",-8.05,-35.05,clock.instant(),5.0,0.0));
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true));
        assertEquals(comprometido.getId(),service.roteiroViagem(id,dono).get(1).passageiros().getFirst().getId());
        assertEquals(-8.2,service.roteiroViagem(id,dono).get(2).latitude());
        assertEquals(-8.2,service.rotaAtiva(c.turma().getId(),"IDA").stream().filter(a->a.getId().equals(c.aluno().getId())).findFirst().orElseThrow().getLatitude());
        assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,dono).ordemRevisao());
        assertEquals(0,service.painel(TipoOperacao.VIAGEM,id,dono).alteracoesPendentes());
        assertEquals("APROVADA",service.minhaAlteracao(id,aluno).solicitacao().estado());
        var salva=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        assertEquals("AMBOS",salva.getStatus());assertEquals(novo,salva.getEnderecoIda().getId());assertEquals(novo,salva.getEnderecoVolta().getId());
        assertTrue(operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow().getRoteiroJson().contains("-8.1"));
        var r=service.minha(id,aluno);
        service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),dono,estado(EstadoOperacional.EMBARCADO,r.versao()));
        assertFalse(service.minhaAlteracao(id,aluno).habilitada());
    }

    @Test void revogarPresencaPreservaVoltaHistoricoEPermiteNovaInclusao(){
        var c=cenario();var outro=passageiroAdicional(c,-8.17);Long id=iniciar(c,"IDA");
        String aluno=c.aluno().getFirebaseUid(),dono=c.dono().getFirebaseUid();
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        Long ida=p.getEnderecoIda().getId(),volta=p.getEnderecoVolta().getId();
        var registro=service.minha(id,aluno);
        assertTrue(service.minhaAlteracao(id,aluno).podeCancelarPresenca());
        var pedido=service.solicitarCancelamentoPresenca(id,aluno);
        assertTrue(pedido.cancelamento());assertEquals(pedido.id(),service.solicitarCancelamentoPresenca(id,aluno).id());
        assertEquals(2,service.painel(TipoOperacao.VIAGEM,id,dono).contadores().esperados());
        gpsViagem.enviar(id,dono,new PosicaoRequest("parado-revogacao",-8.05,-35.05,clock.instant(),5.0,0.0));
        assertThrows(ResponseStatusException.class,()->service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true)));
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true,true));
        assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,dono).contadores().esperados());
        assertEquals(3,service.roteiroViagem(id,dono).size());
        assertEquals(outro.getId(),service.roteiroViagem(id,dono).get(1).passageiros().getFirst().getId());
        assertTrue(registros.findById(registro.id()).orElseThrow().revogado);
        assertEquals("APROVADA",service.minhaAlteracao(id,aluno).solicitacao().estado());
        var salva=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        assertEquals("VOLTA",salva.getStatus());assertNull(salva.getEnderecoIda());assertEquals(volta,salva.getEnderecoVolta().getId());
        var incluir=service.solicitarAlteracao(id,aluno,new AlteracaoViagemDTO.Pedido(ida));
        service.decidirAlteracao(id,incluir.id(),dono,new AlteracaoViagemDTO.Decisao(true));
        assertEquals(registro.id(),service.minha(id,aluno).id());
        assertEquals(2,service.painel(TipoOperacao.VIAGEM,id,dono).contadores().esperados());
        var atual=service.minha(id,aluno);
        service.alterarDono(TipoOperacao.VIAGEM,id,atual.id(),dono,estado(EstadoOperacional.EMBARCADO,atual.versao()));
        assertThrows(ResponseStatusException.class,()->service.solicitarCancelamentoPresenca(id,aluno));
    }

    @Test void cancelamentoPendenteNaoRetiraPassageiroEEmbarqueBloqueiaAprovacao(){
        var c=cenario();Long id=iniciar(c,"IDA");String aluno=c.aluno().getFirebaseUid(),dono=c.dono().getFirebaseUid();
        var pedido=service.solicitarCancelamentoPresenca(id,aluno);
        var r=service.minha(id,aluno);
        service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),dono,estado(EstadoOperacional.EMBARCADO,r.versao()));
        gpsViagem.enviar(id,dono,new PosicaoRequest("parado-revogacao",-8.05,-35.05,clock.instant(),5.0,0.0));
        assertThrows(ResponseStatusException.class,()->service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true,true)));
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(false));
        assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,dono).contadores().esperados());
        assertEquals("RECUSADA",service.minhaAlteracao(id,aluno).solicitacao().estado());
    }

    @Test void planejarVoltaDuranteIdaPreservaPresencaERoteiroAtivo(){
        var c=cenario();Long id=iniciar(c,"IDA");String aluno=c.aluno().getFirebaseUid(),dono=c.dono().getFirebaseUid();
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        Long ida=p.getEnderecoIda().getId();
        var novo=new Endereco();novo.setUsuario(c.aluno());novo.setLatitude(-8.22);novo.setLongitude(-35.22);novo=enderecos.save(novo);
        assertTrue(service.minhaAlteracao(id,aluno).podePlanejarVolta());
        service.planejarVoltaDuranteIda(id,aluno,new AlteracaoViagemDTO.Pedido(novo.getId()));
        var salva=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        assertEquals("AMBOS",salva.getStatus());assertEquals(ida,salva.getEnderecoIda().getId());assertEquals(novo.getId(),salva.getEnderecoVolta().getId());
        assertEquals(0,service.painel(TipoOperacao.VIAGEM,id,dono).ordemRevisao());
        assertEquals(-8.1,service.roteiroViagem(id,dono).get(1).latitude());
    }

    @Test void pedidoCanceladoNaoPodeSerAprovadoEEnderecoAlheioNaoPodeSerUsado(){
        var c=cenario();var outro=passageiroAdicional(c,-8.17);Long id=iniciar(c,"IDA");
        String aluno=c.aluno().getFirebaseUid(),dono=c.dono().getFirebaseUid();
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        var alheio=presencas.findByUsuarioIdAndTurmaIdAndData(outro.getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        assertThrows(AccessDeniedException.class,()->service.solicitarAlteracao(id,aluno,new AlteracaoViagemDTO.Pedido(alheio.getEnderecoIda().getId())));
        var pedido=service.solicitarAlteracao(id,aluno,new AlteracaoViagemDTO.Pedido(p.getEnderecoVolta().getId()));
        assertThrows(ResponseStatusException.class,()->service.cancelarAlteracao(id,pedido.id(),outro.getFirebaseUid()));
        service.cancelarAlteracao(id,pedido.id(),aluno);
        assertThrows(ResponseStatusException.class,()->service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true)));
        assertEquals("CANCELADA",service.minhaAlteracao(id,aluno).solicitacao().estado());
        assertEquals(0,service.painel(TipoOperacao.VIAGEM,id,dono).ordemRevisao());
    }

    @Test void presencaTardiaAdicionaSomenteAposAprovacaoEPermiteReordenar(){
        var c=cenario();var a=usuario("PASSAGEIRO");
        var vinculo=new AlunoTurma();vinculo.setTurma(c.turma());vinculo.setAluno(a);vinculo.setStatus("APROVADO");vinculos.save(vinculo);
        var e=new Endereco();e.setUsuario(a);e.setLatitude(-8.15);e.setLongitude(-35.15);e=enderecos.save(e);
        // A partida exige resposta de todos os aprovados; presença tardia parte de NAO_VOU.
        var ausente=new Presenca();ausente.setUsuario(a);ausente.setTurma(c.turma());ausente.setData(LocalDate.now(clock));ausente.setStatus("NAO_VOU");presencas.saveAndFlush(ausente);
        Long id=iniciar(c,"VOLTA");String dono=c.dono().getFirebaseUid(),aluno=a.getFirebaseUid();
        var pedido=service.solicitarAlteracao(id,aluno,new AlteracaoViagemDTO.Pedido(e.getId()));
        assertTrue(pedido.novoPassageiro());assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,dono).contadores().esperados());
        gpsViagem.enviar(id,dono,new PosicaoRequest("parado-tardio",-8.25,-35.25,clock.instant(),5.0,0.0));
        service.decidirAlteracao(id,pedido.id(),dono,new AlteracaoViagemDTO.Decisao(true));
        assertEquals(2,service.painel(TipoOperacao.VIAGEM,id,dono).contadores().esperados());
        assertEquals(a.getId(),service.roteiroViagem(id,dono).get(2).passageiros().getFirst().getId());
        var ordem=service.ordemAtiva(id,dono);assertEquals(4,ordem.sugerida().size());
        assertEquals("VOLTA",presencas.findByUsuarioIdAndTurmaIdAndData(a.getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow().getStatus());
        assertEquals(EstadoOperacional.AGUARDANDO,service.minha(id,aluno).estado());
    }

    @Test void statusDistingueNaoIniciadaGpsAusenteRecenteExpiradoEEncerramento(){
        var c=cenario();String uid=c.aluno().getFirebaseUid();Long turma=c.turma().getId();
        assertEquals("NAO_INICIADA",viagens.verificarStatusAtual(turma).get("estado"));
        Long id=iniciar(c,"IDA");assertEquals("EM_ANDAMENTO",viagens.verificarStatusAtual(turma).get("estado"));
        assertEquals("SEM_LOCALIZACAO",gpsViagem.consultar(id,uid).estado());
        gpsViagem.enviar(id,c.dono().getFirebaseUid(),new PosicaoRequest("estado",-8.1,-35.1,clock.instant(),5.0,null));
        assertEquals("ATUALIZADA",gpsViagem.consultar(id,uid).estado());
        ((Relogio)clock).agora=clock.instant().plusSeconds(30);
        assertEquals("DESATUALIZADA",gpsViagem.consultar(id,uid).estado());assertNull(gpsViagem.consultar(id,uid).latitude());
        assertEquals("ATIVA",viagens.verificarStatusAtual(turma).get("status"));
        viagens.encerrarRota(turma);assertEquals("FINALIZADA",viagens.verificarStatusAtual(turma).get("estado"));
        assertEquals(id,viagens.verificarStatusAtual(turma).get("ultimaViagemId"));assertEquals("FINALIZADA",gpsViagem.consultar(id,uid).estado());
        Long segunda=iniciar(c,"VOLTA");assertNotEquals(id,segunda);assertEquals("SEM_LOCALIZACAO",gpsViagem.consultar(segunda,uid).estado());
    }

    @Test void enderecoAusenteImpedeInicioSemViagemOuSnapshotParcial(){
        var c=cenario();var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        p.setEnderecoIda(null);presencas.saveAndFlush(p);long antes=operacoes.count();
        var erro=assertThrows(com.bevans.exception.ConflitoOperacionalException.class,()->iniciar(c,"IDA"));
        assertEquals("PONTO_INVALIDO",erro.getCodigo());assertFalse(viagens.rotaAtiva(c.turma().getId()));assertEquals(antes,operacoes.count());
        Long volta=iniciar(c,"VOLTA");assertEquals(-8.2,service.rotaAtiva(c.turma().getId(),"VOLTA").getFirst().getLatitude());
        assertEquals(1,service.painel(TipoOperacao.VIAGEM,volta,c.dono().getFirebaseUid()).contadores().esperados());
    }

    @Test void roteiroPrivadoCompletoPermaneceImutavelEAOutraExecucaoUsaNovoEndereco(){
        var c=cenario();Long primeira=iniciar(c,"IDA");String uid=c.dono().getFirebaseUid();
        var roteiro=service.roteiroViagem(primeira,uid);assertEquals(List.of("ORIGEM","INDIVIDUAL","DESTINO"),roteiro.stream().map(PontoColetaPrivadaDTO::tipo).toList());
        var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();
        var endereco=p.getEnderecoIda();endereco.setLatitude(-8.16);enderecos.saveAndFlush(endereco);
        assertEquals(-8.1,service.roteiroViagem(primeira,uid).get(1).latitude());
        assertEquals(-8.1,coletas.planejar(c.turma().getId(),"IDA",uid,true).get(1).latitude());
        assertEquals(-8.1,service.rotaAtiva(c.turma().getId(),"IDA").getFirst().getLatitude());
        assertThrows(ResponseStatusException.class,()->service.rotaAtiva(c.turma().getId(),"VOLTA"));
        assertThrows(AccessDeniedException.class,()->service.roteiroViagem(primeira,c.aluno().getFirebaseUid()));
        viagens.encerrarRota(c.turma().getId());Long segunda=iniciar(c,"IDA");assertNotEquals(primeira,segunda);
        assertEquals(-8.16,service.roteiroViagem(segunda,uid).get(1).latitude());assertEquals(-8.1,service.roteiroViagem(primeira,uid).get(1).latitude());
    }

    @Test void ordemManualSalvaAntesDaPartidaGanhaDaMatrizEProtegeExtremos() {
        var c = cenario();
        var adicional = passageiroAdicional(c, -8.14);
        Long turma = c.turma().getId();
        String uid = c.dono().getFirebaseUid();
        var previa = service.previaOrdem(turma, "IDA", null, uid);
        var inversa = List.of("ORIGEM", "PASSAGEIRO:" + adicional.getId(), "PASSAGEIRO:" + c.aluno().getId(), "DESTINO");
        service.salvarPreviaOrdem(turma, "IDA", null, uid, new OrdemRoteiroDTO.Pedido(previa.versao(), inversa, "SALVAR"));
        assertThrows(ResponseStatusException.class, () -> service.salvarPreviaOrdem(turma, "IDA", null, uid,
                new OrdemRoteiroDTO.Pedido(previa.versao(), previa.sugerida(), "AUTOMATICA")));
        org.mockito.Mockito.doReturn(true).when(matrizViaria).habilitada();
        Long viagem = iniciar(c, "IDA");
        assertEquals(inversa, SequenciaOperacional.chaves(service.roteiroViagem(viagem, uid)));
        org.mockito.Mockito.verify(matrizViaria, org.mockito.Mockito.never()).calcular(
                org.mockito.ArgumentMatchers.any(double[].class), org.mockito.ArgumentMatchers.any(double[].class),
                org.mockito.ArgumentMatchers.any());
        assertThrows(AccessDeniedException.class, () -> service.ordemAtiva(viagem, c.aluno().getFirebaseUid()));
        assertThrows(AccessDeniedException.class, () -> service.salvarOrdemAtiva(viagem, c.aluno().getFirebaseUid(),
                new OrdemRoteiroDTO.Pedido("fixture", inversa, "SALVAR")));
    }

    @Test void previaOficialEditorEPartidaManualUsamUmaUnicaPropostaViaria() {
        var c = cenario();
        var adicional = passageiroAdicional(c, -8.14);
        Long turma = c.turma().getId();
        String uid = c.dono().getFirebaseUid();
        // Da garagem, o segundo passageiro é viariamente mais conveniente,
        // embora o primeiro esteja geometricamente mais próximo.
        long[][] custos = {{0,20,1,40},{30,0,20,1},{30,1,0,20},{20,10,10,0}};
        org.mockito.Mockito.doReturn(true).when(matrizViaria).habilitada();
        org.mockito.Mockito.doReturn(custos).when(matrizViaria).calcular(
                org.mockito.ArgumentMatchers.any(double[].class), org.mockito.ArgumentMatchers.any(double[].class),
                org.mockito.ArgumentMatchers.eq(OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA));
        var esperada = List.of("ORIGEM","PASSAGEIRO:"+adicional.getId(),"PASSAGEIRO:"+c.aluno().getId(),"DESTINO");
        assertEquals(esperada, SequenciaOperacional.chaves(coletas.planejar(turma,"IDA",uid,true)));
        var editor = service.previaOrdem(turma,"IDA",null,uid);
        assertEquals("VIARIA",editor.fonteSugestao());
        assertEquals("SUGERIDA_OFICIAL",editor.origem());
        assertEquals(esperada,editor.sugerida());
        assertEquals(esperada,editor.itens().stream().map(OrdemRoteiroDTO.Item::chave).toList());
        service.salvarPreviaOrdem(turma,"IDA",null,uid,new OrdemRoteiroDTO.Pedido(editor.versao(),editor.sugerida(),"SALVAR"));
        assertEquals(esperada,SequenciaOperacional.chaves(service.roteiroViagem(iniciar(c,"IDA"),uid)));
        org.mockito.Mockito.verify(matrizViaria).calcular(
                org.mockito.ArgumentMatchers.any(double[].class), org.mockito.ArgumentMatchers.any(double[].class),
                org.mockito.ArgumentMatchers.eq(OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA));
    }

    @Test void limiteDaMatrizProduzSugestaoExplicitamenteAproximadaNoEditor() {
        var c = cenario(); passageiroAdicional(c,-8.14);
        org.mockito.Mockito.doReturn(true).when(matrizViaria).habilitada();
        org.mockito.Mockito.doAnswer(invocacao -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            throw new ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Orçamento Matrix atingido.");
        }).when(matrizViaria).calcular(org.mockito.ArgumentMatchers.any(double[].class), org.mockito.ArgumentMatchers.any(double[].class),
                org.mockito.ArgumentMatchers.eq(OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA));
        var previa = service.previaOrdem(c.turma().getId(),"VOLTA",null,c.dono().getFirebaseUid());
        assertEquals("APROXIMADA",previa.fonteSugestao());
        assertEquals("SUGERIDA_LOCAL",previa.origem());
        assertEquals(4,previa.sugerida().size());
        assertEquals(503, assertThrows(ResponseStatusException.class,()->iniciar(c,"VOLTA")).getStatusCode().value());
    }

    @Test void rascunhoDoDiaComNovoPassageiroPodeSerRevistoSemPerderNinguem() {
        var c = cenario();
        String uid = c.dono().getFirebaseUid();
        Long turma = c.turma().getId();
        var anterior = service.previaOrdem(turma, "IDA", null, uid);
        service.salvarPreviaOrdem(turma, "IDA", null, uid,
                new OrdemRoteiroDTO.Pedido(anterior.versao(), anterior.sugerida(), "SALVAR"));
        var novo = passageiroAdicional(c, -8.16);
        var atual = service.previaOrdem(turma, "IDA", null, uid);
        assertEquals("RASCUNHO_DESATUALIZADO", atual.origem());
        assertTrue(atual.sugerida().contains("PASSAGEIRO:" + novo.getId()));
        service.salvarPreviaOrdem(turma, "IDA", null, uid,
                new OrdemRoteiroDTO.Pedido(atual.versao(), atual.sugerida(), "SALVAR"));
        assertEquals("MANUAL", service.previaOrdem(turma, "IDA", null, uid).origem());
    }

    @Test void reordenarVoltaRespeitaDesembarquesVersaoEAtualizaPosicaoParaPassageiro() {
        var c = cenario();
        passageiroAdicional(c, -8.16); passageiroAdicional(c, -8.18);
        String uid = c.dono().getFirebaseUid();
        Long viagem = iniciar(c, "VOLTA");
        var antes = service.ordemAtiva(viagem, uid);
        var primeiro = service.painel(TipoOperacao.VIAGEM, viagem, uid).registros().getFirst();
        service.alterarDono(TipoOperacao.VIAGEM, viagem, primeiro.id(), uid, estado(EstadoOperacional.DESEMBARCADO, primeiro.versao()));
        assertThrows(ResponseStatusException.class, () -> service.salvarOrdemAtiva(viagem, uid,
                new OrdemRoteiroDTO.Pedido(antes.versao(), antes.sugerida(), "SALVAR")));
        var atual = service.ordemAtiva(viagem, uid);
        var nova = new ArrayList<>(atual.itens().stream().map(OrdemRoteiroDTO.Item::chave).toList());
        assertFalse(atual.itens().get(1).editavel());
        Collections.swap(nova, 2, 3);
        service.salvarOrdemAtiva(viagem, uid, new OrdemRoteiroDTO.Pedido(atual.versao(), nova, "SALVAR"));
        var painel = service.painel(TipoOperacao.VIAGEM, viagem, uid);
        assertEquals(1, painel.ordemRevisao());
        assertEquals(EstadoOperacional.DESEMBARCADO, painel.registros().getFirst().estado());
        assertEquals(primeiro.id(), painel.registros().getFirst().id());
        assertEquals(nova, SequenciaOperacional.chaves(service.roteiroViagem(viagem, uid)));
        assertEquals("Garagem", service.roteiroViagem(viagem, uid).getLast().nome());
        assertEquals(painel.registros().stream().filter(r->r.alunoId().equals(c.aluno().getId())).findFirst().orElseThrow().ordem(),
                service.minha(viagem, c.aluno().getFirebaseUid()).ordem());
    }

    @Test void concorrenciaEntreReordenarEDesembarcarRejeitaAVersaoPerdedora() throws Exception {
        var c = cenario(); passageiroAdicional(c, -8.17);
        String uid = c.dono().getFirebaseUid();
        Long viagem = iniciar(c,"VOLTA");
        var ordem = service.ordemAtiva(viagem,uid);
        var chaves = new ArrayList<>(ordem.itens().stream().map(OrdemRoteiroDTO.Item::chave).toList());
        Collections.swap(chaves,1,2);
        var primeiro = service.painel(TipoOperacao.VIAGEM,viagem,uid).registros().getFirst();
        var inicio = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var editar = executor.submit(() -> tentativaConcorrente(inicio, () ->
                    service.salvarOrdemAtiva(viagem,uid,new OrdemRoteiroDTO.Pedido(ordem.versao(),chaves,"SALVAR"))));
            var desembarcar = executor.submit(() -> tentativaConcorrente(inicio, () ->
                    service.alterarDono(TipoOperacao.VIAGEM,viagem,primeiro.id(),uid,
                            estado(EstadoOperacional.DESEMBARCADO,primeiro.versao()))));
            inicio.countDown();
            assertNotEquals(editar.get(10,TimeUnit.SECONDS), desembarcar.get(10,TimeUnit.SECONDS));
        }
        var finalizado = service.painel(TipoOperacao.VIAGEM,viagem,uid);
        assertEquals(2, finalizado.registros().size());
        assertEquals(1, finalizado.ordemRevisao() + finalizado.contadores().desembarcados());
    }

    private boolean tentativaConcorrente(CountDownLatch inicio, Runnable acao) throws InterruptedException {
        assertTrue(inicio.await(5,TimeUnit.SECONDS));
        try { acao.run(); return true; }
        catch (ResponseStatusException ex) {
            assertEquals(409,ex.getStatusCode().value());
            return false;
        }
    }

    @Test void movimentoNaoBloqueiaRestauracaoDaOrdem() {
        var c = cenario();
        passageiroAdicional(c, -8.16);
        String uid = c.dono().getFirebaseUid();
        Long viagem = iniciar(c, "VOLTA");
        var antes = service.ordemAtiva(viagem, uid);
        gpsViagem.enviar(viagem,uid,new PosicaoRequest("movimento", -8.2, -35.2, clock.instant(), 5.0, 6.0));
        assertFalse(service.ordemAtiva(viagem,uid).emMovimento());
        service.salvarOrdemAtiva(viagem, uid,new OrdemRoteiroDTO.Pedido(antes.versao(), antes.sugerida(), "SALVAR"));
        assertEquals(antes.sugerida(),SequenciaOperacional.chaves(service.roteiroViagem(viagem,uid)));
    }

    @Test void preferidaMantemAOrdemRelativaDosPresentesEIncluiNovos() {
        var c = cenario();
        var a = passageiroAdicional(c, -8.15);
        var b = passageiroAdicional(c, -8.17);
        var ausente = passageiroAdicional(c, -8.19);
        String uid = c.dono().getFirebaseUid();
        Long turma = c.turma().getId();
        var antes = service.previaOrdem(turma, "IDA", null, uid);
        var salva = List.of("ORIGEM", "PASSAGEIRO:"+b.getId(), "PASSAGEIRO:"+ausente.getId(),
                "PASSAGEIRO:"+a.getId(), "PASSAGEIRO:"+c.aluno().getId(), "DESTINO");
        service.salvarPreviaOrdem(turma, "IDA", null, uid, new OrdemRoteiroDTO.Pedido(antes.versao(), salva, "PREFERIDA"));
        ((Relogio)clock).agora = clock.instant().plusSeconds(86400);
        passageiroNovoDia(c, c.aluno(), -8.1);
        passageiroNovoDia(c, a, -8.15);
        passageiroNovoDia(c, b, -8.17);
        var novo = passageiroAdicional(c, -8.12);
        var previa = service.previaOrdem(turma, "IDA", null, uid);
        assertEquals("PREFERIDA", previa.origem());
        var efetiva = previa.itens().stream().map(OrdemRoteiroDTO.Item::chave).toList();
        assertEquals(salva.stream().filter(chave->!chave.equals("PASSAGEIRO:"+ausente.getId())).toList(),
                efetiva.stream().filter(chave->!chave.equals("PASSAGEIRO:"+novo.getId())).toList());
        assertTrue(efetiva.contains("PASSAGEIRO:"+novo.getId()));
    }

    private void passageiroNovoDia(Cenario c, Usuario aluno, double lat) {
        var endereco = new Endereco(); endereco.setUsuario(aluno); endereco.setLatitude(lat); endereco.setLongitude(-35.1);
        endereco = enderecos.save(endereco);
        var p = new Presenca(); p.setTurma(c.turma()); p.setUsuario(aluno); p.setData(LocalDate.now(clock));
        p.setStatus("IDA"); p.setEnderecoIda(endereco); presencas.save(p);
    }

    @Test void matrizDirecionalConsistenteEntrePreviaPrivadaESnapshot() {
        var c = cenario();
        var segundo = passageiroAdicional(c, -8.15);
        var naPartida = new java.util.concurrent.atomic.AtomicBoolean();
        org.mockito.Mockito.doReturn(true).when(matrizViaria).habilitada();
        org.mockito.Mockito.doAnswer(invocacao -> {
            if (naPartida.get()) {
                assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            }
            return new long[][]{{0, 20, 1, 40}, {30, 0, 20, 1}, {30, 1, 0, 20}, {20, 10, 10, 0}};
        }).when(matrizViaria).calcular(org.mockito.ArgumentMatchers.any(double[].class),
                org.mockito.ArgumentMatchers.any(double[].class),
                org.mockito.ArgumentMatchers.eq(OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA));
        var uid = c.dono().getFirebaseUid();
        var prevista = coletas.planejar(c.turma().getId(), "IDA", uid, true);
        assertEquals(List.of(segundo.getId(), c.aluno().getId()), prevista.stream()
                .flatMap(p -> p.passageiros().stream()).map(PassageiroRotaDTO::getId).toList());
        naPartida.set(true);
        var oficial = service.roteiroViagem(iniciar(c, "IDA"), uid);
        assertEquals(prevista.stream().map(PontoColetaPrivadaDTO::latitude).toList(),
                oficial.stream().map(PontoColetaPrivadaDTO::latitude).toList());
    }

    @Test void partidaRejeitaMudancaDePontoDuranteAConsultaViaria() {
        var c = cenario();
        passageiroAdicional(c, -8.15);
        org.mockito.Mockito.doReturn(true).when(matrizViaria).habilitada();
        org.mockito.Mockito.doAnswer(invocacao -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            var p = presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(), c.turma().getId(), LocalDate.now(clock))
                    .orElseThrow();
            p.getEnderecoIda().setLatitude(-8.19);
            enderecos.saveAndFlush(p.getEnderecoIda());
            return new long[][]{{0, 20, 1, 40}, {30, 0, 20, 1}, {30, 1, 0, 20}, {20, 10, 10, 0}};
        }).when(matrizViaria).calcular(org.mockito.ArgumentMatchers.any(double[].class),
                org.mockito.ArgumentMatchers.any(double[].class),
                org.mockito.ArgumentMatchers.eq(OrcamentoMatrizViaria.Modalidade.PRIVADA_PORTA_A_PORTA));
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> iniciar(c, "IDA")).getStatusCode().value());
        assertFalse(viagens.rotaAtiva(c.turma().getId()));
    }

    @Test void privadaIdaEVoltaPreservamDestinoAposTodosEmbarcarem(){
        var c=cenario();passageiroAdicional(c,-8.15);
        String uid=c.dono().getFirebaseUid();Long turma=c.turma().getId();
        for(String sentido:List.of("IDA","VOLTA")){
            Long id=iniciar(c,sentido);
            var roteiro=service.roteiroViagem(id,uid);
            assertEquals(sentido.equals("IDA")?"Garagem":"Campus",roteiro.getFirst().nome());
            assertEquals(sentido.equals("IDA")?"Campus":"Garagem",roteiro.getLast().nome());
            assertEquals("DESTINO",roteiro.getLast().tipo());
            assertEquals(4,roteiro.size());
            var painel=service.painel(TipoOperacao.VIAGEM,id,uid);
            assertEquals(2,painel.contadores().esperados());
            for(var r:painel.registros())
                service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.EMBARCADO,r.versao()));
            var embarcados=service.painel(TipoOperacao.VIAGEM,id,uid);
            assertEquals(2,embarcados.contadores().naVan());
            assertEquals(0,embarcados.contadores().aguardando());
            assertEquals("ATIVA",viagens.verificarStatusAtual(turma).get("status"));
            assertEquals(roteiro.stream().map(p->List.of(p.tipo(),p.nome(),p.latitude(),p.longitude(),p.passageiros().stream().map(PassageiroRotaDTO::getId).toList())).toList(),
                service.roteiroViagem(id,uid).stream().map(p->List.of(p.tipo(),p.nome(),p.latitude(),p.longitude(),p.passageiros().stream().map(PassageiroRotaDTO::getId).toList())).toList());
            assertThrows(ResponseStatusException.class,()->viagens.encerrarRota(turma));
            for(var r:embarcados.registros())
                service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.DESEMBARCADO,r.versao()));
            viagens.encerrarRota(turma);
            assertEquals("FINALIZADA",viagens.verificarStatusAtual(turma).get("estado"));
            assertEquals(roteiro.stream().map(p->List.of(p.tipo(),p.nome(),p.latitude(),p.longitude(),p.passageiros().stream().map(PassageiroRotaDTO::getId).toList())).toList(),
                service.roteiroViagem(id,uid).stream().map(p->List.of(p.tipo(),p.nome(),p.latitude(),p.longitude(),p.passageiros().stream().map(PassageiroRotaDTO::getId).toList())).toList());
        }
    }

    @Test void voltaPrivadaMotoristaDesembarcaDiretoComAuditoriaSemEmbarqueFicticio(){
        var c=cenario();var outro=passageiroAdicional(c,-8.15);
        String uid=c.dono().getFirebaseUid();
        Long id=iniciar(c,"VOLTA");
        var painel=service.painel(TipoOperacao.VIAGEM,id,uid);
        assertEquals("PRIVADA",painel.modalidade());
        var r=painel.registros().stream().filter(p->p.alunoId().equals(c.aluno().getId())).findFirst().orElseThrow();
        assertEquals(EstadoOperacional.AGUARDANDO,r.estado());
        assertThrows(ResponseStatusException.class,()->service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.DESEMBARCADO,r.versao())));
        assertThrows(AccessDeniedException.class,()->service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),usuario("MOTORISTA").getFirebaseUid(),estado(EstadoOperacional.DESEMBARCADO,r.versao())));
        assertThrows(ResponseStatusException.class,()->service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.DESEMBARCADO,r.versao()+1)));
        var alterado=service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.DESEMBARCADO,r.versao()));
        assertEquals(EstadoOperacional.DESEMBARCADO,alterado.estado());
        service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.DESEMBARCADO,r.versao()));
        var historico=service.historico(TipoOperacao.VIAGEM,id,r.id(),uid);
        assertEquals(1,historico.size());
        assertEquals(EstadoOperacional.AGUARDANDO,historico.getFirst().anterior());
        assertEquals(EstadoOperacional.DESEMBARCADO,historico.getFirst().novo());
        assertFalse(historico.getFirst().correcao());
        var restante=service.painel(TipoOperacao.VIAGEM,id,uid).registros().stream().filter(p->p.alunoId().equals(outro.getId())).findFirst().orElseThrow();
        assertEquals(EstadoOperacional.AGUARDANDO,restante.estado());
        service.alterarDono(TipoOperacao.VIAGEM,id,restante.id(),uid,estado(EstadoOperacional.NAO_EMBARCOU,restante.versao()));
        viagens.encerrarRota(c.turma().getId());
        assertEquals("FINALIZADA",viagens.verificarStatusAtual(c.turma().getId()).get("estado"));
        Long ida=iniciar(c,"IDA");
        var i=service.painel(TipoOperacao.VIAGEM,ida,uid).registros().getFirst();
        assertThrows(ResponseStatusException.class,()->service.alterarDono(TipoOperacao.VIAGEM,ida,i.id(),uid,estado(EstadoOperacional.DESEMBARCADO,i.versao())));
    }

    @Test void voltaPublicaNaoPermiteDesembarqueDireto(){
        var c=cenario();String uid=c.dono().getFirebaseUid();
        var rota=publicas.criar(c.dono().getId(),new RotaPublicaRequest(c.turma().getId(),"Flexível","Recife",CategoriaRota.OUTROS,ModoRota.FLEXIVEL,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),LocalTime.of(23,0)));
        publicas.publicar(rota.id(),c.dono().getId(),true);
        var pedido=embarques.solicitar(rota.id(),c.aluno().getId(),new EmbarqueRequest(LocalDate.now(clock),"VOLTA",null,"Pin aprovado",-8.12,-35.12,true,null));
        embarques.analisar(pedido.id(),c.dono().getId(),StatusEmbarque.APROVADO);
        Long id=iniciarPublica(c,"VOLTA",rota.id());
        var r=service.painel(TipoOperacao.VIAGEM,id,uid).registros().getFirst();
        assertThrows(ResponseStatusException.class,()->service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.DESEMBARCADO,r.versao())));
    }

    @Test void concluirIdaPrivadaRegistraDesembarquesEFinalizaUmaVez(){
        var c=cenario();passageiroAdicional(c,-8.15);Long id=iniciar(c,"IDA");
        String uid=c.dono().getFirebaseUid();
        assertThrows(AccessDeniedException.class,()->service.concluirIdaPrivada(id,c.aluno().getFirebaseUid()));
        assertThrows(ResponseStatusException.class,()->service.concluirIdaPrivada(id,uid));
        gpsViagem.enviar(id,uid,new PosicaoRequest("destino-coletivo",-8.3012,-35.3,clock.instant(),5.0,15.0));
        var chegada=service.consultarConclusaoIda(id,uid);assertTrue(chegada.perto());assertTrue(chegada.distanciaMetros()>80);
        assertThrows(ResponseStatusException.class,()->service.concluirIdaPrivada(id,uid));
        var painel=service.painel(TipoOperacao.VIAGEM,id,uid);
        for(var r:painel.registros())service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.EMBARCADO,r.versao()));
        service.concluirIdaPrivada(id,uid);
        service.concluirIdaPrivada(id,uid);
        assertEquals("FINALIZADA",viagens.verificarStatusAtual(c.turma().getId()).get("estado"));
        var fim=service.painel(TipoOperacao.VIAGEM,id,uid);
        assertEquals(2,fim.contadores().desembarcados());assertEquals(0,fim.contadores().naVan());
        for(var r:fim.registros())assertEquals(2,service.historico(TipoOperacao.VIAGEM,id,r.id(),uid).size());
        var auditoria=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        assertEquals("GPS",auditoria.getConclusaoModo());assertNull(auditoria.getConclusaoMotivo());
        assertEquals(-8.3012,auditoria.getConclusaoLatitude());
        Long volta=iniciar(c,"VOLTA");assertThrows(ResponseStatusException.class,()->service.concluirIdaPrivada(volta,uid));
    }

    @Test void concluirIdaForaDaAreaExigeMotivoEDesembarquesReais(){
        var c=cenario();Long id=iniciar(c,"IDA");String uid=c.dono().getFirebaseUid();
        gpsViagem.enviar(id,uid,new PosicaoRequest("saida-alternativa",-8.31,-35.3,clock.instant(),5.0,0.0));
        var chegada=service.consultarConclusaoIda(id,uid);assertFalse(chegada.perto());assertTrue(chegada.distanciaMetros()>200);
        assertThrows(AccessDeniedException.class,()->service.consultarConclusaoIda(id,c.aluno().getFirebaseUid()));
        assertThrows(IllegalArgumentException.class,()->service.concluirIdaPrivada(id,uid," "));
        assertThrows(ResponseStatusException.class,()->service.concluirIdaPrivada(id,uid,"Entrada alternativa"));
        var r=service.painel(TipoOperacao.VIAGEM,id,uid).registros().getFirst();
        r=service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.EMBARCADO,r.versao()));
        assertThrows(ResponseStatusException.class,()->service.concluirIdaPrivada(id,uid,"Entrada alternativa"));
        service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.DESEMBARCADO,r.versao()));
        assertThrows(ResponseStatusException.class,()->service.concluirIdaPrivada(id,uid));
        service.concluirIdaPrivada(id,uid," Entrada alternativa ");
        service.concluirIdaPrivada(id,uid,"Não substituir auditoria");
        var audit=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        assertEquals("MANUAL",audit.getConclusaoModo());assertEquals("Entrada alternativa",audit.getConclusaoMotivo());
        assertEquals(-8.31,audit.getConclusaoLatitude());assertEquals(-35.3,audit.getConclusaoLongitude());
        assertTrue(audit.getConclusaoDistanciaMetros()>200);assertNotNull(audit.getConclusaoEm());
        assertEquals("FINALIZADA",viagens.verificarStatusAtual(c.turma().getId()).get("estado"));
        assertEquals(2,service.historico(TipoOperacao.VIAGEM,id,r.id(),uid).size());
    }

    @Test void concluirIdaSemGpsPermiteMotivoSemInventarCoordenadas(){
        var c=cenario();Long id=iniciar(c,"IDA");String uid=c.dono().getFirebaseUid();
        var r=service.painel(TipoOperacao.VIAGEM,id,uid).registros().getFirst();
        service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),uid,estado(EstadoOperacional.NAO_EMBARCOU,r.versao()));
        var chegada=service.consultarConclusaoIda(id,uid);assertFalse(chegada.perto());assertNull(chegada.distanciaMetros());
        service.concluirIdaPrivada(id,uid,"GPS indisponível; nenhum passageiro embarcou");
        var audit=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        assertEquals("MANUAL",audit.getConclusaoModo());assertNull(audit.getConclusaoLatitude());assertEquals("SEM_LOCALIZACAO",audit.getConclusaoGpsEstado());
    }

    @Test void concluirIdaColetivaSemGpsResolveEmbarcadosEPendentesSemFalsosDesembarques(){
        var c=cenario();var outro=passageiroAdicional(c,-8.15);var ausente=passageiroAdicional(c,-8.16);
        Long id=iniciar(c,"IDA");String uid=c.dono().getFirebaseUid();
        var rs=service.painel(TipoOperacao.VIAGEM,id,uid).registros();
        var embarcado=rs.stream().filter(r->r.alunoId().equals(c.aluno().getId())).findFirst().orElseThrow();
        var pendente=rs.stream().filter(r->r.alunoId().equals(outro.getId())).findFirst().orElseThrow();
        var naoFoi=rs.stream().filter(r->r.alunoId().equals(ausente.getId())).findFirst().orElseThrow();
        service.alterarDono(TipoOperacao.VIAGEM,id,embarcado.id(),uid,estado(EstadoOperacional.EMBARCADO,embarcado.versao()));
        service.alterarDono(TipoOperacao.VIAGEM,id,naoFoi.id(),uid,estado(EstadoOperacional.NAO_EMBARCOU,naoFoi.versao()));
        assertThrows(AccessDeniedException.class,()->service.concluirIdaColetiva(id,c.aluno().getFirebaseUid()));
        service.concluirIdaColetiva(id,uid);service.concluirIdaColetiva(id,uid);
        var atual=service.painel(TipoOperacao.VIAGEM,id,uid);
        assertEquals(1,atual.contadores().desembarcados());assertEquals(2,atual.contadores().naoEmbarcaram());
        assertEquals(0,atual.contadores().aguardando());assertEquals(0,atual.contadores().naVan());
        assertEquals(2,service.historico(TipoOperacao.VIAGEM,id,embarcado.id(),uid).size());
        assertEquals(1,service.historico(TipoOperacao.VIAGEM,id,pendente.id(),uid).size());
        assertEquals(1,service.historico(TipoOperacao.VIAGEM,id,naoFoi.id(),uid).size());
        var audit=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        assertEquals("MANUAL",audit.getConclusaoModo());assertNull(audit.getConclusaoLatitude());
        assertEquals("FINALIZADA",viagens.verificarStatusAtual(c.turma().getId()).get("estado"));
        Long volta=iniciar(c,"VOLTA");assertThrows(ResponseStatusException.class,()->service.concluirIdaColetiva(volta,uid));
        service.concluirIdaColetiva(id,uid);assertEquals(volta,viagens.verificarStatusAtual(c.turma().getId()).get("viagemId"));
    }

    @Test void encerramentoPorTurmaExigeExecucaoEsperadaERegrasDaModalidade(){
        var c=cenario();Long turma=c.turma().getId();String uid=c.dono().getFirebaseUid();
        Long ida=iniciar(c,"IDA");
        assertThrows(com.bevans.exception.ConflitoException.class,()->viagens.encerrarRotaEsperada(turma,ida));
        var r=service.painel(TipoOperacao.VIAGEM,ida,uid).registros().getFirst();
        service.alterarDono(TipoOperacao.VIAGEM,ida,r.id(),uid,estado(EstadoOperacional.NAO_EMBARCOU,r.versao()));
        service.concluirIdaPrivada(ida,uid,"Viagem sem embarques");
        Long volta=iniciar(c,"VOLTA");
        viagens.encerrarRotaEsperada(turma,ida); // replay não afeta a nova execução
        assertEquals(volta,viagens.verificarStatusAtual(turma).get("viagemId"));
        assertThrows(ResponseStatusException.class,()->viagens.encerrarRotaEsperada(turma,volta));
        var rv=service.painel(TipoOperacao.VIAGEM,volta,uid).registros().getFirst();
        service.alterarDono(TipoOperacao.VIAGEM,volta,rv.id(),uid,estado(EstadoOperacional.DESEMBARCADO,rv.versao()));
        viagens.encerrarRotaEsperada(turma,volta);
        assertEquals("FINALIZADA",viagens.verificarStatusAtual(turma).get("estado"));
    }

    private void assertInicioPublicoBloqueado(Long turmaId, Long rotaId) {
        long operacoesAntes = operacoes.count();

        assertThrows(com.bevans.exception.ConflitoException.class,
            () -> viagens.iniciarRota(turmaId, "IDA", "PUBLICA", rotaId));

        assertFalse(viagens.rotaAtiva(turmaId));
        assertEquals(operacoesAntes, operacoes.count());
    }

    @Test void inicioPublicoRejeitaConfiguracoesInvalidas() {
        var c = cenario();
        Long turmaId = c.turma().getId();
        Long motoristaId = c.dono().getId();

        var dados = new RotaPublicaRequest(
            turmaId, "Rota de teste", "Recife",
            CategoriaRota.OUTROS, ModoRota.FIXA,
            "Origem", -8.04, -35.04,
            "Destino", -8.4, -35.4,
            null, null, null,
            EnumSet.allOf(DayOfWeek.class),
            LocalTime.of(7, 0), LocalTime.of(18, 0)
        );

        Long rotaId = publicas.criar(motoristaId, dados).id();

        // Rota não publicada.
        assertInicioPublicoBloqueado(turmaId, rotaId);

        publicas.publicar(rotaId, motoristaId, true);

        // Rota desativada.
        publicas.disponibilidade(rotaId, motoristaId, false);
        assertInicioPublicoBloqueado(turmaId, rotaId);

        publicas.disponibilidade(rotaId, motoristaId, true);
        publicas.publicar(rotaId, motoristaId, true);

        // Capacidade não configurada, inclusive em dado legado.
        var turma = turmas.findById(turmaId).orElseThrow();
        turma.setCapacidade(null);
        turmas.saveAndFlush(turma);
        assertInicioPublicoBloqueado(turmaId, rotaId);

        turma.setCapacidade(12);
        turmas.saveAndFlush(turma);

        // Dia diferente do dia atual.
        var rota = rotasPublicasRepo.findById(rotaId).orElseThrow();
        rota.getDias().clear();
        rota.getDias().add(
            LocalDate.now(clock).getDayOfWeek().plus(1)
        );
        rota = rotasPublicasRepo.saveAndFlush(rota);
        assertInicioPublicoBloqueado(turmaId, rotaId);

        // IDA sem horário, mantendo VOLTA configurada.
        rota.getDias().clear();
        rota.getDias().add(LocalDate.now(clock).getDayOfWeek());
        rota.setHorarioIda(null);
        rotasPublicasRepo.saveAndFlush(rota);
        assertInicioPublicoBloqueado(turmaId, rotaId);
    }

    @Test void rascunhoPublicoNaoInterfereNoRoteiroPrivado(){
        var c=cenario();var r=publicas.criar(c.dono().getId(),
            new RotaPublicaRequest(c.turma().getId(),"Rascunho","Recife",CategoriaRota.OUTROS,
                ModoRota.FIXA,"Origem pública",-8.04,-35.04,"Destino público",-8.4,-35.4,
                null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),null));
        assertFalse(r.publicada());
        var id=iniciar(c,"IDA");
        var v=viagemRepo.findById(id).orElseThrow();
        assertEquals("PRIVADA",v.getModalidade());assertNull(v.getRotaPublicaId());
        var pts=service.roteiroViagem(id,c.dono().getFirebaseUid());
        assertEquals("Garagem",pts.getFirst().nome());
        assertEquals("Campus",pts.getLast().nome());
        assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,c.dono().getFirebaseUid()).contadores().esperados());
    }

    @Test void publicasPreservamExtremosPropriosEParadasSemReservasNosDoisSentidos(){
        for(var modo:ModoRota.values()){
            var c=cenario();String uid=c.dono().getFirebaseUid();
            var r=publicas.criar(c.dono().getId(),new RotaPublicaRequest(c.turma().getId(),"Pública","Recife",CategoriaRota.OUTROS,modo,"Origem pública",-8.04,-35.04,"Destino público",-8.4,-35.4,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),LocalTime.of(23,0)));
            publicas.salvarParadas(r.id(),c.dono().getId(),List.of(new ParadaPublicaDTO(null,"Segunda geográfica",-8.3,-35.3,null),new ParadaPublicaDTO(null,"Primeira geográfica",-8.1,-35.1,null)));
            publicas.publicar(r.id(),c.dono().getId(),true);
            Long ida=iniciarPublica(c,"IDA",r.id());var pontos=service.roteiroViagem(ida,uid);
            assertEquals(4,pontos.size());assertEquals(-8.04,pontos.getFirst().latitude());assertEquals(-8.4,pontos.getLast().latitude());
            assertEquals(0,service.painel(TipoOperacao.VIAGEM,ida,uid).contadores().esperados());
            if(modo==ModoRota.FIXA)assertEquals("Segunda geográfica",pontos.get(1).nome());
            viagens.encerrarRota(c.turma().getId());Long volta=iniciarPublica(c,"VOLTA",r.id());var retorno=service.roteiroViagem(volta,uid);
            assertEquals(4,retorno.size());assertEquals(-8.4,retorno.getFirst().latitude());assertEquals(-8.04,retorno.getLast().latitude());
            if(modo==ModoRota.FIXA)assertEquals("Primeira geográfica",retorno.get(1).nome());
        }
    }

    @Test void radarPublicoExigeParticipacaoAprovadaNaExecucaoEspecifica(){
        var c=cenario();var outro=passageiroAdicional(c,-8.17);
        var rota=publicas.criar(c.dono().getId(),new RotaPublicaRequest(c.turma().getId(),"Rota pública","Recife",CategoriaRota.OUTROS,ModoRota.FLEXIVEL,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),null));
        publicas.publicar(rota.id(),c.dono().getId(),true);
        var pedido=embarques.solicitar(rota.id(),c.aluno().getId(),new EmbarqueRequest(LocalDate.now(clock),"IDA",null,"Ponto aprovado",-8.12,-35.12,true,null));
        embarques.analisar(pedido.id(),c.dono().getId(),StatusEmbarque.APROVADO);
        var pendente=embarques.solicitar(rota.id(),outro.getId(),new EmbarqueRequest(LocalDate.now(clock),"IDA",null,"Ponto pendente",-8.13,-35.13,true,null));
        assertEquals(StatusEmbarque.PENDENTE,pendente.status());
        Long id=iniciarPublica(c,"IDA",rota.id());String dono=c.dono().getFirebaseUid(), autorizado=c.aluno().getFirebaseUid(), indevido=outro.getFirebaseUid();
        var op=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        assertTrue(registros.findByOperacaoIdAndAlunoId(op.id,c.aluno().getId()).isPresent());
        assertTrue(registros.findByOperacaoIdAndAlunoId(op.id,outro.getId()).isEmpty());
        gpsViagem.enviar(id,dono,new PosicaoRequest("fix-radar-publico",-8.05,-35.05,clock.instant(),5.0,0.0));
        assertEquals(-8.05,gpsViagem.consultar(id,autorizado).latitude());
        assertTrue(gpsViagem.revalidarRadar(id,autorizado));
        assertAll("matrícula aprovada não autoriza GPS de execução pública sem embarque aprovado",
            ()->assertThrows(AccessDeniedException.class,()->gpsViagem.consultar(id,indevido)),
            ()->assertThrows(AccessDeniedException.class,()->gpsViagem.radar(id,indevido)),
            ()->assertThrows(AccessDeniedException.class,()->gpsViagem.revalidarRadar(id,indevido)));
    }

    @Test void publicaFlexivelIncluiExcepcionalAprovadoSemMisturarPresencaPrivada(){
        var c=cenario();var r=publicas.criar(c.dono().getId(),new RotaPublicaRequest(c.turma().getId(),"Flexível","Recife",CategoriaRota.OUTROS,ModoRota.FLEXIVEL,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),null));
        publicas.publicar(r.id(),c.dono().getId(),true);
        var pedido=embarques.solicitar(r.id(),c.aluno().getId(),new EmbarqueRequest(LocalDate.now(clock),"IDA",null,"Pin aprovado",-8.12,-35.12,true,null));
        embarques.analisar(pedido.id(),c.dono().getId(),StatusEmbarque.APROVADO);
        var outro=usuario("PASSAGEIRO");embarques.solicitar(r.id(),outro.getId(),new EmbarqueRequest(LocalDate.now(clock),"IDA",null,"Pin pendente",-8.13,-35.13,true,null));
        Long id=iniciarPublica(c,"IDA",r.id());var pontos=service.roteiroViagem(id,c.dono().getFirebaseUid());
        assertEquals(3,pontos.size());assertEquals("EXCEPCIONAL",pontos.get(1).tipo());assertEquals(-8.12,pontos.get(1).latitude());
        assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,c.dono().getFirebaseUid()).contadores().esperados());
        assertEquals(-8.12,service.rotaAtiva(c.turma().getId(),"IDA").getFirst().getLatitude());
    }

    @Test void paradaPublicaAprovadaDesativadaBloqueiaInicioComCausaEspecifica(){
        var c=cenario();var r=publicas.criar(c.dono().getId(),new RotaPublicaRequest(c.turma().getId(),"Fixa","Recife",CategoriaRota.OUTROS,ModoRota.FIXA,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),null));
        var parada=publicas.salvarParadas(r.id(),c.dono().getId(),List.of(new ParadaPublicaDTO(null,"Praça",-8.1,-35.1,null))).paradas().getFirst();publicas.publicar(r.id(),c.dono().getId(),true);
        var pedido=embarques.solicitar(r.id(),c.aluno().getId(),new EmbarqueRequest(LocalDate.now(clock),"IDA",parada.id(),null,null,null,null,null));embarques.analisar(pedido.id(),c.dono().getId(),StatusEmbarque.APROVADO);
        // Simula dado legado inconsistente; a API de cadastro já impede esta alteração.
        var persistida=paradasPublicas.findById(parada.id()).orElseThrow();persistida.setAtiva(false);paradasPublicas.saveAndFlush(persistida);
        var erro=assertThrows(ResponseStatusException.class,()->iniciarPublica(c,"IDA",r.id()));assertTrue(erro.getReason().contains("Parada aprovada não está ativa"));assertFalse(viagens.rotaAtiva(c.turma().getId()));
    }

    @Test void privadaComParadasMantemPontoSemPassageirosNoSnapshot(){
        var c=cenario();var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();p.setStatus("NAO_VOU");presencas.saveAndFlush(p);
        var cfg=coletas.configurar(c.turma().getId(),"IDA",c.dono().getFirebaseUid(),new ColetaPrivadaRequest(ModoColetaPrivada.PARADAS_DEFINIDAS,0L,List.of(new ColetaPrivadaRequest.Parada(null,"Ocupada",-8.1,-35.1,null,true),new ColetaPrivadaRequest.Parada(null,"Sem passageiros",-8.2,-35.2,null,true))));
        coletas.escolher(c.turma().getId(),"IDA",c.aluno().getFirebaseUid(),null,cfg.paradas().getFirst().id(),cfg.versao());p.setStatus("IDA");presencas.saveAndFlush(p);
        Long id=iniciar(c,"IDA");var roteiro=service.roteiroViagem(id,c.dono().getFirebaseUid());assertEquals(4,roteiro.size());assertEquals("Sem passageiros",roteiro.get(2).nome());assertTrue(roteiro.get(2).passageiros().isEmpty());assertEquals(1,service.rotaAtiva(c.turma().getId(),"IDA").size());
    }

    @Test
    void privadaComPassageiroAprovadoSemPresencaNaoInicia() {
        var c = cenario();

        var presenca = presencas.findByUsuarioIdAndTurmaIdAndData(
            c.aluno().getId(),
            c.turma().getId(),
            LocalDate.now(clock)
        ).orElseThrow();

        presencas.delete(presenca);
        presencas.flush();

        assertThrows(
            com.bevans.exception.ConflitoException.class,
            () -> viagens.iniciarRota(c.turma().getId(), "IDA")
        );

        assertTrue(
            viagemRepo.findFirstByTurmaIdAndStatus(
                c.turma().getId(), "EM_ANDAMENTO"
            ).isEmpty()
        );
    }

    @Test
    void privadaComOutroAprovadoSemConfirmacaoBloqueiaInicio() {
        var c = cenario();
        var outro = usuario("PASSAGEIRO");

        var vinculo = new AlunoTurma();
        vinculo.setTurma(c.turma());
        vinculo.setAluno(outro);
        vinculo.setStatus("APROVADO");
        vinculos.saveAndFlush(vinculo);

        assertThrows(
            com.bevans.exception.ConflitoException.class,
            () -> viagens.iniciarRota(c.turma().getId(), "IDA")
        );

        assertTrue(
            viagemRepo.findFirstByTurmaIdAndStatus(
                c.turma().getId(), "EM_ANDAMENTO"
            ).isEmpty()
        );
    }

    @Test
    void privadaComNaoVouExplicitoNaoIncluiPassageiro() {
        var c = cenario();

        var presenca = presencas.findByUsuarioIdAndTurmaIdAndData(
            c.aluno().getId(),
            c.turma().getId(),
            LocalDate.now(clock)
        ).orElseThrow();

        presenca.setStatus("NAO_VOU");
        presencas.saveAndFlush(presenca);

        Long id = iniciar(c, "IDA");

        var painel = service.painel(
            TipoOperacao.VIAGEM,
            id,
            c.dono().getFirebaseUid()
        );

        assertEquals(0, painel.contadores().esperados());
    }

    @Test
    void privadaComPresencaConfirmadaIncluiPassageiroNoSnapshot() {
        var c = cenario();

        Long viagemId = iniciar(c, "IDA");

        var painel = service.painel(
            TipoOperacao.VIAGEM,
            viagemId,
            c.dono().getFirebaseUid()
        );

        assertEquals(1, painel.contadores().esperados());
        assertEquals(
            c.aluno().getId(),
            painel.registros().get(0).alunoId()
        );
    }

    @Test void centralPersisteDeduplicaIsolaLeituraERevalidaVinculo(){
        var c=cenario();Long id=iniciar(c,"IDA");distribuir();
        var lista=notificacoes.listar(c.aluno().getFirebaseUid(),0,20);
        assertEquals(1,lista.getTotalElements());assertEquals("VIAGEM_INICIADA",lista.getContent().getFirst().tipo());
        assertEquals(1,notificacoes.naoLidas(c.aluno().getFirebaseUid()));
        Long aviso=lista.getContent().getFirst().id();var estranho=usuario("PASSAGEIRO");
        assertThrows(ResponseStatusException.class,()->notificacoes.ler(estranho.getFirebaseUid(),aviso));
        notificacoes.ler(c.aluno().getFirebaseUid(),aviso);notificacoes.ler(c.aluno().getFirebaseUid(),aviso);
        assertEquals(0,notificacoes.naoLidas(c.aluno().getFirebaseUid()));
        var r=service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));
        service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));distribuir();
        assertEquals(2,notificacoes.listar(c.aluno().getFirebaseUid(),0,20).getTotalElements());
        assertEquals(4,notificacoes.listar(c.dono().getFirebaseUid(),0,20).getTotalElements());
        var vinculo=vinculos.findByTurmaIdAndAlunoId(c.turma().getId(),c.aluno().getId()).orElseThrow();vinculo.setStatus("REMOVIDO");vinculos.save(vinculo);
        service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),c.dono().getFirebaseUid(),estado(EstadoOperacional.DESEMBARCADO,r.versao()));distribuir();
        assertEquals(2,notificacoes.listar(c.aluno().getFirebaseUid(),0,20).getTotalElements());
        notificacoes.lerTodas(c.dono().getFirebaseUid());assertEquals(0,notificacoes.naoLidas(c.dono().getFirebaseUid()));
    }
    @Test void limparCentralOcultaSomenteAvisosPropriosEPreservaHistorico(){
        var c=cenario();
        String aluno=c.aluno().getFirebaseUid(), dono=c.dono().getFirebaseUid();
        var dispositivo=dispositivos.registrar(aluno,new NotificacaoDTO.Dispositivo(UUID.randomUUID().toString(),"token-local-de-teste-"+UUID.randomUUID(),true));
        try{
            Long id=iniciar(c,"IDA");distribuir();
            Long aviso=notificacoes.listar(aluno,0,20).getContent().getFirst().id();
            long totalDono=notificacoes.listar(dono,0,20).getTotalElements();
            long naoLidasDono=notificacoes.naoLidas(dono);
            assertTrue(totalDono>0);assertEquals(1,notificacoes.naoLidas(aluno));
            Long entregasAntes=exclusaoJdbc.queryForObject("select count(*) from entregas_push where notificacao_id=?",Long.class,aviso);
            assertTrue(entregasAntes>0);
            assertEquals(403,assertThrows(ResponseStatusException.class,()->notificacoes.limpar("uid-inexistente-"+UUID.randomUUID())).getStatusCode().value());
            notificacoes.limpar(aluno);
            var ocultada=notificacaoRepo.findById(aviso).orElseThrow();
            assertNotNull(ocultada.ocultadaEm);assertNull(ocultada.lidaEm);
            ((Relogio)clock).agora=clock.instant().plusSeconds(1);
            notificacoes.limpar(aluno);notificacoes.lerTodas(aluno);
            var preservada=notificacaoRepo.findById(aviso).orElseThrow();
            assertEquals(ocultada.ocultadaEm,preservada.ocultadaEm);assertNull(preservada.lidaEm);
            assertEquals(0,notificacoes.listar(aluno,0,20).getTotalElements());assertEquals(0,notificacoes.naoLidas(aluno));
            assertEquals(totalDono,notificacoes.listar(dono,0,20).getTotalElements());
            assertEquals(naoLidasDono,notificacoes.naoLidas(dono));
            assertEquals(404,assertThrows(ResponseStatusException.class,()->notificacoes.ler(aluno,aviso)).getStatusCode().value());
            assertEquals(entregasAntes,exclusaoJdbc.queryForObject("select count(*) from entregas_push where notificacao_id=?",Long.class,aviso));
            service.alterarMinha(id,aluno,estado(EstadoOperacional.EMBARCADO,0));distribuir();
            assertEquals(1,notificacoes.listar(aluno,0,20).getTotalElements());
            assertEquals(1,notificacoes.naoLidas(aluno));
            assertNotEquals(aviso,notificacoes.listar(aluno,0,20).getContent().getFirst().id());
        }finally{
            dispositivos.revogar(aluno,dispositivo.instalacaoId());
        }
    }
    @Test void rollbackNaoPublicaEventoENovaEntregaNaoExigeFirebaseReal(){
        var c=cenario();Long id=iniciar(c,"IDA");var op=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        String chave="rollback:"+UUID.randomUUID();
        new org.springframework.transaction.support.TransactionTemplate(tx).execute(status->{eventos.publishEvent(new EventosDeViagem.Operacao(op.id,null,"VIAGEM_INICIADA",chave));status.setRollbackOnly();return null;});
        assertFalse(outbox.existsByChave(chave));
        String instalacao=UUID.randomUUID().toString();String token="token-local-de-teste-"+UUID.randomUUID();
        var dispositivo=dispositivos.registrar(c.aluno().getFirebaseUid(),new NotificacaoDTO.Dispositivo(instalacao,token,true));
        assertThrows(ResponseStatusException.class,()->dispositivos.registrar(c.dono().getFirebaseUid(),new NotificacaoDTO.Dispositivo(instalacao,token,true)));
        distribuir();var pedido=pushes.reservar();assertNotNull(pedido);
        assertFalse(pedido.toString().contains(token));
        assertEquals(PushGateway.Resultado.INDISPONIVEL,new FirebasePushGateway(false).enviar(token,pedido.notificacao(),pedido.titulo(),pedido.mensagem()));
        dispositivos.registrar(c.aluno().getFirebaseUid(),new NotificacaoDTO.Dispositivo(instalacao,token+"-rotacao",true));
        pushes.concluir(pedido,PushGateway.Resultado.TOKEN_INVALIDO);assertTrue(dispositivoRepo.findById(dispositivo.id()).orElseThrow().ativo);
        pedido=pushes.reservar();assertNotNull(pedido);assertEquals(token+"-rotacao",pedido.token());
        pushes.concluir(pedido,PushGateway.Resultado.TOKEN_INVALIDO);
        assertFalse(dispositivoRepo.findById(dispositivo.id()).orElseThrow().ativo);
        assertEquals("FALHA",entregaRepo.findById(pedido.entrega()).orElseThrow().estado);
        dispositivos.registrar(c.aluno().getFirebaseUid(),new NotificacaoDTO.Dispositivo(instalacao,token+"-novo",true));
        dispositivos.revogar(c.aluno().getFirebaseUid(),instalacao);assertFalse(dispositivoRepo.findById(dispositivo.id()).orElseThrow().ativo);
    }
    @Test void alunoConfirmaSozinhoMotoristaRepeteSemDuplicarEDesembarqueTambem(){
        var c=cenario();Long id=iniciar(c,"IDA");var antes=service.minha(id,c.aluno().getFirebaseUid());assertEquals(EstadoOperacional.AGUARDANDO,antes.estado());
        var r=service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));String autor=r.autor();
        var repetido=service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),c.dono().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));assertEquals(autor,repetido.autor());assertEquals(1,service.historicoMeu(id,c.aluno().getFirebaseUid()).size());
        assertThrows(ResponseStatusException.class,()->viagens.encerrarRota(c.turma().getId()));
        r=service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.DESEMBARCADO,r.versao()));
        assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,c.dono().getFirebaseUid()).contadores().desembarcados());assertEquals(0,service.painel(TipoOperacao.VIAGEM,id,c.dono().getFirebaseUid()).contadores().naVan());
        viagens.encerrarRota(c.turma().getId());assertEquals(EstadoOperacional.DESEMBARCADO,service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.DESEMBARCADO,0)).estado());
        assertThrows(ResponseStatusException.class,()->service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,2)));
    }
    @Test void motoristaCorrigeComAuditoriaEReplayAntigoNaoDesfazCorrecao(){
        var c=cenario();Long id=iniciar(c,"IDA");var r=service.painel(TipoOperacao.VIAGEM,id,c.dono().getFirebaseUid()).registros().get(0);
        assertThrows(ResponseStatusException.class,()->service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.DESEMBARCADO,0)));
        r=service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),c.dono().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));Long reg=r.id();
        assertThrows(AccessDeniedException.class,()->service.alterarMinha(id,c.aluno().getFirebaseUid(),new OperacaoDTO.Alteracao(EstadoOperacional.AGUARDANDO,true,1L,"Engano")));
        var corrigido=service.alterarDono(TipoOperacao.VIAGEM,id,reg,c.dono().getFirebaseUid(),new OperacaoDTO.Alteracao(EstadoOperacional.AGUARDANDO,true,1L,"Toque acidental"));
        assertEquals(EstadoOperacional.AGUARDANDO,corrigido.estado());assertEquals(2,service.historico(TipoOperacao.VIAGEM,id,reg,c.dono().getFirebaseUid()).size());
        assertThrows(ResponseStatusException.class,()->service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0)));
    }
    @Test void confirmacoesConcorrentesDeAtoresDiferentesContamUmaVez() throws Exception {
        var c=cenario();Long id=iniciar(c,"IDA");var r=service.minha(id,c.aluno().getFirebaseUid());var inicio=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            var a=pool.submit(()->{inicio.await();return service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));});
            var b=pool.submit(()->{inicio.await();return service.alterarDono(TipoOperacao.VIAGEM,id,r.id(),c.dono().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));});inicio.countDown();
            assertEquals(a.get(20,TimeUnit.SECONDS).autor(),b.get(20,TimeUnit.SECONDS).autor());
            assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,c.dono().getFirebaseUid()).contadores().naVan());assertEquals(1,service.historicoMeu(id,c.aluno().getFirebaseUid()).size());
        }finally{inicio.countDown();pool.shutdownNow();}
    }
    @Test void posicaoIndividualContaParadasDistintasEAvancaSomenteComConfirmacao(){
        var c=cenario();
        passageiroAdicional(c,-8.11);
        passageiroAdicional(c,-8.12);
        Long id=iniciar(c,"IDA");
        var operacao=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(operacao.id);
        assertEquals(3,rs.size());

        // Representa uma parada inicial e dois passageiros na mesma parada seguinte.
        var primeiro=rs.get(0);var segundo=rs.get(1);var terceiro=rs.get(2);
        primeiro.ordem=1;segundo.ordem=2;terceiro.ordem=2;
        registros.saveAllAndFlush(rs);
        String uidPrimeiro=primeiro.aluno.getFirebaseUid();
        String uidSegundo=segundo.aluno.getFirebaseUid();
        String uidTerceiro=terceiro.aluno.getFirebaseUid();

        var p1=service.posicaoMinha(id,uidPrimeiro);
        var p2=service.posicaoMinha(id,uidSegundo);
        var p3=service.posicaoMinha(id,uidTerceiro);
        assertEquals(Long.valueOf(0),p1.paradasAntes());assertTrue(p1.proximo());
        assertEquals(Long.valueOf(1),p2.paradasAntes());assertFalse(p2.proximo());
        assertEquals(Long.valueOf(1),p3.paradasAntes());assertFalse(p3.proximo());
        assertEquals(id,p2.viagemId());assertEquals(EstadoOperacional.AGUARDANDO,p2.estado());
        assertThrows(AccessDeniedException.class,()->service.posicaoMinha(id,usuario("PASSAGEIRO").getFirebaseUid()));
        assertThrows(AccessDeniedException.class,()->service.posicaoMinha(id,c.dono().getFirebaseUid()));

        var antes=service.minha(id,uidPrimeiro);
        service.alterarMinha(id,uidPrimeiro,estado(EstadoOperacional.NAO_EMBARCOU,antes.versao()));
        assertEquals(Long.valueOf(0),service.posicaoMinha(id,uidSegundo).paradasAntes());
        assertTrue(service.posicaoMinha(id,uidTerceiro).proximo());
        assertNull(service.posicaoMinha(id,uidPrimeiro).paradasAntes());
        assertFalse(service.posicaoMinha(id,uidPrimeiro).proximo());

        var registrado=service.minha(id,uidTerceiro);
        service.alterarMinha(id,uidTerceiro,estado(EstadoOperacional.EMBARCADO,registrado.versao()));
        assertEquals(EstadoOperacional.EMBARCADO,service.posicaoMinha(id,uidTerceiro).estado());
        assertNull(service.posicaoMinha(id,uidTerceiro).paradasAntes());

        registrado=service.minha(id,uidTerceiro);
        service.alterarMinha(id,uidTerceiro,estado(EstadoOperacional.DESEMBARCADO,registrado.versao()));
        viagens.encerrarRota(c.turma().getId());
        assertFalse(service.posicaoMinha(id,uidSegundo).proximo());
        assertNull(service.posicaoMinha(id,uidSegundo).paradasAntes());
        Long nova=iniciar(c,"VOLTA");
        assertNotEquals(id,nova);
        assertFalse(service.posicaoMinha(id,uidSegundo).proximo());
        assertEquals(EstadoOperacional.AGUARDANDO,service.posicaoMinha(nova,uidSegundo).estado());
    }

    @Test void isolamentoDeTurmasViagensESentidosEContadoresPersistidos(){
        var c=cenario();var outra=cenario();Long id=iniciar(c,"IDA"),alheia=iniciar(outra,"IDA");var r=service.minha(id,c.aluno().getFirebaseUid());
        assertThrows(AccessDeniedException.class,()->service.minha(id,outra.aluno().getFirebaseUid()));assertThrows(AccessDeniedException.class,()->service.painel(TipoOperacao.VIAGEM,id,outra.dono().getFirebaseUid()));
        assertEquals(404,assertThrows(ResponseStatusException.class,()->service.alterarDono(TipoOperacao.VIAGEM,alheia,r.id(),outra.dono().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0))).getStatusCode().value());
        service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.NAO_EMBARCOU,0));viagens.encerrarRota(c.turma().getId());Long volta=iniciar(c,"VOLTA");
        assertNotEquals(id,volta);assertEquals(EstadoOperacional.AGUARDANDO,service.minha(volta,c.aluno().getFirebaseUid()).estado());assertEquals(1,service.painel(TipoOperacao.VIAGEM,id,c.dono().getFirebaseUid()).contadores().naoEmbarcaram());
    }

    @Test void excursaoPermitePartidaAtrasadaEPreservaPreviaHistorica() {
        var dono = usuario("MOTORISTA");
        var outro = usuario("MOTORISTA");
        String uid = dono.getFirebaseUid();

        var partida = clock.instant().plusSeconds(3600);
        var retorno = clock.instant().plusSeconds(7200);

        var e = excursoes.criar(uid, new ExcursaoRequest(
            "Excursão com atraso",
            "Destino", -8.3, -35.3,
            "Origem", -8.0, -35.0,
            partida, retorno, 12, null
        ));

        e = excursoes.publicar(e.id(), uid, e.versao());
        Long id = e.id();

        var previaIda = roteirosExcursao.planejamento(
            id, uid, "IDA", false
        );

        // VOLTA exige IDA finalizada.
        var bloqueio = assertThrows(
            com.bevans.exception.ConflitoOperacionalException.class,
            () -> execucoes.iniciar(id, uid, "VOLTA", false)
        );
        assertEquals("IDA_NAO_FINALIZADA", bloqueio.getCodigo());

        // No horário exato, a prévia continua disponível.
        ((Relogio) clock).agora = partida;
        assertEquals(previaIda,
            roteirosExcursao.planejamento(id, uid, "IDA", false));

        // Partida atrasada é permitida pela regra atual.
        ((Relogio) clock).agora = partida.plusSeconds(600);

        var ida = execucoes.iniciar(id, uid, "IDA", false);
        assertEquals(previaIda, ida.pontos());

        // Repetir início ativo retorna a mesma execução.
        assertEquals(ida.id(),
            execucoes.iniciar(id, uid, "IDA", true).id());

        // A prévia agora consulta o snapshot, sem recalcular.
        assertEquals(ida.pontos(),
            roteirosExcursao.planejamento(id, uid, "IDA", true));

        execucoes.finalizar(id, ida.id(), uid);

        // VOLTA também pode partir depois do horário previsto.
        ((Relogio) clock).agora = retorno.plusSeconds(600);

        var previaVolta = roteirosExcursao.planejamento(
            id, uid, "VOLTA", false
        );

        var volta = execucoes.iniciar(id, uid, "VOLTA", false);
        assertEquals(previaVolta, volta.pontos());

        execucoes.finalizar(id, volta.id(), uid);

        // Mesmo com excursão concluída, ambos os roteiros
        // históricos continuam acessíveis ao organizador.
        assertEquals(ida.pontos(),
            roteirosExcursao.planejamento(id, uid, "IDA", false));
        assertEquals(volta.pontos(),
            roteirosExcursao.planejamento(id, uid, "VOLTA", false));

        // Um sentido finalizado não pode começar novamente.
        var repeticao = assertThrows(
            com.bevans.exception.ConflitoOperacionalException.class,
            () -> execucoes.iniciar(id, uid, "IDA", false)
        );
        assertEquals("EXECUCAO_EXISTENTE", repeticao.getCodigo());

        // Outro motorista não acessa o snapshot.
        assertThrows(
            AccessDeniedException.class,
            () -> roteirosExcursao.planejamento(
                id, outro.getFirebaseUid(), "IDA", false
            )
        );
    }

    @Test void inscricaoExcursionistaUsaCredencialPropriaEOuOrganizadorSemAlunoTurma(){
        var dono=usuario("MOTORISTA");long matriculas=vinculos.count();var e=excursoes.criar(dono.getFirebaseUid(),new ExcursaoRequest("Evento","Destino",-8.3,-35.3,"Origem",-8.0,-35.0,clock.instant().plusSeconds(86400),null,12,null));e=excursoes.publicar(e.id(),dono.getFirebaseUid(),e.versao());
        var convite=convites.emitir(e.id(),dono.getFirebaseUid(),clock.instant().plusSeconds(3600));String token=inscricoes.emitirCredencial(convite.token()).token();var i=inscricoes.solicitar(convite.token(),token,new InscricaoExcursaoRequest("Sem celular","contato@test.invalid",null,"Pin",-8.1,-35.1,true,true));inscricoes.confirmar(e.id(),i.id(),dono.getFirebaseUid());
        var x=execucoes.iniciar(e.id(),dono.getFirebaseUid(),"IDA",false);var r=service.minhaWeb(x.id(),token);assertNull(r.alunoId());assertEquals(i.id(),r.inscricaoId());
        var amostra=new PosicaoRequest("exc-inicial",-8.1,-35.1,clock.instant(),5.0,null);
        assertEquals("SEM_LOCALIZACAO",gpsExcursao.consultarParticipante(x.id(),token).estado());
        assertThrows(ResponseStatusException.class,()->gpsExcursao.consultarParticipante(x.id(),convite.token()));
        assertThrows(AccessDeniedException.class,()->gpsExcursao.enviar(x.id(),usuario("MOTORISTA").getFirebaseUid(),amostra));
        gpsExcursao.enviar(x.id(),dono.getFirebaseUid(),amostra);
        var posicao=gpsExcursao.consultarParticipante(x.id(),token);assertEquals("ATUALIZADA",posicao.estado());assertEquals(-8.1,posicao.latitude());
        assertEquals(posicao.recebidoEm(),gpsExcursao.enviar(x.id(),dono.getFirebaseUid(),amostra).recebidoEm());
        assertTrue(posicoesExcursao.findById(x.id()).isPresent());
        assertThrows(ResponseStatusException.class,()->service.minhaWeb(x.id(),convite.token()));
        distribuir();assertEquals(3,avisosWeb.listar(token,0,20).getTotalElements());
        assertTrue(avisosWeb.listar(token,0,20).stream().anyMatch(n->n.tipo().equals("VIAGEM_INICIADA")&&n.contextoTipo().equals("EXECUCAO_EXCURSAO")&&n.contextoId().equals(x.id())));
        assertThrows(ResponseStatusException.class,()->avisosWeb.listar(convite.token(),0,20));
        var aviso=avisosWeb.listar(token,0,20).getContent().getFirst();avisosWeb.ler(token,aviso.id());assertNotNull(avisosWeb.listar(token,0,20).getContent().getFirst().lidaEm());
        r=service.alterarDono(TipoOperacao.EXCURSAO,x.id(),r.id(),dono.getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));
        assertEquals("MOTORISTA",r.origem());service.alterarWeb(x.id(),token,estado(EstadoOperacional.DESEMBARCADO,r.versao()));execucoes.finalizar(e.id(),x.id(),dono.getFirebaseUid());assertEquals(matriculas,vinculos.count());
        assertNull(posicoesExcursao.findById(x.id()).orElseThrow().getLatitude());
        assertEquals("FINALIZADA",gpsExcursao.consultarParticipante(x.id(),token).estado());
        assertNull(gpsExcursao.consultarParticipante(x.id(),token).latitude());
        assertEquals(409,assertThrows(ResponseStatusException.class,()->gpsExcursao.enviar(x.id(),dono.getFirebaseUid(),amostra)).getStatusCode().value());
    }
    @Test void publicasFixaEFlexivelSoIncluemPedidosAprovados(){
        for(ModoRota modo:ModoRota.values()){
            var c=cenario();var r=publicas.criar(c.dono().getId(),new RotaPublicaRequest(c.turma().getId(),"Pública","Caruaru",CategoriaRota.OUTROS,modo,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),null));publicas.publicar(r.id(),c.dono().getId(),true);
            var p=publicas.salvarParadas(r.id(),c.dono().getId(),List.of(new ParadaPublicaDTO(null,"Praça",-8.1,-35.1,null))).paradas().get(0);
            var pedido=embarques.solicitar(r.id(),c.aluno().getId(),new EmbarqueRequest(LocalDate.now(clock),"IDA",p.id(),null,null,null,null,null));embarques.analisar(pedido.id(),c.dono().getId(),StatusEmbarque.APROVADO);
            var pendente=usuario("PASSAGEIRO");embarques.solicitar(r.id(),pendente.getId(),new EmbarqueRequest(LocalDate.now(clock),"IDA",p.id(),null,null,null,null,null));
            Long id=iniciarPublica(c,"IDA",r.id());var painel=service.painel(TipoOperacao.VIAGEM,id,c.dono().getFirebaseUid());assertEquals(1,painel.contadores().esperados());assertEquals(p.id(),painel.registros().get(0).paradaId());
            assertThrows(AccessDeniedException.class,()->service.minha(id,pendente.getFirebaseUid()));
            gpsViagem.enviar(id,c.dono().getFirebaseUid(),new PosicaoRequest("publica",-8.1,-35.1,clock.instant(),5.0,null));distribuir();
            assertTrue(notificacoes.listar(c.aluno().getFirebaseUid(),0,20).stream().anyMatch(n->n.tipo().equals("VAN_APROXIMANDO")));
            assertTrue(notificacoes.listar(pendente.getFirebaseUid(),0,20).isEmpty());
            cancelamentoViagem.cancelar(id,c.dono().getFirebaseUid());cancelamentoViagem.cancelar(id,c.dono().getFirebaseUid());distribuir();
            assertEquals(1,notificacoes.listar(c.aluno().getFirebaseUid(),0,50).stream().filter(n->n.tipo().equals("VIAGEM_CANCELADA")).count());
            assertNull(gpsViagem.consultar(id,c.aluno().getFirebaseUid()).latitude());
        }
    }
    @Test void cancelamentoLimpaGpsEInscricaoAusenteOuExpiradaNaoPodeRastrear()throws Exception{
        var dono=usuario("MOTORISTA");var e=excursoes.criar(dono.getFirebaseUid(),new ExcursaoRequest("GPS","Destino",-8.3,-35.3,"Origem",-8.0,-35.0,clock.instant().plusSeconds(86400),null,12,null));e=excursoes.publicar(e.id(),dono.getFirebaseUid(),e.versao());
        var convite=convites.emitir(e.id(),dono.getFirebaseUid(),clock.instant().plusSeconds(3600));String token=inscricoes.emitirCredencial(convite.token()).token();String naoInscrito=inscricoes.emitirCredencial(convite.token()).token();
        var i=inscricoes.solicitar(convite.token(),token,new InscricaoExcursaoRequest("GPS","gps@test.invalid",null,"Pin",-8.1,-35.1,true,true));inscricoes.confirmar(e.id(),i.id(),dono.getFirebaseUid());
        var x=execucoes.iniciar(e.id(),dono.getFirebaseUid(),"IDA",false);var amostra=new PosicaoRequest("concorrente",-8.1,-35.1,clock.instant(),5.0,null);
        var pool=Executors.newFixedThreadPool(2);try{
            var a=pool.submit(()->gpsExcursao.enviar(x.id(),dono.getFirebaseUid(),amostra));var b=pool.submit(()->gpsExcursao.enviar(x.id(),dono.getFirebaseUid(),amostra));
            assertEquals(a.get(20,TimeUnit.SECONDS).recebidoEm(),b.get(20,TimeUnit.SECONDS).recebidoEm());
        }finally{pool.shutdownNow();}
        assertThrows(ResponseStatusException.class,()->gpsExcursao.consultarParticipante(x.id(),naoInscrito));
        var cred=credenciaisInscricao.findByTokenHash(TokensExcursao.hash(token)).orElseThrow();cred.prolongar(clock.instant().minusSeconds(1));credenciaisInscricao.save(cred);
        assertThrows(ResponseStatusException.class,()->gpsExcursao.consultarParticipante(x.id(),token));
        excursoes.cancelar(e.id(),dono.getFirebaseUid());
        assertNull(posicoesExcursao.findById(x.id()).orElseThrow().getLatitude());assertEquals("FINALIZADA",gpsExcursao.consultar(x.id(),dono.getFirebaseUid()).estado());
        distribuir();assertTrue(notificacaoRepo.findByInscricaoId(i.id(),org.springframework.data.domain.PageRequest.of(0,50)).stream().anyMatch(n->n.tipo.equals("VIAGEM_CANCELADA")));
    }
    @Test void alteracoesReaisNotificamSomenteVinculosAtuaisECancelamentoExigeDonoESaidaDaVan(){
        var c=cenario();var ausente=usuario("PASSAGEIRO");var v=new AlunoTurma();v.setTurma(c.turma());v.setAluno(ausente);v.setStatus("REMOVIDO");vinculos.save(v);
        var dispositivo=dispositivos.registrar(c.aluno().getFirebaseUid(),new NotificacaoDTO.Dispositivo(UUID.randomUUID().toString(),"sem-push-"+UUID.randomUUID(),true));
        dispositivos.preferencias(c.aluno().getFirebaseUid(),new NotificacaoDTO.Preferencias(false,true));
        var mudanca=new Turma();mudanca.setTurno("NOITE");turmaService.atualizarTurma(c.turma().getId(),mudanca);distribuir();
        assertEquals(1,notificacoes.listar(c.aluno().getFirebaseUid(),0,50).stream().filter(n->n.tipo().equals("HORARIO_ALTERADO")).count());assertTrue(notificacoes.listar(ausente.getFirebaseUid(),0,50).isEmpty());
        assertTrue(entregaRepo.findAll().stream().noneMatch(x->x.dispositivo.id.equals(dispositivo.id())));
        turmaService.atualizarTurma(c.turma().getId(),mudanca);distribuir();assertEquals(1,notificacoes.listar(c.aluno().getFirebaseUid(),0,50).getTotalElements());
        Long id=iniciar(c,"IDA");var amostra=new PosicaoRequest("cancelar",-8.1,-35.1,clock.instant(),5.0,null);gpsViagem.enviar(id,c.dono().getFirebaseUid(),amostra);
        var proibida=new Turma();proibida.setTurno("MANHA");assertThrows(com.bevans.exception.TurmaComRotaAtivaException.class,()->turmaService.atualizarTurma(c.turma().getId(),proibida));assertEquals("NOITE",turmas.findById(c.turma().getId()).orElseThrow().getTurno());
        assertThrows(AccessDeniedException.class,()->cancelamentoViagem.cancelar(id,c.aluno().getFirebaseUid()));assertThrows(AccessDeniedException.class,()->cancelamentoViagem.cancelar(id,usuario("MOTORISTA").getFirebaseUid()));
        var r=service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));assertThrows(ResponseStatusException.class,()->cancelamentoViagem.cancelar(id,c.dono().getFirebaseUid()));
        service.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.DESEMBARCADO,r.versao()));cancelamentoViagem.cancelar(id,c.dono().getFirebaseUid());cancelamentoViagem.cancelar(id,c.dono().getFirebaseUid());distribuir();
        assertEquals(1,notificacoes.listar(c.aluno().getFirebaseUid(),0,50).stream().filter(n->n.tipo().equals("VIAGEM_CANCELADA")).count());assertNull(gpsViagem.consultar(id,c.aluno().getFirebaseUid()).latitude());
        dispositivos.revogar(c.aluno().getFirebaseUid(),dispositivo.instalacaoId());
    }
    private void reservarEventoDeTeste(Long esperado) {
        for (int tentativa = 0; tentativa < 1000; tentativa++) {
            Long reservado = reservas.reservar();

            assertNotNull(reservado,
                "Evento de teste não ficou disponível: " + esperado);

            if (esperado.equals(reservado)) return;

            // Consome eventos de outros testes que ficaram na fila H2.
            notificacoes.distribuir(reservado);
        }

        fail("Evento não encontrado na fila: " + esperado);
    }

    @Test void filaRecuperaReservaVencidaConsomeUmaVezEInterrompeAposCincoFalhas()throws Exception{
        ((Relogio)clock).agora=clock.instant().plusSeconds(3600);distribuir();var c=cenario();Long id=iniciar(c,"IDA");distribuir();var op=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
        var o=new OutboxNotificacao();o.chave="RECUPERACAO:"+UUID.randomUUID();o.tipo="VIAGEM_INICIADA";o.operacaoId=op.id;o.criadaEm=clock.instant();o.proximaTentativa=clock.instant();o=outbox.saveAndFlush(o);Long evento=o.id;
        reservarEventoDeTeste(evento);((Relogio)clock).agora=clock.instant().plusSeconds(120);reservarEventoDeTeste(evento);
        assertEquals(2,outbox.findById(evento).orElseThrow().tentativas);
        long antes=notificacoes.listar(c.aluno().getFirebaseUid(),0,50).getTotalElements();var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->notificacoes.distribuir(evento));var b=pool.submit(()->notificacoes.distribuir(evento));a.get(20,TimeUnit.SECONDS);b.get(20,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
        assertEquals(antes+1,notificacoes.listar(c.aluno().getFirebaseUid(),0,50).getTotalElements());assertEquals("PROCESSADA",outbox.findById(evento).orElseThrow().estado);
        var falha=new OutboxNotificacao();falha.chave="FALHA:"+UUID.randomUUID();falha.tipo="VIAGEM_INICIADA";falha.operacaoId=op.id;falha.criadaEm=clock.instant();falha.proximaTentativa=clock.instant();falha=outbox.saveAndFlush(falha);
        for(int n=1;n<=5;n++){reservarEventoDeTeste(falha.id);reservas.falhar(falha.id);var atual=outbox.findById(falha.id).orElseThrow();assertEquals(n,atual.tentativas);((Relogio)clock).agora=atual.proximaTentativa;}
        assertEquals("FALHA",outbox.findById(falha.id).orElseThrow().estado);
    }
    @Test void horariosEParadasPublicosNotificamMudancasEfetivas(){
        var c=cenario();var pedido=new RotaPublicaRequest(c.turma().getId(),"Pública","Caruaru",CategoriaRota.OUTROS,ModoRota.FIXA,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),null);
        var rota=publicas.criar(c.dono().getId(),pedido);publicas.atualizar(rota.id(),c.dono().getId(),pedido);distribuir();assertTrue(notificacoes.listar(c.aluno().getFirebaseUid(),0,50).isEmpty());
        var horario=new RotaPublicaRequest(c.turma().getId(),"Pública","Caruaru",CategoriaRota.OUTROS,ModoRota.FIXA,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(19,0),null);
        publicas.atualizar(rota.id(),c.dono().getId(),horario);var parada=publicas.salvarParadas(rota.id(),c.dono().getId(),List.of(new ParadaPublicaDTO(null,"Praça",-8.1,-35.1,null))).paradas().getFirst();
        publicas.salvarParadas(rota.id(),c.dono().getId(),List.of(parada));distribuir();
        var avisos=notificacoes.listar(c.aluno().getFirebaseUid(),0,50);assertEquals(2,avisos.getTotalElements());assertTrue(avisos.stream().allMatch(n->n.contextoTipo().equals("ROTA_PUBLICA")&&n.contextoId().equals(rota.id())));assertEquals(1,avisos.stream().filter(n->n.tipo().equals("HORARIO_ALTERADO")).count());
    }
    @Test void cancelamentoAntesDaExecucaoAvisaInscricaoSemConfundirIds(){
        var dono=usuario("MOTORISTA");var e=excursoes.criar(dono.getFirebaseUid(),new ExcursaoRequest("Cancelar","Destino",-8.3,-35.3,"Origem",-8.0,-35.0,clock.instant().plusSeconds(86400),null,12,null));e=excursoes.publicar(e.id(),dono.getFirebaseUid(),e.versao());
        var convite=convites.emitir(e.id(),dono.getFirebaseUid(),clock.instant().plusSeconds(3600));String token=inscricoes.emitirCredencial(convite.token()).token();inscricoes.solicitar(convite.token(),token,new InscricaoExcursaoRequest("Individual","cancelamento@test.invalid",null,"Pin",-8.1,-35.1,true,true));
        excursoes.cancelar(e.id(),dono.getFirebaseUid());excursoes.cancelar(e.id(),dono.getFirebaseUid());distribuir();
        var aviso=avisosWeb.listar(token,0,20);assertEquals(1,aviso.getTotalElements());assertEquals("VIAGEM_CANCELADA",aviso.getContent().getFirst().tipo());assertEquals("EXCURSAO",aviso.getContent().getFirst().contextoTipo());assertEquals(e.id(),aviso.getContent().getFirst().contextoId());
    }
    @Test void pushDeInicioReservadoAntesDoCancelamentoNaoPodeMaisSerEnviado(){
        distribuir();var c=cenario();
        var rota=publicas.criar(c.dono().getId(),new RotaPublicaRequest(c.turma().getId(),"Rota pública","Recife",CategoriaRota.OUTROS,ModoRota.FLEXIVEL,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),null));
        publicas.publicar(rota.id(),c.dono().getId(),true);
        var embarque=embarques.solicitar(rota.id(),c.aluno().getId(),new EmbarqueRequest(LocalDate.now(clock),"IDA",null,"Ponto aprovado",-8.12,-35.12,true,null));
        embarques.analisar(embarque.id(),c.dono().getId(),StatusEmbarque.APROVADO);
        var d=dispositivos.registrar(c.aluno().getFirebaseUid(),new NotificacaoDTO.Dispositivo(UUID.randomUUID().toString(),UUID.randomUUID().toString(),true));
        try{
            Long id=iniciarPublica(c,"IDA",rota.id());distribuir();
            var inicio=entregaRepo.findAll().stream().filter(e->e.dispositivo.id.equals(d.id())&&"VIAGEM_INICIADA".equals(e.notificacao.tipo)&&id.equals(e.notificacao.contextoId)).findFirst().orElseThrow();
            // Reproduz o estado persistido entre reservar() e confirmarEnvio().
            inicio.estado="ENVIANDO";inicio.tentativas=1;inicio.proximaTentativa=clock.instant().plusSeconds(120);entregaRepo.saveAndFlush(inicio);
            var p=new EntregaPushService.Pedido(inicio.id,inicio.notificacao.id,inicio.dispositivo.token,inicio.dispositivo.tokenHash,inicio.notificacao.titulo,inicio.notificacao.mensagem,1);
            assertTrue(pushes.confirmarEnvio(p));
            cancelamentoViagem.cancelar(id,c.dono().getFirebaseUid());
            assertEquals("CANCELADA",viagemRepo.findById(id).orElseThrow().getStatus());
            distribuir();
            var cancelada=entregaRepo.findAll().stream().filter(e->e.dispositivo.id.equals(d.id())&&"VIAGEM_CANCELADA".equals(e.notificacao.tipo)&&id.equals(e.notificacao.contextoId)).findFirst().orElseThrow();
            cancelada.estado="ENVIANDO";cancelada.tentativas=1;cancelada.proximaTentativa=clock.instant().plusSeconds(120);entregaRepo.saveAndFlush(cancelada);
            var aviso=new EntregaPushService.Pedido(cancelada.id,cancelada.notificacao.id,cancelada.dispositivo.token,cancelada.dispositivo.tokenHash,cancelada.notificacao.titulo,cancelada.notificacao.mensagem,1);
            assertAll("somente notificação pertinente deve ser enviada",
                ()->assertFalse(pushes.confirmarEnvio(p)),
                ()->assertEquals("CANCELADA",entregaRepo.findById(inicio.id).orElseThrow().estado),
                ()->assertEquals("SEM_AUTORIZACAO",entregaRepo.findById(inicio.id).orElseThrow().resultado),
                ()->assertFalse(pushes.confirmarEnvio(p)), // Retentativa não ressuscita o aviso antigo.
                ()->assertTrue(pushes.confirmarEnvio(aviso)));
        }finally{dispositivos.revogar(c.aluno().getFirebaseUid(),d.instalacaoId());}
    }

    @Test void consumidorRealMantemCentralSemFcmEEntregaTemRetryLimitado(){
        distribuir();var c=cenario();var d=dispositivos.registrar(c.aluno().getFirebaseUid(),new NotificacaoDTO.Dispositivo(UUID.randomUUID().toString(),"worker-local-"+UUID.randomUUID(),true));iniciar(c,"IDA");
        new NotificacaoWorker(notificacoes,pushes,new FirebasePushGateway(false),reservas).executar();
        assertEquals(1,notificacoes.listar(c.aluno().getFirebaseUid(),0,50).getTotalElements());
        var entrega=entregaRepo.findAll().stream().filter(e->e.dispositivo.id.equals(d.id())).findFirst().orElseThrow();assertEquals("PENDENTE",entrega.estado);assertEquals(0,entrega.tentativas);assertEquals("INDISPONIVEL",entrega.resultado);
        for(int n=1;n<=5;n++){
            ((Relogio)clock).agora=entregaRepo.findById(entrega.id).orElseThrow().proximaTentativa;var pedido=pushes.reservar();assertNotNull(pedido);assertEquals(entrega.id,pedido.entrega());pushes.concluir(pedido,PushGateway.Resultado.TRANSITORIO);
            assertEquals(n,entregaRepo.findById(entrega.id).orElseThrow().tentativas);
        }
        assertEquals("FALHA",entregaRepo.findById(entrega.id).orElseThrow().estado);assertTrue(dispositivoRepo.findById(d.id()).orElseThrow().ativo);dispositivos.revogar(c.aluno().getFirebaseUid(),d.instalacaoId());
    }
    @Test void proximidadeRespeitaOrdemGpsRecenteDeduplicacaoEExpiraFilaEPush(){
        var c=cenario();var outro=usuario("PASSAGEIRO");var v=new AlunoTurma();v.setTurma(c.turma());v.setAluno(outro);v.setStatus("APROVADO");vinculos.save(v);
        var endereco=new Endereco();endereco.setUsuario(outro);endereco.setLatitude(-8.12);endereco.setLongitude(-35.12);endereco=enderecos.save(endereco);
        var p=new Presenca();p.setTurma(c.turma());p.setUsuario(outro);p.setData(LocalDate.now(clock));p.setStatus("IDA");p.setEnderecoIda(endereco);presencas.save(p);
        Long id=iniciar(c,"IDA");var op=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();var rs=registros.findByOperacaoIdOrderByOrdemAscIdAsc(op.id);var proximo=rs.getFirst();var seguinte=rs.getLast();
        distribuir();assertTrue(contextoProximidade.alertas(op.id).isEmpty());
        var dispositivo=dispositivos.registrar(proximo.aluno.getFirebaseUid(),new NotificacaoDTO.Dispositivo(UUID.randomUUID().toString(),"token-local-"+UUID.randomUUID(),true));
        var amostra=new PosicaoRequest("longe",proximo.latitude+0.003,proximo.longitude,clock.instant(),5.0,null);
        gpsViagem.enviar(id,c.dono().getFirebaseUid(),amostra);long quantidade=outbox.count();gpsViagem.enviar(id,c.dono().getFirebaseUid(),amostra);assertEquals(quantidade,outbox.count());
        assertEquals(Map.of(proximo.id,"VAN_APROXIMANDO"),contextoProximidade.alertas(op.id));distribuir();
        assertTrue(notificacoes.listar(proximo.aluno.getFirebaseUid(),0,50).stream().anyMatch(n->n.tipo().equals("VAN_APROXIMANDO")));
        assertEquals(1,notificacoes.listar(seguinte.aluno.getFirebaseUid(),0,50).stream().filter(n->n.tipo().equals("VAN_APROXIMANDO")).count());
        ((Relogio)clock).agora=clock.instant().plusSeconds(5);gpsViagem.enviar(id,c.dono().getFirebaseUid(),new PosicaoRequest("perto",proximo.latitude+0.001,proximo.longitude,clock.instant(),5.0,null));distribuir();
        assertEquals(1,notificacoes.listar(proximo.aluno.getFirebaseUid(),0,50).stream().filter(n->ContextoProximidadeService.TIPOS.contains(n.tipo())).count());
        ((Relogio)clock).agora=clock.instant().plusSeconds(5);gpsViagem.enviar(id,c.dono().getFirebaseUid(),new PosicaoRequest("chegou",proximo.latitude,proximo.longitude,clock.instant(),5.0,null));
        assertEquals(EstadoOperacional.AGUARDANDO,registros.findById(proximo.id).orElseThrow().estado);
        ((Relogio)clock).agora=clock.instant().plusSeconds(31);assertTrue(contextoProximidade.alertas(op.id).isEmpty());distribuir();
        assertEquals(1,notificacoes.listar(proximo.aluno.getFirebaseUid(),0,50).stream().filter(n->ContextoProximidadeService.TIPOS.contains(n.tipo())).count());
        assertNull(pushes.reservar());assertTrue(entregaRepo.findAll().stream().filter(x->x.dispositivo.id.equals(dispositivo.id())).anyMatch(x->x.estado.equals("CANCELADA")));
        assertEquals(422,assertThrows(ResponseStatusException.class,()->gpsViagem.enviar(id,c.dono().getFirebaseUid(),new PosicaoRequest("imprecisa",proximo.latitude,proximo.longitude,clock.instant(),100.0,null))).getStatusCode().value());
        assertTrue(contextoProximidade.alertas(op.id).isEmpty());
        service.alterarMinha(id,proximo.aluno.getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,0));
        ((Relogio)clock).agora=clock.instant().plusSeconds(5);
        long antesDaRecuperacao=outbox.count();
        assertEquals(422,assertThrows(ResponseStatusException.class,()->gpsViagem.enviar(id,c.dono().getFirebaseUid(),new PosicaoRequest("candidata",seguinte.latitude,seguinte.longitude,clock.instant(),5.0,null))).getStatusCode().value());
        assertEquals(antesDaRecuperacao,outbox.count());
        assertTrue(contextoProximidade.alertas(op.id).isEmpty());
        ((Relogio)clock).agora=clock.instant().plusSeconds(5);
        gpsViagem.enviar(id,c.dono().getFirebaseUid(),new PosicaoRequest("seguinte",seguinte.latitude,seguinte.longitude,clock.instant(),5.0,null));
        assertEquals(Map.of(seguinte.id,"VAN_CHEGOU"),contextoProximidade.alertas(op.id));
        assertEquals(EstadoOperacional.EMBARCADO,registros.findById(proximo.id).orElseThrow().estado);
        dispositivos.revogar(proximo.aluno.getFirebaseUid(),dispositivo.instalacaoId());
    }
    @Test void coletaPrivadaUsaParadaEfetivaNoSnapshotOperacional(){
        var c=cenario();var p=presencas.findByUsuarioIdAndTurmaIdAndData(c.aluno().getId(),c.turma().getId(),LocalDate.now(clock)).orElseThrow();p.setStatus("NAO_VOU");presencas.save(p);
        var cfg=coletas.configurar(c.turma().getId(),"IDA",c.dono().getFirebaseUid(),new ColetaPrivadaRequest(ModoColetaPrivada.PARADAS_DEFINIDAS,0L,List.of(new ColetaPrivadaRequest.Parada(null,"Praça escolhida",-8.15,-35.15,null,true))));
        coletas.escolher(c.turma().getId(),"IDA",c.aluno().getFirebaseUid(),null,cfg.paradas().get(0).id(),cfg.versao());p.setStatus("IDA");presencas.save(p);
        Long id=iniciar(c,"IDA");var r=service.minha(id,c.aluno().getFirebaseUid());assertEquals(cfg.paradas().get(0).id(),r.paradaId());assertEquals(-8.15,registros.findById(r.id()).orElseThrow().latitude);
        gpsViagem.enviar(id,c.dono().getFirebaseUid(),new PosicaoRequest("escolhida",-8.15,-35.15,clock.instant(),5.0,null));distribuir();
        assertTrue(notificacoes.listar(c.aluno().getFirebaseUid(),0,20).stream().anyMatch(n->n.tipo().equals("VAN_APROXIMANDO")));
    }
    @Test void falhaDeSnapshotDesfazInicioInteiroSemOperacaoParcial(){
        var c=cenario();var t=c.turma();t.setOrigemLatitude(null);t.setOrigemLongitude(null);turmas.save(t);long antes=operacoes.count();
        assertThrows(IllegalArgumentException.class,()->viagens.iniciarRota(t.getId(),"IDA"));
        assertTrue(viagemRepo.findFirstByTurmaIdAndStatus(t.getId(),"EM_ANDAMENTO").isEmpty());assertEquals(antes,operacoes.count());
    }
    @Test void consultaDeProximidadeNaoCarregaPerfilOuMatriculaPorPassageiro(){
        var c=cenario();Long viagem=iniciar(c,"IDA");var op=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,viagem).orElseThrow();var base=registros.findByOperacaoIdOrderByOrdemAscIdAsc(op.id).getFirst();
        // Fixture de volume: registros esperados já persistidos, sem invocar replanejamento da API.
        for(int n=0;n<8;n++){var a=usuario("PASSAGEIRO");var v=new AlunoTurma();v.setAluno(a);v.setTurma(c.turma());v.setStatus("APROVADO");vinculos.save(v);var r=new RegistroOperacional();r.operacao=op;r.aluno=a;r.nome=a.getNome();r.ordem=base.ordem;r.latitude=base.latitude;r.longitude=base.longitude;registros.saveAndFlush(r);}
        gpsViagem.enviar(viagem,c.dono().getFirebaseUid(),new PosicaoRequest("volume",base.latitude,base.longitude,clock.instant(),5.0,null));
        var estatisticas=entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();estatisticas.setStatisticsEnabled(true);estatisticas.clear();
        try{assertEquals(9,contextoProximidade.alertas(op.id).size());assertTrue(estatisticas.getPrepareStatementCount()<=6,"Consultas devem ser limitadas, não uma por passageiro: "+estatisticas.getPrepareStatementCount());}
        finally{estatisticas.setStatisticsEnabled(false);}
    }

    private record CenarioGpsExcursao(Long excursao,Long execucao,String dono,String token) {}
    private CenarioGpsExcursao gpsExcursaoAtiva(){
        String dono=usuario("MOTORISTA").getFirebaseUid();
        var e=excursoes.criar(dono,new ExcursaoRequest("GPS","Destino",-8.3,-35.3,"Origem",-8.0,-35.0,
                clock.instant().plusSeconds(86400),null,12,null));
        e=excursoes.publicar(e.id(),dono,e.versao());
        var convite=convites.emitir(e.id(),dono,clock.instant().plusSeconds(3600));
        String token=inscricoes.emitirCredencial(convite.token()).token();
        var i=inscricoes.solicitar(convite.token(),token,new InscricaoExcursaoRequest("GPS",
                UUID.randomUUID()+"@test.invalid",null,"Pin",-8.1,-35.1,true,true));
        inscricoes.confirmar(e.id(),i.id(),dono);
        var x=execucoes.iniciar(e.id(),dono,"IDA",false);
        return new CenarioGpsExcursao(e.id(),x.id(),dono,token);
    }
    private void avancarGpsExcursao(long segundos){((Relogio)clock).agora=clock.instant().plusSeconds(segundos);}
    private PosicaoRequest fixExcursao(String id,double latitude,double precisao,Double velocidade){
        return new PosicaoRequest(id,latitude,-35.1,clock.instant(),precisao,velocidade);
    }
    private void rejeitarGpsExcursao(int codigo,CenarioGpsExcursao c,PosicaoRequest d){
        assertEquals(codigo,assertThrows(ResponseStatusException.class,
                ()->gpsExcursao.enviar(c.execucao(),c.dono(),d)).getStatusCode().value());
    }
    private void eventosGpsExcursao(CenarioGpsExcursao c,int quantidade){
        org.mockito.Mockito.verify(streams,org.mockito.Mockito.times(quantidade))
                .gpsConfirmado(new EventosDeViagem.Gps(TipoOperacao.EXCURSAO,c.execucao()));
    }

    @Test void gpsExcursaoValidaFisicaTempoFrequenciaEConservaUltimaAmostra(){
        var c=gpsExcursaoAtiva();
        rejeitarGpsExcursao(422,c,fixExcursao("imprecisa",-8.1,65.01,null));
        rejeitarGpsExcursao(422,c,fixExcursao("rapida",-8.1,5,50.01));
        assertTrue(posicoesExcursao.findById(c.execucao()).isEmpty());
        eventosGpsExcursao(c,0);
        assertThrows(IllegalArgumentException.class,()->gpsExcursao.enviar(c.execucao(),c.dono(),
                fixExcursao("coordenada",91,5,null)));
        assertThrows(IllegalArgumentException.class,()->gpsExcursao.enviar(c.execucao(),c.dono(),
                new PosicaoRequest("antiga",-8.1,-35.1,clock.instant().minusSeconds(31),5.0,null)));
        assertThrows(IllegalArgumentException.class,()->gpsExcursao.enviar(c.execucao(),c.dono(),
                new PosicaoRequest("futura",-8.1,-35.1,clock.instant().plusSeconds(6),5.0,null)));
        var a=fixExcursao("a",-8.1,5,0.0);
        var original=gpsExcursao.enviar(c.execucao(),c.dono(),a);
        assertEquals(original.recebidoEm(),gpsExcursao.enviar(c.execucao(),c.dono(),a).recebidoEm());
        eventosGpsExcursao(c,1);
        avancarGpsExcursao(5);
        var b=fixExcursao("b",-8.099,65,22.0);
        var aceita=gpsExcursao.enviar(c.execucao(),c.dono(),b);
        avancarGpsExcursao(1);
        rejeitarGpsExcursao(409,c,new PosicaoRequest("fora-ordem",-8.099,-35.1,
                b.observadoEm().minusSeconds(1),5.0,null));
        rejeitarGpsExcursao(429,c,fixExcursao("frequente",-8.099,5,null));
        rejeitarGpsExcursao(409,c,new PosicaoRequest("b",-8.0,-35.1,b.observadoEm(),65.0,22.0));
        avancarGpsExcursao(4);
        rejeitarGpsExcursao(422,c,fixExcursao("salto",-8.0,5,0.0));
        avancarGpsExcursao(5);
        rejeitarGpsExcursao(422,c,fixExcursao("salto2",-8.0001,5,null));
        var salvo=posicoesExcursao.findById(c.execucao()).orElseThrow();
        assertEquals("b",salvo.getAmostraId());assertEquals(aceita.recebidoEm(),salvo.getRecebidoEm());
        assertEquals(-8.099,gpsExcursao.consultarParticipante(c.execucao(),c.token()).latitude());
        eventosGpsExcursao(c,2);
    }

    @Test void gpsExcursaoRetomaLacunaComDuasAmostrasSemReplayOuPublicacaoPrematura(){
        var c=gpsExcursaoAtiva();
        var a=fixExcursao("a",-8.1,5,null);var aceita=gpsExcursao.enviar(c.execucao(),c.dono(),a);
        avancarGpsExcursao(31);
        assertEquals("DESATUALIZADA",gpsExcursao.enviar(c.execucao(),c.dono(),a).estado());
        var primeiro=fixExcursao("candidato",-8.0,5,null);
        rejeitarGpsExcursao(422,c,primeiro);
        avancarGpsExcursao(1);
        rejeitarGpsExcursao(429,c,fixExcursao("cedo",-8.0,5,null));
        avancarGpsExcursao(4);
        rejeitarGpsExcursao(422,c,primeiro);
        rejeitarGpsExcursao(409,c,new PosicaoRequest("candidato",-8.01,-35.1,primeiro.observadoEm(),5.0,null));
        rejeitarGpsExcursao(422,c,fixExcursao("degradada",-8.0,36,null));
        var consulta=gpsExcursao.consultarParticipante(c.execucao(),c.token());
        assertEquals("DESATUALIZADA",consulta.estado());assertNull(consulta.latitude());assertNull(consulta.longitude());
        assertEquals(aceita.recebidoEm(),consulta.recebidoEm());
        assertEquals("a",posicoesExcursao.findById(c.execucao()).orElseThrow().getAmostraId());eventosGpsExcursao(c,1);
        avancarGpsExcursao(5);
        rejeitarGpsExcursao(422,c,fixExcursao("nova-ancora",-8.0,5,null));
        avancarGpsExcursao(5);
        gpsExcursao.enviar(c.execucao(),c.dono(),fixExcursao("confirmada",-8.0001,5,null));
        assertEquals("confirmada",posicoesExcursao.findById(c.execucao()).orElseThrow().getAmostraId());
        assertEquals(-8.0001,gpsExcursao.consultarParticipante(c.execucao(),c.token()).latitude());eventosGpsExcursao(c,2);
    }

    @Test void gpsExcursaoIsolaCandidatosAutorizacaoEViagemPrivada(){
        var a=gpsExcursaoAtiva();var b=gpsExcursaoAtiva();var privada=cenario();
        long viagem=iniciar(privada,"IDA");String motorista=privada.dono().getFirebaseUid();
        var inicial=fixExcursao("a",-8.1,5,null);
        gpsExcursao.enviar(a.execucao(),a.dono(),inicial);gpsExcursao.enviar(b.execucao(),b.dono(),inicial);
        gpsViagem.enviar(viagem,motorista,inicial);
        avancarGpsExcursao(31);
        var candidato=fixExcursao("candidato",-8.0,5,null);
        assertThrows(AccessDeniedException.class,()->gpsExcursao.enviar(a.execucao(),b.dono(),candidato));
        assertThrows(AccessDeniedException.class,()->gpsExcursao.enviar(a.execucao(),privada.aluno().getFirebaseUid(),candidato));
        assertThrows(AccessDeniedException.class,()->gpsExcursao.consultar(a.execucao(),b.dono()));
        assertEquals(404,assertThrows(ResponseStatusException.class,()->gpsExcursao.consultarParticipante(a.execucao(),b.token())).getStatusCode().value());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->gpsExcursao.enviar(Long.MAX_VALUE,a.dono(),candidato)).getStatusCode().value());
        rejeitarGpsExcursao(422,a,candidato);
        avancarGpsExcursao(5);
        var confirmacao=fixExcursao("confirmacao",-8.0001,5,null);
        rejeitarGpsExcursao(422,b,confirmacao);
        assertEquals(422,assertThrows(ResponseStatusException.class,()->gpsViagem.enviar(viagem,motorista,confirmacao)).getStatusCode().value());
        gpsExcursao.enviar(a.execucao(),a.dono(),confirmacao);
        assertNull(gpsExcursao.consultar(b.execucao(),b.dono()).latitude());
        assertNull(gpsViagem.consultar(viagem,motorista).latitude());
        assertEquals("a",posicoesExcursao.findById(b.execucao()).orElseThrow().getAmostraId());
        eventosGpsExcursao(a,2);eventosGpsExcursao(b,1);
        avancarGpsExcursao(5);
        var outra=fixExcursao("outra",-8.0002,5,null);
        gpsExcursao.enviar(b.execucao(),b.dono(),outra);gpsViagem.enviar(viagem,motorista,outra);
        assertEquals(-8.0001,gpsExcursao.consultar(a.execucao(),a.dono()).latitude());
        assertEquals(-8.0002,gpsExcursao.consultar(b.execucao(),b.dono()).latitude());
        assertEquals(-8.0002,gpsViagem.consultar(viagem,motorista).latitude());
    }

    @Test void gpsExcursaoPublicacoesConcorrentesESaidaNaoRessuscitamPosicao() throws Exception {
        var c=gpsExcursaoAtiva();var pool=Executors.newFixedThreadPool(2);
        try{
            var inicio=new CountDownLatch(1);
            Callable<Integer> publicar=()->{inicio.await();try{
                gpsExcursao.enviar(c.execucao(),c.dono(),fixExcursao(UUID.randomUUID().toString(),-8.1,5,null));return 200;
            }catch(ResponseStatusException e){return e.getStatusCode().value();}};
            var a=pool.submit(publicar);var b=pool.submit(publicar);inicio.countDown();
            var codigos=List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
            assertEquals(1,codigos.stream().filter(i->i==200).count());assertTrue(codigos.contains(409));
            eventosGpsExcursao(c,1);
            var r=service.painel(TipoOperacao.EXCURSAO,c.execucao(),c.dono()).registros().getFirst();
            service.alterarDono(TipoOperacao.EXCURSAO,c.execucao(),r.id(),c.dono(),estado(EstadoOperacional.NAO_EMBARCOU,r.versao()));
            avancarGpsExcursao(5);
            var fim=new CountDownLatch(1);
            var envio=pool.submit(()->{fim.await();try{
                gpsExcursao.enviar(c.execucao(),c.dono(),fixExcursao("final",-8.0999,5,null));return 200;
            }catch(ResponseStatusException e){return e.getStatusCode().value();}});
            var encerramento=pool.submit(()->{fim.await();return execucoes.finalizar(c.excursao(),c.execucao(),c.dono());});
            fim.countDown();
            int resultado=envio.get(20,TimeUnit.SECONDS);assertTrue(resultado==200||resultado==409);
            encerramento.get(20,TimeUnit.SECONDS);
            var dto=gpsExcursao.consultarParticipante(c.execucao(),c.token());
            assertEquals("FINALIZADA",dto.estado());assertNull(dto.latitude());assertNull(dto.longitude());
            assertNull(posicoesExcursao.findById(c.execucao()).orElseThrow().getLatitude());
            rejeitarGpsExcursao(409,c,fixExcursao("apos-fim",-8.1,5,null));
            eventosGpsExcursao(c,resultado==200?2:1);
        }finally{pool.shutdownNow();}
    }
}
