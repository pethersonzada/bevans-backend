package com.bevans.service;

import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import com.google.firebase.auth.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.config.import=","app.firebase.enabled=false","spring.sql.init.mode=never",
 "app.update-maintenance.enabled=true","app.notifications.worker.enabled=false","app.contas.exclusao-worker.enabled=false"})
@AutoConfigureMockMvc
class ReservaAtualizacaoPostgresIT {
 @DynamicPropertySource static void postgres(DynamicPropertyRegistry r)throws Exception{OperacaoPostgresIT.postgres(r);}
 @Autowired ReservaAtualizacaoService service;
 @Autowired JdbcTemplate db;
 @Autowired PlatformTransactionManager tx;
 @Autowired ViagemService viagens;
 @Autowired ExecucaoExcursaoService execucoes;
 @Autowired MockMvc mvc;
 record Conta(long id,String uid){}
 Conta conta(String tipo){
  String uid=UUID.randomUUID().toString();
  long id=db.queryForObject("insert into usuarios(nome,telefone,email,firebase_uid,tipo) values(?,?,?,?,?) returning id",Long.class,uid,uid,uid+"@test.invalid",uid,tipo);
  return new Conta(id,uid);
 }
 long turma(Conta c){return db.queryForObject("insert into turmas(motorista_id,nome,capacidade) values(?,'Fixture',10) returning id",Long.class,c.id);}
 void httpStatus(int code,org.junit.jupiter.api.function.Executable fn){assertEquals(code,assertThrows(ResponseStatusException.class,fn).getStatusCode().value());}
 @Test void isolamentoExpiracaoIdempotencia(){
  var a=conta("MOTORISTA");var b=conta("PASSAGEIRO");UUID id=UUID.randomUUID();
  var lease=service.reservar(a.uid,id);
  assertEquals(id,lease.id());assertEquals(lease.expiresAt(),service.reservar(a.uid,id).expiresAt());
  httpStatus(404,()->service.consultar(b.uid,id));
  service.cancelar(b.uid,id);assertEquals(id,service.consultar(a.uid,id).id());
  httpStatus(409,()->service.reservar(a.uid,UUID.randomUUID()));
  var write=service.entrarEscrita(b.uid);service.sairEscrita(write);
  httpStatus(409,()->service.entrarEscrita(a.uid));
  assertEquals("CONFIRMACAO",service.confirmar(a.uid,id).phase());
  db.update("update reservas_atualizacao set expira_em=clock_timestamp()-interval '1 second' where usuario_id=?",a.id);
  httpStatus(404,()->service.consultar(a.uid,id));
  var nova=service.reservar(a.uid,UUID.randomUUID());service.cancelar(a.uid,nova.id());
  service.sairEscrita(service.entrarEscrita(a.uid));
 }
 @Test void escritaPendenteERecuperacao(){
  var a=conta("MOTORISTA");var w=service.entrarEscrita(a.uid);
  httpStatus(409,()->service.reservar(a.uid,UUID.randomUUID()));
  db.update("update escritas_atualizacao set expira_em=clock_timestamp()-interval '1 second' where usuario_id=?",a.id);
  var r=service.reservar(a.uid,UUID.randomUUID());
  service.sairEscrita(w);assertEquals(r.id(),service.consultar(a.uid,r.id()).id());
 }
 @Test void viagemAtivaBloqueiaMotoristaEPassageiroMasNaoOutraConta(){
  var a=conta("MOTORISTA");var b=conta("PASSAGEIRO");var c=conta("MOTORISTA");long t=turma(a);
  db.update("insert into aluno_turma(turma_id,aluno_id,status) values(?,?,'APROVADO')",t,b.id);
  long v=db.queryForObject("insert into viagem(turma_id,sentido,status) values(?,'IDA','EM_ANDAMENTO') returning id",Long.class,t);
  httpStatus(409,()->service.reservar(a.uid,UUID.randomUUID()));httpStatus(409,()->service.reservar(b.uid,UUID.randomUUID()));
  assertNotNull(service.reservar(c.uid,UUID.randomUUID()));
  db.update("update viagem set status='FINALIZADA' where id=?",v);
  assertNotNull(service.reservar(a.uid,UUID.randomUUID()));
 }
 @Test void excursaoAtivaBloqueiaOrganizador(){
  var a=conta("MOTORISTA");
  long e=db.queryForObject("insert into excursoes(organizador_id,titulo,destino_nome,destino_latitude,destino_longitude,partida_em,criada_em,capacidade,estado) values(?,'Fixture','Destino',-8,-35,clock_timestamp(),clock_timestamp(),10,'PUBLICADA') returning id",Long.class,a.id);
  db.update("insert into execucoes_excursao(excursao_id,sentido,estado,iniciada_em,roteiro_json) values(?,'IDA','EM_ANDAMENTO',clock_timestamp(),'[]')",e);
  httpStatus(409,()->service.reservar(a.uid,UUID.randomUUID()));
 }
 @Test void inicioRealMesmoComOutraSessaoEConfirmacao(){
  var a=conta("MOTORISTA");long t=turma(a);UUID pedido=UUID.randomUUID();
  service.reservar(a.uid,pedido);httpStatus(409,()->viagens.iniciarRota(t,"IDA"));
  assertEquals(0L,db.queryForObject("select count(*) from viagem where turma_id=?",Long.class,t));
  service.cancelar(a.uid,pedido);
  // Testa o contrato HTTP real com a identidade verificada, sem um Firebase externo.
  try(var scope=mockStatic(FirebaseAuth.class)){
   FirebaseAuth auth=mock(FirebaseAuth.class);FirebaseToken token=mock(FirebaseToken.class);
   when(token.getUid()).thenReturn(a.uid);when(auth.verifyIdToken("fixture",true)).thenReturn(token);scope.when(FirebaseAuth::getInstance).thenReturn(auth);
   var lease=UUID.randomUUID();
   mvc.perform(post("/atualizacoes/reserva").header("Authorization","Bearer fixture").contentType("application/json").content("{\"id\":\""+lease+"\"}")).andExpect(status().isOk());
   mvc.perform(post("/rota/iniciar").header("Authorization","Bearer fixture").contentType("application/json").content("{\"turmaId\":"+t+",\"sentido\":\"IDA\"}")).andExpect(status().isConflict());
   mvc.perform(delete("/atualizacoes/reserva/"+lease).header("Authorization","Bearer fixture")).andExpect(status().isNoContent());
  }catch(Exception ex){throw new AssertionError(ex);}
 }
 @Test void reservaDePassageiroNaoBloqueiaTerceiroEReconsultaAntesDaConfirmacao(){
  var a=conta("MOTORISTA");var b=conta("PASSAGEIRO");long t=turma(a);
  db.update("insert into aluno_turma(turma_id,aluno_id,status) values(?,?,'APROVADO')",t,b.id);
  UUID id=service.reservar(b.uid,UUID.randomUUID()).id();
  new TransactionTemplate(tx).executeWithoutResult(s->{service.conferirInicio(a.id);db.update("insert into viagem(turma_id,sentido,status) values(?,'IDA','EM_ANDAMENTO')",t);});
  httpStatus(409,()->service.confirmar(b.uid,id));httpStatus(409,()->service.consultar(b.uid,id));
  service.cancelar(b.uid,id);
 }
 @Test void inicioRealExcursaoProtegido(){
  var a=conta("MOTORISTA");
  long e=db.queryForObject("insert into excursoes(organizador_id,titulo,destino_nome,destino_latitude,destino_longitude,partida_em,criada_em,capacidade,estado) values(?,'Fixture','Destino',-8,-35,clock_timestamp(),clock_timestamp(),10,'PUBLICADA') returning id",Long.class,a.id);
  UUID id=service.reservar(a.uid,UUID.randomUUID()).id();
  httpStatus(409,()->execucoes.iniciar(e,a.uid,"IDA",false));
  service.cancelar(a.uid,id);
 }
 @RepeatedTest(5) void corridaReservaContraInicioTransacional()throws Exception{
  var a=conta("MOTORISTA");long t=turma(a);
  var ready=new CountDownLatch(1);var release=new CountDownLatch(1);
  var pool=Executors.newSingleThreadExecutor();
  try{
   var start=pool.submit(()->new TransactionTemplate(tx).execute(s->{
    service.conferirInicio(a.id);
    db.update("insert into viagem(turma_id,sentido,status) values(?,'IDA','EM_ANDAMENTO')",t);
    ready.countDown();
    try{if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("timeout");}catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
    return true;
   }));
   assertTrue(ready.await(10,TimeUnit.SECONDS));
   httpStatus(409,()->service.reservar(a.uid,UUID.randomUUID()));
   release.countDown();assertTrue(start.get(10,TimeUnit.SECONDS));
   httpStatus(409,()->service.reservar(a.uid,UUID.randomUUID()));
  }finally{release.countDown();pool.shutdownNow();}
 }
}
