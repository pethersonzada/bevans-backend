package com.bevans.controller;
import com.bevans.security.AccessPolicy;
import com.bevans.service.ReservaAtualizacaoService;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/atualizacoes/reserva")
@ConditionalOnProperty(name="app.update-maintenance.enabled",havingValue="true")
public class ReservaAtualizacaoController {
    private final ReservaAtualizacaoService service;
    private final AccessPolicy access;
    public ReservaAtualizacaoController(ReservaAtualizacaoService s,AccessPolicy a){service=s;access=a;}
    public record Pedido(UUID id){}
    @PostMapping public ReservaAtualizacaoService.Reserva reservar(@RequestBody Pedido p){return service.reservar(access.uid(),p.id());}
    @GetMapping("/{id}") public ReservaAtualizacaoService.Reserva consultar(@PathVariable UUID id){return service.consultar(access.uid(),id);}
    @PostMapping("/{id}/confirmar") public ReservaAtualizacaoService.Reserva confirmar(@PathVariable UUID id){return service.confirmar(access.uid(),id);}
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void cancelar(@PathVariable UUID id){service.cancelar(access.uid(),id);}
}
