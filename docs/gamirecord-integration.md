# Gamekins + GamiRecord — refatoração do contrato

Registro da refatoração de 28/11/2026: executada na então branch feat/gamapi-integration,
sem renomeá-la, fazer commit/push automático ou executar E2E durante aquela tarefa.
A branch vigente é feat/gamirecord-integration. As provas com sete tipos, 33 pontos,
14 conclusões e 13 SENT foram obtidas com **GamAPI**, hoje denominada GamiRecord.
Elas permanecem [históricas](gamapi-tcc-technical-report.md), sem migração.
Os resultados da GamiRecord informados pelo proprietário (48 suítes/1.006 testes)
são antecedentes do backend, não execuções feitas por esta tarefa no plugin.

## Fonte de verdade e contratos

Foram lidos, na raiz do repositório GamiRecord:
src/xapi/domain/xapi.constants.ts, src/statements/application/generate-points-statement.use.case.ts,
prisma/seed.ts, README.md e docs/API.md, além dos controllers/gateways.
Na leitura original, o checkout local ainda se chamava gam-api. O diretório atual é
GamiRecord; o backend não foi editado pela tarefa de refatoração.

Namespace próprio: **https://github.com/RafaelaTieri/GamiRecord/xapi**.

| Identificador | Sufixo sob o namespace |
| --- | --- |
| Tipo de desafio | /activity-types/challenge |
| Tipo da aplicação | /activity-types/educational-application |
| Tipo do projeto | /activity-types/project |
| Tipo de pontos / badge | /activity-types/points e /activity-types/badge |
| Verbos de recompensa | /verbs/earned-points e /verbs/earned-badge |
| Extensão de pontos | /extensions/points |
| Objeto da recompensa de pontos | /points |
| Aplicação do seed | /applications/gamekins |
| Projeto do seed | /projects/project-a |
| Desafio do seed | /challenges/branch-coverage (5 pontos) |
| Badge de exemplo da API | /badges/ux-master; não é criada pelo seed |

O verbo externo **http://adlnet.gov/expapi/verbs/completed** permanece inalterado.
Aplicação, projeto e desafios são IRIs de cadastro configuráveis; o plugin não deve
fixar os valores do seed. São os tipos fixos do mapper que precisam coincidir com
o contrato validado pelo servidor. O seed não configura os sete tipos automaticamente.

O Gamekins só produz completed com actor, object, result completion/success,
timestamp e grouping da aplicação/projeto. A GamiRecord produz earned-points,
earned-badge, a extensão e o objeto de recompensa: esses campos não foram adicionados
indevidamente ao mapper do plugin. Classe, método, branch, commit, build, código e
métricas continuam fora do payload exportado.

As rotas REST permanecem:
GET /statements/all?mbox=..., GET /statements/points/accumulated?mbox=...,
GET /badges/earned?mbox=..., GET /projects/{projectId}/leaderboard?limit=10,
GET /statements/{id} e POST /statements. O cliente preserva os contratos JSON existentes
de pontos/badges/ranking; não houve alteração arbitrária das rotas do backend.
A consulta por UUID é administrativa e seu formato precisa seguir a resposta da
instância escolhida; não é parte do caminho de envio ou UI do plugin.

## Nomes e persistência novos

- Pacote: org.gamekins.gamirecord.
- Prefixo de classes: GamiRecord, inclusive GamiRecordHttpException.
- Symbol Jenkins: gamiRecordIntegration; seção **Gamekins - GamiRecord**.
- Propriedade: gamiRecordCompletionSources; métodos getGamiRecord*/doGamiRecord*.
- Endpoints internos: gamiRecordPoints, gamiRecordBadges e gamiRecordRanking.
- Recursos: org/gamekins/gamirecord/GamiRecordJobProperty/config.jelly.
- Scripts: GamiRecordPoints.js, GamiRecordBadges.js e GamiRecordRanking.js.
- DOM/CSS: gamirecord-points, gamirecord-badges* e gamirecord-ranking*.
- Prefixo de logs: **[Gamekins GamiRecord]**.
- Outbox: **<job.rootDir>/gamirecord/pending-events.json**.

Não há migração de XML antigo, alias XStream, fallback para a antiga outbox ou
importação de conclusões históricas. Os próprios modelos novos continuam sendo
salvos/recarregados. Method Coverage e os demais tipos conservam snapshots e
instâncias vinculados ao usuário/job. A retirada de recompensas locais e as regras
originais de geração/conclusão do Gamekins foram mantidas.

