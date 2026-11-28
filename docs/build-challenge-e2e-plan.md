# BuildChallenge: diagnóstico e plano E2E manual

Este documento prepara a execução; **nenhum build ou passo operacional abaixo foi
executado nesta tarefa**. Não há alterações em produção ou em testes do plugin.

## 1. Condições de geração

`ChallengeFactory.generateBuildChallenge()` exige resultado não nulo e diferente de
`SUCCESS`. Portanto, `FAILURE` é elegível, mas sozinho não basta. O fluxo precisa chegar
ao Publisher, Gamekins deve estar ativado e o usuário deve participar do projeto. O
HEAD do workspace deve ter autor associado àquele usuário, não pode existir outro
BuildChallenge ativo em sua lista daquele projeto e o cooldown deve estar vencido.
O código também aceita `UNSTABLE`, `ABORTED` e `NOT_BUILT` se o processamento chegar
até esse ponto com workspace/HEAD disponíveis. O plano usa `FAILURE` normal.

A geração especial ocorre antes da geração comum em `PublisherUtil.checkUser()`.
Não usa o sorteio ponderado nem `currentChallengesCount`: pode adicionar um BuildChallenge
mesmo quando o participante já atingiu o limite normal com outros tipos. Ela consulta
somente ativos para impedir duplicação; não consulta rejeitados ou armazenados. Logo,
não se deve guardar/rejeitar o desafio como mecanismo de condução do E2E.

## 2. Publisher após falha

`GamePublisher` é um `Notifier`, sem condição de resultado `SUCCESS` em `perform()`.
Ele retorna `true` em `needsToRunAfterFinalized()`. A inspeção local do bytecode do
Jenkins 2.426.1 confirmou que `BuildExecution.cleanUp()` executa os publishers dessa
categoria. Uma saída normal não zero de um build step marca falha e interrompe os
build steps seguintes, mas não elimina essa fase de finalização.

Assim, um `call mvn clean verify` com código não zero não impede por si só o Publisher.
Falha do controlador/agente, encerramento forçado ou workspace indisponível são outros
casos e não são o mecanismo proposto. Não usar Abort nem matar processos no E2E.

Relatórios atuais nas duas execuções são importantes: se JaCoCo estiver ausente,
`executePublisher()` entra em `generateBuildAndTestChallenges()` e retorna. Esse
fallback pode gerar BuildChallenge, mas não executa a verificação normal de conclusão.
Por isso o plano faz o Maven terminar normalmente e introduz a falha depois.

## 3. Autor, estado e conclusão

O autor usado na geração é `authorIdent` do **commit HEAD**, não o usuário que clicou
em Build Now nem necessariamente o committer. `GitUtil.mapUser()` procura o primeiro
usuário real associado pelo nome/aliases Git, nome completo ou e-mail. O usuário precisa
possuir uma propriedade de autenticação reconhecida por `PropertyUtil.realUser()`.
Não é necessário alterar a autenticação global para essa associação já existente.

O usuário é dono do `GameUserProperty`; suas listas de ativos, armazenados, concluídos
e rejeitados são separadas por `parameters.projectName`. No Freestyle esse escopo é
o nome completo do job. A geração adiciona o ativo, emite o evento de geração e chama
`user.save()`. A geração não produz statement de conclusão.

`BuildChallenge.isSolvable()` sempre retorna `true`. `isSolved()` exige somente
`run.result == SUCCESS`, e então registra o timestamp. Não exige novo commit, mudança
de código, autor do build de recuperação, mesma branch ou número de build posterior.
Na sequência operacional normal, a falha gera e o sucesso posterior conclui. A branch
do texto é a origem capturada, não uma restrição do predicado atual. O E2E deve manter
checkout/HEAD e job estáveis durante o par falha/sucesso.

O fluxo normal retira o ativo e adiciona o concluído. Com GamAPI habilitada, o recorder
captura a origem/JSON e a transição no snapshot do usuário, e reconcilia a fila do job.
Um desafio **armazenado** não segue essa conclusão exportável: a verificação de
armazenados pode rejeitá-lo com `Solved, but was stored`. Manter o alvo ativo.

## 4. Cooldown

Na geração, o último BuildChallenge da lista de concluídos do usuário/projeto bloqueia
novo candidato se `agora - solved <= 604800000` milissegundos. São sete dias, incluindo
a igualdade exata no limite. A lista não é filtrada por branch, e o código usa seu
último elemento, não uma busca pelo maior timestamp. O cooldown atua na geração;
`isSolved()` não o consulta. Não alterar datas, relógio ou histórico para contorná-lo.

