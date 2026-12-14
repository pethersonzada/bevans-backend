package com.bevans.service;

import com.bevans.dto.RadarViagemDTO;
import com.bevans.model.TipoOperacao;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import jakarta.annotation.PreDestroy;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Viagens: eventos pós-commit; heartbeat revalida acesso sem polling de posição. */
@Service
public class PosicaoStreamService {
    public record Atualizacao(String estado,Object dados){}
    private static final int DADOS=1, HEARTBEAT=2;
    private static final class Canal {
        final String principal;
        final Long viagem;
        final Instant expira;
        final SseEmitter emitter;
        final Supplier<Atualizacao> consultar;
        final BooleanSupplier revalidar;
        final AtomicInteger pendencias=new AtomicInteger();
        final AtomicBoolean emFila=new AtomicBoolean();
        final AtomicReference<Instant> expiraGps=new AtomicReference<>();
        // Exclusão mútua só na emissão, nunca durante a leitura do banco.
        final Object emissao=new Object();
        volatile boolean terminalConfirmado;
        Atualizacao ultima;
        Canal(String principal,Long viagem,Instant expira,SseEmitter emitter,Supplier<Atualizacao> consultar,BooleanSupplier revalidar){
            this.principal=principal;this.viagem=viagem;this.expira=expira;this.emitter=emitter;
            this.consultar=consultar;this.revalidar=revalidar;
        }
    }
    private final Map<UUID,Canal> canais=new ConcurrentHashMap<>();
    private final PosicaoViagemService posicoes;
    private final Clock clock;
    private final Executor executor;
    private final LongFunction<SseEmitter> emissores;