O namespace de UUID mudou para org.gamekins.gamirecord:challenge-completed.
Para o completionId sintético b97f563d-0786-490e-a489-5318e76cf60f, os oráculos atuais são:
Method/v1 = 8045528d-a80c-3397-a5da-420578d9b359;
outros/v2 = 5cfdb325-8c56-3e67-85e0-f575e5cfe706.
Esses valores diferem dos históricos por decisão explícita. Reenvios novos mantêm
UUID e JSON, com entrega ao menos uma vez e idempotência no servidor.
[Outbox atual](gamirecord-outbox.md).

## Documentação vigente e evidências

[Instalação/configuração](gamirecord-installation.md).
Diagramas atuais: [arquitetura](diagrams/gamirecord-architecture.md),
[entrega](diagrams/gamirecord-completion-delivery.md),
[falhas](diagrams/gamirecord-failure-recovery.md) e
[consultas](diagrams/gamirecord-query-flows.md).

Os arquivos docs/evidence, relatórios e diagramas com prefixo gamapi são evidências
ou documentos históricos, não interfaces atuais. Notas nos antigos guias remetem
a esta versão. Não se alteraram resultados, UUIDs ou registros para simular uma
nova validação. O nome histórico da branch foi preservado durante a refatoração;
a branch vigente passou a ser feat/gamirecord-integration.

## Testes e compilação

Validação local desta refatoração: **301 testes JVM e 18 testes JavaScript
aprovados**, sem falhas, erros ou testes ignorados. A compilação terminou com
BUILD SUCCESS. Isso não constitui uma nova validação E2E com serviços reais.

Comandos executados na cópia isolada descrita abaixo:

```powershell
mvn -DskipTests compile
mvn '-Dtest=GamiRecord*Test,XApi*Test,LocalRewardsRetirementTest,LocalRewardCharacterizationTest,QuestTaskGenerationPolicyTest,LegacyAchievementQuestPersistenceTest,PublisherUtilTest,EventHandlerTest,TestChallengeContextTest,BranchCoverageRegressionTest,ChallengeGenerationFailureTest,PitMavenRunnerTest' '-Djacoco.skip=true' test
```

Testes JavaScript executados no checkout do plugin:

```powershell
node --test src/test/js/gamirecord-points.test.cjs src/test/js/gamirecord-badges.test.cjs src/test/js/gamirecord-ranking.test.cjs src/test/js/gamirecord-profile-navigation.test.cjs
```

O Maven reportou 301 testes no resumo final. As mensagens JavaScript do componente
de credenciais emitidas pelo HtmlUnit não causaram falhas nas verificações dos
formulários. Não se usaram contagens dos relatórios históricos para este resultado.
Os logs desta execução são artefatos locais de target, sem promessa de publicação.

A compilação e a regressão usam cópia temporária exata de src/pom.xml em
target/gamirecord-validation, com saída de build inicialmente vazia e JenkinsRule
temporário. Isso impede que classes antigas compiladas em target entrem no novo HPI,
sem apagar o diretório histórico. Não se reutilizam work ou configurações reais.

O teste de recorder foi isolado: URL padrão sem serviço real, cancelamento do worker
automático e servidor loopback em porta aleatória quando HTTP é necessário.
Seu fixture cria conta sintética válida para sobreviver ao reload. O cenário de build
vazio ocorre somente no JenkinsRule temporário, sem job real ou publisher configurado.
Nenhuma requisição foi enviada para localhost:3000.

Testes de persistência e configuração exercitam os próprios XMLs GamiRecord. Os
fixtures de contrato são sintéticos e foram atualizados; não são evidências da PoC.
Há teste que cria uma pasta antiga sintética e prova que a nova fila não a lê,
migra ou altera. A única referência antiga esperada em testes funcionais é esse
nome de diretório, com finalidade explícita de isolamento.

Validação manual E2E informada pelo responsável: **28/11/2026**, abrangendo o fluxo
Gamekins → GamiRecord → Ralph, conclusões de desafios, statements xAPI, pontuação,
insígnias e recuperação de eventos pendentes. Não foram localizadas neste repositório
evidências correspondentes a essa execução; os arquivos em docs/evidence documentam
a PoC GamAPI. Esse relato é distinto dos testes automatizados acima, sem atribuição
de builds, UUIDs, totais ou cobertura dos sete tipos à nova execução.

## Limitações e nova validação