## 5. Igualdade e hash: defeito existente sem bloqueio deste cenário

`equals()` ainda considera quaisquer dois BuildChallenge iguais. `hashCode()` depende
da referência de Parameters, criação e conclusão, violando o contrato de hash e sua
estabilidade. Isso é uma inconsistência real, mas as listas atuais usam comparação
linear, e não existe BuildChallenge ativo no cenário observado. Ela não impede o E2E
proposto. **Nenhuma correção de produção foi aplicada**, conforme o escopo solicitado.

Não se deve copiar automaticamente a chave de TestChallenge. O BuildChallenge não tem
campo User e sua conclusão não é restrita à branch; o cooldown também é por projeto.
Para uma futura correção alinhada à semântica atual, a chave intrínseca seria tipo +
`parameters.projectName`, com o participante associado externamente pelo GameUserProperty.
Ambos os métodos precisariam usar a mesma chave. Incluir apenas a branch permitiria
vários ativos resolvidos pelo mesmo SUCCESS e mudaria a política atual. Identificar uma
falha por número de build e exigir recuperação na mesma branch seria outra mudança de
modelo, fora desta etapa. A identidade de ocorrência xAPI continua sendo completionId.

## 6. Contrato v2, configuração e requisitos remotos

A IRI de atividade não é uma constante universal de BuildChallenge: vem da configuração
por job. No `gamekins-demo` observado, o campo `buildChallengeIri` está configurado como:

```text
https://gamapi.dev/challenges/build-challenge
```

Não confundir com `https://gamapi.dev/activity-types/challenge`, que é o tipo do objeto.
O statement usa `completed`, resultado completion/success verdadeiros, ator com mbox
real e grouping com aplicação/projeto. O UUID é derivado do completionId persistido
pelo namespace interno `org.gamekins.gamapi:challenge-completed:v2:`. Isso não significa
acrescentar um campo `version: 2` ao JSON ou modificar a versão do protocolo xAPI.

O campo fica em Configurar job → GamAPI integration → Build challenge IRI. É opcional
para jobs antigos; preenchido, precisa ser IRI absoluta, sem credenciais, diferente das
IRIs de outros tipos, aplicação, projeto e tipo de atividade. O binding usa DataBoundSetter.
Validação local não consulta o catálogo remoto. Campo ausente/inválido pode manter a
origem bloqueada, sem JSON enfileirado nem pontos, até configuração válida/reconciliação.

Para a recompensa, o backend `ChallengePrismaGateway.getByContext()` exige:

- Application ativa com IRI `https://gamapi.dev/applications/gamekins`.
- Project ativo com IRI `https://gamapi.dev/projects/gamekins-demo`, associado à aplicação.
- Challenge ativo com a IRI exata acima e `points` configurado; para incremento positivo,
  points precisa ser positivo. Não assumir que vale 1 por causa de `getScore()` local.
- ProjectChallenge ligando esse projeto ao desafio.
- Mesmo mbox do participante usado para consultar seus pontos; nome Jenkins não substitui
  e-mail. API, PostgreSQL e Ralph precisam estar operacionais e configurados entre si.

Essas relações são condições do código, **não comprovação do estado atual do banco**.
Não se acessaram GamAPI, Ralph ou PostgreSQL nesta análise. Uma conferência manual em
cliente SQL pode usar apenas SELECT, antes de começar, sem cadastrar/alterar nada:

```sql
SELECT c.iri, c.points, c.active AS challenge_active,
       p.active AS project_active, a.active AS application_active
FROM "Challenge" c
JOIN "ProjectChallenge" pc ON pc."challengeId" = c.id
JOIN "Project" p ON p.id = pc."projectId"
JOIN "Application" a ON a.id = p."applicationId"
WHERE c.iri = 'https://gamapi.dev/challenges/build-challenge'
  AND p.iri = 'https://gamapi.dev/projects/gamekins-demo'
  AND a.iri = 'https://gamapi.dev/applications/gamekins';
```

Esperar uma linha, flags verdadeiros e a recompensa R esperada. Se não existir, parar
para tratar a configuração em etapa autorizada; não inventar outra IRI para o teste.

## 7. Pré-condições observadas em leitura

