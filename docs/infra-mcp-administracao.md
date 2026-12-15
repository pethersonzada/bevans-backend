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

Não estão implementados nesta revisão: restart/deploy/rollback
do backend, reload/alteração do Nginx, renovação TLS, edição de configuração
efetiva ou atualização do próprio MCP. A identidade da unit Java e o modo
de inicialização precisam ser comprovados; a restauração deve ser validada antes
da migration. Atualização futura do MCP deve ter assinatura de confiança
externa, hash, teste de autenticação negativo/positivo e rollback, sem modificar
broker, policy, sudoers, systemd ou a própria chave de confiança.

Nenhum segredo no Git/saída. Nenhuma publicação Android autorizada por esta PR.
