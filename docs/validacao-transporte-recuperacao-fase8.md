# Ensaios de recuperação e transporte — Fase 8

Revisão funcional integrada: 1219a32934692b99b292601e69cabb7184a260a5 (#150). Candidato 649e592786e2760c655d2dc78b599188b250dde0 aprovado em 49407995813, job 152075286024.

## Gates do candidato
- Python publicação/retencão: 16 testes, zero falhas (upload truncado, falhas de armazenamento/fallocate, corrupção, interrupções de ponteiros e retenção, backup/restore).
- PostgreSQL direcionado de concorrência/reserva: 122 testes, zero falhas/erros.
- Transporte Java em JVM com -Xmx96m: 9 testes, zero falhas/erros; quatro streams simultâneos, rejeição do quinto e mesmo UID, revogação em nova requisição, lock POSIX real Java/Python, Range, retomada após IOException, corrupção e evicção do cache.
- Maven clean verify: 1180 testes, zero falhas/erros; PostgreSQL/migrations: 479 testes, zero falhas/erros; gerador de evidências: 7 testes. OSV candidato/GitGuardian success; OSV baseline skipped pela regra histórica.
- Perfil CI: arquivo sintético 67.108.864 bytes, 512 hashes (16.384 bytes de digest), cold 82,198 ms, 32 ranges quentes 4,139 ms, CPU thread 87,401 ms para o trecho medido; heap máximo configurado 100.663.296 bytes. Não confundir heap máximo com RSS.

## Perfil local isolado adicional
OpenJDK 21.0.12.1, Linux container, sem checkout remoto e sem tocar VM. O arquivo IntegridadeApk.java foi reproduzido do blob Git e validado por git hash-object: 9587f67908f9ceb217f9328d5f9ece6426be4070 (exato ao SHA do backend integrado). Compilado com javac. JVM -Xms16m -Xmx96m. Arquivo sintético de 64 MiB criado em disco temporário com blocos aleatórios determinísticos; validado o hash integral; quatro FileChannels distintos usando o mesmo selo de integridade, sincronizados por CountDownLatch, cada qual transferiu 64 MiB a DigestOutputStream sobre nullOutputStream, conferindo o SHA-256 do resultado. O digest no consumidor é custo adicional ao servidor real. Sem rede, autenticação, PostgreSQL, Nginx ou arquivo APK real.

Resultados de uma execução:
- 4 streams; 268.435.456 bytes consumidos, hashes finais iguais.
- Inicial 219,255 ms; quatro streams paralelos 229,328 ms (tempo de parede).
- Pico RSS do processo JVM via /usr/bin/time -v: 48.560 KiB (~47,42 MiB); heap limit 96 MiB. Picos dos pools G1: Eden 5.242.880 bytes, Old 1.099.536 bytes, Survivor 0; picos podem não coincidir no tempo.
- CPU processo: 1,47 s user + 0,27 s system, 216% de um núcleo lógico (inclui startup, criação e hash extra no consumidor), wall 0,80 s, zero swaps. Exit 0.
- Dados sintéticos, sem estimar throughput real ou garantia de desempenho na VM de 956 MiB + 2 GiB swap.

Reprodução: copiar blob indicado, compilar com classe de teste no pacote com.bevans.service; gerar arquivo de 512 blocos de 128 KiB, validar uma vez, executar quatro tarefas FileChannel com o mesmo cache e comparar o hash de cada saída; medir com /usr/bin/time -v java -Xms16m -Xmx96m. O JUnit IntegridadeApkTest e DistribuicaoAtualizacaoServiceTest versionados reproduzem os gates funcionais e o perfil CI.

## Recuperação
O comando administrativo recover exige flags de publicação e retenção false, seleção explícita e highwater mínimo conhecido. Nunca escolher automaticamente órfão. A API mantém current e não autoriza downgrade instalado. Em cópia isolada, testes confirmam rollback de servidor sem diminuir highwater, restore de backup com mínimo externo superior, recusa de release corrompido, preservação das versões ativas e recuperação de diretório órfão de primeira publicação e de retenção interrompida. Injeção de falhas em pontos de escrita não equivale a desligamento físico ou fsync/power-loss no disco real.

## Gates externos (não executar agora)
Medir RSS de Java/Postgres/Nginx, MemAvailable, swap-in/out, page cache, CPU por processo, I/O e concorrência HTTPS/Range em 956 MiB RAM e 2 GiB swap, com flags controladas e conta de teste; comprovar reserva física, p95 e limite de tráfego. Validação de filesystem/energia, backup criptografado externo e restauração real só em homologação autorizada. X-Accel-Redirect opcional; arquitetura Spring Boot aprovada.


## Confirmação pós-merge
Backend funcional 1219a32934692b99b292601e69cabb7184a260a5: runs 49409315267 e 49409326465 com testes e OSV candidato aprovados; contratos cross em 49409326583 e GitGuardian aprovados, dois skips de baseline histórica OSV. Frontend integrado 67bf63d9e76ae306b00cfe809f178a206fdd7979: 30/30 checks aprovados, incluindo instalador sintético, Kotlin, reserva e contratos com backend 1219a329. Nenhuma validação física executada.
