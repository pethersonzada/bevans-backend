# Notificações operacionais — etapa 09 backend

Aplicar 033-notificacoes-operacionais.sql após 031/032 e antes do novo JAR.
A migration acrescenta mensagem opcional ao outbox e observação persistida
da parada no destino; não armazena histórico de coordenadas.

Gatilhos na transação de origem, distribuição pelo outbox após commit:
- PRESENCA_ALTERADA: motorista titular, somente mudança efetiva dos sentidos
  confirmados em /rota/confirmar ou planejamento da volta durante a ida.
  Nome e totais de passageiros distintos aprovados na turma e data, separados
  por ida/volta. Repetição do mesmo estado não gera novo evento. Contexto
  PRESENCA_TURMA identifica o vínculo aprovado, não o endereço.
- ALTERACAO_EMBARQUE_TARDIO, ALTERACAO_ENDERECO, ALTERACAO_CANCELAMENTO:
  motorista titular, somente pedido novo e ainda pendente.
- ALTERACAO_APROVADA/RECUSADA: passageiro solicitante, decisão efetiva,
  inclusive cancelamento aprovado; contexto ALTERACAO_VIAGEM identifica
  a solicitação. Repetição idempotente não gera outro aviso.
- VIAGEM_INICIADA: infraestrutura existente, snapshot de participantes
  confirmados e vínculo aprovado; texto distingue ida/volta.
- VAN_APROXIMANDO: viagens de turma, ETA individual do ponto de embarque
  ou desembarque, uma parada anterior OU etaMinSegundos <= 300. GPS
  atualizado, precisão <= 35 m, revalidação na distribuição e envio,
  validade de 30 s do evento. Não alerta sobre ETA ao destino coletivo.
  Chave única por operação/registro; a revogação/reinserção preserva
  o registro. Substitui os três avisos sucessivos de distância para
  viagens; excursões mantêm comportamento anterior. Se uma entrega
  expirar, não rearma automaticamente a aproximação naquela viagem.
- LEMBRETE_ENCERRAMENTO: motorista titular, mais de 900 s de fixes
  aceitos consecutivos, intervalo <= 15 s, precisão <= 35 m, velocidade
  <= 0,5 m/s e distância ao destino oficial + precisão <= 150 m.
  Lacuna, movimento, GPS inadequado ou revisão reinicia a observação.
  Revalida viagem aberta e condição recente antes de entregar. Uma chave
  por viagem, sem encerramento automático.

A preferência push operacional e os vínculos continuam obrigatórios.
Revalidação na distribuição, reserva e imediatamente antes de enviar,
sem manter lock do banco durante HTTP. Firebase usa tag Android e
collapse-id APNs por notificação, validade de 60 s e visibilidade privada
Android. Não se garante exatamente uma entrega física do FCM (timeout,
reenvio, logout após envio ou entrega a múltiplos dispositivos); a
deduplicação persistente é do evento/inbox, e os dispositivos devem
limpar avisos ao sair da conta e validar a sessão ao abrir o aplicativo.

Worker mantém configuração app.notifications.worker.enabled e intervalo
app.notifications.interval-ms (default 5000); app.push.enabled deve estar
ativo e Firebase configurado para entrega externa. Não ativar em testes.
O outbox é gravado imediatamente, mas a latência da entrega depende da
fila, worker e provedor. Nenhum HTTP Mapbox, nenhuma mudança nativa.
Onboarding de permissões, lembretes locais e sugestão de partida ficam
para a integração frontend. Sem deploy nesta etapa.

### Validação do envio após cancelamento

O worker reserva a entrega e confirma a autorização imediatamente antes de enviar ao provedor push. Para notificações `VIAGEM_INICIADA`, a confirmação exige que a viagem continue em `EM_ANDAMENTO`. Uma entrega reservada antes do cancelamento é marcada como `CANCELADA` com resultado `SEM_AUTORIZACAO`, inclusive em retentativas. O aviso terminal `VIAGEM_CANCELADA` continua elegível, sujeito às demais regras de autorização. A verificação ocorre no backend e não depende de o aplicativo estar aberto.

Regressão: `OperacaoIntegrationTest#pushDeInicioReservadoAntesDoCancelamentoNaoPodeMaisSerEnviado`. O teste simula uma entrega já reservada, cancela a viagem e verifica a recusa do início e a autorização do aviso terminal.
