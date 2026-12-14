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

## Reprodução da baseline — workflow 49363351120, job 151916204096
Total 29 packages affected by 142 known vulnerabilities (15 Critical, 53 High, 58 Medium, 14 Low, 2 Unknown) from 1 ecosystem.
142 vulnerabilities can be fixed.

| Advisory OSV | CVSS | Ecossistema | Dependência | Versão | Correção indicada | Fonte |
|---|---|---|---|---|---|---|
| https://osv.dev/GHSA-25qh-j22f-pwp8 | 5.9  | Maven     | ch.qos.logback:logback-core                         | 1.5.6         | 1.5.19         | pom.xml |
| https://osv.dev/GHSA-6v67-2wr5-gvf4 | 2.4  | Maven     | ch.qos.logback:logback-core                         | 1.5.6         | 1.5.13         | pom.xml |
| https://osv.dev/GHSA-jhq6-gfmj-v8fx | 2.9  | Maven     | ch.qos.logback:logback-core                         | 1.5.6         | 1.5.34         | pom.xml |
| https://osv.dev/GHSA-p47f-322f-whfh | 1.2  | Maven     | ch.qos.logback:logback-core                         | 1.5.6         | 1.5.33         | pom.xml |
| https://osv.dev/GHSA-pr98-23f8-jwxv | 5.9  | Maven     | ch.qos.logback:logback-core                         | 1.5.6         | 1.5.13         | pom.xml |
| https://osv.dev/GHSA-qqpg-mvqg-649v | 1.8  | Maven     | ch.qos.logback:logback-core                         | 1.5.6         | 1.5.25         | pom.xml |
| https://osv.dev/GHSA-72hv-8253-57qq | 6.9  | Maven     | com.fasterxml.jackson.core:jackson-core             | 2.17.1        | 2.18.6         | pom.xml |
| https://osv.dev/GHSA-7hhh-6rmp-j9qf | 7.5  | Maven     | com.fasterxml.jackson.core:jackson-core             | 2.17.1        | 2.18.11        | pom.xml |
| https://osv.dev/GHSA-p6pp-m3f8-5c89 | 7.5  | Maven     | com.fasterxml.jackson.core:jackson-core             | 2.17.1        | 2.18.11        | pom.xml |
| https://osv.dev/GHSA-r7wm-3cxj-wff9 | 8.7  | Maven     | com.fasterxml.jackson.core:jackson-core             | 2.17.1        | 2.18.8         | pom.xml |
| https://osv.dev/GHSA-3pjw-73gf-8qr5 | 6.5  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.8         | pom.xml |
| https://osv.dev/GHSA-5gvw-p9qm-jgwh | 6.5  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.9         | pom.xml |
| https://osv.dev/GHSA-5jmj-h7xm-6q6v | 5.3  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.9         | pom.xml |
| https://osv.dev/GHSA-cxp5-3px4-pw24 | 7.5  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.11        | pom.xml |
| https://osv.dev/GHSA-gx83-3vf8-gh7j | 5.6  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.10        | pom.xml |
| https://osv.dev/GHSA-hgj6-7826-r7m5 | 5.3  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.8         | pom.xml |
| https://osv.dev/GHSA-j3rv-43j4-c7qm | 8.1  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.8         | pom.xml |
| https://osv.dev/GHSA-q4xh-88c3-wmh7 | 7.5  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.10        | pom.xml |
| https://osv.dev/GHSA-rmj7-2vxq-3g9f | 8.1  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.8         | pom.xml |
| https://osv.dev/GHSA-vvgp-rfg2-7rr6 | 5.3  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.9         | pom.xml |
| https://osv.dev/GHSA-wjgm-6hv5-3cvf | 5.3  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.10        | pom.xml |
| https://osv.dev/GHSA-wv8q-qhhj-9h54 | 7.5  | Maven     | com.fasterxml.jackson.core:jackson-databind         | 2.17.1        | 2.18.11        | pom.xml |
| https://osv.dev/GHSA-5mg8-w23w-74h3 | 3.3  | Maven     | com.google.guava:guava                              | 31.1-jre      | 32.0.0-android | pom.xml |
| https://osv.dev/GHSA-7g45-4rm6-3mm3 | 5.5  | Maven     | com.google.guava:guava                              | 31.1-jre      | 32.0.0-android | pom.xml |
| https://osv.dev/GHSA-xxph-c9ww-hj94 | 8.2  | Maven     | com.google.guava:guava                              | 31.1-jre      | 33.7.2-android | pom.xml |
| https://osv.dev/GHSA-735f-pc8j-v9w8 | 8.7  | Maven     | com.google.protobuf:protobuf-java                   | 3.25.0        | 3.25.5         | pom.xml |
| https://osv.dev/GHSA-prj3-ccx8-p6x4 | 8.2  | Maven     | io.grpc:grpc-netty-shaded                           | 1.55.1        | 1.75.0         | pom.xml |
| https://osv.dev/GHSA-3p8m-j85q-pgmj | 6.9  | Maven     | io.netty:netty-codec                                | 4.1.110.Final | 4.1.125.Final  | pom.xml |
| https://osv.dev/GHSA-558v-64gr-wgg4 | 8.7  | Maven     | io.netty:netty-codec                                | 4.1.110.Final | 4.1.136.Final  | pom.xml |
| https://osv.dev/GHSA-mj4r-2hfc-f8p6 | 7.5  | Maven     | io.netty:netty-codec                                | 4.1.110.Final | 4.1.133.Final  | pom.xml |
| https://osv.dev/GHSA-38f8-5428-x5cv | 6.5  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.133.Final  | pom.xml |
| https://osv.dev/GHSA-4mp9-239f-g9hg | 6.3  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.136.Final  | pom.xml |
| https://osv.dev/GHSA-57rv-r2g8-2cj3 | 7.3  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.133.Final  | pom.xml |
| https://osv.dev/GHSA-6cqp-g7gg-8hr5 | 6.5  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.136.Final  | pom.xml |
| https://osv.dev/GHSA-6jqx-86gh-f27w | 7.5  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.136.Final  | pom.xml |
| https://osv.dev/GHSA-84h7-rjj3-6jx4 | 6.5  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.129.Final  | pom.xml |
| https://osv.dev/GHSA-8c42-7qj2-3j46 | 6.5  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.137.Final  | pom.xml |
| https://osv.dev/GHSA-f6hv-jmp6-3vwv | 7.5  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.133.Final  | pom.xml |
| https://osv.dev/GHSA-fghv-69vj-qj49 |      | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.125.Final  | pom.xml |
| https://osv.dev/GHSA-gcjf-9mgh-3p7g | 5.7  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.136.Final  | pom.xml |
| https://osv.dev/GHSA-hvcg-qmg6-jm4c | 5.3  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.135.Final  | pom.xml |
| https://osv.dev/GHSA-jppx-w49h-x2qq | 8.7  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.136.Final  | pom.xml |
| https://osv.dev/GHSA-m4cv-j2px-7723 | 6.5  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.133.Final  | pom.xml |
| https://osv.dev/GHSA-mvh2-crg5-v77c | 7.5  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.136.Final  | pom.xml |
| https://osv.dev/GHSA-pwqr-wmgm-9rr8 | 7.5  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.132.Final  | pom.xml |
| https://osv.dev/GHSA-q4f6-jm68-57ww | 6.9  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.136.Final  | pom.xml |
| https://osv.dev/GHSA-v8h7-rr48-vmmv | 5.3  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.133.Final  | pom.xml |
| https://osv.dev/GHSA-xxqh-mfjm-7mv9 | 5.8  | Maven     | io.netty:netty-codec-http                           | 4.1.110.Final | 4.1.133.Final  | pom.xml |
| https://osv.dev/GHSA-389x-839f-4rhx | 5.5  | Maven     | io.netty:netty-common                               | 4.1.110.Final | 4.1.118.Final  | pom.xml |
| https://osv.dev/GHSA-xq3w-v528-46rv | 5.5  | Maven     | io.netty:netty-common                               | 4.1.110.Final | 4.1.115.Final  | pom.xml |
| https://osv.dev/GHSA-3qp7-7mw8-wx86 | 8.1  | Maven     | io.netty:netty-handler                              | 4.1.110.Final | 4.1.135.Final  | pom.xml |
| https://osv.dev/GHSA-4g8c-wm8x-jfhw | 7.5  | Maven     | io.netty:netty-handler                              | 4.1.110.Final | 4.1.118.Final  | pom.xml |
| https://osv.dev/GHSA-c4c3-7fpv-j4q5 | 9.1  | Maven     | io.netty:netty-handler                              | 4.1.110.Final | 4.1.137.Final  | pom.xml |
| https://osv.dev/GHSA-c653-97m9-rcg9 | 7.5  | Maven     | io.netty:netty-handler                              | 4.1.110.Final | 4.1.135.Final  | pom.xml |
| https://osv.dev/GHSA-fccg-mwvh-qqg4 | 6.9  | Maven     | io.netty:netty-handler                              | 4.1.110.Final | 4.1.137.Final  | pom.xml |
| https://osv.dev/GHSA-x4gw-5cx5-pgmh | 7.5  | Maven     | io.netty:netty-handler                              | 4.1.110.Final | 4.1.135.Final  | pom.xml |
| https://osv.dev/GHSA-pq2g-wx69-c263 | 7.5  | Maven     | net.minidev:json-smart                              | 2.5.1         | 2.5.2          | pom.xml |
| https://osv.dev/GHSA-4265-ccf5-phj5 | 6.7  | Maven     | org.apache.commons:commons-compress                 | 1.24.0        | 1.26.0         | pom.xml |
| https://osv.dev/GHSA-4g9r-vxhx-9pgx | 5.9  | Maven     | org.apache.commons:commons-compress                 | 1.24.0        | 1.26.0         | pom.xml |
| https://osv.dev/GHSA-j288-q9x7-2f5v | 6.5  | Maven     | org.apache.commons:commons-lang3                    | 3.14.0        | 3.18.0         | pom.xml |
| https://osv.dev/GHSA-qv9r-c865-cp47 | 6.3  | Maven     | org.apache.logging.log4j:log4j-api                  | 2.23.1        | 2.25.5         | pom.xml |
| https://osv.dev/GHSA-23hv-mwm6-g8jf | 6.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.42        | pom.xml |
| https://osv.dev/GHSA-25xr-qj8w-c4vf | 7.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.43        | pom.xml |
| https://osv.dev/GHSA-27hp-xhwr-wr2m | 7.2  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.34        | pom.xml |
| https://osv.dev/GHSA-3p2h-wqq4-wf4h | 6.6  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.40        | pom.xml |
| https://osv.dev/GHSA-42wg-hm62-jcwg | 4.8  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.42        | pom.xml |
| https://osv.dev/GHSA-563x-q5rq-57qp | 7.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.52        | pom.xml |
| https://osv.dev/GHSA-5j33-cvvr-w245 | 9.8  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.34        | pom.xml |
| https://osv.dev/GHSA-5m62-pw8w-7w9f | 9.1  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.55        | pom.xml |
| https://osv.dev/GHSA-5mp6-jrq3-r938 | 7.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.55        | pom.xml |
| https://osv.dev/GHSA-5v3h-fjv2-54fg | 6.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.56        | pom.xml |
| https://osv.dev/GHSA-7895-gffq-w6jq | 7.3  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.37        | pom.xml |
| https://osv.dev/GHSA-7jqf-v358-p8g7 | 8.6  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.25        | pom.xml |
| https://osv.dev/GHSA-83qj-6fr2-vhqg | 9.8  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.35        | pom.xml |
| https://osv.dev/GHSA-9m3c-qcxr-9x87 | 6.9  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.53        | pom.xml |
| https://osv.dev/GHSA-9m89-8frq-c98c | 3.7  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.55        | pom.xml |
| https://osv.dev/GHSA-9xv2-5v5q-p794 | 9.8  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.58        | pom.xml |
| https://osv.dev/GHSA-ff77-26x5-69cr | 2.7  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.40        | pom.xml |
| https://osv.dev/GHSA-fpj8-gq4v-p354 | 9.1  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.50        | pom.xml |
| https://osv.dev/GHSA-fv25-8xcx-gqjc | 7.3  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.55        | pom.xml |
| https://osv.dev/GHSA-gcx9-497g-6cp6 | 9.1  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.58        | pom.xml |
| https://osv.dev/GHSA-gqp3-2cvr-x8m3 | 7.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.44        | pom.xml |
| https://osv.dev/GHSA-gx5v-xp9w-j4cg | 7.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.55        | pom.xml |
| https://osv.dev/GHSA-h2fw-rfh5-95r3 | 1.7  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.41        | pom.xml |
| https://osv.dev/GHSA-h3gc-qfqq-6h8f | 8.7  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.42        | pom.xml |
| https://osv.dev/GHSA-h3x4-894j-xpx5 | 9.1  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.58        | pom.xml |
| https://osv.dev/GHSA-h6fc-48rj-7qqh | 9.8  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.55        | pom.xml |
| https://osv.dev/GHSA-h792-v28v-ppgr | 7.3  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.56        | pom.xml |
| https://osv.dev/GHSA-hgrr-935x-pq79 | 5.3  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.47        | pom.xml |
| https://osv.dev/GHSA-mgp5-rv84-w37q | 7.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.52        | pom.xml |
| https://osv.dev/GHSA-mqg3-r7h5-24x4 | 9.1  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.56        | pom.xml |
| https://osv.dev/GHSA-r29c-68gh-xp6x | 9.8  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.55        | pom.xml |
| https://osv.dev/GHSA-rv64-5gf8-9qq8 | 7.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.54        | pom.xml |
| https://osv.dev/GHSA-vfww-5hm6-hx2j | 9.6  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.45        | pom.xml |
| https://osv.dev/GHSA-wc4r-xq3c-5cf3 | 6.3  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.42        | pom.xml |
| https://osv.dev/GHSA-wm9w-rjj3-j356 | 8.7  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.25        | pom.xml |
| https://osv.dev/GHSA-wmwf-9ccg-fff5 | 7.7  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.45        | pom.xml |
| https://osv.dev/GHSA-wr62-c79q-cv37 | 7.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.43        | pom.xml |
| https://osv.dev/GHSA-x4m4-345f-5h5g | 7.5  | Maven     | org.apache.tomcat.embed:tomcat-embed-core           | 10.1.24       | 10.1.54        | pom.xml |
| https://osv.dev/GHSA-rqfh-9r24-8c9r | 8.2  | Maven     | org.assertj:assertj-core                            | 3.25.3        | 3.27.7         | pom.xml |
| https://osv.dev/GHSA-98qh-xjc8-98pq | 7.5  | Maven     | org.postgresql:postgresql                           | 42.7.3        | 42.7.11        | pom.xml |
| https://osv.dev/GHSA-rc42-6c7j-7h5r | 7.3  | Maven     | org.springframework.boot:spring-boot                | 3.3.0         | 3.3.11         | pom.xml |
| https://osv.dev/GHSA-wwpq-f5c3-7hvx | 7.0  | Maven     | org.springframework.boot:spring-boot                | 3.3.0         | 3.5.14         | pom.xml |
| https://osv.dev/GHSA-ggg2-9786-hwc8 | 5.3  | Maven     | org.springframework.boot:spring-boot-autoconfigure  | 3.3.0         | 3.5.15         | pom.xml |
| https://osv.dev/GHSA-5m4m-73w9-8433 | 5.9  | Maven     | org.springframework.data:spring-data-commons        | 3.3.0         | 3.5.12         | pom.xml |
| https://osv.dev/GHSA-5vpf-xvv7-c8vh | 5.9  | Maven     | org.springframework.data:spring-data-commons        | 3.3.0         | 3.5.12         | pom.xml |
| https://osv.dev/GHSA-9fw2-h3hf-293r | 7.5  | Maven     | org.springframework.data:spring-data-commons        | 3.3.0         | 3.5.12         | pom.xml |
| https://osv.dev/GHSA-hmqf-wpq9-jq83 | 6.9  | Maven     | org.springframework.security:spring-security-core   | 6.3.0         | 6.3.2          | pom.xml |
| https://osv.dev/GHSA-q3v6-hm2v-pw99 | 6.3  | Maven     | org.springframework.security:spring-security-core   | 6.3.0         | 6.3.5          | pom.xml |
| https://osv.dev/GHSA-vxf7-qj7q-83fh | 3.7  | Maven     | org.springframework.security:spring-security-core   | 6.3.0         | 6.5.10         | pom.xml |
| https://osv.dev/GHSA-mg83-c7gq-rv5c | 7.4  | Maven     | org.springframework.security:spring-security-crypto | 6.3.0         | 6.3.8          | pom.xml |
| https://osv.dev/GHSA-293q-567p-wmwq | 6.8  | Maven     | org.springframework.security:spring-security-web    | 6.3.0         | 6.5.11         | pom.xml |
| https://osv.dev/GHSA-c4q5-6c82-3qpw | 9.3  | Maven     | org.springframework.security:spring-security-web    | 6.3.0         | 6.3.4          | pom.xml |
| https://osv.dev/GHSA-mf92-479x-3373 | 9.1  | Maven     | org.springframework.security:spring-security-web    | 6.3.0         | 6.5.9          | pom.xml |
| https://osv.dev/GHSA-x2r2-rvhq-2mqv | 6.1  | Maven     | org.springframework.security:spring-security-web    | 6.3.0         | 6.5.11         | pom.xml |
| https://osv.dev/GHSA-4gc7-5j7h-4qph | 5.3  | Maven     | org.springframework:spring-context                  | 6.1.8         | 6.1.14         | pom.xml |
| https://osv.dev/GHSA-4wp7-92pw-q264 | 3.1  | Maven     | org.springframework:spring-context                  | 6.1.8         | 6.1.20         | pom.xml |
| https://osv.dev/GHSA-659m-px2c-25wj | 3.7  | Maven     | org.springframework:spring-core                     | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-jmp9-x22r-554x | 7.5  | Maven     | org.springframework:spring-core                     | 6.1.8         | 6.2.11         | pom.xml |
| https://osv.dev/GHSA-9f52-rjqv-25qv | 3.7  | Maven     | org.springframework:spring-expression               | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-r5w3-xv2f-j59q | 7.5  | Maven     | org.springframework:spring-expression               | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-wxpp-56q6-5pcg | 5.3  | Maven     | org.springframework:spring-expression               | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-2rmj-mq67-h97g | 5.3  | Maven     | org.springframework:spring-web                      | 6.1.8         | 6.1.12         | pom.xml |
| https://osv.dev/GHSA-4gc7-5j7h-4qph | 5.3  | Maven     | org.springframework:spring-web                      | 6.1.8         | 6.1.14         | pom.xml |
| https://osv.dev/GHSA-549f-4rpc-3rw9 | 6.1  | Maven     | org.springframework:spring-web                      | 6.1.8         | 7.0.9          | pom.xml |
| https://osv.dev/GHSA-6r3c-xf4w-jxjm | 6.5  | Maven     | org.springframework:spring-web                      | 6.1.8         | 6.1.21         | pom.xml |
| https://osv.dev/GHSA-3chg-m5w7-qfv5 | 7.1  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-4773-3jfm-qmx3 | 5.9  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.17         | pom.xml |
| https://osv.dev/GHSA-6hcq-hmm3-jj3c | 2.6  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.17         | pom.xml |
| https://osv.dev/GHSA-6p4f-wcwh-5vvm | 5.3  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.18         | pom.xml |
| https://osv.dev/GHSA-72pg-x5f8-j25j | 5.9  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-957g-f97v-vppc | 5.9  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-cjpg-rgq5-fr37 | 5.3  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-cx7f-g6mp-7hqm | 7.5  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.1.13         | pom.xml |
| https://osv.dev/GHSA-g5vr-rgqm-vf78 | 7.5  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.1.14         | pom.xml |
| https://osv.dev/GHSA-h3qp-gqrc-q736 | 4.2  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-mq64-j8f9-9gcj | 5.9  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-pc63-qcmh-9cmg | 9.8  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 7.0.9          | pom.xml |
| https://osv.dev/GHSA-r936-gwx5-v52f | 5.9  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.10         | pom.xml |
| https://osv.dev/GHSA-wg35-8jpf-2xv3 | 3.1  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.18         | pom.xml |
| https://osv.dev/GHSA-x23c-287f-qqv5 | 7.5  | Maven     | org.springframework:spring-webmvc                   | 6.1.8         | 6.2.19         | pom.xml |
| https://osv.dev/GHSA-chfm-68vv-pvw5 |      | Maven     | org.xmlunit:xmlunit-core                            | 2.9.1         | 2.10.0         | pom.xml |

