# Limite territorial para coleta privada

Os 43 polígonos do Brasil (Natural Earth 1:10m) são mantidos offline, em 256.006 bytes (aproximadamente 250 KiB), sem chamadas externas. Dados cartográficos de domínio público: https://www.naturalearthdata.com/about/terms-of-use/. Fonte da geometria: https://github.com/LonnyGomes/CountryGeoJSONCollection/blob/701be9d16ffbbd7d1133ba80381b1eaa056843e0/geojson/BRA.geojson (blob 5f2ab91e160d23606c552dfaa65bfa927f9c78f6). O recurso contém os anéis do MultiPolygon, em longitude/latitude, arredondados a seis casas decimais.

## Buffer de 2.000 metros

A validação usa tolerância cartográfica de 2 km (distância mínima ao segmento do anel por projeção equiretangular local). No RED, três referências públicas válidas foram recusadas pela geometria generalizada: Praça das Esculturas (Porto de Galinhas, ~78 m do polígono), Praça XV (Florianópolis, ~1.159 m) e Píer da Vila (Ilhabela, ~1.549 m). Arredondou-se a maior diferença para 2 km. Não se ampliou o arquivo de geometria.

O buffer é uma tolerância de aplicação, não um limite jurídico ou prova de localização no Brasil: admite também uma faixa de até aproximadamente 2 km para o lado marítimo ou estrangeiro. A escala é generalizada; não promete cobertura cadastral nem de todas as ilhas. Inversões que resultem fora da região tolerada são rejeitadas. Coordenadas isoladas não distinguem a intenção quando ambas as ordens são válidas.

## Compatibilidade legada

A regra territorial se aplica exclusivamente a paradas novas ou com latitude/longitude alteradas no PUT da coleta privada. Pontos já persistidos, com coordenadas inalteradas, podem ser renomeados/reordenados; outros pontos podem ser editados sem exigir correção retroativa. Consultas de endereço e planejamento/início de viagem conservam apenas as verificações globais preexistentes. Não corrige dados silenciosamente e não muda esquema ou campos. Não amplia a regra territorial para endpoints legados de edição de turma/endereço.

## Referências de teste

- Boa Viagem: https://guiamapa.com/pe/recife/boa-viagem/praca-boa-viagem
- Itamaracá (Forte Orange, PE-001): Grande Recife, edital de abrigos de 2025, ponto 150250.
- Porto de Galinhas: https://mapcarta.com/pt/W788205432
- Noronha: https://mapcarta.com/pt/19115828
- Florianópolis: https://mapcarta.com/pt/W130549883
- Santos: https://www.santos.sp.gov.br/?q=camera%2F1542
- Ilhabela: https://www.ilhabela.sp.gov.br/portal/servicos/1005/informacoes-uteis/
- Soure: Prefeitura de Soure, coordenadas 00°43'00" S, 48°31'24" O.
- Foz do Iguaçu: https://www.geonames.org/3463030/foz-do-iguacu.html
- Santana do Livramento: https://dateandtime.info/citycoordinates.php?id=3449936
- Tabatinga: GeoNames, referência urbana -4.23116, -69.93858.