No momento da análise: Jenkins 2.426.1; Gamekins ativado; participante cadastrado e
participando; integração habilitada; SCM configurado para `*/gamapi-e2e`; HEAD associado
somente ao tester entre os candidatos de autenticação persistidos. Não se expôs seu e-mail.
Há zero BuildChallenge ativos/armazenados/rejeitados e um concluído no usuário/job.
Seu timestamp é 19/11/2026 23:40:36.476 UTC; o limite do cooldown foi 26/11/2026
23:40:36.476 UTC, já vencido na leitura de 27/11. Revalidar antes da execução manual.

O job usa atualmente um passo Windows batch com cópias locais de App.java/AppTest.java
e `call mvn clean verify`, seguido do GamePublisher como ação pós-build. Preservar esse
passo integralmente. Não se modificou o demo nem se fez checkout/commit nesta análise.
O build #32, dez testes e saldo 24 são o estado informado pelo usuário, não uma nova
execução/consulta de pontuação realizada nesta tarefa.

## 8. Procedimento operacional — somente execução manual futura

### A. Preparar

1. Reservar uma janela sem builds concorrentes, commits ou troca de branch nesse job.
   Conferir serviços, cadastro remoto e condições acima. Não modificar outros jobs.
2. Salvar uma cópia de referência do config.xml do job ou registrar sua configuração
   atual fora do JENKINS_HOME. Registrar ativos, pendências, HEAD, último Build concluído,
   saldo efetivo S (informado: 24) e recompensa R. Não remover histórico ou pendências.
3. Não é necessário criar commit para gerar o desafio: o HEAD já precisa mapear para o
   participante. Não há mudança do plugin a instalar para este plano.

### B. Produzir FAILURE após os relatórios

4. Abrir gamekins-demo → Configurar → Build Steps → Add build step → Execute Windows
   batch command. Adicionar **um segundo passo**, depois do passo Maven existente:

```bat
@echo off
echo [GAMEKINS-BUILD-E2E] Falha controlada apos Maven e relatorios.
exit /b 1
```

5. Salvar e executar um build normal. Registrar seu número real, N. Exigir evidência
   de Maven BUILD SUCCESS, dez testes passando (ou baseline efetivo), relatórios JUnit
   e JaCoCo atuais, marcador acima e resultado final FAILURE. O passo adicional falha;
   os testes/Maven não. Não colocar esse comando depois do Gamekins como pós-build.
6. Confirmar `[Gamekins] Generated new BuildChallenge`, desafio visível **ativo** no
   tester/job e persistido no usuário. Não considerar apenas FAILURE como prova.
   Repetir falhas enquanto ele está ativo não deve gerar outro BuildChallenge no projeto.
   Não guardar/rejeitar o alvo. Ainda não deve existir conclusão xAPI desse novo alvo.

### C. Restaurar e concluir

7. Voltar à configuração e remover **somente o segundo passo temporário**, usando o
   marcador para identificá-lo. Conferir o passo original contra o backup. Não editar
   Git, testes, resultados, usuários, timestamps ou fila. Salvar.
8. Executar o build de recuperação M, mantendo HEAD/branch. Exigir Maven e Jenkins
   SUCCESS e relatórios presentes. `SUCCESS` posterior é suficiente para o predicado
   nativo; não é exigido um commit de correção. Restaurar a configuração removeu a
   falha real e controlada do job.
9. Confirmar mensagem de conclusão, remoção do ativo e entrada em concluídos. Confirmar
   origem GamAPI persistida com completionId e JSON. O número do build com falha não é
   um campo de identidade do modelo; correlacionar N/M, logs e timestamps no relatório.
   Em falha inesperada, restaurar apenas a configuração temporária e investigar sem
   apagar/recriar o desafio ou fabricar uma conclusão.

### D. Verificar envio e recompensa

10. Inspecionar `<job.rootDir>/gamapi/pending-events.json` em leitura. Selecionar o evento
    pelo UUID e `object.id` exato; confirmar a transição para SENT pelo publicador normal,
    sem alterar status. Registrar completionId, statementId, timestamp e resultado HTTP.
11. Confirmar o original no Ralph pelo statementId e o earned-points correspondente com
    `context.statement.id` igual ao UUID original. A resposta de POST pode representar
    o statement de recompensa, cujo ID é diferente do original. Não trocar os IDs na fila.
