# Revisão para publicação — seleção proposta, sem staging

Data: 27/11/2026. Branch feat/gamapi-integration. Este inventário é uma proposta
para revisão humana: nenhum arquivo foi adicionado ao índice e nenhum commit/push foi feito.
O funcionamento do plugin e os registros reais não foram alterados.

## Resumo e alcance

| Categoria inicial | Quantidade | Encaminhamento |
| --- | ---: | --- |
| Produção rastreada modificada | 25 | Incluir alterações já implementadas, após revisar os diffs |
| Testes rastreados modificados | 4 | Incluir junto às mudanças protegidas |
| Produção nova não rastreada | 20 | Incluir; contém as classes da integração, runner PIT, Jelly e JS |
| Testes/fixtures novos não rastreados | 37 | Incluir; cobrem contratos, UI, persistência e regressões |
| Markdown antecedente não rastreado | 15 | Documentação candidata à publicação |
| Evidências JSON/logs não rastreadas, sem o bloqueio identificado | 59 | Selecionar explicitamente; são evidências intencionais |
| Evidências com caminho pessoal | 3 | Não incluir ainda; conservar originais |
| Finalidade desconhecida após revisão | 0 | Nenhum item ficou sem categoria |
| Gerados em target/work | Fora desses 134 | Já ignorados; não publicar |

Os 29 rastreados mais os 134 não rastreados formam o inventário inicial completo.
Nesta tarefa foram criados somente dois documentos: gamapi-installation.md e este
inventário. O README principal é versionado como **Readme.md** (capitalização conferida
por git status); não houve renomeação. Readme.md passou também a modificado. Assim, o estado esperado ao final
é 30 rastreados modificados, 136 não rastreados e nenhum arquivo em staging.
Os seis Markdown da revisão técnica anterior já pertenciam aos 134 iniciais.

A inspeção usou git status, git diff/numstat/check, git ls-files, git remote -v,
git branch -vv/-r, configuração de tracking, leitura dos arquivos e busca de dados
pessoais/credenciais. A varredura não é uma auditoria de segurança completa e não
transforma um arquivo não rastreado em descartável.

## Inventário dos 29 arquivos rastreados inicialmente modificados

| Arquivo rastreado inicialmente modificado | Categoria | Finalidade / decisão |
| --- | --- | --- |
| src/main/kotlin/org/gamekins/CustomAPI.kt | 1 — produção | Retirada explícita das APIs de recompensa local (410); incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/FolderLeaderboardAction.kt | 1 — produção | Navegação por rankings remotos, sem agregação local; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/GamePublisher.kt | 1 — produção | Contexto transitório Maven/PIT no launcher correto; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/GameUserProperty.kt | 1 — produção | Origem persistente, consulta de badges e preservação histórica; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/LeaderboardAction.kt | 1 — produção | Endpoints de ranking/pontos externos e diretório de participantes; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/TaskAction.kt | 1 — produção | Participantes operacionais sem score local; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/challenge/BranchCoverageChallenge.kt | 1 — produção | Correção de verificação de cobertura; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/challenge/Challenge.kt | 1 — produção | Contrato/comentário de metadados históricos de score; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/challenge/ChallengeFactory.kt | 1 — produção | Geração elegível e prevenção de novos Dummy ativos; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/challenge/TestChallenge.kt | 1 — produção | Identidade por contexto e consistência equals/hashCode; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/challenge/quest/Quest.kt | 1 — produção | Metadados legados preservados; sem exportação de quests; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/event/EventHandler.kt | 1 — produção | Retirada de notificações/concessões locais; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/property/GameJobProperty.kt | 1 — produção | Correção local preexistente de binding/participação; preservar integralmente; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/questtask/QuestTask.kt | 1 — produção | Metadados legados preservados; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/questtask/QuestTaskFactory.kt | 1 — produção | Não gerar nova dependência de achievements locais; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/statistics/Statistics.kt | 1 — produção | Identificação de contadores locais históricos; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/util/ActionUtil.kt | 1 — produção | Diretório operacional e retirada do ranking local; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/util/Constants.kt | 1 — produção | Contexto transitório de execução PIT e metadados; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/util/MutationUtil.kt | 1 — produção | Execução PIT com restauração de POM; incluir na revisão dos commits |
| src/main/kotlin/org/gamekins/util/PublisherUtil.kt | 1 — produção | Captura de conclusão e corte de recompensas locais; incluir na revisão dos commits |
| src/main/resources/org/gamekins/FolderLeaderboardAction/index.jelly | 1 — produção | Apresentação Jenkins somente GamAPI / remoção de recompensas locais; incluir na revisão dos commits |
| src/main/resources/org/gamekins/GameUserProperty/index.jelly | 1 — produção | Apresentação Jenkins somente GamAPI / remoção de recompensas locais; incluir na revisão dos commits |
| src/main/resources/org/gamekins/LeaderboardAction/index.jelly | 1 — produção | Apresentação Jenkins somente GamAPI / remoção de recompensas locais; incluir na revisão dos commits |
| src/main/resources/org/gamekins/TaskAction/index.jelly | 1 — produção | Apresentação Jenkins somente GamAPI / remoção de recompensas locais; incluir na revisão dos commits |
| src/main/webapp/scripts/GameUserPropertyIndex.js | 1 — produção | Navegação e seleção do projeto nas badges externas; incluir na revisão dos commits |
| src/test/kotlin/org/gamekins/challenge/BranchCoverageChallengeTest.kt | 2 — teste | Regressão adaptada ao contrato atual; incluir na revisão dos commits |
| src/test/kotlin/org/gamekins/event/EventHandlerTest.kt | 2 — teste | Regressão adaptada ao contrato atual; incluir na revisão dos commits |
| src/test/kotlin/org/gamekins/util/ActionUtilTest.kt | 2 — teste | Regressão adaptada ao contrato atual; incluir na revisão dos commits |
| src/test/kotlin/org/gamekins/util/PublisherUtilTest.kt | 2 — teste | Regressão adaptada ao contrato atual; incluir na revisão dos commits |

