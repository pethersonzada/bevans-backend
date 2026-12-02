package com.bevans.controller;

import com.bevans.security.AccessPolicy;
import com.bevans.service.GeocodingService;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/geocoding")
public class GeocodingController {
    public record Resposta(List<GeocodingService.Resultado> results) {}
    private final GeocodingService service;
    private final AccessPolicy access;

    public GeocodingController(GeocodingService service, AccessPolicy access) {
        this.service = service;
        this.access = access;
    }

    // O token Firebase já é exigido pela cadeia de segurança. O perfil pode
    // ainda não existir durante o cadastro inicial de motorista ou passageiro.
    @PostMapping("/search")
    public ResponseEntity<Resposta> buscar(@RequestBody GeocodingService.Entrada entrada) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Geocoding-Attribution", "Geoapify (https://www.geoapify.com/), OpenStreetMap (https://www.openstreetmap.org/copyright)")
                .body(new Resposta(service.buscar(access.uid(), entrada)));
    }
}