12. Consultar `GET /statements/points/accumulated?mbox=<mbox URL-encoded>` na GamAPI e
    confirmar S + R, isolando outros eventos se houver. Esse endpoint agrega por ator,
    não por projeto. Para atribuição inequívoca usar o vínculo ao statement original e
    seu grouping. Insígnias só serão concedidas se regras existentes forem satisfeitas.

### E. Validar idempotência nas duas camadas

13. Reexecutar um build SUCCESS sem alteração. O BuildChallenge já concluído não deve
    criar nova origem/recompensa. O cooldown também impede nova geração por sete dias.
14. Separadamente, após SENT, reproduzir **o JSON original**, com o mesmo UUID, em um
    único POST controlado à GamAPI. Isso verifica idempotência HTTP, enquanto repetir
    somente SUCCESS verifica o ciclo local. Não fabricar JSON nem recolocar SENT como PENDING.

Exemplo PowerShell para essa reprodução futura, a partir da raiz do plugin; substituir
somente o UUID pelo observado. O script lê a fila e a configuração; não as modifica:

```powershell
$buildStatementId = '<UUID ORIGINAL OBSERVADO>'
$queue = Get-Content -Raw -Encoding UTF8 -LiteralPath '.\work\jobs\gamekins-demo\gamapi\pending-events.json' | ConvertFrom-Json
$buildEvents = @($queue.events | Where-Object { $_.statementId -eq $buildStatementId })
if ($buildEvents.Count -ne 1 -or $buildEvents[0].status -ne 'SENT') { throw 'Exigir exatamente um evento SENT.' }
$body = [string]$buildEvents[0].statementJson
$original = $body | ConvertFrom-Json
if ($original.id -ne $buildStatementId -or $original.object.id -ne 'https://gamapi.dev/challenges/build-challenge') {
    throw 'Evento selecionado nao corresponde ao BuildChallenge esperado.'
}
[xml]$jobConfig = Get-Content -Raw -Encoding UTF8 -LiteralPath '.\work\jobs\gamekins-demo\config.xml'
$baseUrl = $jobConfig.SelectSingleNode('//org.gamekins.gamapi.GamApiJobProperty/baseUrl').InnerText.TrimEnd('/')
Invoke-WebRequest -UseBasicParsing -Method Post -Uri "$baseUrl/statements" `
    -ContentType 'application/json; charset=utf-8' -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

15. Registrar resposta HTTP 2xx, mesmo original e uma única recompensa associada,
    saldo inalterado e fila ainda SENT. Resposta HTTP sozinha não comprova ausência
    de duplicação. Nenhuma etapa 1–15 foi executada pelo agente nesta tarefa.

## 9. Validação automatizada e arquivos

Resultados e comandos executados estão em
[evidence/build-challenge-analysis-tests.json](evidence/build-challenge-analysis-tests.json).
Foram executados testes existentes de BuildChallenge, fábrica, configuração, mapeamento
v2 e recuperação. Não se agendaram builds, não se usaram serviços reais e não foram
adicionados testes que dependam de E2E. O teste inseguro com build agendado/URL real,
`GamApiCompletionRecorderTest`, não faz parte da seleção. A execução do Publisher
após falha foi verificada por inspeção de código/bytecode, não por build real.

Somente este plano e sua evidência são novos. Código de produção, testes existentes,
GameJobProperty, contratos, snapshots, outbox, GamAPI/Ralph e dados reais permanecem
intactos. Não houve commit em repositório de trabalho, nem implementação de Quests ou
Quest Tasks. Não se executou regressão completa nesta análise sem alteração de código.

Execução realizada em 27/11/2026:

```powershell
mvn '-Dtest=BuildChallengeTest,ChallengeFactoryTest,GamApiAdditionalTypesTest,XApiMigrationContractTest,XApiStatementMapperTest,GamApiJobPropertyTest,GamApiMigrationRecoveryTest' '-Djacoco.skip=true' test
```

O comando recompilou o plugin e terminou com `BUILD SUCCESS`: 7 suítes, 67 aprovados,
nenhuma falha ou erro. Os XMLs contêm 68 registros de casos, incluindo um cenário
legado ignorado da fábrica; o resumo Maven registra somente os 67 executados.
Nenhum teste novo foi necessário porque não houve correção de implementação.
As comparações finais confirmaram todos os fontes de produção e os arquivos reais
observados de configuração, usuário e outbox inalterados.