## Inventário dos 134 arquivos inicialmente não rastreados

### 1 — Código e recursos de produção novos (20)

Incluir: são parte funcional do plugin, não arquivos gerados.

- src/main/kotlin/org/gamekins/gamapi/GamApiBadgesReader.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiChallengeType.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiClient.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiCompletionRecorder.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiCompletionSnapshot.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiCompletionSource.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiEventPublisher.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiJobProperty.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiJobPropertyDescriptor.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiPointsReader.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiRankingReader.kt
- src/main/kotlin/org/gamekins/gamapi/GamApiSourceReconciliation.kt
- src/main/kotlin/org/gamekins/gamapi/PendingXApiEvent.kt
- src/main/kotlin/org/gamekins/gamapi/XApiPendingEventStore.kt
- src/main/kotlin/org/gamekins/gamapi/XApiStatementMapper.kt
- src/main/kotlin/org/gamekins/util/PitMavenRunner.kt
- src/main/resources/org/gamekins/gamapi/GamApiJobProperty/config.jelly
- src/main/webapp/scripts/GamApiBadges.js
- src/main/webapp/scripts/GamApiPoints.js
- src/main/webapp/scripts/GamApiRanking.js

### 2 — Testes e fixtures novos (37)

Incluir: testes Kotlin/JavaScript e três fixtures de contrato; não confundir com resultados gerados. GamApiCompletionRecorderTest deve permanecer com alerta de execução segura.

- src/test/js/gamapi-badges.test.cjs
- src/test/js/gamapi-points.test.cjs
- src/test/js/gamapi-profile-navigation.test.cjs
- src/test/js/gamapi-ranking.test.cjs
- src/test/kotlin/org/gamekins/challenge/BranchCoverageRegressionTest.kt
- src/test/kotlin/org/gamekins/challenge/ChallengeGenerationFailureTest.kt
- src/test/kotlin/org/gamekins/challenge/TestChallengeContextTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiAdditionalTypesTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiBadgesReaderTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiBadgesUiTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiChallengeConfigurationTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiClassCompletionTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiClientBadgesTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiClientPointsTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiClientRankingTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiCompletionRecorderTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiEventPublisherTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiFolderUiTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiJobPropertyTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiMigrationRecoveryTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiPointsReaderTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiPointsUiTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiRankingReaderTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiSmellBoundaryTest.kt
- src/test/kotlin/org/gamekins/gamapi/GamApiSourceCompatibilityTest.kt
- src/test/kotlin/org/gamekins/gamapi/XApiMigrationContractTest.kt
- src/test/kotlin/org/gamekins/gamapi/XApiPendingEventStoreTest.kt
- src/test/kotlin/org/gamekins/gamapi/XApiStatementMapperTest.kt
- src/test/kotlin/org/gamekins/migration/HistoricalRewardsFixture.kt
- src/test/kotlin/org/gamekins/migration/LegacyAchievementQuestPersistenceTest.kt
- src/test/kotlin/org/gamekins/migration/LocalRewardCharacterizationTest.kt
- src/test/kotlin/org/gamekins/migration/LocalRewardsRetirementTest.kt
- src/test/kotlin/org/gamekins/migration/QuestTaskGenerationPolicyTest.kt
- src/test/kotlin/org/gamekins/util/PitMavenRunnerTest.kt
- src/test/resources/gamapi/completion-source-method-v1.xml
- src/test/resources/gamapi/legacy-achievement-tasks-v1.xml
- src/test/resources/gamapi/method-coverage-v1.json

