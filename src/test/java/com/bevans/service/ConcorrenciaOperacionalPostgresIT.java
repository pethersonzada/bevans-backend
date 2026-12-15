package com.bevans.service;

import com.bevans.dto.*;
import com.bevans.exception.*;
import com.bevans.model.*;
import com.bevans.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

/**
 * PR-10: PostgreSQL real, schema migrado exclusivo (Hibernate validate).
 * Cada repetição cria dados novos e limpa o schema sem reiniciar sequências.
 * A segunda transação precisa aparecer em pg_blocking_pids antes de liberar
 * a primeira: duas threads iniciadas sem contenção não provam concorrência.
 */
@SpringBootTest(properties={"spring.config.import=","app.firebase.enabled=false",
    "spring.sql.init.mode=never","APP_ALTERACAO_VIAGEM_ATIVA_ENABLED=true",
    "app.notifications.worker.enabled=false","app.contas.exclusao-worker.enabled=false"})
@Import({OperacaoIntegrationTest.Tempo.class,ConcorrenciaOperacionalPostgresIT.ObservadorConfig.class})
class ConcorrenciaOperacionalPostgresIT {
    @DynamicPropertySource static void postgres(DynamicPropertyRegistry r)throws Exception{OperacaoPostgresIT.postgres(r);}
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager em;
    @Autowired Clock clock;
    @Autowired UsuarioRepository usuarios;
    @Autowired TurmaRepository turmas;
    @Autowired AlunoTurmaRepository vinculos;
    @Autowired EnderecoRepository enderecos;
    @Autowired PresencaRepository presencas;
    @Autowired ViagemRepository viagemRepo;
    @Autowired OperacaoViagemRepository operacoes;
    @Autowired PosicaoViagemRepository posicoes;
    @Autowired PosicaoExecucaoExcursaoRepository posicoesExcursao;
    @Autowired InscricaoExcursaoRepository inscricaoRepo;
    @Autowired EmbarqueRepository pedidos;
    @Autowired TurmaService turmaService;
    @Autowired RotaPublicaService publicas;
    @Autowired EmbarqueService embarques;
    @Autowired ViagemService viagens;
    @Autowired OperacaoService operacao;
    @Autowired ExcursaoService excursoes;
    @Autowired ConviteExcursaoService convites;
    @Autowired InscricaoExcursaoService inscricoes;
    @Autowired ExecucaoExcursaoService execucoes;
    @Autowired PosicaoViagemService gps;
    @Autowired PosicaoExcursaoService gpsExcursao;
    @Autowired PosicaoStreamService streams;
    @Autowired Observador observador;

