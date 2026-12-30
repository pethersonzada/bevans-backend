# BeVans | API Backend

![Java](https://img.shields.io/badge/Java-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-6DB33F?style=for-the-badge&logo=spring-boot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)
![Maven](https://img.shields.io/badge/Maven-C71A36?style=for-the-badge&logo=apache-maven&logoColor=white)

API REST do **BeVans**, responsável pelo domínio de transporte escolar/universitário: usuários, turmas, vínculos, confirmações, viagens, localização e operações de excursões. O serviço aplica regras de negócio e autorização no servidor e persiste dados em banco relacional.

**Repositório:** [pethersonzada/bevans-backend](https://github.com/pethersonzada/bevans-backend)  
**Integrações:** [Frontend Android e Web (monorepo)](https://github.com/pethersonzada/bevans-frontend) · [WebApp](https://github.com/pethersonzada/bevans-frontend/tree/main/apps/web) · [Agente FAQ](https://github.com/pethersonzada/bevans-agente)

## Stack

- **Java 21**, **Spring Boot 3.3.0** e **Maven**.
- Spring Web, Spring Security, Spring Data JPA/Hibernate.
- **PostgreSQL** em execução; **H2** nos testes.
- **Firebase Admin SDK** para integração com identidade Firebase.
- **Google OR-Tools 9.8** para problemas de otimização.
- **springdoc OpenAPI** para documentação interativa, desabilitada por padrão.

## Arquitetura

```text
App React Native
   | Firebase ID token
   v
Controllers REST + Spring Security
   |
Services / regras de domínio
   |
Repositories JPA + entidades
   |
PostgreSQL

Serviços auxiliares: Firebase Admin, otimização de rotas e notificações
```

Os principais contextos de negócio incluem usuários e perfis, turmas e permissões de acesso, presença diária, início/execução/fim de viagens, geolocalização e excursões. O backend é a autoridade das verificações de vínculo, capacidade e acesso aos dados.

## Funcionalidades do domínio

- Identidade Firebase, perfis, vínculos aprovados, turmas e capacidade de vagas.
- Presença diária por sentido (ida, volta, ambos ou ausência), com endereços específicos.
- Coleta privada porta a porta ou por paradas definidas, rotas públicas fixas/flexíveis, pedidos de embarque e pontos excepcionais.
- Otimização de itinerários com OR-Tools e snapshot operacional por execução e sentido. O cliente consome a ordem oficial e calcula a geometria viária para navegação.
- Controle de embarque, desembarque, ausências, correções com motivo e histórico de eventos; confirmações idempotentes e controle de versão para concorrência.
- Encerramento coletivo da ida privada: resolve embarcados como desembarcados e aguardando como ausência, preserva estados já resolvidos e registra evidência auditável mesmo sem GPS confiável. A volta privada permite desembarque individual pelo motorista.
- Rastreamento autorizado da última posição, validação de idade/precisão da amostra, TTL e SSE; sem divulgação pública do GPS.
- Excursões, convites, inscrições, roteiros, execuções e credenciais individuais de acesso.
- Notificações operacionais, alertas de proximidade, preferências e dispositivos push.

## Requisitos

- JDK **21**.
- Maven compatível com o projeto (ou Maven Wrapper, caso esteja disponível na sua cópia).
- Instância PostgreSQL acessível e esquema/migrações alinhados à versão do código.
- Credenciais Firebase Admin configuradas fora do repositório.

## Instalação e configuração

```bash
git clone https://github.com/pethersonzada/bevans-backend.git
cd bevans-backend
```

`src/main/resources/application.properties` utiliza estas configurações:

```dotenv
DATABASE_URL=jdbc:postgresql://localhost:5432/bevans
DATABASE_USERNAME=SEU_USUARIO
DATABASE_PASSWORD=SUA_SENHA
HIBERNATE_DDL_AUTO=validate
OPENAPI_ENABLED=false
```

O projeto declara `spring.config.import=optional:file:.env[.properties]`, portanto um `.env` em formato `chave=valor` pode ser importado quando a aplicação é iniciada no diretório correto. Variáveis do ambiente do processo também são suportadas pelo Spring. Verifique em `docs/preparacao-producao.md` como configurar a credencial externa do Firebase (`app.firebase.credentials-path`) e os demais requisitos do seu ambiente.

**Atenção:** `HIBERNATE_DDL_AUTO=validate` verifica a estrutura, mas **não cria tabelas nem executa migrações**. Prepare o banco antes de iniciar. Não use `create` ou `update` indiscriminadamente em produção.

## Execução

```bash
mvn spring-boot:run
```

Porta padrão: **8080**, conforme `application.properties`. Para compilar e verificar:

```bash
mvn test
mvn package
```

O `pom.xml` também define um perfil `postgres-validation` com testes de integração específicos:

```bash
mvn -Ppostgres-validation test
```

Esse perfil requer ambiente PostgreSQL de validação devidamente preparado; não execute contra dados de produção.

## Autenticação

As rotas protegidas recebem um ID token obtido pelo cliente Firebase:

```http
Authorization: Bearer <FIREBASE_ID_TOKEN>
```

A autenticação identifica o solicitante; **autorização** exige validações adicionais no servidor para impedir acesso a turmas, viagens e dados de terceiros. Nunca use uma chave Firebase Admin no aplicativo cliente.

## Contratos principais

A lista a seguir resume caminhos descritos pelo README e documentos do backend; consulte a implementação atual dos controllers e os contratos em `docs/` antes de integrar.

| Método | Rota | Finalidade |
| --- | --- | --- |
| `POST` | `/usuarios/cadastrar` | Registra perfil associado à identidade autenticada. |
| `GET` | `/usuarios/por-uid/{uid}` | Consulta perfil por UID, sujeito às permissões. |
| `POST` | `/turmas` | Cadastra turma. |
| `PUT` | `/turmas/{id}` | Atualiza informações da turma. |
| `POST` | `/turmas/entrar/{userId}?codigo=...` | Solicita entrada por código. |
| `PUT` | `/turmas/analisar/{vinculoId}?status=...` | Analisa pedido de vínculo. |
| `GET` | `/turmas/{id}/vagas` | Consulta ocupação/capacidade para motorista autorizado. |
| `GET` | `/rota/status-atual?turmaId=...` | Consulta estado da viagem. |
| `GET` | `/rota/otimizar?sentido=...&turmaId=...` | Calcula/consulta sequência otimizada de paradas. |
| `POST` | `/rota/iniciar` | Inicia viagem. |
| `POST` | `/rota/confirmar` | Confirma presença por sentido, com parâmetros de usuário, turma, status e endereços/paradas conforme a modalidade. |
| `POST` | `/rota/encerrar` | Encerra viagem. |
| `PUT` | `/viagens/{id}/localizacao` | Atualiza localização da viagem. |
| `GET` | `/viagens/{id}/localizacao` | Consulta localização autorizada. |

**Rotas legadas:** `POST` e `GET /rota/localizacao-van` constam como desativadas (`410`) na documentação atual. Utilize os contratos de `/viagens/{id}/localizacao` e a documentação de SSE quando aplicável.

### Operação, GPS e notificações

| Método | Rota | Finalidade |
| --- | --- | --- |
| GET | `/operacoes/VIAGEM/{ref}/roteiro` | Snapshot do roteiro da execução. |
| GET | `/operacoes/{tipo}/{ref}` | Painel de operação do responsável. |
| PUT | `/operacoes/{tipo}/{ref}/passageiros/{registro}/estado` | Alteração operacional autorizada e versionada. |
| GET | `/operacoes/{tipo}/{ref}/passageiros/{registro}/historico` | Auditoria de um registro. |
| GET/PUT | `/operacoes/VIAGEM/{ref}/minha` e `/minha/estado` | Consulta e confirmação do próprio passageiro. |
| POST | `/operacoes/VIAGEM/{ref}/concluir-ida-coletiva` | Encerramento coletivo auditado da ida privada. |
| GET | `/viagens/{id}/localizacao/eventos` | Atualizações autorizadas via SSE. |
| GET | `/notificacoes?pagina=0&tamanho=20` | Histórico paginado de avisos da conta. |
| GET | `/notificacoes/nao-lidas` | Contagem de avisos não lidos. |
| PUT | `/notificacoes/{id}/leitura` | Marca um aviso como lido. |
| PUT | `/notificacoes/leitura` | Marca todos os avisos próprios como lidos. |
| GET/PUT | `/notificacoes/preferencias` | Preferências de push. |
| POST/DELETE | `/notificacoes/dispositivos` e `/dispositivos/{instalacaoId}` | Registro e revogação da instalação. |

A operação não usa GPS como prova automática de embarque ou desembarque. A autorização deriva da identidade Firebase e dos vínculos persistidos, não de IDs arbitrários do cliente.

Eventos de notificação são gravados em uma outbox transacional; o worker distribui avisos e entrega push via FCM, com deduplicação, revalidação de destinatário, retries e limite de tentativas. Configure explicitamente `app.notifications.worker.enabled` e `app.push.enabled` no ambiente autorizado; mantenha ambos desativados nos testes, salvo cenários específicos com adaptadores simulados.

**Sincronização de release:** a limpeza de avisos (`DELETE /notificacoes`) usa ocultação lógica por conta, preservando os registros de operação e entrega. A migração histórica `025-limpeza-notificacoes.sql`, aplicada na VM em 30/11/2026, está versionada; conferir o schema antes de implantar.

### OpenAPI

O projeto configura `springdoc.api-docs.enabled` e `springdoc.swagger-ui.enabled` com `OPENAPI_ENABLED`, cujo valor padrão é `false`. Em ambiente local controlado, defina `OPENAPI_ENABLED=true` e consulte os caminhos padrão do springdoc (`/v3/api-docs` e `/swagger-ui/index.html`), confirmando eventuais restrições do Spring Security.

## Migrações e implantação

Os incrementos versionados estão em [docs/migrations](docs/migrations), de 001 a 038. A 038 adiciona a coordenação distribuída e a identidade temporária de consultas Directions, sem armazenar trajetos. A 025 corresponde à limpeza de notificações aplicada na VM. A 026 cria o contador de elementos da Matrix. Consulte a [auditoria do backend](docs/auditoria-backend.md) para configurar geocodificação e roteamento viário.

Antes de publicar uma versão, confira o inventário real, faça backup, ensaie as migrações pendentes em PostgreSQL isolado e execute os testes. Nunca reaplique indiscriminadamente os scripts existentes.

Na VM Ubuntu, o processo PM2 `vanapp-api` atende atrás do Nginx. O caminho do JAR configurado no PM2 deve corresponder ao artefato efetivamente implantado.

```bash
# Desenvolvimento/CI: validar antes de publicar
mvn -Dapp.notifications.worker.enabled=false clean verify
# PostgreSQL descartável devidamente preparado
mvn -Ppostgres-validation verify
```

Em uma janela de manutenção, gere e valide o novo JAR em uma cópia de build separada; não sobrescreva o JAR que o PM2 está executando durante a compilação. Aplique apenas migrações ainda pendentes, com credencial autorizada e parada dos escritores quando necessário:

```bash
# Exemplo: substituir pelo banco e arquivo do release aprovado
sudo -u postgres psql -d BANCO_ALVO -v ON_ERROR_STOP=1 < CAMINHO_DA_MIGRACAO.sql
# Após instalar atomicamente o JAR validado no caminho configurado:
pm2 restart vanapp-api
pm2 status
curl -i http://127.0.0.1:8080/health
pm2 logs vanapp-api --lines 60 --nostream
```

O redirecionamento de entrada permite ao shell ler o arquivo mesmo se o usuário postgres não puder acessar a pasta do projeto. Aguarde a conclusão da inicialização antes de interpretar um 502 como falha persistente. Valide o endpoint HTTPS externo, a estabilidade do contador de reinícios e os fluxos autenticados; HTTP 200 no health isoladamente não comprova aceite funcional.

## Homologação e CI

O workflow Backend Tests executa Maven, testes HTTP com identidade simulada, regras de domínio, integração H2, PostgreSQL descartável, migrações e privilégios do banco. A aprovação da CI não substitui testes reais com dois dispositivos, incluindo ida/volta, GPS, concorrência, perda de conexão, autorização por conta e entrega de push. Consulte [evidências de CI](docs/evidencias-homologacao-ci.md), [roteiro operacional](docs/roteiro-operacional-api.md), [navegação e rastreamento](docs/navegacao-rastreamento.md) e [preparação de produção](docs/preparacao-producao.md).

## Documentação técnica complementar

Os contratos mais específicos estão em [`docs/`](https://github.com/pethersonzada/bevans-backend/tree/main/docs), incluindo:

- `preparacao-producao.md`: deploy, segredos, banco e verificações.
- `identidade-firebase-api.md` e `exclusao-contas-api.md`: identidade e exclusão.
- `capacidade-turmas.md` e `turmas-coleta-api.md`: turmas, vagas e coleta.
- `excursoes-*-api.md`: inscrições, convites, roteirização e execução.
- `notificacoes-api.md`, `proximidade-api.md` e `excursoes-gps-api.md`: notificações e localização.
- `openapi-api.md`: disponibilização segura da especificação.

## Cuidados operacionais

- Mantenha segredos, senhas e credenciais Firebase fora do Git.
- Verifique autorização por recurso e não confie no perfil declarado pelo cliente.
- Faça backup e valide migrações antes de alterações no PostgreSQL.
- Não publique OpenAPI, logs sensíveis ou endpoints operacionais sem avaliar acesso.
- Trate sinais de localização como dados sensíveis ao contexto: controle acesso, retenção e exposição.

**Estado da documentação:** revisão de 30/11/2026 baseada no código publicado e nos contratos versionados. A lista de rotas é um panorama, não substitui a especificação da versão implantada. Alterações exclusivas da VM são sinalizadas separadamente; homologação real permanece necessária.


## CI de distribuição privada Android

O workflow [Verificar assinatura Android da distribuição privada](https://github.com/pethersonzada/bevans-backend/actions/workflows/assinatura-distribuicao.yml) **não publica APK**. Ele roda em PRs e pushes na `main` quando mudam `scripts/updates/**` ou o próprio workflow, instala ferramentas Android e executa testes de assinatura com chave descartável. Não contém a chave de produção e não substitui homologação de APK real.

**Publicação:** o backend fornece contratos e serviços para a distribuição privada do BeVans. O APK é compilado, assinado e disponibilizado pela infraestrutura Oracle seguindo o [README do frontend](https://github.com/pethersonzada/bevans-frontend#publicação-android-padronizada-distribuição-privada) e seu runbook. Antes de liberar uma versão, conferir compatibilidade de manifesto, checksums, autenticação, certificado, `versionCode`, disponibilidade do endpoint e instalação de atualização em dispositivo.

**Falhas:** bloquear a liberação se os testes de assinatura ou contrato falharem; preservar a versão anterior e verificar logs do serviço/manifesto sem expor tokens. Não criar GitHub Releases de APK neste repositório, não automatizar commits nem substituir certificados. Alterações em distribuição por PR, com autoria e committer `pethersonzada`.


## Operação de release e backup

Este backend não publica APK Android. A distribuição do BeVans é privada na Oracle; o procedimento de Android está no [README do frontend](https://github.com/pethersonzada/bevans-frontend#publicação-android-padronizada-distribuição-privada). Os workflows deste backend validam testes, integração, assinatura da distribuição e ensaio de backup PostgreSQL. Não transformar um check em deploy automático. Antes de qualquer implantação do backend, preservar banco, configuração, credenciais de serviços e chave do manifesto separadamente do APK; confirmar restauração e seguir o runbook existente. Tokens, senhas e arquivos privados devem ficar no cofre privado do proprietário, nunca no Git.

## Credenciais e continuidade de publicação

Consulte [o procedimento de credenciais e recuperação](docs/credenciais-e-publicacao.md) e [AGENTS.md](AGENTS.md) antes de publicar ou migrar nomes de Secrets/Variables. Referências legadas permanecem compatíveis durante a transição. Nenhuma troca de chave ou remoção de credenciais faz parte da padronização de nomes.