### 3 — Documentação Markdown antecedente (15)

Incluir após revisão editorial/privacidade. Documentos históricos não são novos procedimentos a executar.

- docs/branch-coverage-completion.md
- docs/build-challenge-e2e-plan.md
- docs/diagrams/gamapi-architecture.md
- docs/diagrams/gamapi-completion-delivery.md
- docs/diagrams/gamapi-failure-recovery.md
- docs/diagrams/gamapi-query-flows.md
- docs/gamapi-badges-e2e-report.md
- docs/gamapi-e2e-report.md
- docs/gamapi-live-demo.md
- docs/gamapi-outbox.md
- docs/gamapi-resilience-report.md
- docs/gamapi-reward-migration.md
- docs/gamapi-tcc-technical-report.md
- docs/test-challenge-context.md
- docs/windows-challenge-generation.md

### 3 — Evidências JSON e logs sem o bloqueio de caminho pessoal identificado (59)

Candidatos à inclusão deliberada como evidências sanitizadas; não fazer staging indiscriminado de logs. São arquivos copiados/curados para docs, diferentes de target/work.

- docs/evidence/branch-coverage-tests.json
- docs/evidence/build-challenge-analysis-tests.json
- docs/evidence/gamapi-badges-e2e/award-after.json
- docs/evidence/gamapi-badges-e2e/award-before.json
- docs/evidence/gamapi-badges-e2e/award-observed.json
- docs/evidence/gamapi-badges-e2e/award-post.json
- docs/evidence/gamapi-badges-e2e/badge-created.json
- docs/evidence/gamapi-badges-e2e/catalog-before.json
- docs/evidence/gamapi-badges-e2e/catalog-configured.json
- docs/evidence/gamapi-badges-e2e/catalog-final.json
- docs/evidence/gamapi-badges-e2e/jenkins-after.json
- docs/evidence/gamapi-badges-e2e/jenkins-before.json
- docs/evidence/gamapi-badges-e2e/read-visibility.json
- docs/evidence/gamapi-badges-e2e/remote-before.json
- docs/evidence/gamapi-badges-e2e/remote-configured-before-award.json
- docs/evidence/gamapi-badges-e2e/remote-final.json
- docs/evidence/gamapi-badges-e2e/render-and-failure.json
- docs/evidence/gamapi-badges-e2e/replay-after.json
- docs/evidence/gamapi-badges-e2e/replay-before.json
- docs/evidence/gamapi-badges-e2e/replay-post.json
- docs/evidence/gamapi-badges-e2e/rule-created.json
- docs/evidence/gamapi-badges/live-audit.json
- docs/evidence/gamapi-consolidation/test-scope-audit.json
- docs/evidence/gamapi-e2e/build-and-http-excerpts.log
- docs/evidence/gamapi-e2e/coverage.json
- docs/evidence/gamapi-e2e/delivery-and-idempotency.json
- docs/evidence/gamapi-e2e/gamapi-registration.json
- docs/evidence/gamapi-e2e/origin-on-disk.json
- docs/evidence/gamapi-e2e/restored-job-settings.json
- docs/evidence/gamapi-live-demo/challenge-creation.log
- docs/evidence/gamapi-live-demo/coverage-and-source.json
- docs/evidence/gamapi-live-demo/no-auth-verification.json
- docs/evidence/gamapi-live-demo/pending-proof.json
- docs/evidence/gamapi-migration/stage-1-tests.json
- docs/evidence/gamapi-migration/stage-2-tests.json
- docs/evidence/gamapi-migration/stage-3-tests.json
- docs/evidence/gamapi-migration/stage-4-legacy-inventory.json
- docs/evidence/gamapi-migration/stage-4-tests.json
- docs/evidence/gamapi-migration/stage-5-config-roundtrip-tests.json
- docs/evidence/gamapi-migration/stage-5-tests.json
- docs/evidence/gamapi-ranking/live-audit.json
- docs/evidence/gamapi-resilience/concurrent-reconciliation.json
- docs/evidence/gamapi-resilience/environment.json
- docs/evidence/gamapi-resilience/execution-summary.json
- docs/evidence/gamapi-resilience/failed-sent-commit.json
- docs/evidence/gamapi-resilience/integration-cases.json
- docs/evidence/gamapi-resilience/live-jenkins-after.json
- docs/evidence/gamapi-resilience/live-jenkins-before.json
- docs/evidence/gamapi-resilience/live-remote-after.json
- docs/evidence/gamapi-resilience/live-remote-before.json
- docs/evidence/gamapi-resilience/live-ui.json
- docs/evidence/gamapi-resilience/lost-http-response.json
- docs/evidence/gamapi-resilience/maven-summary.log
- docs/evidence/gamapi-resilience/outage-recovery.json
- docs/evidence/gamapi-resilience/permanent-errors.json
- docs/evidence/gamapi-resilience/preservation.json
- docs/evidence/gamapi-resilience/retry-after.json
- docs/evidence/test-challenge-context-tests.json
- docs/evidence/windows-challenge-generation-tests.json

