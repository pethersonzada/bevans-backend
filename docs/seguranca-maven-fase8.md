# Investigação Maven independente — PR #103

Baseline imutável: 69ecc7d7acf7f79beaa1e398d31a5d3325171c58. Candidato anterior: 35ddaec0371b63c9844f0b69ef7273ea253fe9c8. Nenhuma integração em main.

O workflow 47465231366, job 145500248016, registrou 3 vulnerabilidades em 2 dependências do candidato anterior (2 críticas e 1 média):

| Advisory | Dependência resolvida | CVSS | Correção indicada pelo scanner |
|---|---|---|---|
| GHSA-549f-4rpc-3rw9 | spring-web 6.2.19 | 6.1 | 7.0.9 |
| GHSA-j9f9-w8pj-32f8 | spring-webmvc 6.2.19 | 9.8 | 7.0.9 |
| GHSA-pc63-qcmh-9cmg | spring-webmvc 6.2.19 | 9.8 | 7.0.9 |

Fonte: https://github.com/pethersonzada/bevans-backend/actions/runs/47465231366/job/145500248016. Esses resultados não substituem nova resolução da main. A migração para Spring Framework 7 exige avaliação de compatibilidade com a família Spring Boot correspondente; não fixar Spring 7 dentro de Boot 3.5 sem validação. Nenhum advisory suprimido.

A reconciliação conserva a proposta anterior de versões (não adiciona novos upgrades), Testcontainers 1.21.4 da main, inventário SQL, validação concorrente PostgreSQL, perfil de testes e tratamento 404 da main. Os gates OSV resolvem a árvore efetiva e examinam baseline e candidato separadamente. A baseline pode reprovar devido aos achados; a falha não é aprovação nem erro ignorado. A execução de testes e o resultado atual da análise deverão ser verificados no novo SHA. Correções definitivas somente após confirmar advisories e versões compatíveis. Não publicar nem implantar.
