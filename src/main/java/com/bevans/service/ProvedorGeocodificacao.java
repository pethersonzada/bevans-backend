package com.bevans.service;

import java.util.List;

public interface ProvedorGeocodificacao {
    boolean disponivel();
    List<GeocodingService.Resultado> buscar(GeocodingService.Consulta consulta);
}