### 5 — Evidências históricas com dados locais: inclusão suspensa (3)

Manter localmente por enquanto. Não apagar nem alterar o original. Decidir depois entre autorização de divulgação ou uma cópia sanitizada rastreável; não tratar como artefato descartável.

- docs/evidence/gamapi-live-demo/after.json
- docs/evidence/gamapi-live-demo/before.json
- docs/evidence/gamapi-live-demo/prepared-build-command.json



## Arquivos criados nesta tarefa

- docs/gamapi-installation.md — guia prático, contratos de cadastro e campos reais da UI.
- docs/gamapi-publication-review.md — este inventário, privacidade e proposta de commits.

Readme.md deve entrar no commit de documentação. Os demais Markdown alterados nesta
tarefa já aparecem na lista inicial acima. Não foi criado arquivo de código.

## Privacidade e preservação

### Markdown

A busca em README e docs cobriu e-mails, nomes em exemplos, caminhos Windows, padrões
de tokens/chaves e referências localhost. Foram encontrados três caminhos com nome
de usuário no roteiro histórico gamapi-live-demo.md. Foram substituídos por %DEMO_REPO%,
com nota indicando que o exemplo publicado não é mais transcrição byte a byte.
Isso não muda desafio, UUID, timestamp, resultado ou configuração histórica real.

Não foi encontrado e-mail pessoal nos Markdown examinados; participant@example.org
é um exemplo. A afirmação anterior de que o roteiro continha e-mail pessoal foi
corrigida no relatório consolidado. Autores de publicações, atribuições do Gamekins
e o endereço público do fork são mantidos: não são exemplos de participantes.

Endereços localhost/127.0.0.1 foram mantidos quando identificam contexto histórico,
com aviso de que não são serviços públicos. IRIs de atividades e UUIDs não foram
substituídos: são necessários à correlação das evidências, e não são senhas.
Os novos exemplos usam example.org e usuario@example.com.

Não foram detectados tokens, chaves privadas ou credenciais reais nos Markdown
pelos padrões e revisão realizados. Campos como secret=false são metadados de
achievement, não segredo de autenticação. Nenhum valor de .env foi copiado.

### Conteúdo não Markdown e revisão pendente

Três JSON históricos possuem caminhos locais com identificação do computador:
after.json, before.json e prepared-build-command.json em evidence/gamapi-live-demo.
Eles NÃO foram alterados. A anonimização poderia alterar comandos, hashes e a
rastreabilidade do experimento, por isso esta proposta suspende sua inclusão.
Não fazer um commit geral de docs antes de decidir o tratamento dessas evidências.

XApiStatementMapperTest contém um nome de exemplo em teste de escaping e e-mail
example.org; não foi identificado e-mail pessoal nesse fixture. O código permanece
intocado e o teste é candidato à inclusão. Demais fixtures XML/JSON são dados
sintéticos de compatibilidade, não cópias dos usuários reais.

Os três logs em docs/evidence são trechos/resumos intencionais do experimento:
gamapi-e2e/build-and-http-excerpts.log, gamapi-live-demo/challenge-creation.log e
gamapi-resilience/maven-summary.log. Não contêm o bloqueio de caminho pessoal
identificado nesta busca; são candidatos à revisão e inclusão, não à exclusão automática.

