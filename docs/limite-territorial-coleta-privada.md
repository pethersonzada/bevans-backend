# Limite territorial para coleta privada

A validação de coordenadas da coleta privada usa os 43 polígonos do Brasil (Natural Earth 1:10m, dados cartográficos de domínio público), sem acesso à rede. Fonte da geometria: https://github.com/LonnyGomes/CountryGeoJSONCollection/blob/701be9d16ffbbd7d1133ba80381b1eaa056843e0/geojson/BRA.geojson (blob 5f2ab91e160d23606c552dfaa65bfa927f9c78f6). Fonte original: https://www.naturalearthdata.com/about/terms-of-use/.

O recurso contém apenas os anéis do MultiPolygon, em ordem longitude/latitude, arredondados a seis casas decimais. A escala cartográfica é generalizada, não cadastral; pontos muito próximos à fronteira ou litoral podem divergir da delimitação oficial de maior resolução. Uma inversão detectável por estar fora do território é rejeitada, mas coordenadas isoladas não permitem distinguir intenção quando as duas ordens forem territorialmente válidas.

Os limites são aplicados à validação existente da coleta privada; não modificam campos de API, esquema do banco ou configuração do CI. Pontos legados inválidos precisam de revisão pelo operador, sem correção silenciosa.