Não foram alteradas dependências, regras do servidor, semântica de desafios ou dados.
Limites anteriores de entrega ao menos uma vez, snapshot inicial, retenção, identificação
por e-mail, cache de 30 segundos, ausência de polling, projectId versus IRI e locks
de um controlador continuam aplicáveis. Não há certificado de operação em produção.

Critérios para uma execução isolada e seu registro documental:

1. Criar uma instalação Jenkins e saída Maven vazias, com dados separados da prova antiga.
2. Provisionar GamiRecord, PostgreSQL e Ralph isolados, sem apontar para os bancos/LRS antigos.
3. Cadastrar Application, Project e os sete Challenge/ProjectChallenge com IRIs novas;
   não assumir que o seed fornece tudo. Registrar os UUIDs retornados.
4. Instalar o novo HPI, configurar GamiRecord no job e participante com e-mail explícito.
5. Usar um projeto de teste separado com JUnit/JaCoCo/PIT compatíveis. Não alterar os demos
   históricos nesta etapa. Gerar/concluir desafios pela semântica original.
6. Conferir origem, nova fila, POST 2xx, SENT, documentos Ralph e recompensas GamiRecord.
7. Consultar pontos, badges e ranking e testar reenvio controlado com mesmo UUID/JSON
   somente no ambiente novo. Comparar com o baseline novo, nunca com os 33 pontos antigos.

O registro das evidências da execução manual de 28/11/2026 permanece pendente.
Compilação e testes locais, por si só, não demonstram cobertura E2E dos sete tipos
contra a GamiRecord real.

## Conferência de preservação

Foram comparados hashes antes/depois dos 66 arquivos monitorados de evidências,
configurações de usuários/jobs e filas históricas: nenhum mudou. Os três JSONs
locais excluídos da publicação também permanecem intactos. Os checkouts irmãos
GamiRecord, gamekins-demo e gamekins-demo-public não tiveram alterações na
comparação de seus arquivos de projeto, excluídos diretórios gerados e Git.
GameJobProperty.kt e pom.xml permaneceram inalterados. A cópia usada na compilação
e regressão foi conferida contra todos os arquivos atuais de src e pom.xml.

Não houve staging, commit, push, build no Jenkins real ou envio de statements
para serviços reais. A única ocorrência de gamapi no conteúdo de src é a pasta
histórica sintética no teste de isolamento da outbox; não restam caminhos de
classes ou recursos com o nome antigo. Nos documentos históricos, foram
acrescentadas somente notas de contexto aos quatro guias relacionados abaixo.

## Inventário desta refatoração

47 arquivos renomeados (o Git poderá apresentar remoção/criação enquanto não houver staging):