O relatório técnico contém um anexo histórico e links para checkouts irmãos da
GamAPI/Ralph. Esses links funcionam no workspace conjunto, mas não equivalem a
URLs públicas independentes. Antes de distribuir documentação isoladamente,
identifique também as revisões dos outros repositórios. Não se alterou o backend.

## Arquivos que devem permanecer fora do Git

- target/: classes, pacotes HPI, relatórios Surefire, logs brutos, cópias/experimentos
  temporários e diretórios de JenkinsRule. O pacote pode ser distribuído como artefato
  de release posteriormente, não como código versionado.
- work/: JENKINS_HOME de desenvolvimento, jobs, usuários, credenciais, builds,
  logs operacionais e outbox real. Não fazer inclusão forçada desses diretórios.
- .idea/ e arquivos .iml, já ignorados.
- .env, credenciais, chaves e backups locais, se forem criados no plugin.
- Os três JSON históricos acima, até a decisão de privacidade. Não removê-los do disco.

git ls-files target work não retornou arquivos; git check-ignore/status --ignored
confirmaram os diretórios target e work ignorados. Não há HPI/JAR/class/temporários
acidentalmente presentes no inventário não rastreado apresentado.

## .gitignore

O arquivo atual cobre .idea/, *.iml, target/ e work/. Ele é suficiente para os
artefatos hoje observados e NÃO foi alterado.
É recomendável, em mudança separada, avaliar .env/.env.* e exceção para .env.example,
além de chaves/backups realmente usados no repositório. Não foi encontrada necessidade
de instalar ferramentas ou ignorar genericamente todo *.log: isso esconderia evidências
intencionais. Regras adicionais só devem seguir a seleção revisada.

## Remotes, branch e reprodução

- origin (fetch/push): https://github.com/RafaelaTieri/gamekins-plugin.git
- Nenhum remote upstream configurado.
- Branch atual: feat/gamapi-integration; HEAD 5ca3967, mesmo ponto de main nesta inspeção.
- feat/gamapi-integration não possui upstream de tracking configurado.
- As referências locais disponíveis são origin/HEAD e origin/main.
- Nenhum fetch/consulta ao servidor remoto foi feito; não se conclui que outras
  branches inexistam no GitHub apenas por esse cache.
- O POM ainda contém metadados do upstream Gamekins; README distingue a integração
  deste fork. Qualquer alteração de metadados fica fora desta tarefa Markdown.

HEAD sozinho não contém a integração: os arquivos novos e as alterações precisam
ser preservados juntos. O [relatório consolidado](gamapi-tcc-technical-report.md)
registra o fingerprint do estado validado e os resultados de 284 JVM/18 JS.
Não foi necessário repetir testes de implementação para alterações somente documentais.

## Proposta de organização dos commits

1. Correções nativas de geração/verificação e Windows/PIT: Branch/Test Challenge,
   ChallengeFactory, MutationUtil, PitMavenRunner, contexto em Constants/GamePublisher
   e regressões correspondentes. Revisar dependências antes de separar hunks.
2. Núcleo GamAPI: configuração/Jelly, mapper, tipos, snapshot/origem, persistência,
   recorder, reconciliação, publicador/cliente e ligação em GameUserProperty/PublisherUtil.
3. Autoridade de recompensas e UI: Actions, CustomAPI, EventHandler, Statistics,
   preservação de modelos legados, scripts/Jelly e testes de consultas/permissões.
4. Contratos e regressões complementares: fixtures XML/JSON e testes de migração/
   compatibilidade, somente se não tiverem entrado com a implementação correspondente.
5. Documentação: README, guia, relatório, diagramas e evidências selecionadas.
   Os três JSON com caminhos locais dependem da revisão antes desse commit.

Arquivos com múltiplas responsabilidades, especialmente GameUserProperty, PublisherUtil,
GameJobProperty e GamApiClient, podem exigir revisão por hunk. O plano não garante
que commits intermediários arbitrariamente separados compilem: manter código e testes
dependentes juntos, validar cada fronteira em checkout isolado ou preferir um commit
de implementação coeso seguido da documentação. Não omitir os arquivos Kotlin novos
por estarem não rastreados e não perder a correção local de GameJobProperty.

Não há comando de staging/commit/push para executar automaticamente neste documento.
A seleção é para aceite do proprietário; preservação das evidências sensíveis é a
única pendência de privacidade concretamente identificada para essa seleção.
