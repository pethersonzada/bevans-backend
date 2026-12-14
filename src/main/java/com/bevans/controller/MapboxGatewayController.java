package com.bevans.controller;

import com.bevans.security.AccessPolicy;
import com.bevans.service.MapboxGateway;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.UUID;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/viagens")
public class MapboxGatewayController {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(MapboxGatewayController.class);
    private final MapboxGateway gateway;
    private final AccessPolicy access;
    public MapboxGatewayController(MapboxGateway gateway,AccessPolicy access){this.gateway=gateway;this.access=access;}
    public record Pedido(@NotNull @PositiveOrZero Long revisao,@NotNull @Min(1) Integer inicio,
        @NotNull @Min(1) Integer fim,@NotNull MapboxGateway.Tentativa tentativa,Origem origem,UUID requestId){
        public Pedido(Long revisao,Integer inicio,Integer fim,MapboxGateway.Tentativa tentativa){
            this(revisao,inicio,fim,tentativa,null,null);
        }
        @Override public String toString(){return "PedidoDirections[dados privados]";}
    }
    public record Origem(Double latitude,Double longitude,Double accuracy,Double heading,Double speed,Instant observadoEm){
        @Override public String toString(){return "OrigemDirections[dados privados]";}
    }
    @PostMapping("/{id}/directions")
    public ResponseEntity<MapboxGateway.Resultado> navegar(@PathVariable Long id,@Valid @RequestBody Pedido p){
        long inicioNanos=System.nanoTime();
        var r=p.origem()==null&&p.requestId()==null
            ? gateway.navegar(id,access.uid(),p.revisao(),p.inicio(),p.fim(),p.tentativa())
            : gateway.navegar(id,access.uid(),p.revisao(),p.inicio(),p.fim(),p.tentativa(),p.origem(),p.requestId());
        // UUID aleatório para correlação; jamais registrar uid, viagem, fix,
        // payload, token ou a URL do provedor.
        log.debug("directions requestId={} revisao={} tentativa={} codigo={} fonte={} origem={} esperaS={} ms={}",
            p.requestId(),r.revisao(),p.tentativa(),r.codigo(),r.fonte(),r.origemUsada(),r.retryAfterSegundos(),
            (System.nanoTime()-inicioNanos)/1_000_000);
        var resposta=ResponseEntity.ok().cacheControl(CacheControl.noStore());
        if(r.retryAfterSegundos()>0)resposta.header("Retry-After",Long.toString(r.retryAfterSegundos()));
        return resposta.body(r);
    }
}
