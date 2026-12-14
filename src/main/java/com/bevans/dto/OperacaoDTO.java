package com.bevans.dto;
import com.bevans.model.*;
import java.time.Instant;
import java.util.List;
public record OperacaoDTO(Long id,TipoOperacao tipo,Long referenciaId,String sentido,Contadores contadores,List<Registro> registros,String modalidade,long ordemRevisao,long alteracoesPendentes){
    public OperacaoDTO(Long id,TipoOperacao tipo,Long referenciaId,String sentido,Contadores contadores,List<Registro> registros,String modalidade,long ordemRevisao){this(id,tipo,referenciaId,sentido,contadores,registros,modalidade,ordemRevisao,0);}
    public OperacaoDTO(Long id,TipoOperacao tipo,Long referenciaId,String sentido,Contadores contadores,List<Registro> registros){this(id,tipo,referenciaId,sentido,contadores,registros,null,0);}
    public OperacaoDTO(Long id,TipoOperacao tipo,Long referenciaId,String sentido,Contadores contadores,List<Registro> registros,String modalidade){
        this(id,tipo,referenciaId,sentido,contadores,registros,modalidade,0);
    }
    public record Snapshot(OperacaoDTO painel,List<PontoColetaPrivadaDTO> roteiro,List<String> paradasConcluidas){public Snapshot(OperacaoDTO painel,List<PontoColetaPrivadaDTO> roteiro){this(painel,roteiro,List.of());}@Override public String toString(){return "Snapshot[dados privados]";}}
    public record ConclusaoParadaRequest(Long revisao,String chave,Boolean concluida){}
    public record Contadores(long esperados,long aguardando,long naVan,long naoEmbarcaram,long desembarcados){}
    public record Registro(Long id,Long alunoId,Long inscricaoId,String nome,EstadoOperacional estado,long versao,String autor,String origem,Instant atualizadoEm,Long paradaId,int ordem){@Override public String toString(){return "Registro[dados privados]";}}
    @io.swagger.v3.oas.annotations.media.Schema(name="EventoOperacional")
    public record Evento(Long id,EstadoOperacional anterior,EstadoOperacional novo,String autor,String origem,Instant criadoEm,boolean correcao,String motivo,long versaoRegistro){@Override public String toString(){return "Evento[auditoria privada]";}}
    public record Alteracao(EstadoOperacional estado,Boolean correcao,Long versao,String motivo,Long revisaoRoteiro,String chaveParada){
        public Alteracao(EstadoOperacional estado,Boolean correcao,Long versao,String motivo){this(estado,correcao,versao,motivo,null,null);}
    }
    public record ConclusaoIda(boolean perto,Double distanciaMetros,long aguardando,long naVan){}
    public record ConclusaoIdaRequest(String motivo){}
    @Override public String toString(){return "OperacaoDTO[dados privados]";}
}