Evidências: https://github.com/pethersonzada/bevans-backend/actions/runs/49363351120/job/151916204096. A presença no grafo não comprova explorabilidade de todos os caminhos. O job candidato 151916204418 falhou por HTTP 429 antes de resolver o parent POM. O job 151916203674 revelou perda das dependências Testcontainers durante reconciliação: restauradas ambas as dependências de teste, sem suprimir testes. CI passa a usar mirror público de Central documentado em https://docs.cloud.google.com/docs/buildpacks/java, sem novas versões. As correções open-source de GHSA-549f-4rpc-3rw9 e dos dois GHSA críticos exigem avaliação Spring 7 / Boot 4; Spring 6.2.20 é suporte comercial em advisory consultado (https://osv.dev/vulnerability/GHSA-549f-4rpc-3rw9). Não contratar suporte, não suprimir alertas nem integrar #103 até obter análise do candidato atual.

## Segunda análise do candidato (29f69e3140ce39e3d4277d1ab625b12744f9a6a4)
OSV job 151921365692: 5 vulnerabilidades em 3 dependências (2 críticas, 3 médias), contra 142 na baseline. GHSA-4265-ccf5-phj5 e GHSA-4g9r-vxhx-9pgx em commons-compress 1.24.0, correção mínima 1.26.0. Pin pontual em dependencyManagement 1.26.2, sem atualizar Testcontainers em bloco; exigir novo OSV, árvore e testes. Restam os três advisories Spring 6.2.19 já descritos, cuja atualização OSS indicada requer avaliar migração de família para Spring 7/Boot 4; não suprimir nem declarar resolvido. Nenhuma integração autorizada.