    @TestConfiguration static class ObservadorConfig{
        @Bean Observador observador(){return new Observador();}
    }
    static class Observador{
        final Queue<Object> confirmados=new ConcurrentLinkedQueue<>();
        @TransactionalEventListener public void gps(EventosDeViagem.Gps e){confirmados.add(e);}
        @TransactionalEventListener public void viagem(EventosDeViagem.Viagem e){confirmados.add(e);}
        long vezes(Object e){return confirmados.stream().filter(e::equals).count();}
    }
    @BeforeEach void preparar(){
        var relogio=(OperacaoIntegrationTest.Relogio)clock;
        relogio.agora=relogio.inicial;
        observador.confirmados.clear();
        int expectedMajor=Integer.parseInt(System.getenv().getOrDefault("BEVANS_TEST_POSTGRES_MAJOR","16"));
        assertTrue(expectedMajor==14 || expectedMajor==16,"Versao PostgreSQL de teste nao suportada");
        assertEquals(expectedMajor,jdbc.queryForObject("select current_setting('server_version_num')::int / 10000",Integer.class),"Versao real do PostgreSQL deve corresponder ao perfil de CI");
        assertTrue(jdbc.queryForObject("select current_schema()",String.class).startsWith("operacao_"));
    }
    @AfterEach void limpar(){
        ((OperacaoIntegrationTest.Relogio)clock).agora=clock.instant().plusSeconds(301);
        streams.expirar();
        assertEquals(0,streams.quantidade());
        var tabelas=jdbc.queryForList("select format('%I.%I',schemaname,tablename) from pg_tables where schemaname=current_schema()",String.class);
        assertFalse(tabelas.isEmpty());
        jdbc.execute("truncate "+String.join(",",tabelas)+" continue identity");
        observador.confirmados.clear();
    }
    record Resultado<T>(T valor,Throwable erro){}
    record Dupla<A,B>(Resultado<A> primeira,Resultado<B> segunda){}
    static <T> T sucesso(Resultado<T> r){assertNull(r.erro(),()->"Falha inesperada: "+r.erro());return r.valor();}
    static <T> Throwable falha(Resultado<T> r,Class<? extends Throwable> tipo){return assertInstanceOf(tipo,r.erro());}
    static void http(Resultado<?> r,int status){assertEquals(status,((ResponseStatusException)falha(r,ResponseStatusException.class)).getStatusCode().value());}
    static void esperar(CountDownLatch l){
        try{assertTrue(l.await(15,TimeUnit.SECONDS),"Barreira expirou");}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
    }
    TransactionTemplate template(){var t=new TransactionTemplate(transactions);t.setTimeout(30);return t;}
    int pid(){return jdbc.queryForObject("select pg_backend_pid()",Integer.class);}
    static <T> Resultado<T> capturar(Supplier<T> acao){
        try{return new Resultado<>(acao.get(),null);}catch(RuntimeException e){return new Resultado<>(null,e);}
    }
    void aguardarBloqueio(int bloqueado,int bloqueador,Future<?> segundo){
        assertNotEquals(bloqueado,bloqueador,"Transações precisam de conexões independentes");
        long limite=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        do{
            if(Boolean.TRUE.equals(jdbc.queryForObject("select ? = any(pg_blocking_pids(?))",Boolean.class,bloqueador,bloqueado)))return;
            assertFalse(segundo.isDone(),"A segunda operação terminou sem esperar o lock esperado");
            // Polling do estado real do lock, não espera arbitrária para presumir sobreposição.
            java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
        }while(System.nanoTime()<limite);
        fail("PostgreSQL não confirmou contenção entre as transações");
    }
    <A,B> Dupla<A,B> concorrer(Supplier<A> primeira,Supplier<B> segunda)throws Exception{return concorrer(primeira,segunda,true);}
    <A,B> Dupla<A,B> concorrer(Supplier<A> primeira,Supplier<B> segunda,boolean esperaLock)throws Exception{
        var escrita=new CountDownLatch(1);var liberar=new CountDownLatch(1);
        var pidA=new CompletableFuture<Integer>();var pidB=new CompletableFuture<Integer>();
        var pool=Executors.newFixedThreadPool(2);
        Future<Resultado<A>> a=null;Future<Resultado<B>> b=null;
        try{
            a=pool.submit(()->capturar(()->template().execute(s->{
                jdbc.execute("set local lock_timeout='15s'");
                pidA.complete(pid());
                A valor=primeira.get();em.flush();escrita.countDown();esperar(liberar);
                return valor;
            })));
            esperar(escrita);
            b=pool.submit(()->capturar(()->template().execute(s->{
                jdbc.execute("set local lock_timeout='15s'");
                pidB.complete(pid());return segunda.get();
            })));
            int pa=pidA.get(5,TimeUnit.SECONDS),pb=pidB.get(5,TimeUnit.SECONDS);
            assertNotEquals(pa,pb);
            if(esperaLock)aguardarBloqueio(pb,pa,b);
            else b.get(10,TimeUnit.SECONDS); // negativa de autorização pode terminar sem lock, com A ainda aberta
            liberar.countDown();
            return new Dupla<>(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
        }finally{
            liberar.countDown();
            if(a!=null&&!a.isDone())a.cancel(true);
            if(b!=null&&!b.isDone())b.cancel(true);
            pool.shutdownNow();assertTrue(pool.awaitTermination(20,TimeUnit.SECONDS));
        }
    }
    record Cenario(Turma turma,Usuario dono,Usuario aluno){}
    Usuario usuario(String tipo){
        String k=UUID.randomUUID().toString();var u=new Usuario();
        u.setNome(k);u.setTelefone(k);u.setEmail(k+"@test.invalid");u.setFirebaseUid(k);u.setTipo(tipo);return usuarios.saveAndFlush(u);
    }
    Cenario cenario(int capacidade){
        var d=usuario("MOTORISTA");var a=usuario("PASSAGEIRO");var t=new Turma();
        t.setNome("Operação");t.setMotorista(d);t.setCapacidade(capacidade);
        t.setOrigemNome("Garagem");t.setOrigemLatitude(-8.0);t.setOrigemLongitude(-35.0);
        t.setDestinoNome("Campus");t.setDestinoLatitude(-8.3);t.setDestinoLongitude(-35.3);t=turmas.saveAndFlush(t);
        var v=new AlunoTurma();v.setTurma(t);v.setAluno(a);v.setStatus("APROVADO");vinculos.saveAndFlush(v);
        var ida=new Endereco();ida.setUsuario(a);ida.setLatitude(-8.1);ida.setLongitude(-35.1);ida=enderecos.saveAndFlush(ida);
        var volta=new Endereco();volta.setUsuario(a);volta.setLatitude(-8.2);volta.setLongitude(-35.2);volta=enderecos.saveAndFlush(volta);
        var p=new Presenca();p.setTurma(t);p.setUsuario(a);p.setData(LocalDate.now(clock));p.setStatus("AMBOS");
        p.setEnderecoIda(ida);p.setEnderecoVolta(volta);presencas.saveAndFlush(p);return new Cenario(t,d,a);
    }
    Long rota(Cenario c){
        var r=publicas.criar(c.dono().getId(),new RotaPublicaRequest(c.turma().getId(),"Rota","Recife",CategoriaRota.OUTROS,
            ModoRota.FLEXIVEL,"Origem",-8.0,-35.0,"Destino",-8.3,-35.3,null,null,null,
            EnumSet.allOf(DayOfWeek.class),LocalTime.of(18,0),LocalTime.of(23,0)));
        publicas.publicar(r.id(),c.dono().getId(),true);return r.id();
    }
    EmbarqueRequest pedido(){return new EmbarqueRequest(LocalDate.now(clock).plusDays(1),"IDA",null,"Pin",-8.12,-35.12,true,null);}
    Long iniciar(Cenario c,String sentido){
        viagens.iniciarRota(c.turma().getId(),sentido);
        return viagemRepo.findFirstByTurmaIdAndStatus(c.turma().getId(),"EM_ANDAMENTO").orElseThrow().getId();
    }
    OperacaoDTO.Alteracao estado(EstadoOperacional e,long v){return new OperacaoDTO.Alteracao(e,false,v,null);}
    OperacaoDTO.Registro meu(Cenario c,long id){return operacao.minha(id,c.aluno().getFirebaseUid());}
    long eventos(Cenario c,long id){return operacao.historicoMeu(id,c.aluno().getFirebaseUid()).size();}
    long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    long outbox(String chave){return count("select count(*) from outbox_notificacao where chave=?",chave);}
    String uid(Cenario c){return c.dono().getFirebaseUid();}
    PosicaoRequest fix(String id,Instant instante,double lat){return new PosicaoRequest(id,lat,-35.1,instante,5.0,0.0);}
    void avancar(long s){((OperacaoIntegrationTest.Relogio)clock).agora=clock.instant().plusSeconds(s);}
    record Exc(long id,String dono,String convite){}
    Exc excursao(int capacidade){
        String dono=usuario("MOTORISTA").getFirebaseUid();
        var e=excursoes.criar(dono,new ExcursaoRequest("Operação","Destino",-8.3,-35.3,"Origem",-8.0,-35.0,
            clock.instant().plusSeconds(86400),null,capacidade,null));
        e=excursoes.publicar(e.id(),dono,e.versao());
        return new Exc(e.id(),dono,convites.emitir(e.id(),dono,clock.instant().plusSeconds(3600)).token());
    }
    String token(Exc e){return inscricoes.emitirCredencial(e.convite()).token();}
    InscricaoExcursaoRequest inscricao(String nome){return new InscricaoExcursaoRequest(nome,nome+"@test.invalid",null,"Pin",-8.1,-35.1,true,true);}

    @RepeatedTest(10) void C01_ultimaVaga()throws Exception{
        var c=cenario(2);long rota=rota(c);var a=usuario("PASSAGEIRO");var b=usuario("PASSAGEIRO");
        var pa=embarques.solicitar(rota,a.getId(),pedido());var pb=embarques.solicitar(rota,b.getId(),pedido());
        var r=concorrer(()->embarques.analisar(pa.id(),c.dono().getId(),StatusEmbarque.APROVADO),
            ()->embarques.analisar(pb.id(),c.dono().getId(),StatusEmbarque.APROVADO));
        assertEquals(StatusEmbarque.APROVADO,sucesso(r.primeira()).status());falha(r.segunda(),CapacidadeException.class);
        assertEquals(2,vinculos.countByTurmaIdAndStatus(c.turma().getId(),"APROVADO"));
        assertEquals(StatusEmbarque.PENDENTE,pedidos.findById(pb.id()).orElseThrow().getStatus());
        assertTrue(vinculos.findByTurmaIdAndAlunoId(c.turma().getId(),b.getId()).isEmpty(),"Rollback do vínculo criado pelo perdedor");
        assertEquals(1,outbox("PEDIDO:"+pa.id()+":APROVADO"));assertEquals(0,outbox("PEDIDO:"+pb.id()+":APROVADO"));
    }
    @RepeatedTest(10) void C02_aprovacaoDuplicada()throws Exception{
        var c=cenario(2);long rota=rota(c);var a=usuario("PASSAGEIRO");var p=embarques.solicitar(rota,a.getId(),pedido());
        var r=concorrer(()->embarques.analisar(p.id(),c.dono().getId(),StatusEmbarque.APROVADO),
            ()->embarques.analisar(p.id(),c.dono().getId(),StatusEmbarque.APROVADO));
        assertEquals(sucesso(r.primeira()).id(),sucesso(r.segunda()).id());
        assertEquals(2,vinculos.countByTurmaIdAndStatus(c.turma().getId(),"APROVADO"));
        assertEquals(1,count("select count(*) from aluno_turma where turma_id=? and aluno_id=?",c.turma().getId(),a.getId()));
        assertEquals(1,outbox("PEDIDO:"+p.id()+":APROVADO"));
        assertEquals(1,count("select count(*) from outbox_notificacao where chave like ?", "VAGA:"+vinculos.findByTurmaIdAndAlunoId(c.turma().getId(),a.getId()).orElseThrow().getId()+":%"));
    }
    @RepeatedTest(10) void C03_confirmacaoMotoristaPassageiro()throws Exception{
        var c=cenario(2);long id=iniciar(c,"IDA");var p=meu(c,id);var d=estado(EstadoOperacional.EMBARCADO,p.versao());
        var r=concorrer(()->operacao.alterarMinha(id,c.aluno().getFirebaseUid(),d),
            ()->operacao.alterarDono(TipoOperacao.VIAGEM,id,p.id(),uid(c),d));
        assertEquals(sucesso(r.primeira()).autor(),sucesso(r.segunda()).autor());
        assertEquals(EstadoOperacional.EMBARCADO,meu(c,id).estado());assertEquals(p.versao()+1,meu(c,id).versao());
        assertEquals(1,eventos(c,id));assertEquals(1,outbox("REGISTRO:"+p.id()+":"+meu(c,id).versao()));
    }
    @RepeatedTest(10) void C04_encerramentoGps()throws Exception{
        var c=cenario(2);long id=iniciar(c,"IDA");
        var a=fix("inicial",clock.instant(),-8.1);gps.enviar(id,uid(c),a);
        streams.abrir(id,c.aluno().getFirebaseUid(),clock.instant().plusSeconds(120));
        avancar(5);var b=fix("atrasada",clock.instant(),-8.09999);
        var r=concorrer(()->{operacao.concluirIdaColetiva(id,uid(c));return true;},()->gps.enviar(id,uid(c),b));
        assertTrue(sucesso(r.primeira()));http(r.segunda(),409);
        assertEquals("FINALIZADA",viagemRepo.findById(id).orElseThrow().getStatus());
        assertNull(posicoes.findById(id).orElseThrow().getLatitude());
        assertEquals("FINALIZADA",gps.radar(id,c.aluno().getFirebaseUid()).estado());
        assertEquals(1,observador.vezes(new EventosDeViagem.Gps(TipoOperacao.VIAGEM,id)));
        assertEquals(1,observador.vezes(new EventosDeViagem.Viagem("FINALIZADA",id)));
        long limite=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(streams.quantidade()!=0&&System.nanoTime()<limite)java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
        assertEquals(0,streams.quantidade());
        assertEquals(EstadoOperacional.NAO_EMBARCOU,meu(c,id).estado());
    }
    @RepeatedTest(10) void C05_versaoDesatualizada()throws Exception{
        var c=cenario(2);long id=iniciar(c,"IDA");var p=meu(c,id);
        var r=concorrer(()->operacao.alterarMinha(id,c.aluno().getFirebaseUid(),estado(EstadoOperacional.EMBARCADO,p.versao())),
            ()->operacao.alterarDono(TipoOperacao.VIAGEM,id,p.id(),uid(c),estado(EstadoOperacional.NAO_EMBARCOU,p.versao())));
        sucesso(r.primeira());http(r.segunda(),409);
        assertEquals(EstadoOperacional.EMBARCADO,meu(c,id).estado());assertEquals(1,eventos(c,id));
    }
    @RepeatedTest(10) void C05_releituraOperacaoAposLock()throws Exception{
        var c=cenario(2);long id=iniciar(c,"IDA");var p=meu(c,id);
        var resolvido=operacao.alterarDono(TipoOperacao.VIAGEM,id,p.id(),uid(c),estado(EstadoOperacional.NAO_EMBARCOU,p.versao()));
        var snap=operacao.snapshotViagem(id,uid(c));var ponto=snap.roteiro().get(1);
        String chave="1:"+ponto.tipo()+":"+(ponto.paradaId()==null?"":ponto.paradaId());
        var r=concorrer(()->operacao.concluirParada(id,uid(c),new OperacaoDTO.ConclusaoParadaRequest(0L,chave,true)),()->{
            // Simula a leitura anterior à espera (inclusive coleção já inicializada).
            var antiga=operacoes.findByTipoAndReferenciaId(TipoOperacao.VIAGEM,id).orElseThrow();
            assertTrue(antiga.getConclusoesParadas().isEmpty());
            return operacao.alterarDono(TipoOperacao.VIAGEM,id,p.id(),uid(c),
                new OperacaoDTO.Alteracao(EstadoOperacional.AGUARDANDO,true,resolvido.versao(),"Correção"));
        });
        assertEquals(List.of(chave),sucesso(r.primeira()).paradasConcluidas());
        assertEquals(EstadoOperacional.AGUARDANDO,sucesso(r.segunda()).estado());
        assertTrue(operacao.snapshotViagem(id,uid(c)).paradasConcluidas().isEmpty());
        assertEquals(2,eventos(c,id));
    }
    @RepeatedTest(10) void C06_exclusaoInicioEDependencias()throws Exception{
        var c=cenario(2);long turma=c.turma().getId();
        var r=concorrer(()->iniciar(c,"IDA"),()->{turmaService.deletarTurma(turma);return true;});
        long id=sucesso(r.primeira());falha(r.segunda(),TurmaComRotaAtivaException.class);
        assertTrue(viagemRepo.existsByTurmaIdAndStatus(turma,"EM_ANDAMENTO"));
        operacao.concluirIdaColetiva(id,uid(c));turmaService.deletarTurma(turma);
        assertEquals(id,turmaService.historicoConcluido(turma,uid(c),null).getFirst().getViagemId());
        var outra=cenario(2);long t=outra.turma().getId();long rota=rota(outra);
        var a=usuario("PASSAGEIRO");var pedido=embarques.solicitar(rota,a.getId(),pedido());
        var inv=concorrer(()->{turmaService.deletarTurma(t);return true;},
            ()->{viagens.iniciarComPlano(t,"IDA","PRIVADA",null,null);return true;});
        assertTrue(sucesso(inv.primeira()));falha(inv.segunda(),RecursoNaoEncontradoException.class);
        assertTrue(turmas.findById(t).isEmpty());assertEquals(0,count("select count(*) from viagem where turma_id=?",t));
        // A turma excluída é filtrada pelo ORM; o tombstone e os dependentes
        // são verificados diretamente na linha persistida, sem reabrir a associação.
        assertEquals("CANCELADO",jdbc.queryForObject("select status from solicitacoes_embarque where id=?",String.class,pedido.id()));
        assertEquals(404,assertThrows(ResponseStatusException.class,()->embarques.analisar(pedido.id(),outra.dono().getId(),StatusEmbarque.APROVADO)).getStatusCode().value());
    }
    @RepeatedTest(10) void C07_inscricoesExcursao()throws Exception{
        var e=excursao(1);var ta=token(e);var tb=token(e);
        var r=concorrer(()->inscricoes.solicitar(e.convite(),ta,inscricao("A")),
            ()->inscricoes.solicitar(e.convite(),tb,inscricao("B")));
        var i=sucesso(r.primeira());http(r.segunda(),409);
        assertEquals(1,inscricaoRepo.ocupacao(e.id(),clock.instant()));
        assertEquals(1,inscricaoRepo.findByExcursaoId(e.id(),org.springframework.data.domain.PageRequest.of(0,10)).getTotalElements());
        assertEquals(i.id(),inscricoes.consultar(ta).id());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->inscricoes.consultar(tb)).getStatusCode().value());
        assertThrows(AccessDeniedException.class,()->inscricoes.confirmar(e.id(),i.id(),usuario("MOTORISTA").getFirebaseUid()));
        var confirma=concorrer(()->inscricoes.confirmar(e.id(),i.id(),e.dono()),()->inscricoes.confirmar(e.id(),i.id(),e.dono()));
        assertEquals(sucesso(confirma.primeira()).id(),sucesso(confirma.segunda()).id());
        assertEquals(1,inscricaoRepo.countByExcursaoIdAndEstado(e.id(),StatusInscricaoExcursao.CONFIRMADA));
        assertEquals(1,outbox("INSCRICAO:"+i.id()+":CONFIRMADA"));
    }
    @RepeatedTest(10) void C08_autorizacaoConcorrente()throws Exception{
        var c=cenario(2);long id=iniciar(c,"IDA");var p=meu(c,id);var intruso=usuario("MOTORISTA");
        var r=concorrer(()->operacao.alterarDono(TipoOperacao.VIAGEM,id,p.id(),uid(c),estado(EstadoOperacional.EMBARCADO,p.versao())),
            ()->operacao.alterarDono(TipoOperacao.VIAGEM,id,p.id(),intruso.getFirebaseUid(),estado(EstadoOperacional.NAO_EMBARCOU,p.versao())),false);
        sucesso(r.primeira());falha(r.segunda(),AccessDeniedException.class);
        assertEquals(EstadoOperacional.EMBARCADO,meu(c,id).estado());assertEquals(1,eventos(c,id));
        assertThrows(AccessDeniedException.class,()->operacao.historico(TipoOperacao.VIAGEM,id,p.id(),intruso.getFirebaseUid()));
    }
    @RepeatedTest(10) void C09_repeticaoERollback()throws Exception{
        var c=cenario(2);long id=iniciar(c,"IDA");var p=meu(c,id);var d=estado(EstadoOperacional.EMBARCADO,p.versao());
        template().executeWithoutResult(s->{operacao.alterarMinha(id,c.aluno().getFirebaseUid(),d);em.flush();s.setRollbackOnly();});
        assertEquals(EstadoOperacional.AGUARDANDO,meu(c,id).estado());assertEquals(0,eventos(c,id));
        assertEquals(0,outbox("REGISTRO:"+p.id()+":"+(p.versao()+1)));
        var r=concorrer(()->operacao.alterarMinha(id,c.aluno().getFirebaseUid(),d),
            ()->operacao.alterarMinha(id,c.aluno().getFirebaseUid(),d));
        assertEquals(sucesso(r.primeira()).versao(),sucesso(r.segunda()).versao());
        assertEquals(1,eventos(c,id));assertEquals(1,outbox("REGISTRO:"+p.id()+":"+(p.versao()+1)));
    }
    @RepeatedTest(10) void C10_gpsSimultaneoEIsolamento()throws Exception{
        var c=cenario(2);long id=iniciar(c,"IDA");var e=excursao(2);var token=token(e);
        var i=inscricoes.solicitar(e.convite(),token,inscricao("GPS"));inscricoes.confirmar(e.id(),i.id(),e.dono());
        long x=execucoes.iniciar(e.id(),e.dono(),"IDA",false).id();avancar(5);
        var recente=fix("recente",clock.instant(),-8.1);var antiga=fix("antiga",clock.instant().minusSeconds(1),-8.10001);
        var a=concorrer(()->gps.enviar(id,uid(c),recente),()->gps.enviar(id,uid(c),antiga));
        sucesso(a.primeira());http(a.segunda(),409);
        var b=concorrer(()->gpsExcursao.enviar(x,e.dono(),recente),()->gpsExcursao.enviar(x,e.dono(),recente));
        assertEquals(sucesso(b.primeira()).recebidoEm(),sucesso(b.segunda()).recebidoEm());
        assertEquals("recente",posicoes.findById(id).orElseThrow().getAmostraId());
        assertEquals("recente",posicoesExcursao.findById(x).orElseThrow().getAmostraId());
        assertEquals(1,observador.vezes(new EventosDeViagem.Gps(TipoOperacao.VIAGEM,id)));
        assertEquals(1,observador.vezes(new EventosDeViagem.Gps(TipoOperacao.EXCURSAO,x)));
        avancar(1);var cedo=fix("cedo",clock.instant(),-8.09999);
        assertEquals(429,assertThrows(ResponseStatusException.class,()->gps.enviar(id,uid(c),cedo)).getStatusCode().value());
        assertEquals(429,assertThrows(ResponseStatusException.class,()->gpsExcursao.enviar(x,e.dono(),cedo)).getStatusCode().value());
        avancar(4);var nova=fix("nova",clock.instant(),-8.09999);
        gps.enviar(id,uid(c),nova);
        assertEquals("nova",posicoes.findById(id).orElseThrow().getAmostraId());
        assertEquals("recente",posicoesExcursao.findById(x).orElseThrow().getAmostraId());
        assertThrows(IllegalArgumentException.class,()->gpsExcursao.enviar(x,e.dono(),fix("invalida",clock.instant(),91)));
        assertThrows(AccessDeniedException.class,()->gpsExcursao.enviar(x,uid(c),nova));
        assertEquals("recente",posicoesExcursao.findById(x).orElseThrow().getAmostraId());
        gpsExcursao.enviar(x,e.dono(),nova);
        assertEquals("nova",posicoesExcursao.findById(x).orElseThrow().getAmostraId());
        assertEquals(2,observador.vezes(new EventosDeViagem.Gps(TipoOperacao.VIAGEM,id)));
        assertEquals(2,observador.vezes(new EventosDeViagem.Gps(TipoOperacao.EXCURSAO,x)));
    }
}
