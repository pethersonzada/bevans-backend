package com.bevans.controller;
import com.bevans.security.AccessPolicy;
import com.bevans.service.DistribuicaoAtualizacaoService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/atualizacoes/distribuicao")
@ConditionalOnProperty(name="app.updates.distribution.enabled",havingValue="true")
public class DistribuicaoAtualizacaoController {
    private final AccessPolicy access;
    private final DistribuicaoAtualizacaoService service;
    public DistribuicaoAtualizacaoController(AccessPolicy a,DistribuicaoAtualizacaoService s){access=a;service=s;}
    @GetMapping("/canais") public ResponseEntity<List<String>> canais(){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.canais(access.uid()));}
    @GetMapping("/{canal}/versao") public ResponseEntity<DistribuicaoAtualizacaoService.Disponivel> versao(@PathVariable String canal){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.versao(access.uid(),canal));}
    @GetMapping("/{canal}/{versao}/manifesto") public ResponseEntity<byte[]> manifesto(@PathVariable String canal,@PathVariable int versao){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(service.manifesto(access.uid(),canal,versao,false));
    }
    @GetMapping("/{canal}/{versao}/assinatura") public ResponseEntity<byte[]> assinatura(@PathVariable String canal,@PathVariable int versao){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.TEXT_PLAIN).body(service.manifesto(access.uid(),canal,versao,true));
    }
    @GetMapping("/{canal}/{versao}/{variante}/autorizacao") public ResponseEntity<DistribuicaoAtualizacaoService.Autorizacao> autorizar(@PathVariable String canal,@PathVariable int versao,@PathVariable String variante){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.autorizar(access.uid(),canal,versao,variante));}
    @GetMapping("/{canal}/{versao}/{variante}/apk") public void baixar(@PathVariable String canal,@PathVariable int versao,@PathVariable String variante,@RequestHeader(value="Range",required=false) String range,HttpServletResponse response)throws IOException{
        service.baixar(access.uid(),canal,versao,variante,range,response);
    }
}
