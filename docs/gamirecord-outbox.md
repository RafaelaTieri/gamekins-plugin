# Outbox GamiRecord do Gamekins

Documento vigente para a integração **Gamekins + GamiRecord**. A prova antiga com
GamAPI é preservada em [gamapi-outbox.md](gamapi-outbox.md), mas seus diretórios,
classes, UUIDs e resultados não são migrados nem reutilizados nesta versão.

## Captura e dados

PublisherUtil.checkSolved chama GamiRecordCompletionRecorder.checkAndComplete para
os sete tipos suportados. O verificador original determina a conclusão; o recorder
reserva completionId aleatório e captura um GamiRecordCompletionSnapshot.
GameUserProperty.recordGamiRecordCompletion grava a transição e a origem no mesmo
snapshot do usuário, sob seu monitor. Não há concessão local de pontos.

A origem contém IDs de usuário/job, contexto e payload congelado. Quando os dados
necessários ao mapper faltam, statementJson pode ser nulo e blockedReason explica
o impedimento. A mesma identidade é mantida até a primeira materialização válida.

## Caminho e isolamento

O arquivo é **<job.rootDir>/gamirecord/pending-events.json**.
XApiPendingEventStore não procura, copia, converte nem remove diretórios históricos.
Jobs novos e configurações novas são necessários. Não há aliases XStream para o
pacote anterior. Tipos genéricos XApiPendingEventStore/PendingXApiEvent permanecem
no novo pacote org.gamekins.gamirecord.

O snapshot da fila tem version=1, lista events e nextPublishAt. Cada evento contém
completionId, statementId, statementJson, status e nextAttemptAt.
PENDING indica aceitação ainda não confirmada localmente; SENT é preservado para
deduplicação. O registro repetido exige mesmo UUID e mesmo JSON; conflitos são rejeitados.

AtomicFileWriter grava arquivo temporário e confirma por commit. Cada operação relê
o snapshot sob lock compartilhado pelo caminho canônico, num único JVM. Corrupção ou
versão inválida preservam o arquivo e bloqueiam operações; somente arquivo ausente
significa fila nova. A nova implementação não modifica uma fila antiga, mesmo inválida.

## Identidade e entrega

O UUID deriva de org.gamekins.gamirecord:challenge-completed:v1:<completionId> para
Method Coverage e v2 para os demais tipos, usando UUID.nameUUIDFromBytes.
v1/v2 são identidades internas atuais, não aliases do contrato antigo nem versão xAPI
no JSON. Nomes, e-mails e campos mutáveis não são a identidade da ocorrência.
O publicador envia o JSON salvo, sem regenerá-lo.

A origem só é copiada à fila depois de confirmar User.save. Origem e fila são arquivos
distintos; a origem durável repara a janela entre as gravações, sem transação distribuída.
Antes do primeiro snapshot confirmado, um encerramento pode perder a transição em memória.

## Trabalho periódico e falhas

GamiRecordSourceReconciliation é AsyncPeriodicWork com nome
**Gamekins GamiRecord source reconciliation**, atraso inicial e recorrência de 60 s.
Primeiro reconcilia origens, depois publica filas, independentemente de novos builds.
A recorrência não é limite máximo de latência. O ciclo é sequencial e tem lote de
até dez eventos por job. Não há rede no caminho síncrono de captura.

| Condição | Resultado |
| --- | --- |
| HTTP 2xx e commit local | SENT |
| Rede, timeout e 500 | PENDING, espera mínima de cinco minutos |
| 4xx, inclusive 400/409 | PENDING, mínimo de uma hora |
| 429 | Adiamento do evento e pausa do job, respeitando Retry-After válido |
| 503 com Retry-After | Também pode pausar o job |
| Resposta perdida após aceite | Pode reenviar exatamente o mesmo JSON/UUID |
| Falha ao confirmar SENT | Pode reenviar no próximo ciclo |
| Falha de disco/conflito | Origem/fila retidas e mensagem no listener |

O cliente tem timeout de conexão de 5 s e de POST de 10 s. Aceitar 2xx não valida
o corpo nem comprova recompensa; consultar os registros da GamiRecord é necessário.
A entrega é **ao menos uma vez após a persistência da origem**, dependente da
continuidade do worker e recuperação das falhas. Idempotência da recompensa é
responsabilidade do servidor e depende da estabilidade do UUID.

## Operação e testes

Inspecione a fila somente em leitura. Não gere UUIDs novos para reenvios, não
redefina SENT e não importe XML/JSON antigos. Os logs usam [Gamekins GamiRecord],
com IDs e status, sem expor o payload/e-mail. Cache de consultas da UI não controla
a publicação. Não há limite de tentativas, retenção automática, dead-letter queue,
sentAt, contador persistido de tentativas ou suporte a múltiplos controladores.

Renomear/mover jobs exige cuidado porque a origem referencia jobFullName. Nunca
reutilize o JENKINS_HOME histórico para validar esta refatoração.
Os testes de configuração, persistência, concorrência e HTTP controlado são descritos
nas [notas da integração](gamirecord-integration.md#testes-e-compilação).
