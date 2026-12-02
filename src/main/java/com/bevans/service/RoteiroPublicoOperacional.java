package com.bevans.service;

import com.bevans.dto.PassageiroRotaDTO;
import com.bevans.dto.PontoColetaPrivadaDTO;
import com.bevans.model.ParadaPublica;
import com.bevans.model.RotaPublica;
import com.bevans.model.StatusEmbarque;
import com.bevans.repository.AlunoTurmaRepository;
import com.bevans.repository.EmbarqueRepository;
import com.bevans.repository.ParadaPublicaRepository;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RoteiroPublicoOperacional {
    private final ParadaPublicaRepository paradas;
    private final EmbarqueRepository embarques;
    private final AlunoTurmaRepository vinculos;

    RoteiroPublicoOperacional(ParadaPublicaRepository paradas, EmbarqueRepository embarques, AlunoTurmaRepository vinculos) {
        this.paradas = paradas;
        this.embarques = embarques;
        this.vinculos = vinculos;
    }

    private ResponseStatusException conflito(String motivo) {
        return new ResponseStatusException(HttpStatus.CONFLICT, motivo);
    }

    private void pontoPublicoValido(double lat,double lon){
        if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180||(lat==0&&lon==0))throw conflito("Rota pública possui ponto sem coordenadas válidas.");
    }
    List<PontoColetaPrivadaDTO> pontos(RotaPublica r,LocalDate data,String sentido,boolean partida){
        boolean volta="VOLTA".equals(sentido);
        if(partida&&(!r.getAtiva()||!r.getPublicada()))throw conflito("Publique e ative a rota pública antes de iniciar.");
        if(partida&&(!r.getDias().contains(data.getDayOfWeek())||(volta?r.getHorarioVolta():r.getHorarioIda())==null))throw conflito("A rota pública não funciona neste dia e sentido.");
        var ps=new ArrayList<>(paradas.findByRotaIdOrderByOrdemAscIdAsc(r.getId()).stream().filter(ParadaPublica::getAtiva).toList());
        if(volta)Collections.reverse(ps);
        var ids=ps.stream().map(ParadaPublica::getId).collect(java.util.stream.Collectors.toSet());
        var membros=new HashMap<Long,List<PassageiroRotaDTO>>();var excepcionais=new ArrayList<PontoColetaPrivadaDTO>();
        for(var e:embarques.findByRotaIdAndDataOperacaoAndSentidoOrderByIdAsc(r.getId(),data,sentido)){
            if(e.getStatus()!=StatusEmbarque.APROVADO||e.getVinculoId()==null||!"APROVADO".equals(vinculos.statusAtual(e.getVinculoId())))continue;
            var a=new PassageiroRotaDTO(e.getAluno().getId(),e.getAluno().getNome(),e.getLatitude(),e.getLongitude());
            if(e.getParada()!=null){
                if(!ids.contains(e.getParada().getId()))throw conflito("Parada aprovada não está ativa nesta rota.");
                membros.computeIfAbsent(e.getParada().getId(),k->new ArrayList<>()).add(a);
            }else{
                pontoPublicoValido(e.getLatitude(),e.getLongitude());
                excepcionais.add(new PontoColetaPrivadaDTO("EXCEPCIONAL",null,e.getNomePonto(),e.getLatitude(),e.getLongitude(),List.of(a)));
            }
        }
        var pontos=new ArrayList<PontoColetaPrivadaDTO>();
        pontos.add(new PontoColetaPrivadaDTO("ORIGEM",null,volta?r.getDestinoNome():r.getOrigemNome(),volta?r.getDestinoLatitude():r.getOrigemLatitude(),volta?r.getDestinoLongitude():r.getOrigemLongitude(),List.of()));
        for(var p:ps)pontos.add(new PontoColetaPrivadaDTO("PARADA",p.getId(),p.getNome(),p.getLatitude(),p.getLongitude(),List.copyOf(membros.getOrDefault(p.getId(),List.of()))));
        pontos.addAll(excepcionais);
        pontos.add(new PontoColetaPrivadaDTO("DESTINO",null,volta?r.getOrigemNome():r.getDestinoNome(),volta?r.getOrigemLatitude():r.getDestinoLatitude(),volta?r.getOrigemLongitude():r.getDestinoLongitude(),List.of()));
        pontos.forEach(p->pontoPublicoValido(p.latitude(),p.longitude()));
        return List.copyOf(pontos);
    }

}
