# Administração BeVans Oracle — fronteira local v1

O endpoint existente, Auth0, Nginx e servidor Python permanecem como estão. O broker
separado usa socket Unix root-owned; não tem shell genérico, SQL livre, caminhos
arbitrários, comandos sudo ou escrita em código/units/credenciais. O peer precisa
pertencer ao cgroup exato de bevans-infra-mcp.service e ao grupo do socket.
Não basta autenticação genérica: registrar admin_adapter somente após validar
o proprietário no dispatcher Auth0. A autorização deve ser calculada pelo
servidor, nunca a partir de um parâmetro enviado pelo cliente.

O bootstrap recebe o SHA revisado, roda testes e instala apenas componentes
inativos. Guarda cópia root-only do server.py atual e retorna contrato estrutural
sem literais de configuração. Não altera Auth0, Nginx, serviço ou banco, não
adiciona SupplementaryGroups, não inicia socket, não recarrega systemd. Repetição
com broker ativo é recusada; units existentes divergentes não são substituídas.
A integração final precisa da inspeção do dispatcher real e do subject/scopes
Auth0 autorizados; não há fonte versionada dessa implementação ainda.

Operações implementadas: estado systemd, resumo de logs sem mensagens/PII,
flags/configuração permitidas, certificado HTTPS, nginx -t, leitura/escrita CAS
de plano JSON isolado, criação de backup PG14 com snapshot pelo helper existente,
ensaio de restauração isolado (contagens, schema, índices), consulta de jobs.
Backup e ensaio são jobs systemd com ID persistido, memória/tempo limitados,
sem retorno de dados do banco; reserva de disco e memória obrigatórias.
A memória de ensaio exigida é 384 MiB disponíveis; a VM não deve sofrer OOM
para cumprir uma etapa. Retenção automática de backups não foi habilitada.

Não confundir plano de deploy com autorização ou implantação. Migration 039 tem operação específica implementada, desligada por padrão na
política root-only. Exige identidade de banco fixada, backup recente e prova de
restauração correspondente, ausência das duas tabelas e guarda transacional de
operações em andamento. Não há SQL fornecido pelo cliente. Os estados de viagem
não reconhecidos bloqueiam a aplicação. A política deve ser habilitada apenas na
janela aprovada depois de conferir o schema real.

Operações críticas implementadas mas bloqueadas sem chave pública RSA externa
root-only (approval-public.pem): reload Nginx com hash da configuração, renovação
de certificado Certbot existente sem force, desligamento do publicador por CAS,
restart/deploy/rollback de backend gerenciado, atualização do server.py não
privilegiado. Tickets têm ação/parâmetros exatos, expiração <=15 min, assinatura
SHA-256 RSA e nonce consumido. Nenhum ticket pode editar units, sudoers, broker,
chave de aprovação, policy ou abrir shell. Não criar a chave privada na VM.
Não confundir chave de aprovação com Android/manifesto/transporte.

Deploy só aceita JAR root-owned previamente preparado no caminho fixo, SHA-256
aprovado, CI obrigatório da main verificado pela API pública e unit nonroot
exata com NoNewPrivileges. Lock de viagens/excursões durante parada, health /health
e retorno ao JAR anterior em falha. O marker durável e ExecStopPost tentam
recuperar a versão anterior se o worker for interrompido; qualquer marker residual
bloqueia novos jobs. Queda de energia ou falha do próprio systemd ainda pode
exigir recuperação externa; não alegar rollback garantido nessas condições.
Não faz downgrade de schema. Se o backend
não estiver gerenciado na unit/caminho conhecidos, para sem matar processo.
Transferência privada do JAR a esse staging e adoção de serviço manual ainda
precisam da identidade real; não instalar unit inventada.

Self-update só substitui server.py não privilegiado de hash anterior exato por
código assinado, com unit DynamicUser/NoNewPrivileges e hash da unit. Teste
anônimo negativo antes/depois, confirmação positiva pelo owner em 90s e rollback
em falha. O broker privilegiado não pode atualizar a si próprio ou ampliar
permissões. A assinatura externa é a fronteira de confiança da atualização.
Não habilitar antes de conferir o dispatcher Auth0 real e trust key. Testes
sintéticos não comprovam funcionamento em produção.

Edição arbitrária de arquivos/configuração, shell/SQL livre, alteração de Nginx,
permissões e credenciais não são oferecidas. A integração do dispatcher e a
ativação da unit/socket permanecem pendentes até a inspeção segura da fonte.
A instalação inicial não ativa nada e conserva o MCP atual. Nenhuma publicação
Android autorizada por esta PR.
