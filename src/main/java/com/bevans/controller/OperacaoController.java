package com.bevans.controller;
import com.bevans.dto.OrdemRoteiroDTO;
import com.bevans.dto.OperacaoDTO;
import com.bevans.model.TipoOperacao;
import com.bevans.security.AccessPolicy;
import com.bevans.service.OperacaoService;
import java.util.List;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/operacoes")
public class OperacaoController {
    private final OperacaoService service;private final AccessPolicy access;
    public OperacaoController(OperacaoService s,AccessPolicy a){service=s;access=a;}
    @GetMapping("/VIAGEM/{ref}/minha/alteracao") public ResponseEntity<com.bevans.dto.AlteracaoViagemDTO.Minha> minhaAlteracao(@PathVariable Long ref){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.minhaAlteracao(ref,access.uid()));
    }
    @PostMapping("/VIAGEM/{ref}/minha/alteracao") public com.bevans.dto.AlteracaoViagemDTO.Item solicitarAlteracao(@PathVariable Long ref,@RequestBody com.bevans.dto.AlteracaoViagemDTO.Pedido pedido){
        return service.solicitarAlteracao(ref,access.uid(),pedido);
    }
    @PostMapping("/VIAGEM/{ref}/minha/cancelar-presenca") public com.bevans.dto.AlteracaoViagemDTO.Item solicitarCancelamento(@PathVariable Long ref){
        return service.solicitarCancelamentoPresenca(ref,access.uid());
    }
    @PutMapping("/VIAGEM/{ref}/minha/planejar-volta") public ResponseEntity<Void> planejarVolta(@PathVariable Long ref,@RequestBody com.bevans.dto.AlteracaoViagemDTO.Pedido pedido){
        service.planejarVoltaDuranteIda(ref,access.uid(),pedido);return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/VIAGEM/{ref}/minha/alteracao/{id}") public ResponseEntity<Void> cancelarAlteracao(@PathVariable Long ref,@PathVariable Long id){
        service.cancelarAlteracao(ref,id,access.uid());return ResponseEntity.noContent().build();
    }
    @GetMapping("/VIAGEM/{ref}/alteracoes") public ResponseEntity<List<com.bevans.dto.AlteracaoViagemDTO.Item>> alteracoes(@PathVariable Long ref){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.alteracoesPendentes(ref,access.uid()));
    }
    @PutMapping("/VIAGEM/{ref}/alteracoes/{id}") public ResponseEntity<Void> decidirAlteracao(@PathVariable Long ref,@PathVariable Long id,@RequestBody com.bevans.dto.AlteracaoViagemDTO.Decisao decisao){
        service.decidirAlteracao(ref,id,access.uid(),decisao);return ResponseEntity.noContent().build();
    }
    @GetMapping("/VIAGEM/{ref}/concluir-ida") public ResponseEntity<OperacaoDTO.ConclusaoIda> consultarConclusaoIda(@PathVariable Long ref){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.consultarConclusaoIda(ref,access.uid()));
    }
    @PostMapping("/VIAGEM/{ref}/concluir-ida") public ResponseEntity<Void> concluirIda(@PathVariable Long ref,@RequestBody(required=false) OperacaoDTO.ConclusaoIdaRequest d){
        service.concluirIdaPrivada(ref,access.uid(),d==null?null:d.motivo());return ResponseEntity.noContent().build();
    }
    @PostMapping("/VIAGEM/{ref}/concluir-ida-coletiva") public ResponseEntity<Void> concluirIdaColetiva(@PathVariable Long ref){
        service.concluirIdaColetiva(ref,access.uid());return ResponseEntity.noContent().build();
    }
    @GetMapping("/VIAGEM/{ref}/ordem") public ResponseEntity<OrdemRoteiroDTO> ordemAtiva(@PathVariable Long ref) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.ordemAtiva(ref,access.uid()));
    }
    @PutMapping("/VIAGEM/{ref}/ordem") public ResponseEntity<Void> salvarOrdemAtiva(@PathVariable Long ref,@RequestBody OrdemRoteiroDTO.Pedido pedido) {
        service.salvarOrdemAtiva(ref,access.uid(),pedido); return ResponseEntity.noContent().build();
    }
    @GetMapping("/planejamento/{turma}/{sentido}/ordem") public ResponseEntity<OrdemRoteiroDTO> ordemPrevia(
            @PathVariable Long turma,@PathVariable String sentido,@RequestParam(required=false) Long rotaPublicaId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.previaOrdem(turma,sentido,rotaPublicaId,access.uid()));
    }
    @PutMapping("/planejamento/{turma}/{sentido}/ordem") public ResponseEntity<Void> salvarOrdemPrevia(
            @PathVariable Long turma,@PathVariable String sentido,@RequestParam(required=false) Long rotaPublicaId,
            @RequestBody OrdemRoteiroDTO.Pedido pedido) {
        service.salvarPreviaOrdem(turma,sentido,rotaPublicaId,access.uid(),pedido); return ResponseEntity.noContent().build();
    }
    @PutMapping("/VIAGEM/{ref}/paradas/conclusao")
    public ResponseEntity<OperacaoDTO.Snapshot> concluirParada(@PathVariable Long ref,@RequestBody OperacaoDTO.ConclusaoParadaRequest pedido){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.concluirParada(ref,access.uid(),pedido));
    }
    @GetMapping("/EXCURSAO/{ref}/progresso") public ResponseEntity<OperacaoService.ProgressoExcursao> progressoExcursao(@PathVariable Long ref){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.progressoExcursao(ref,access.uid()));
    }
    @PutMapping("/EXCURSAO/{ref}/paradas/conclusao") public ResponseEntity<OperacaoService.ProgressoExcursao> concluirExcursao(@PathVariable Long ref,@RequestBody OperacaoService.ConclusaoExcursao pedido){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.concluirParadaExcursao(ref,access.uid(),pedido));
    }
    @GetMapping("/EXCURSAO/inscricao/{inscricaoId}/minhas") public ResponseEntity<List<OperacaoService.ExecucaoIndividual>> minhasExecucoesExcursao(@PathVariable Long inscricaoId){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.minhasExecucoesExcursao(inscricaoId,access.uid()));
    }
    @GetMapping("/EXCURSAO/{ref}/minha") public OperacaoDTO.Registro minhaExcursao(@PathVariable Long ref){return service.minhaExcursao(ref,access.uid());}
    @GetMapping("/EXCURSAO/{ref}/minha/historico") public List<OperacaoDTO.Evento> historicoMinhaExcursao(@PathVariable Long ref){return service.historicoMinhaExcursao(ref,access.uid());}
    @PutMapping("/EXCURSAO/{ref}/minha/estado") public OperacaoDTO.Registro alterarMinhaExcursao(@PathVariable Long ref,@RequestBody OperacaoDTO.Alteracao d){return service.alterarMinhaExcursao(ref,access.uid(),d);}
    @GetMapping("/VIAGEM/{ref}/snapshot") public ResponseEntity<OperacaoDTO.Snapshot> snapshot(@PathVariable Long ref){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.snapshotViagem(ref,access.uid()));}
    @GetMapping("/VIAGEM/{ref}/roteiro") public ResponseEntity<List<com.bevans.dto.PontoColetaPrivadaDTO>> roteiro(@PathVariable Long ref){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.roteiroViagem(ref,access.uid()));}
    @GetMapping("/{tipo}/{ref}") public ResponseEntity<OperacaoDTO> painel(@PathVariable TipoOperacao tipo,@PathVariable Long ref){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.painel(tipo,ref,access.uid()));}
    @PostMapping("/{tipo}/{ref}/preparacao") public void preparar(@PathVariable TipoOperacao tipo,@PathVariable Long ref){service.prepararLegada(tipo,ref,access.uid());}
    @PutMapping("/{tipo}/{ref}/passageiros/{registro}/estado") public OperacaoDTO.Registro alterar(@PathVariable TipoOperacao tipo,@PathVariable Long ref,@PathVariable Long registro,@RequestBody OperacaoDTO.Alteracao d){return service.alterarDono(tipo,ref,registro,access.uid(),d);}
    @GetMapping("/{tipo}/{ref}/passageiros/{registro}/historico") public List<OperacaoDTO.Evento> historico(@PathVariable TipoOperacao tipo,@PathVariable Long ref,@PathVariable Long registro){return service.historico(tipo,ref,registro,access.uid());}
    @GetMapping("/VIAGEM/{ref}/minha") public OperacaoDTO.Registro minha(@PathVariable Long ref){return service.minha(ref,access.uid());}
    @GetMapping("/VIAGEM/{ref}/minha/posicao") public ResponseEntity<com.bevans.dto.PosicaoEmbarqueDTO> posicaoMinha(@PathVariable Long ref){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.posicaoMinha(ref,access.uid()));
    }
    @PutMapping("/VIAGEM/{ref}/minha/estado") public OperacaoDTO.Registro alterarMinha(@PathVariable Long ref,@RequestBody OperacaoDTO.Alteracao d){return service.alterarMinha(ref,access.uid(),d);}
    @GetMapping("/VIAGEM/{ref}/minha/historico") public List<OperacaoDTO.Evento> historicoMeu(@PathVariable Long ref){return service.historicoMeu(ref,access.uid());}
}
