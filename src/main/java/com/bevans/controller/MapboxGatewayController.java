package com.bevans.controller;

import com.bevans.security.AccessPolicy;
import com.bevans.service.MapboxGateway;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/viagens")
public class MapboxGatewayController {
    private final MapboxGateway gateway;
    private final AccessPolicy access;
    public MapboxGatewayController(MapboxGateway gateway,AccessPolicy access){this.gateway=gateway;this.access=access;}
    public record Pedido(@NotNull @PositiveOrZero Long revisao,@NotNull @Min(1) Integer inicio,
        @NotNull @Min(1) Integer fim,@NotNull MapboxGateway.Tentativa tentativa){}
    @PostMapping("/{id}/directions")
    public ResponseEntity<MapboxGateway.Resultado> navegar(@PathVariable Long id,@Valid @RequestBody Pedido p){
        var r=gateway.navegar(id,access.uid(),p.revisao(),p.inicio(),p.fim(),p.tentativa());
        var resposta=ResponseEntity.ok().cacheControl(CacheControl.noStore());
        if(r.retryAfterSegundos()>0)resposta.header("Retry-After",Long.toString(r.retryAfterSegundos()));
        return resposta.body(r);
    }
}