| Caminho anterior | Caminho atual |
| --- | --- |
| `src/main/kotlin/org/gamekins/gamapi/GamApiBadgesReader.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordBadgesReader.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiChallengeType.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordChallengeType.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiClient.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordClient.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiCompletionRecorder.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordCompletionRecorder.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiCompletionSnapshot.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordCompletionSnapshot.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiCompletionSource.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordCompletionSource.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiEventPublisher.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordEventPublisher.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiJobProperty.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordJobProperty.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiJobPropertyDescriptor.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordJobPropertyDescriptor.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiPointsReader.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordPointsReader.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiRankingReader.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordRankingReader.kt` |
| `src/main/kotlin/org/gamekins/gamapi/GamApiSourceReconciliation.kt` | `src/main/kotlin/org/gamekins/gamirecord/GamiRecordSourceReconciliation.kt` |
| `src/main/kotlin/org/gamekins/gamapi/PendingXApiEvent.kt` | `src/main/kotlin/org/gamekins/gamirecord/PendingXApiEvent.kt` |
| `src/main/kotlin/org/gamekins/gamapi/XApiPendingEventStore.kt` | `src/main/kotlin/org/gamekins/gamirecord/XApiPendingEventStore.kt` |
| `src/main/kotlin/org/gamekins/gamapi/XApiStatementMapper.kt` | `src/main/kotlin/org/gamekins/gamirecord/XApiStatementMapper.kt` |
| `src/main/resources/org/gamekins/gamapi/GamApiJobProperty/config.jelly` | `src/main/resources/org/gamekins/gamirecord/GamiRecordJobProperty/config.jelly` |
| `src/main/webapp/scripts/GamApiBadges.js` | `src/main/webapp/scripts/GamiRecordBadges.js` |
| `src/main/webapp/scripts/GamApiPoints.js` | `src/main/webapp/scripts/GamiRecordPoints.js` |
| `src/main/webapp/scripts/GamApiRanking.js` | `src/main/webapp/scripts/GamiRecordRanking.js` |
| `src/test/js/gamapi-badges.test.cjs` | `src/test/js/gamirecord-badges.test.cjs` |
| `src/test/js/gamapi-points.test.cjs` | `src/test/js/gamirecord-points.test.cjs` |
| `src/test/js/gamapi-profile-navigation.test.cjs` | `src/test/js/gamirecord-profile-navigation.test.cjs` |
| `src/test/js/gamapi-ranking.test.cjs` | `src/test/js/gamirecord-ranking.test.cjs` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiAdditionalTypesTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordAdditionalTypesTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiBadgesReaderTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordBadgesReaderTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiBadgesUiTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordBadgesUiTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiChallengeConfigurationTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordChallengeConfigurationTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiClassCompletionTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordClassCompletionTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiClientBadgesTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordClientBadgesTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiClientPointsTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordClientPointsTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiClientRankingTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordClientRankingTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiCompletionRecorderTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordCompletionRecorderTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiEventPublisherTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordEventPublisherTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiFolderUiTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordFolderUiTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiJobPropertyTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordJobPropertyTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiMigrationRecoveryTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordMigrationRecoveryTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiPointsReaderTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordPointsReaderTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiPointsUiTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordPointsUiTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiRankingReaderTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordRankingReaderTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiSmellBoundaryTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordSmellBoundaryTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/GamApiSourceCompatibilityTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/GamiRecordSourcePersistenceTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/XApiMigrationContractTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/XApiIdentityContractTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/XApiPendingEventStoreTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/XApiPendingEventStoreTest.kt` |
| `src/test/kotlin/org/gamekins/gamapi/XApiStatementMapperTest.kt` | `src/test/kotlin/org/gamekins/gamirecord/XApiStatementMapperTest.kt` |
| `src/test/resources/gamapi/completion-source-method-v1.xml` | `src/test/resources/gamirecord/completion-source-method-v1.xml` |
| `src/test/resources/gamapi/legacy-achievement-tasks-v1.xml` | `src/test/resources/gamirecord/legacy-achievement-tasks-v1.xml` |
| `src/test/resources/gamapi/method-coverage-v1.json` | `src/test/resources/gamirecord/method-coverage-v1.json` |

21 arquivos existentes atualizados:

- `Readme.md`.
- `docs/gamapi-installation.md`.
- `docs/gamapi-outbox.md`.
- `docs/gamapi-reward-migration.md`.
- `docs/gamapi-tcc-technical-report.md`.
- `src/main/kotlin/org/gamekins/CustomAPI.kt`.
- `src/main/kotlin/org/gamekins/FolderLeaderboardAction.kt`.
- `src/main/kotlin/org/gamekins/GameUserProperty.kt`.
- `src/main/kotlin/org/gamekins/LeaderboardAction.kt`.
- `src/main/kotlin/org/gamekins/util/ActionUtil.kt`.
- `src/main/kotlin/org/gamekins/util/PublisherUtil.kt`.
- `src/main/resources/org/gamekins/FolderLeaderboardAction/index.jelly`.
- `src/main/resources/org/gamekins/GameUserProperty/index.jelly`.
- `src/main/resources/org/gamekins/LeaderboardAction/index.jelly`.
- `src/test/kotlin/org/gamekins/challenge/BranchCoverageRegressionTest.kt`.
- `src/test/kotlin/org/gamekins/challenge/TestChallengeContextTest.kt`.
- `src/test/kotlin/org/gamekins/migration/LegacyAchievementQuestPersistenceTest.kt`.
- `src/test/kotlin/org/gamekins/migration/LocalRewardCharacterizationTest.kt`.
- `src/test/kotlin/org/gamekins/migration/LocalRewardsRetirementTest.kt`.
- `src/test/kotlin/org/gamekins/migration/QuestTaskGenerationPolicyTest.kt`.
- `src/test/kotlin/org/gamekins/util/PublisherUtilTest.kt`.

7 documentos atuais criados:

- `docs/diagrams/gamirecord-architecture.md`.
- `docs/diagrams/gamirecord-completion-delivery.md`.
- `docs/diagrams/gamirecord-failure-recovery.md`.
- `docs/diagrams/gamirecord-query-flows.md`.
- `docs/gamirecord-installation.md`.
- `docs/gamirecord-integration.md`.
- `docs/gamirecord-outbox.md`.
