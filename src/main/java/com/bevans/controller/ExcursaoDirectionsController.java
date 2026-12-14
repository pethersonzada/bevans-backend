package com.bevans.controller;

import com.bevans.security.AccessPolicy;
import com.bevans.service.ExcursaoDirectionsService;
import com.bevans.service.MapboxGateway;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/excursoes/{excursaoId}/execucoes/{execucaoId}/directions")
@PreAuthorize("@access.isMotorista()")
public class ExcursaoDirectionsController {
    private final MapboxGateway gateway;private final ExcursaoDirectionsService fonte;private final AccessPolicy access;
    public ExcursaoDirectionsController(MapboxGateway gateway,ExcursaoDirectionsService fonte,AccessPolicy access){this.gateway=gateway;this.fonte=fonte;this.access=access;}
    public record Pedido(@NotNull @PositiveOrZero Long revisao,@NotNull @PositiveOrZero Integer inicio,@NotNull @PositiveOrZero Integer fim,
                         @NotNull MapboxGateway.Tentativa tentativa,@NotNull UUID requestId){}
    @PostMapping
    public ResponseEntity<MapboxGateway.Resultado> navegar(@PathVariable Long excursaoId,@PathVariable Long execucaoId,@Valid @RequestBody Pedido p){
        var r=gateway.navegarExcursao(excursaoId,execucaoId,access.uid(),p.revisao(),p.inicio(),p.fim(),p.tentativa(),p.requestId(),fonte);
        var resposta=ResponseEntity.ok().cacheControl(CacheControl.noStore());
        if(r.retryAfterSegundos()>0)resposta.header("Retry-After",Long.toString(r.retryAfterSegundos()));
        return resposta.body(r);
    }
}