    @org.springframework.beans.factory.annotation.Autowired
    public PosicaoStreamService(PosicaoViagemService posicoes,Clock clock){
        this(posicoes,clock,new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256),r->{var t=new Thread(r,"radar-sse");t.setDaemon(true);return t;}),SseEmitter::new);
    }
    PosicaoStreamService(PosicaoViagemService posicoes,Clock clock,Executor executor,LongFunction<SseEmitter> emissores){
        this.posicoes=posicoes;this.clock=clock;this.executor=executor;this.emissores=emissores;
    }
    @PreDestroy void encerrar(){
        for(var id:new ArrayList<>(canais.keySet()))fechar(id);
        if(executor instanceof ExecutorService servico)servico.shutdownNow();
    }
    public RadarViagemDTO radar(Long viagem,String uid){return posicoes.radar(viagem,uid);}
    public SseEmitter abrir(Long viagem,String uid,Instant tokenExpira){
        return abrirCanal("U:"+uid,viagem,tokenExpira,()->{
            var p=posicoes.radar(viagem,uid);return new Atualizacao(p.estado(),p);
        },()->posicoes.revalidarRadar(viagem,uid));
    }
    /** Contextos legados de excursão preservam a consulta autenticada no heartbeat. */
    public SseEmitter abrirContexto(String principal,Instant tokenExpira,Supplier<Atualizacao> consulta){
        return abrirCanal(principal,null,tokenExpira,consulta,null);
    }
    private SseEmitter abrirCanal(String principal,Long viagem,Instant tokenExpira,
            Supplier<Atualizacao> consulta,BooleanSupplier revalidar){
        verificarExpiracao(tokenExpira);
        Instant agora=clock.instant(), limite=agora.plusSeconds(300);
        Instant expira=tokenExpira.isBefore(limite)?tokenExpira:limite;
        UUID id=UUID.randomUUID();
        var emitter=emissores.apply(Math.max(1,Duration.between(agora,expira).toMillis()));
        var canal=new Canal(principal,viagem,expira,emitter,consulta,revalidar);
        emitter.onCompletion(()->canais.remove(id,canal));
        emitter.onTimeout(()->fechar(id));
        emitter.onError(erro->canais.remove(id,canal));
        // Registrar antes da leitura inicial, mantendo serialização por canal.
        // Um commit concorrente enfileira uma leitura posterior: sem janela de perda.
        synchronized(canal){
            registrar(id,canal);
            try{
                Atualizacao inicial=consulta.get();
                if(!clock.instant().isBefore(expira))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Sessão expirada.");
                transmitir(id,canal,inicial,true);
            }catch(java.io.IOException ex){
                fechar(id);throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Acompanhamento indisponível.");
            }catch(RuntimeException ex){fechar(id);throw ex;}
        }
        return emitter;
    }
    private synchronized void registrar(UUID id,Canal canal){
        verificarExpiracao(canal.expira);
        if(canais.size()>=200||canais.values().stream().filter(c->c.principal.equals(canal.principal)).count()>=2)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Limite de conexões de acompanhamento.");
        canais.put(id,canal);
    }
    private void verificarExpiracao(Instant expira){
        if(expira==null||!expira.isAfter(clock.instant()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Renove o token antes de conectar.");
    }
    private void fechar(UUID id){
        Canal c=canais.remove(id);
        if(c!=null)c.emitter.complete();
    }
    private void transmitir(UUID id,Canal c,Atualizacao d,boolean forcar) throws java.io.IOException{
        synchronized(c.emissao){
            if(canais.get(id)!=c)return;
            if(!clock.instant().isBefore(c.expira)){fechar(id);return;}
            // Uma consulta iniciada antes do commit pode retornar um snapshot antigo.
            // A confirmação terminal impede que esse resultado reabra o canal.
            if(c.terminalConfirmado&&!"FINALIZADA".equals(d.estado()))return;
            if(d.dados() instanceof RadarViagemDTO p&&p.expiraEm()!=null&&!clock.instant().isBefore(p.expiraEm()))
                d=new Atualizacao("DESATUALIZADA",p.expirado());
            if(forcar||!Objects.equals(c.ultima,d)){
                c.emitter.send(SseEmitter.event().name("localizacao").reconnectTime(10000).data(d.dados()));
            }
            c.ultima=d;
            c.expiraGps.set(d.dados() instanceof RadarViagemDTO p?p.expiraEm():null);
            if("FINALIZADA".equals(d.estado()))fechar(id);
        }
    }
    private void solicitar(UUID id,Canal c,int tipo){
        if(canais.get(id)!=c)return;
        c.pendencias.getAndAccumulate(tipo,(a,b)->a|b);
        agendar(id,c);
    }
    private void agendar(UUID id,Canal c){
        if(!c.emFila.compareAndSet(false,true))return;
        try{executor.execute(()->processar(id,c));}
        catch(RejectedExecutionException ex){c.emFila.set(false);fechar(id);}
    }
    private void processar(UUID id,Canal c){
        try{
            int tipos=c.pendencias.getAndSet(0);
            synchronized(c){
                if(canais.get(id)!=c)return;
                if(!clock.instant().isBefore(c.expira)){fechar(id);return;}
                if((tipos&DADOS)!=0)transmitir(id,c,c.consultar.get(),false);
                else if((tipos&HEARTBEAT)!=0){
                    if(c.revalidar==null)transmitir(id,c,c.consultar.get(),false);
                    else if(!c.revalidar.getAsBoolean())transmitir(id,c,c.consultar.get(),false);
                }
                if((tipos&HEARTBEAT)!=0)synchronized(c.emissao){
                    if(canais.get(id)==c&&!c.terminalConfirmado)c.emitter.send(SseEmitter.event().comment("heartbeat"));
                }
            }
        }catch(org.springframework.security.access.AccessDeniedException ex){
            try{
                if(c.viagem!=null&&canais.get(id)==c&&clock.instant().isBefore(c.expira))
                    c.emitter.send(SseEmitter.event().name("localizacao").data(RadarViagemDTO.semAcesso(c.viagem)));
            }catch(Exception ignorado){}finally{fechar(id);}
        }catch(Exception ex){fechar(id);}
        finally{
            c.emFila.set(false);
            if(canais.get(id)==c&&c.pendencias.get()!=0)agendar(id,c);
        }
    }
    private void notificar(Long viagem){
        canais.forEach((id,c)->{if(Objects.equals(c.viagem,viagem)&&!c.terminalConfirmado)solicitar(id,c,DADOS);});
    }
    @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
    public void gpsConfirmado(EventosDeViagem.Gps e){
        if(e.tipo()==TipoOperacao.VIAGEM)notificar(e.id());
    }
    @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
    public void roteiroConfirmado(EventosDeViagem.Radar e){notificar(e.viagemId());}
    @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
    public void cicloConfirmado(EventosDeViagem.Viagem e){
        if(!"FINALIZADA".equals(e.tipo())&&!"CANCELADA".equals(e.tipo()))return;
        canais.forEach((id,c)->{
            if(!Objects.equals(c.viagem,e.id()))return;
            // AFTER_COMMIT: o lock PostgreSQL já foi liberado. Não aguarda uma
            // consulta lenta; serializa apenas com eventual emissão já iniciada.
            synchronized(c.emissao){c.terminalConfirmado=true;}
            solicitar(id,c,DADOS);
        });
    }
    // Só verifica relógios; a expiração de uma posição causa uma única leitura
    // para enviar estado DESATUALIZADA sem coordenadas nem previsão.
    @Scheduled(fixedDelay=1000)
    public void expirar(){
        Instant agora=clock.instant();
        canais.forEach((id,c)->{
            if(!agora.isBefore(c.expira)){fechar(id);return;}
            var gps=c.expiraGps.get();
            if(gps!=null&&!agora.isBefore(gps)&&c.expiraGps.compareAndSet(gps,null)){
                solicitar(id,c,DADOS);
            }
        });
    }
    @Scheduled(fixedDelay=15000)
    public void atualizar(){
        canais.forEach((id,c)->{
            if(!clock.instant().isBefore(c.expira))fechar(id);
            else solicitar(id,c,HEARTBEAT);
        });
    }
    int quantidade(){return canais.size();}
}
