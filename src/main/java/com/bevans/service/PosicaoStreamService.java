package com.bevans.service;

import java.time.*;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** SSE limitado, sem tokens armazenados e com autorização reavaliada a cada evento. */
@Service
public class PosicaoStreamService {
    public record Atualizacao(String estado,Object dados){}
    private record Canal(String principal,Instant expira,SseEmitter emitter,Supplier<Atualizacao> consultar) {}
    private final Map<UUID,Canal> canais=new ConcurrentHashMap<>();
    private final PosicaoViagemService posicoes;
    private final Clock clock;
    public PosicaoStreamService(PosicaoViagemService posicoes,Clock clock){this.posicoes=posicoes;this.clock=clock;}
    public SseEmitter abrir(Long viagem,String uid,Instant tokenExpira){
        return abrirContexto("U:"+uid,tokenExpira,()->{var p=posicoes.consultar(viagem,uid);return new Atualizacao(p.estado(),p);});
    }
    /** Compartilha limites, relógio, expiração e revalidação sem armazenar credenciais secretas. */
    public SseEmitter abrirContexto(String principal,Instant tokenExpira,Supplier<Atualizacao> consulta){
        verificarExpiracao(tokenExpira);
        Atualizacao inicial = consulta.get();
        UUID id = UUID.randomUUID();
        SseEmitter emitter = registrar(id, principal, tokenExpira, consulta, inicial);
        emitter.onCompletion(() -> canais.remove(id));
        emitter.onTimeout(() -> fechar(id));
        emitter.onError(erro -> canais.remove(id));
        return emitter;
    }

    private synchronized SseEmitter registrar(UUID id, String principal, Instant tokenExpira,
            Supplier<Atualizacao> consulta, Atualizacao inicial) {
        verificarExpiracao(tokenExpira);
        if (canais.size() >= 200 || canais.values().stream().filter(c -> c.principal().equals(principal)).count() >= 2) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Limite de conexões de acompanhamento.");
        }
        Instant agora = clock.instant();
        Instant limite = agora.plusSeconds(300);
        Instant expira = tokenExpira.isBefore(limite) ? tokenExpira : limite;
        SseEmitter emitter = new SseEmitter(Duration.between(agora, expira).toMillis());
        // Ainda não há conexão HTTP associada. O emitter apenas enfileira o
        // primeiro evento em memória antes de ficar visível ao scheduler.
        try {
            emitter.send(evento(inicial));
        } catch (java.io.IOException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Acompanhamento indisponível.");
        }
        if ("FINALIZADA".equals(inicial.estado())) emitter.complete();
        else canais.put(id, new Canal(principal, expira, emitter, consulta));
        return emitter;
    }

    private void verificarExpiracao(Instant tokenExpira) {
        if (tokenExpira == null || !tokenExpira.isAfter(clock.instant())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Renove o token antes de conectar.");
        }
    }

    private void fechar(UUID id) {
        Canal c = canais.remove(id);
        if (c != null) c.emitter().complete();
    }
    private SseEmitter.SseEventBuilder evento(Atualizacao atualizacao) {
        return SseEmitter.event().name("localizacao").reconnectTime(10000).data(atualizacao.dados());
    }

    private void enviar(UUID id,Atualizacao d){
        Canal c=canais.get(id);if(c==null)return;
        try{
            c.emitter().send(evento(d));
            if("FINALIZADA".equals(d.estado()))fechar(id);
        }catch(Exception e){fechar(id);}
    }
    @Scheduled(fixedDelay=10000)
    public void atualizar(){
        for(UUID id:new ArrayList<>(canais.keySet())){
            Canal c=canais.get(id);if(c==null)continue;
            if(!clock.instant().isBefore(c.expira())){fechar(id);continue;}
            try{enviar(id,c.consultar().get());}catch(Exception e){fechar(id);}
        }
    }
    int quantidade(){return canais.size();}
}
