# Eventos xAPI pendentes

> Histórico: este documento descreve a prova anterior com **GamAPI**, atualmente
> denominada **GamiRecord**. Seus resultados e configurações não foram migrados.
> Para a implementação vigente, consulte [Gamekins + GamiRecord](gamirecord-integration.md).

> Leitura vigente (27/11/2026): este guia preserva a sequência histórica de implementação.
> Trechos de etapas iniciais sobre Method Coverage exclusivo, score local ativo e coluna
> de pontos globais não descrevem a versão atual. Consulte a [consolidação técnica](gamapi-tcc-technical-report.md)
> para os sete tipos, recompensas exclusivamente GamAPI e os resultados da regressão final.

> **Política vigente após a Etapa 4 da refatoração de recompensas (26/11/2026):**
> conclusão e origem xAPI continuam no mesmo snapshot do usuário, porém não há
> concessão de pontos ou achievements locais. O campo `score` é histórico congelado;
> `addScore`/`getScore` foram descontinuados explicitamente. As descrições abaixo
> sobre pontos locais registram etapas anteriores, não a política atual.
> Identidade, JSON, outbox e transporte permanecem inalterados. Veja
> [a política e os testes da migração](gamapi-reward-migration.md#etapa-4--corte-das-recompensas-locais).

> **Ampliação da Etapa 5 da refatoração de recompensas (27/11/2026):**
> o fluxo descrito para origens/outbox agora também captura Class Coverage, Line Coverage,
> Branch Coverage, Test, Build e Mutation. Method Coverage conserva o contrato/UUID v1;
> os demais usam identidades v2 e snapshot de valores, sem pontos locais.
> Falta de IRI por tipo deixa a origem bloqueada recuperável. Smell não é exportado
> porque o provedor atual não distingue análise saudável de lista vazia com erros;
> Dummy continua excluído. A outbox permanece no formato v1 e o transporte não mudou.
> Veja o escopo, as configurações e as garantias em [gamapi-reward-migration.md](gamapi-reward-migration.md).

## Implementação desta etapa

`XApiPendingEventStore(job)` usa exclusivamente o diretório do job no controlador:
`<job.rootDir>/gamapi/pending-events.json`. Para jobs comuns, fica sob
`$JENKINS_HOME/jobs/<job>/`; pastas e branches seguem a estrutura nativa do Jenkins.
O nome lógico do projeto não é convertido em caminho. Não são armazenados objetos
Jenkins, desafios ou credenciais. O JSON contém os dados do ator exigidos pelo xAPI;
o arquivo deve receber a mesma proteção de acesso e backup do JENKINS_HOME.

Cada registro contém `completionId`, `statementId`, `statementJson`, status
`PENDING` ou `SENT` e `nextAttemptAt` (próxima tentativa em milissegundos Unix).
O snapshot também contém `nextPublishAt`, uma pausa para o job inteiro.
Arquivos anteriores sem esses campos continuam sendo lidos, com valor padrão zero.
O JSON original é preservado exatamente, incluindo espaços:
não é recalculado quando e-mail, configuração, desafio ou status mudam.
O armazenamento verifica a estrutura do arquivo, unicidade e UUID do statement;
não substitui um validador completo do contrato xAPI. Deve receber a saída do mapper.

API do armazenamento:

```kotlin
val store = XApiPendingEventStore(job)
store.register(completionId, statementJson)
val record = store.find(completionId)
val pending = store.pending()
// Somente após confirmação de aceitação pela GamAPI:
store.markSent(completionId)
```

O chamador fornece uma identidade globalmente única por conclusão e deve reutilizá-la
em todas as tentativas. O armazenamento não consegue reconhecer duas conclusões a
partir de objetos Challenge e não inventa UUIDs a cada chamada. A identidade fica
gravada junto ao payload. Uma nova instância do armazenamento lê os mesmos registros
do disco, sem precisar reconstruir o evento ou executar o mapper após o reinício.

Um registro repetido com o mesmo `completionId` e exatamente o mesmo JSON retorna
o registro existente, inclusive se estiver `SENT`. Um payload diferente para a mesma
conclusão, ou o mesmo `statementId` para outra conclusão, causa erro explícito.
`SENT` é retido para impedir que reenvios recriem pendências; não há limpeza automática.
Uma identidade nova para a mesma conclusão lógica não pode ser detectada aqui.

Cada operação relê o arquivo sob um lock compartilhado entre instâncias no mesmo
JVM, identificado pelo caminho canônico. A tabela de locks tem tamanho limitado;
colisões nela apenas serializam operações, sem misturar dados dos jobs.
O lock engloba leitura, verificação de duplicação e gravação, evitando perda de
atualizações entre threads. Isso pressupõe um único controlador Jenkins; dois
processos escrevendo no mesmo JENKINS_HOME não são suportados. Não renomeie ou mova
um job simultaneamente às operações; abra novamente o armazenamento após uma mudança
de diretório. A exclusão do job também exclui seu armazenamento.

As gravações usam `hudson.util.AtomicFileWriter`: escrita em arquivo temporário,
commit e abort/limpeza no finally. A resistência a falhas físicas e a atomicidade do
rename dependem das garantias do sistema de arquivos e do utilitário Jenkins.
Arquivos temporários de uma interrupção não são tratados como registros confirmados.
O snapshot inteiro é regravado; custo e tamanho crescem com o histórico, aceitável
para este escopo, mas exigirão outra estratégia de retenção para uso prolongado.

Falhas de leitura, escrita e commit propagam `IOException`. Dados corrompidos ou uma
versão desconhecida bloqueiam operações, sem apagar ou substituir o arquivo por uma
fila vazia. Apenas a ausência do arquivo significa uma fila nova. Os erros de formato
não incluem o JSON, nome ou e-mail. Não há logging de payloads.
Uma exceção pode ocorrer mesmo depois de o sistema de arquivos confirmar o commit;
nesse caso, consultar/repetir com a mesma identidade recupera o registro sem duplicá-lo.

## Fluxo original e captura implementada

Em `PublisherUtil.checkSolved()`:

1. `challenge.isSolved()` testa a condição e, em MethodCoverageChallenge, altera `solved`.
2. `GameUserProperty.completeChallenge()` adiciona aos concluídos e remove dos atuais,
   em memória, sem salvar o usuário.
3. `GameUserProperty.addScore()` atualiza o estado de pontuação em memória.
4. `EventHandler.addEvent()` adiciona o evento a uma CopyOnWriteArrayList e inicia
   uma thread. ChallengeSolvedEvent.run() não faz nada; essa lista não é persistente.
5. `checkUser()` continua outras operações e depois chama `user.save()`. O IOException
   desse salvamento é capturado e impresso, sem rollback ou repetição transacional.

Outros caminhos de geração também podem salvar o usuário antes desse salvamento
final; não existe uma fronteira transacional única para a conclusão.
As listas de desafios e pontos estão no estado persistido de GameUserProperty,
vinculado à configuração do usuário, não ao arquivo do job.
Nem ChallengeSolvedEvent nem Challenge têm uma identidade persistente de conclusão.
O instante de criação tem precisão de milissegundos, o instante de resolução é mutável,
`equals()` compara o alvo do desafio e o instante do evento é recriado. O pseudônimo
UUID de GameUserProperty identifica o usuário, não uma conclusão.

Agora `PublisherUtil.checkSolved()` consulta `GamApiCompletionRecorder` antes do caminho
original. Apenas desafios ativos `MethodCoverageChallenge`, com `GamApiJobProperty.enabled`
no job do build, usam a captura. Desafios não suportados, DummyChallenge e integração
desabilitada mantêm a lógica original. Desafios de quests ou desafios armazenados não
são importados por esta captura. Não há varredura retroativa de conclusões antigas.

A captura implementa esta ordem:

1. Sob `synchronized(user)`, confirma que a instância ainda pertence à lista de desafios
   ativos e chama a implementação original de `isSolved()`. Isso evita processar uma
   referência obsoleta de um build concorrente. O alvo comparado por `equals()` não é
   utilizado como identidade da conclusão.
2. Para uma conclusão nova, reserva um UUID aleatório e tenta executar o mapper.
3. No mesmo monitor, acrescenta um `GamApiCompletionSource` ao GameUserProperty,
   move aquela instância para a lista de concluídos e soma o valor original de
   `challenge.getScore()` ao estado de pontuação. O cálculo original de `getScore()`
   e o comportamento de MethodCoverageChallenge não foram alterados.
4. Chama `user.save()`. Este método do Jenkins também é sincronizado no usuário,
   portanto nenhum outro `user.save()` pode serializar o meio dessa transição.
   Conclusão, pontos e registro de origem são gravados no mesmo `config.xml` do usuário.
5. Só após a confirmação do snapshot, registra o JSON na fila por job. A emissão do
   ChallengeSolvedEvent original continua sendo feita pelo PublisherUtil.

Cada origem contém `completionId`, ID do usuário, nome completo do job, projeto,
branch, referência persistida ao desafio concluído, as três IRIs capturadas e o JSON.
Os registros ficam em GameUserProperty dentro de
`$JENKINS_HOME/users/<diretório-do-usuário>/config.xml`, não na configuração do job.
Não há identidade derivada de timestamps, índices de lista, e-mail ou nomes mutáveis.
Usuários antigos começam com a coleção vazia; os desafios históricos não geram origens.

### E-mail ausente e erros de mapeamento

Uma origem com `statementJson == null` significa que o mapeamento está bloqueado.
A conclusão e os pontos continuam sendo registrados, juntamente com o UUID reservado,
o desafio e as IRIs originais. A falha é visível no listener sem imprimir nome, e-mail
ou payload. Não é inventado um endereço de e-mail e nenhum JSON inválido é enfileirado.

A reconciliação tenta mapear as origens bloqueadas. Por exemplo, após corrigir o
e-mail do usuário Jenkins, usa a mesma identidade e o contexto salvo. O primeiro JSON
disponível é persistido no usuário antes de chegar à fila. Até esse primeiro mapeamento,
os dados do ator vêm do cadastro atual do usuário; não é possível reconstruir um e-mail
que não existia na conclusão. Depois de preenchido, o JSON nunca é recalculado,
mesmo que o cadastro ou a configuração do job mudem. Uma falha permanente de mapeamento
exige corrigir sua causa; a origem fica bloqueada e visível nos logs de reconciliação.

### Recuperação e limites de consistência

`GamApiSourceReconciliation` é um `AsyncPeriodicWork` do Jenkins, com primeiro ciclo
um minuto após o agendamento inicial e recorrência de um minuto. Ele enumera apenas
origens existentes, encontra o job pelo nome salvo e chama `reconcile()`. Também é
possível chamar esse método diretamente com GameUserProperty e Job. Jobs ausentes
ou desabilitados não recebem cópias; as origens permanecem disponíveis para recuperação.
A mesma rotina agora executa a publicação HTTP **depois** da reconciliação de todas
as origens, conforme a seção de envio abaixo. A captura chamada durante o build
continua sendo exclusivamente local, sem utilizar GamApiClient.

As origens não são apagadas após a cópia. Reconciliar novamente reutiliza o mesmo
`completionId` e JSON, inclusive se o registro na fila já estiver `SENT`, sem duplicar
pontuação nem reabrir uma pendência enviada. O custo cresce com o histórico, pois a
rotina consulta novamente os registros; não há compactação ou política de retenção.

Há dois arquivos e **não há transação entre eles**. A origem durável é a autoridade:
se o usuário foi salvo e a fila falhou, ela será copiada novamente após o reinício.
Se a escrita do usuário falha, a captura mantém a transição completa em memória e
marca sua confirmação como pendente. Nenhum registro desse estado é enfileirado antes
de um novo `user.save()` confirmado. Outros salvamentos originais também incluem a
origem. A rotina periódica tenta confirmar o snapshot novamente; isso não recalcula
pontos nem cria outra identidade. `BulkChange`, que faria `User.save()` retornar sem
gravar, é detectado e tratado como salvamento ainda não confirmado.

Se o processo cair antes de qualquer salvamento bem-sucedido, tanto a conclusão local
quanto a origem daquela transição ainda não estão no disco; não foi criado um evento
isolado na fila. O desafio poderá ser avaliado novamente em um build futuro. Se houver
exceção depois do commit do usuário, o snapshot em disco já contém a identidade e o
JSON, e a recuperação os reutiliza. Os erros de I/O são registrados de forma explícita;
não se afirma que a conclusão foi persistida quando o salvamento falha.

Essas garantias cobrem a nova transição capturada e os salvamentos Jenkins que respeitam
o monitor de User.save(), em um único controlador. Não tornam transacionais todos os
outros mutadores antigos de GameUserProperty. Corrupção externa, perda de disco ou
backups inconsistentes dos arquivos não são resolvidos pelo mecanismo.
Os vínculos dos jobs usam seus nomes completos: renomear, mover, excluir ou reutilizar
um nome de job com origens existentes exige migração administrativa dessas origens;
não há migração automática nem detecção de reutilização de nome nesta etapa.
Resetar o Gamekins não revoga origens anteriores nem statements já enviados.

## Publicação HTTP implementada

`GamApiEventPublisher` é chamado pelo mesmo `GamApiSourceReconciliation`; não há
outro scheduler nem thread criada por conclusão. Cada ciclo primeiro reconcilia as
origens e depois enumera os jobs do Jenkins, incluindo jobs com fila existente mas
sem origens atualmente carregadas. Para cada job habilitado, considera somente
registros `PENDING` cujo horário de tentativa tenha chegado e cujo job não esteja pausado.

O publicador usa a URL base atual de GamApiJobProperty e passa o `statementJson`
salvo diretamente a GamApiClient. Não chama o mapper nem reconstrói o evento.
Somente um retorno HTTP 2xx autoriza `markSent()`. O corpo da resposta não é usado
como confirmação adicional nem é impresso. HTTP 409 não é tratado como sucesso.
GamApiClient continua retornando o corpo de respostas 2xx, mas agora lança
`GamApiHttpException` com status e Retry-After para respostas não 2xx, sem incluir
o corpo na mensagem da exceção. Timeouts e falhas de conexão continuam sendo IOException.

O processamento é sequencial, com no máximo **10 tentativas por job por ciclo**.
Uma tabela limitada de locks de publicação é compartilhada entre instâncias do
publicador. Para o mesmo caminho canônico do job, um segundo ciclo em andamento
é ignorado, sem esperar. Colisões na tabela podem apenas adiar outro job.
Nenhum monitor do usuário ou lock da fila fica retido durante a requisição HTTP;
builds podem continuar registrando conclusões e acrescentando eventos à fila.
O AsyncPeriodicWork original também evita sobrepor suas próprias execuções.
Jobs são processados sequencialmente; a duração total depende da quantidade de jobs,
tentativas e timeouts. Um ciclo longo pode adiar o seguinte, sem bloquear a thread do build.

### Política persistente de reenvio

| Resultado | Status local | Próxima tentativa |
| --- | --- | --- |
| HTTP 2xx e status salvo | SENT | Nenhuma |
| Falha de conexão, timeout, 3xx ou 5xx | PENDING | Após pelo menos 5 minutos |
| HTTP 400, 401, 409, 422 e demais 4xx, exceto 429 | PENDING | Após pelo menos 1 hora |
| HTTP 429 | PENDING | Pausa do job por pelo menos 5 minutos ou Retry-After, se posterior |
| HTTP 503 com Retry-After | PENDING | Pausa do job por pelo menos 5 minutos ou Retry-After, se posterior |
| HTTP 2xx, mas falha ao salvar SENT | Ainda recuperável | Pode repetir no próximo ciclo, se o disco ainda indicar PENDING |

Retry-After aceita segundos não negativos ou uma data HTTP. Valores inválidos ou
fora do intervalo representável são ignorados em favor do intervalo padrão.
A pausa por 429/503 é persistida no snapshot do job e se aplica também a eventos
acrescentados depois da resposta. O ciclo desse job para ao receber essa indicação;
os demais jobs podem continuar. A pausa é por job, não uma limitação global de todos
os jobs que eventualmente compartilhem o mesmo endpoint.

Nos outros erros, o ciclo continua com os demais eventos quando o armazenamento
permite. Isso evita que um statement rejeitado impeça o envio de outros.
Registrar novamente a origem não limpa a espera: a fila preserva a metadata de
reenvio do registro existente. Desabilitar a integração não apaga os eventos nem
seus horários. Depois de reabilitar ou reiniciar, o processamento respeita os horários
persistidos. Alterar a configuração também não antecipa uma tentativa já adiada.
A habilitação é verificada no início e antes de cada envio. Desabilitar o job não
cancela uma requisição já em andamento; se ela retornar 2xx, sua confirmação local
ainda é persistida, e os próximos envios são interrompidos.
Os intervalos dependem do relógio do controlador; não há backoff exponencial,
limite máximo de tentativas, descarte de erros permanentes ou interface de desbloqueio.
Rejeições permanentes exigem corrigir os dados/configuração e aguardar a elegibilidade.

Se a escrita da espera falhar, isso é registrado sem sinalizar persistência bem-sucedida;
uma nova tentativa poderá ocorrer no ciclo seguinte. Não existe loop imediato de reenvio.
Os timeouts existentes são de 5 segundos para conexão e 10 segundos por requisição.
Interrupções preservam a flag de interrupção e encerram o ciclo sem confirmar o evento.
Os logs usam apenas UUID do statement, status HTTP e categorias de falha; não incluem
JSON, corpo de resposta, endereço de e-mail, URL ou mensagem arbitrária da exceção.

### Garantias reais de entrega

Eventos persistidos podem receber tentativas repetidas. Se a GamAPI processar o
statement e a resposta se perder, ele permanecerá pendente e será reenviado com o
mesmo UUID e JSON. O mesmo vale para uma queda entre o HTTP 2xx e o commit de SENT.
Se a escrita de SENT tiver sido efetivada apesar de uma exceção, a próxima leitura
reconhece o status salvo e não envia novamente. A idempotência do processamento
remoto depende da GamAPI; isto **não é entrega exatamente uma vez**.
Indisponibilidade permanente, erros de validação não corrigidos, integração desabilitada
ou perda/corrupção de disco podem impedir a entrega. Continuam valendo as limitações
de origem, nomes de jobs, retenção e controlador único descritas acima.

Os testes usam servidor HTTP de loopback ou transporte simulado, sem depender da
GamAPI real. Exercitam confirmação, erros HTTP, timeouts, conexão perdida, reenvio
idêntico, falha ao gravar SENT, pausas duráveis, concorrência e compatibilidade dos
arquivos anteriores. O publicador não consulta ranking, pontos ou insígnias;
a leitura de pontos da Etapa 5 é independente dele.

## Etapa 5: leitura de pontos na interface

O leaderboard existente do job mantém sua coluna `Score`, contagens e ordenação
originais. Quando GamApiJobProperty está habilitada, uma coluna adicional
`GamAPI points` apresenta a pontuação externa. Ela não alimenta o ranking local,
o total das equipes, a conclusão de desafios ou qualquer persistência de eventos.
Não há tela nova nem visualização de leaderboard ou insígnias da GamAPI nesta etapa.

A consulta real confirmada é:

```text
GET <baseUrl>/statements/points/accumulated?mbox=<mbox-codificado>
HTTP 200
{"points": 4}
```

O controller `StatementsController` retorna `{ points: number }`. O caso de uso
`GetAccumulatedPointsUseCase` soma a extensão `https://gamapi.dev/extensions/points`
dos statements earned-points daquele ator. Esse endpoint **não recebe projeto**:
o resultado é acumulado entre todos os projetos. O valor não deve ser interpretado
como um score externo exclusivo do job. Aceitam-se números JSON finitos, inclusive
zero e valores fracionários; não se presume que o contrato só permita inteiros.

O GamApiClient acrescenta apenas um GET ao contrato existente; o envio POST não foi
alterado. A identidade usa `Mailer.UserProperty.address.trim()` e o prefixo `mailto:`,
exatamente como o mapper para um endereço configurado. A leitura da UI exige também
`hasExplicitlyConfiguredAddress()`: o Mailer pode inferir um endereço a partir do
login/sufixo padrão, o que não é tratado como cadastro explícito. O envio existente
não foi alterado; perfis que dependam de endereço inferido precisam configurar seu
e-mail para habilitar esta leitura. O mbox completo é codificado no parâmetro da consulta.
Se o e-mail do perfil mudar, a consulta passa a representar o novo mbox; históricos
de endereços antigos não são unidos automaticamente, e statements persistidos não
são reescritos.

### Execução, cache, estados e permissões

A renderização inicial da página não consulta a GamAPI. O JavaScript dedicado chama
o endpoint de leitura do LeaderboardAction no próprio Jenkins, com o ID Jenkins do
participante. O servidor verifica `Job.READ`, confirma a participação no job e só
então resolve o e-mail e faz o GET externo. O navegador recebe apenas estado e texto,
sem mbox, resposta remota ou endereço da GamAPI. Não há consultas novas no caminho
de build, conclusão, reconciliação ou publicação de statements.

O GET tem timeout de 2 segundos por requisição; o timeout de conexão padrão do
cliente continua em 5 segundos, limitado pelo timeout total do GET. O navegador
permite até quatro consultas simultâneas e abandona uma consulta após 10 segundos.
O cache em memória dura 30 segundos e guarda no máximo 256 pares URL/mbox. Resultados
de indisponibilidade também são mantidos por esse curto intervalo para evitar
sobrecarga; consultas concorrentes da mesma chave compartilham a chamada.
Uma alteração de URL ou e-mail usa outra chave. A desabilitação é conferida antes
do cache. Não há persistência desse cache nem limpeza/alteração da fila xAPI.

| Situação | Apresentação |
| --- | --- |
| Resposta válida | Número retornado, formatado sem `.0` desnecessário |
| Número zero válido | `0` |
| Sem e-mail | `No email configured` |
| Timeout, rede, HTTP de erro ou JSON inválido | `Unavailable` |
| Carregamento inicial | `Loading...` |
| Integração desabilitada | Coluna e script ausentes; apresentação local original |

Não é reutilizado um valor de sucesso expirado durante uma indisponibilidade e não
é fabricado zero em caso de erro. Corrigir o serviço ou o cadastro permite nova
consulta após a expiração. Não há atualização contínua por polling: recarregar a
página dispara novas consultas, respeitando o cache.
O serviço não imprime URLs com mbox, e-mails, corpos HTTP ou mensagens remotas nos
logs. Jelly continua com escape por padrão, e o JavaScript usa `textContent`.
Leituras de usuários desconhecidos não criam cadastros; usuários fora do job não
podem ser consultados por esse endpoint. Views de pastas e totais de equipes não
ganharam pontos externos. Configuração por job continua sem herança de pastas.

### Contratos inspecionados para as próximas etapas

**Leaderboard:** `GET /projects/:projectId/leaderboard?limit=10` retorna
`{ projectId, projectName, leaderboard: [{ position, name, mbox, points }] }`.
O limite válido é inteiro entre 1 e 100. O caso de uso busca o projeto pelo ID de
persistência e exige projeto e aplicação ativos; correlaciona earned-points aos
statements completed com grouping correto para projeto e aplicação.

O parâmetro `projectId` é o identificador cadastrado, normalmente UUID, **não projectIri**.
Hoje a configuração Jenkins guarda somente a IRI. Será preciso acrescentar um campo
de ID validado, ou fornecer na GamAPI uma consulta de resolução IRI→ID. O controller
atual de configuração de projetos não oferece um GET de resolução. Não se deve
enviar uma IRI no lugar de UUID nem inferir esse ID pelo acumulado global de pontos.
Também será necessária uma política de visibilidade de nomes/mbox, tratamento dos
erros de projeto inexistente/inativo e uma apresentação que preserve o ranking local.

**Insígnias conquistadas:** `GET /badges/earned?mbox=mailto:...` retorna
`{ mbox, total, badges: [{ badgeIri, name, description, earnedAt, statementId,
triggerStatementId, projectIri, applicationIri }] }`. O caso de uso exige mbox válido,
deduplica por projeto/IRI da insígnia e prioriza textos pt-BR, depois en-US.
Campos textuais, timestamps e contexto podem ser nulos. O endpoint é por ator:
será necessário filtrar o projeto/aplicação pelas IRIs configuradas e definir como
tratar registros antigos sem contexto. Esse retorno não inclui `imageUrl`; exibir
imagens exigirá uma consulta adicional de metadados ainda não oferecida por esse GET.
Cache, permissões, escape de textos e estados de indisponibilidade precisarão ser
aplicados também a essas futuras visualizações. Nenhuma delas foi implementada aqui.

O ranking descrito acima passou a ser implementado na Etapa 6, abaixo. As observações
da Etapa 5 registram o estado anterior; insígnias continuam fora do escopo.

### Arquivos e validação da Etapa 5

Código de leitura/interface criado ou atualizado:

- `gamapi/GamApiClient.kt`: GET, timeout e validação do número retornado.
- `gamapi/GamApiPointsReader.kt`: estados, e-mail explícito, cache limitado e coalescência.
- `LeaderboardAction.kt`: flag da coluna e endpoint AJAX protegido por Job.READ.
- `util/ActionUtil.kt`: ID Jenkins do participante nos detalhes da tabela, mantendo
  a assinatura anterior do construtor para consumidores existentes e a ordenação local.
- `LeaderboardAction/index.jelly` e `scripts/GamApiPoints.js`: coluna condicional,
  carregamento assíncrono e apresentação segura dos estados.

Testes adicionados: `GamApiClientPointsTest.kt`, `GamApiPointsReaderTest.kt`,
`GamApiPointsUiTest.kt` e `src/test/js/gamapi-points.test.cjs`.
Foram executados:

```text
mvn -DskipTests compile
mvn -Dtest=GamApiClientPointsTest,GamApiPointsReaderTest,GamApiPointsUiTest,GamApiEventPublisherTest,XApiStatementMapperTest,ActionUtilTest -Djacoco.skip=true test
node --test src/test/js/gamapi-points.test.cjs
```

Resultado final: compilação aprovada, **69 testes JVM** e **3 testes JavaScript**
passaram, sem falhas ou skips. O JaCoCo foi desabilitado nos testes pela incompatibilidade
já identificada com dependências do HtmlUnit. A cobertura funcional incluiu GET,
validação do JSON, timeouts/HTTP/rede, cache/expiração/concorrência, e-mail ausente ou
inferido, permissões, escape, coluna desabilitada e preservação dos pontos locais.

Revalidação em 23/11/2026: os três comandos acima foram repetidos, com compilação
aprovada, 69 testes JVM e 3 testes JavaScript sem falhas. A consulta de leitura pelo
Jenkins em `/job/gamekins-demo/leaderboard/gamApiPoints?userId=gamekins-tester`
respondeu HTTP 200, estado `AVAILABLE` e texto `4`. Essa revisão não exigiu alterações
adicionais no código da integração nem uma nova conclusão de desafio.

O Jenkins de desenvolvimento foi reiniciado com o mesmo diretório work para carregar
as classes novas. A verificação real de `/job/gamekins-demo/leaderboard/` retornou
HTTP 200 e confirmou a coluna e a célula do participante. Seu endpoint de leitura
retornou `AVAILABLE` / `4`; o score local permaneceu 8, a origem permaneceu presente
e o hash do arquivo da fila não mudou. Essa verificação de HTML/endpoint complementa
os testes do comportamento JavaScript, sem afirmar uma inspeção visual em navegador.
Os endpoints reais de leaderboard e insígnias também responderam 200 às consultas
somente de leitura usadas para confirmar seus contratos.

As evidências do primeiro E2E estão preservadas em `docs/evidence/gamapi-e2e/`,
com índice no relatório `gamapi-e2e-report.md`. Não foram alterados nesta etapa
GameJobProperty.kt, a lógica de conclusão, os pontos locais, a persistência de
eventos ou o publicador automático. Não houve dependências ou commits novos.

## Etapa 6 — Ranking por projeto na interface

### Contrato e regras verificadas na GamAPI

`GET /projects/:projectId/leaderboard?limit=10` retorna:

```json
{
  "projectId": "12345678-1234-4234-8234-123456789abc",
  "projectName": "Example project",
  "leaderboard": [
    { "position": 1, "name": "Participant", "mbox": "mailto:participant@example.org", "points": 2 }
  ]
}
```

O controller ProjectsController oferece criação/associação, mas não resolução de IRI
para ID. GetProjectLeaderboardUseCase busca o projeto pelo ID e exige projeto e
aplicação ativos (404 se ausentes/inativos). O gateway lê todas as páginas de
statements `completed` e `earned-points` do Ralph. Entram na soma somente recompensas
com número finito não negativo, vinculadas por `context.statement.id` a uma conclusão
com grouping de projeto **e** aplicação corretos, e com o mesmo mbox. A identidade do
participante é o mbox, não o ID Jenkins. Ordenação: pontos decrescentes, desempate por
mbox; posições sequenciais, sem empates de posição. O limite padrão é 10, máximo 100.
O ranking não filtra exclusivamente MethodCoverageChallenge: reflete as recompensas
de todas as conclusões elegíveis que a GamAPI conhece nesse projeto.

### Configuração e compatibilidade

Em **job → Configure → Gamekins - GamAPI**, o novo campo **GamAPI project ID** recebe
o UUID de persistência retornado pelo cadastro do projeto na GamAPI. Não é a Project
IRI. O administrador deve selecionar o ID do mesmo projeto indicado pela IRI; não há
endpoint que permita ao plugin verificar automaticamente essa associação.

O campo é opcional, com `@DataBoundSetter`, mantendo o construtor anterior. Valores
preenchidos são aparados, normalizados para minúsculas e validados como UUID completo
no setter, descriptor e formulário. Persistem no config.xml do job. XML antigo sem
o campo resulta em null e continua compatível: publicação, pontos globais e desafios
permanecem funcionando, enquanto o ranking informa que falta configurar o ID.
O reader também valida valores carregados diretamente por XStream, que ignora setters.
Não há UUID de demonstração fixado no código. Nenhum segredo novo é necessário.

### Consulta e apresentação

`GamApiClient.getProjectRanking(projectId)` usa GET, limite 10 e timeout de 2 segundos.
Valida status, JSON estrito (sem chaves duplicadas/trailing tokens), ID correspondente,
nome do projeto, lista, posições, nomes, mbox e pontos finitos não negativos. Um JSON
vazio/incorreto ou ID diferente é falha, não um ranking vazio. A lista válida `[]`
é um resultado vazio. O cliente não retém mbox no DTO devolvido; nomes que sejam o
fallback de mailbox são substituídos por `Participant`. Nomes de exibição são texto.

`GamApiRankingReader` aplica habilitação/configuração do job antes de qualquer cache
ou HTTP. Cache em memória por URL base e projectId, TTL de 30 segundos, máximo de
256 entradas; inclui falhas para conter consultas repetidas. Requisições concorrentes
para a mesma chave são agrupadas por monitor. Jobs com URLs ou IDs diferentes não
compartilham resultados. Jobs apontando para o mesmo endpoint/projeto podem reutilizar
o mesmo resultado, sempre após verificar habilitação. O cache não persiste e não usa
os pontos globais nem os pontos Gamekins para calcular o ranking.

Na página **job → Leaderboard**, uma seção **GamAPI project ranking** aparece abaixo
das tabelas originais somente com integração habilitada. Exibe posição, participante
e pontos do projeto, top 10, sem alterar tabelas, score, comparadores ou ordenação local.
A distinção entre o acumulado global `GamAPI points` e o ranking por projeto fica
explícita. Participantes externos ao Jenkins também podem aparecer, pois são o ranking
real da GamAPI; não são criados usuários Jenkins nem links artificiais de perfil.

O HTML inicial não faz chamadas remotas. GamApiRanking.js consulta uma vez o endpoint
do job `leaderboard/gamApiRanking`, com cancelamento no navegador após 10 segundos.
O backend exige Item.READ inclusive no acesso direto à action. Nenhum parâmetro permite
ao navegador trocar o projeto/URL. A resposta contém apenas state, text e entries
(position/name/points), sem mailbox. O JavaScript usa criação de elementos e
textContent, sem innerHTML; cabeçalhos/caption e status aria-live oferecem contexto
acessível. A tabela fica oculta quando não há resultado válido. Sem JavaScript, uma
mensagem explica a necessidade. Não há consultas no build nem na reconciliação.

Estados: AVAILABLE, EMPTY, DISABLED, MISSING_PROJECT e UNAVAILABLE. HTTP 4xx (incluindo
404 de projeto/aplicação), 5xx, timeout, conexão e JSON inválido são UNAVAILABLE, com
mensagem discreta, sem corpo remoto ou informações pessoais nos diagnósticos. Não se
mostra sucesso anterior após expirar o cache durante uma indisponibilidade. A página
precisa ser recarregada para nova consulta; não há polling.

### Arquivos e limites

Criados: `gamapi/GamApiRankingReader.kt`, `scripts/GamApiRanking.js`,
`GamApiClientRankingTest.kt`, `GamApiRankingReaderTest.kt` e
`src/test/js/gamapi-ranking.test.cjs`.
Atualizados: `GamApiClient.kt`, `GamApiJobProperty.kt`, seu descriptor/config.jelly,
`LeaderboardAction.kt`, seu index.jelly, `GamApiJobPropertyTest.kt`,
`GamApiPointsUiTest.kt` e este documento. ActionUtil e GamApiPointsReader foram
inspecionados e permanecem inalterados nesta etapa.

A disponibilidade depende também do Ralph, pois a GamAPI calcula o ranking lendo
statements. O timeout pode exigir ajuste futuro em conjuntos muito grandes, com
melhoria de consulta na API. O UUID configurado exige que o administrador confira
projeto/aplicação/IRI; o retorno atual não contém essas IRIs para validação cruzada.
Não há paginação da UI, configuração de limite, sincronização de perfis ou insígnias.
Nenhuma alteração nas regras de recompensa, pontos locais, desafios, fila, publicação,
reconciliação ou GameJobProperty.kt foi necessária. Não há dependências ou commits novos.

### Testes da Etapa 6

Comandos executados em 23/11/2026:

```text
mvn -DskipTests compile
mvn -Dtest=GamApiClientRankingTest,GamApiRankingReaderTest,GamApiJobPropertyTest,GamApiClientPointsTest,GamApiPointsReaderTest,GamApiPointsUiTest,GamApiEventPublisherTest,XApiStatementMapperTest,ActionUtilTest -Djacoco.skip=true test
node --test src/test/js/gamapi-points.test.cjs src/test/js/gamapi-ranking.test.cjs
```

Compilação aprovada; execução final com **93 testes JVM** e **7 testes JavaScript**,
sem falhas, erros ou skips. Os testes não dependem da GamAPI real: usam HttpClient
simulado, servidor HTTP local e JenkinsRule/HtmlUnit. Incluem sucesso, ranking vazio,
zero real, 404/4xx/5xx, timeout/conexão, JSON incompatível, projeto incorreto,
configuração inválida/ausente, cache/expiração, separação entre URLs/projetos, integração
desabilitada, pontuação local, proteção de mailbox, escape de nomes, permissões,
formulário/persistência e XML anterior sem projectId.

A primeira execução expôs dois problemas corrigidos antes da execução aprovada:
o status em um parágrafo era interpretado pelo HtmlUnit como contendo a tabela
seguinte (substituído por div com fechamento explícito); o teste de migração tentou
ler XML de job com Jenkins.XSTREAM2, sem o alias `project` (corrigido para Items.XSTREAM).
Mantido o JaCoCo desabilitado pela incompatibilidade de instrumentação HtmlUnit
registrada na etapa anterior. A renderização JavaScript é testada separadamente com
DOM simulado; o teste Jenkins verifica HTML e o endpoint assíncrono.

### Validação real da Etapa 6

Em 23/11/2026 (horário de São Paulo), o Jenkins de desenvolvimento foi encerrado
via safeExit após confirmar zero builds em execução/fila e iniciado novamente com
`mvn hpi:run -Dport=8081 -DskipTests -Dhudson.plugins.git.GitSCM.ALLOW_LOCAL_CHECKOUT=true`,
mantendo o diretório `work`. O ID do projeto foi conferido por SELECT no banco da
GamAPI, comparando aplicação/IRI e estado ativo, e configurado no job gamekins-demo.
Somente esse campo adicional foi salvo; não foram alterados eventos ou pontuações.

A resposta direta da GamAPI e a resposta do Jenkins foram comparadas em memória,
incluindo **nomes dos participantes, posições e pontos**, após aplicar a mesma
proteção de nomes que sejam fallback de mailbox. Ambas retornaram HTTP 200 e um
participante na posição 1 com 4 pontos. O endpoint do Jenkins retornou AVAILABLE,
sem mbox. A página e o recurso GamApiRanking.js responderam HTTP 200; o HTML contém
a seção separada e o status sem envolver a tabela.

O score local permaneceu 8, o acumulado global da GamAPI permaneceu 4, a origem
continuou presente e o SHA-256 do arquivo da fila antes/depois foi idêntico.
O novo projectId foi confirmado no config.xml. Não houve novo build, reenvio
controlado, mudança no banco ou recompensa artificial nesta validação.

Evidência permanente sanitizada: [live-audit.json](evidence/gamapi-ranking/live-audit.json).
Ela registra correspondência dos participantes sem salvar seus e-mails ou nomes.
Foi verificado o HTML e os endpoints reais, complementados pelos testes JavaScript;
**não foi feita inspeção visual em navegador**. Para essa conferência opcional,
abra job gamekins-demo → Leaderboard e observe GamAPI project ranking abaixo das
tabelas locais. A configuração já está salva, sem intervenção manual pendente.

## Etapa 7 — Visualização das insígnias concedidas pela GamAPI

### Concessão e armazenamento existentes, sem alterações na GamAPI

O cadastro é `POST /badges` (nome, descrição, IRI, projectId, imageUrl opcional e
ruleOperator ALL/ANY) e a configuração é `POST /badges/:badgeId/rules`. BadgePrismaGateway
persiste **definições e regras** nos modelos Badge/BadgeRule do PostgreSQL. O projeto
e sua aplicação precisam estar ativos. As regras existentes são POINTS_THRESHOLD
(inteiro positivo) e CHALLENGE_COMPLETED (desafio ativo associado ao projeto).

Após registrar a conclusão e a recompensa de pontos, CreateStatementUseCase chama
ProcessEarnedBadgesUseCase. Ele filtra o histórico do ator para projeto/aplicação,
avalia as regras no contexto de conclusões e pontos daquele projeto e considera o
operador ALL ou ANY. Insígnias inativas ou sem regras não são concedidas. A soma
considera recompensas numéricas finitas não negativas vinculadas às conclusões.
Nenhuma dessas regras é executada ou recriada no Gamekins.

AwardBadgeUseCase gera um statement `earned-badge`, com ID determinístico baseado
em projectId, mbox e badgeIri, objeto da insígnia e referência à conclusão de origem.
O grouping é copiado dessa conclusão. A escrita idempotente ocorre no **Ralph LRS**,
por StatementIdempotencyHttpGateway. O schema PostgreSQL atual não possui uma tabela
de concessões: o catálogo está no PostgreSQL e o histórico de concessões está no Ralph.
Consultar não chama avaliação/concessão nem atualiza qualquer recompensa.

### Endpoint e contrato inspecionados

`GET /badges/earned?mbox=mailto:...` usa o e-mail do ator, não o ID Jenkins ou projectId.
Retorna `{ mbox, total, badges }`; cada item contém:

```json
{
  "badgeIri": "urn:badge:example",
  "name": "Example badge",
  "description": "Description from the awarded statement",
  "earnedAt": "2026-11-23T12:00:00Z",
  "statementId": "12345678-1234-4234-8234-123456789abc",
  "triggerStatementId": "87654321-1234-4234-8234-123456789abc",
  "projectIri": "urn:project:example",
  "applicationIri": "urn:app:example"
}
```

Campos textuais, earnedAt, triggerStatementId e contexto podem ser null/ausentes.
GetEarnedBadgesUseCase lê statements earned-badge por ator, prioriza traduções pt-BR,
en-US e então outro idioma, deduplica por projeto/IRI da insígnia mantendo a obtenção
mais antiga e ordena por data decrescente. O endpoint é **por ator e inclui todos os
seus projetos**, mesmo que o catálogo seja por projeto. O retorno descreve o histórico
do statement, não o estado atual do catálogo. Não retorna imageUrl: esse campo existe
no cadastro, mas não é copiado para o statement por AwardBadgeUseCase nem exposto
nessa consulta. Nenhum endpoint ou modelo da GamAPI foi alterado nesta etapa.

### Gamekins: página, escopo, permissões e consulta

A página existente **User → Achievements** já pertence a GameUserProperty e usa um
seletor de projeto. Achievement, ProgressAchievement, BadgeAchievement e AchievementUtil
continuam responsáveis exclusivamente pelas conquistas locais, sem alterações.
A seção nova **GamAPI badges** fica ao final dessa página, separada das originais.
Ela só aparece para um projeto participante com integração habilitada e visível ao
leitor. Não foi criada página nova nem aproveitada a configuração de outro job.

GameUserProperty disponibiliza `achievements/gamApiBadges?projectName=<job.fullName>`.
O ator é **o usuário dono do perfil**, nunca um mbox enviado pelo navegador. O endpoint
exige Jenkins.READ e Item.READ do job, confere a participação do perfil e obtém sua
configuração GamApiJobProperty. A lista de projetos que habilitam a seção também
respeita permissões. Ausência de projeto/participação/configuração tem estado próprio.
As proteções dos endpoints originais não foram modificadas.

GamApiClient.getEarnedBadges usa GET, query mbox codificada e timeout de 2 segundos;
valida status, JSON estrito, ator correspondente, total, lista, identificadores e
tipos dos metadados. Textos opcionais ausentes/null são válidos, enquanto tipos errados
ou data não ISO são falhas. imageUrl e outros campos desconhecidos não são utilizados.
GamApiBadgesReader exige e-mail explicitamente configurado no Mailer, aparado e válido
segundo o contrato atual da GamAPI; não consulta usando fallback inferido de login.
Com e-mail explícito, o mbox é o mesmo utilizado pelo mapper. O mapper/publicador
permanecem inalterados, incluindo sua política anterior de e-mail.

O reader filtra **projectIri e applicationIri exatos** do job. Concessões de outros
projetos/aplicações ou sem contexto são excluídas; não se presume que uma recompensa
sem contexto seja global nem que pertença ao projeto selecionado. Não exige o UUID
projectId usado pelo ranking. Cache limitado a 256 entradas/30 segundos, por URL,
mbox, projectIri e applicationIri; inclui falhas e agrupa consultas simultâneas da mesma
chave. Habilitação, identidade e permissões são avaliadas antes de reutilizar resultados.
Nada é consultado em builds, conclusão de desafios, reconciliação ou publicação.

GamApiBadges.js carrega a seção após a seleção inicial e nas trocas de projeto.
GameUserPropertyIndex.js apenas emite um evento de seleção no início do carregamento
já existente. Cada nova seleção limpa resultados antigos, cancela o fetch anterior
e invalida respostas atrasadas. O navegador também cancela a consulta após 10 segundos.
O endpoint não devolve mbox, project/app IRI ou IDs de statements ao frontend.
Nomes/descrições usam textContent, datas recebidas usam time, e nomes ausentes recebem
somente o rótulo neutro `GamAPI badge`. Um losango decorativo representa a insígnia
sem imagem. Nenhum badgeIri/imageUrl vira link ou imagem externa; não há carregamento
de recursos arbitrários nem interpretação de HTML retornado pela API.

Estados: AVAILABLE, EMPTY (nenhuma concessão no escopo), DISABLED, MISSING_CONFIGURATION,
MISSING_EMAIL, NOT_PARTICIPANT e UNAVAILABLE. HTTP 4xx/5xx, timeout/conexão e JSON inválido
são UNAVAILABLE, nunca lista vazia de sucesso. Não se expõem corpos remotos ou e-mails
em mensagens/logs. O status é aria-live e há orientação noscript. Sem habilitação,
a seção e seu script não são incluídos e as conquistas originais ficam como antes.

### Arquivos e limitações

Criados: `gamapi/GamApiBadgesReader.kt`, `scripts/GamApiBadges.js`,
`GamApiClientBadgesTest.kt`, `GamApiBadgesReaderTest.kt`, `GamApiBadgesUiTest.kt` e
`src/test/js/gamapi-badges.test.cjs`.
Atualizados: `GamApiClient.kt`, `GameUserProperty.kt` (somente endpoint/metadados da UI),
`GameUserProperty/index.jelly`, `GameUserPropertyIndex.js` (evento de seleção) e este
documento. Sem dependências novas, mudanças na configuração, fila, publicador,
achievements locais, pontuação ou GameJobProperty.kt. Sem commits automáticos.

Imagens exigiriam futuramente um contrato de metadados e validação de URLs; não são
buscadas artificialmente no catálogo. Registros históricos sem contexto não aparecem
nesta visualização por projeto. A API retorna todas as insígnias do ator antes da
filtragem no plugin; grandes históricos podem ultrapassar o timeout. Não há paginação
nem atualização automática periódica da tela. O usuário recarrega a página ou seleciona
novamente um projeto para consultar, respeitando o cache curto. Alterar e-mail muda
o ator consultado e não consolida históricos. Nenhum fluxo de concessão foi criado.

### Testes da Etapa 7

Comandos executados:

```text
mvn -DskipTests compile
mvn -Dtest=GamApiClientBadgesTest,GamApiBadgesReaderTest,GamApiBadgesUiTest,GamApiClientRankingTest,GamApiRankingReaderTest,GamApiClientPointsTest,GamApiPointsReaderTest,GamApiPointsUiTest,GamApiJobPropertyTest,GamApiEventPublisherTest,XApiStatementMapperTest,ActionUtilTest,AchievementTest,BadgeAchievementTest,ProgressAchievementTest,AchievementUtilTest -Djacoco.skip=true test
node --test src/test/js/gamapi-points.test.cjs src/test/js/gamapi-ranking.test.cjs src/test/js/gamapi-badges.test.cjs
```

Compilação aprovada; execução final com **239 testes JVM** e **13 testes JavaScript**,
sem falhas, erros ou skips. Incluem HTTP simulado, servidor local e JenkinsRule para
perfil com/sem insígnias, campos opcionais, identidade ausente/inválida, ator errado,
JSON inválido, HTTP 4xx/5xx, timeout/rede, escopo projeto/aplicação e histórico sem
contexto, isolamento de cache, permissões, preservação das conquistas originais,
HTML do perfil e endpoint. Os testes JavaScript cobrem texto seguro, fallback visual,
ausência de requisições a projetos desabilitados, ausência de imagens externas e
invalidação de respostas atrasadas após troca de seleção. Regressões cobrem também
pontos globais, ranking, mapper, publicação e quatro classes de testes de achievements
originais. Nenhum teste automatizado depende da GamAPI real.

A primeira execução revelou 404 na montagem de URLs do perfil: User.url não termina
com barra. Foram corrigidos o atributo data-query-url e os endereços no teste para
incluir `/achievements/`; os quatro cenários do perfil e a suíte completa passaram
na execução final. Mantido o JaCoCo desabilitado pela incompatibilidade HtmlUnit
já documentada nas etapas anteriores.

### Validação real da Etapa 7

Em 23/11/2026, horário de São Paulo, a consulta somente de leitura para o e-mail
configurado de gamekins-tester retornou HTTP 200, total 0. Não foi feita nenhuma
concessão artificial nem replay de statement para produzir uma insígnia de exemplo.
O Jenkins estava sem builds em execução/fila e foi encerrado via safeExit e iniciado
novamente com o mesmo work e `mvn hpi:run -Dport=8081 -DskipTests
-Dhudson.plugins.git.GitSCM.ALLOW_LOCAL_CHECKOUT=true` para carregar o plugin atualizado.

A página `/user/gamekins-tester/achievements/`, seu endpoint `gamApiBadges` com
projectName=gamekins-demo e ambos os recursos JavaScript responderam HTTP 200.
O endpoint do perfil retornou EMPTY e lista vazia, correspondente à consulta direta
da GamAPI após filtrar projeto/aplicação. Não devolveu o mbox. O HTML conservou
as seções locais e incluiu a seção externa e o endereço correto do endpoint.

Antes/depois: 12 achievements originais, 8 pontos locais, a mesma origem xAPI e
SHA-256 idêntico da fila. Nenhum dado do PostgreSQL/Ralph foi alterado por esse teste.
Evidência permanente sanitizada, sem nomes/e-mails ou JSON de statements:
[live-audit.json](evidence/gamapi-badges/live-audit.json).

A presença de insígnias foi validada **nos testes automatizados** com servidor local;
no ambiente real, foi validado **o estado sem insígnias**. Foram verificados HTML,
endpoints e recursos reais, complementados pelos testes de renderização JavaScript;
não foi feita inspeção visual em navegador. Para conferência visual opcional, abra
User gamekins-tester → Achievements e selecione gamekins-demo. Não há configuração
ou concessão manual pendente para carregar a seção. Evidências anteriores do TCC
permanecem preservadas nas pastas gamapi-e2e e gamapi-ranking.

### Experimento posterior: concessão real

O [E2E de insígnias](gamapi-badges-e2e-report.md) estendeu esta validação: uma regra
CHALLENGE_COMPLETED cadastrada pelos endpoints administrativos concedeu uma insígnia
real ao reprocessar, com JSON/UUID idênticos, a conclusão do build #13. A concessão
foi observada diretamente no Ralph, no GET da GamAPI e no endpoint do perfil Jenkins
(AVAILABLE, nome/descrição corretos). A idempotência preservou uma concessão e 4 pontos;
os 8 pontos locais e 12 achievements originais permaneceram intactos. A leitura
imediata ao primeiro POST ainda estava vazia; leituras posteriores confirmaram a
concessão sem repetir o POST por esse motivo. O relatório distingue o reprocessamento
controlado de uma nova execução automática e a verificação de HTML/dados da inspeção
visual em navegador, ainda não realizada. A definição/regra de teste continuam ativas
no projeto, conforme os efeitos documentados antes do experimento.

## Avaliação de robustez — Etapa 6 do TCC

O [relatório de resiliência](gamapi-resilience-report.md) organiza os cenários A–H
em testes isolados, verificações reais somente de leitura e experimentos não
executados. A seleção desta avaliação passou com 189 testes JVM e 13 JavaScript,
sem alterar o código de produção, a regra da insígnia ou os dados reais.

As evidências em `evidence/gamapi-resilience/` incluem falha HTTP e recuperação com
prazo persistido, resposta perdida em servidor local, falha de commit SENT,
reconciliação concorrente, política de 4xx/Retry-After e preservação dos serviços
reais. O relógio foi controlado: 300.000 ms de retry são tempo lógico, não uma
medição de cinco minutos de indisponibilidade real. User.reload e stores novos
verificam reconstrução dos dados sem alegar reinício físico do Jenkins.

O relatório confirma os limites antes do primeiro snapshot, após aceitação remota
sem confirmação local, entre arquivos distintos e em cenários fora de um único
controlador. Não se afirma exactly-once; a idempotência remota é distinguida da
lógica local de reenvio. As provas históricas dos E2Es permanecem preservadas.
