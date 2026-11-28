# Migração da autoridade de recompensas — Etapas 1 a 5

> Histórico: este documento descreve a prova anterior com **GamAPI**, atualmente
> denominada **GamiRecord**. Seus resultados e configurações não foram migrados.
> Para a implementação vigente, consulte [Gamekins + GamiRecord](gamirecord-integration.md).

> Endereços localhost/127.0.0.1 neste documento são exemplos locais ou referências
> históricas do ambiente de validação, não serviços públicos. Use os endpoints da sua
> instalação. Os resultados e identificadores históricos permanecem preservados.


> Estado vigente (27/11/2026): as descrições iniciais de addScore/getScore e concessão
> local são caracterização anterior ao corte da Etapa 4, não o comportamento atual.
> O corte e a generalização da Etapa 5 estão registrados adiante. Para totais, auditorias
> e regressão final, consulte a [consolidação técnica](gamapi-tcc-technical-report.md).

Atualizado em 27/11/2026. Este documento registra as Etapas 1 a 5. As seções históricas descrevem a política de cada momento. No código atual, as recompensas locais permanecem desativadas; seis novos tipos de desafios foram integrados, além de Method Coverage v1. Smell e Dummy não são exportados. A instância real não foi atualizada e a Etapa 6 não foi iniciada.

## Destino e fronteiras

O Gamekins permanece responsável pela geração, manutenção e verificação das atividades de programação. A GamAPI será a única autoridade de pontos, insígnias e ranking. Application, Project, Challenge, ProjectChallenge e as regras existentes permanecem no domínio da GamAPI. A associação de um tipo de desafio à sua IRI não depende de classes Kotlin dentro da API.

Os testes distinguem **invariantes operacionais** de **caracterizações temporárias de recompensas locais**. Um teste da segunda categoria não deve impedir uma mudança intencional, mas sua expectativa deve ser substituída por um critério externo explícito; não se deve apenas removê-lo ou devolver zero de métodos antigos.

## Comportamento atual que não pode ser confundido com a arquitetura final

### Pontuação: três mecanismos diferentes

1. O campo privado `GameUserProperty.score` é um mapa por projeto, serializado no usuário.
2. `addScore(project, amount)` incrementa somente esse mapa. `completeChallenge()` e `completeQuestTask()` movem estado, mas não fazem esse incremento por conta própria.
3. `getScore(project)` calcula a soma de `getScore()` dos desafios concluídos e quest tasks concluídas. Não retorna o saldo do mapa e não inclui quests completas nem compensações de quests inviáveis.

Exemplos protegidos por `LocalRewardCharacterizationTest`:

| Operação | Campo score | getScore |
| --- | --- | --- |
| addScore(40), sem conclusões | 40 | 0 |
| Concluir diretamente desafio de 3 pontos | permanece 40 | 3 |
| Concluir diretamente quest task de 2 pontos | permanece 40 | 5 |
| checkQuests conclui duas etapas de 2 e 3 pontos | 7 (etapas + bônus) | 0, se não houver desafios/tarefas concluídos nas listas próprias |
| Quest inviável após etapa de 2 pontos | 3 (etapa + bônus) | 0 nas mesmas condições |

Esses valores são evidências da semântica atual, não saldos a importar para a GamAPI. Parar de chamar `addScore()` não elimina o cálculo derivado. Não recalcular nem migrar recompensas históricas automaticamente.

### Verificações de PublisherUtil

- `checkSolved()`: verifica desafios atuais, move conclusões e credita pontos locais no caminho original. Method Coverage habilitado passa pelo recorder persistente. Repetir a verificação depois da retirada da lista ativa não cria outra conclusão. Dummy é removido sem entrar na lista de conclusões recompensadas nem no contador de desafios reais; o evento original de notificação continua existindo.
- `checkQuests()`: mantém etapas, registra conclusão da quest e credita sua recompensa. Pode avançar várias etapas numa chamada, mas emite um evento de etapa naquele ciclo. Uma quest parcialmente resolvida que se torna inviável é preservada como inacabada e pode creditar compensação por etapas resolvidas. Esses fatos não passam automaticamente pelo mapper de Method Coverage.
- `checkQuestTasks()`: mantém progresso, emite evento de progresso ou conclusão, move a tarefa concluída e incrementa pontos. A tarefa não é recompensada novamente após sair da lista ativa.
- `checkAchievements()`: move achievements comuns, aumenta marcos de progresso e incrementa contagens de badges por faixa. Não acrescenta pontos por essas concessões. Uma mesma observação pode conceder outro badge local em uma nova avaliação; isso não é idempotência de insígnias externas.

`getTotalCompletedAchievementCount()` agrega achievements comuns, marcos alcançados e faixas de badges ocupadas. Não corresponde nem à soma de todas as repetições de badges nem à contagem utilizada por `SolveAchievementQuestTask`.

### Dependência que deve ser resolvida antes do corte

`SolveAchievementQuestTask` captura o número inicial de **achievements comuns concluídos no projeto**. Só conclui quando esse número aumenta. Pontos, progresso de achievements e conclusões em outro projeto não satisfazem a condição. Desativar a concessão local antes de migrar essa tarefa pode deixá-la permanentemente pendente.

Não converter seu baseline local em quantidade de insígnias GamAPI: não são unidades equivalentes. A regra para tarefas antigas precisa ser explícita e preservar seu registro. A geração futura pode usar um novo objetivo de insígnia externa, consumindo um snapshot persistido e atualizado fora do build. Não consultar a rede dentro da verificação de tarefas.

### Pré-condição de cadastro identificada na validação

`PropertyUtil.realUser()` reconhece propriedades de conta (`Details`/`UserDetails`); criar somente um objeto `User` não basta para reproduzir um participante real. Isso independe de ativar autenticação global: uma conta com Details pode existir com `SecurityRealm.None`, como no cenário desta integração.

O primeiro fixture de recuperação não tinha Details. Após reload, `GameUserProperty.setUser()` limpava seu mapa de achievements pendentes por considerá-lo um usuário não real. Uma gravação posterior preservava participação sem as entradas esperadas por `readResolve()`, que lançava NullPointerException na leitura seguinte. O leitor robusto do Jenkins podia então descartar a propriedade; o monitor OldDataMonitor não expôs esse erro nessa execução. A causa foi identificada capturando `ReadError` no contexto do XStream sobre XML exclusivamente sintético.

O fixture final cria uma conta válida no Jenkins temporário e verifica `realUser()` antes e depois das recargas, sem ativar o realm. Nenhuma correção de produção foi feita. Essa dependência original de cadastro deve ser preservada/investigada na migração; não se promete recuperação de snapshots arbitrariamente inconsistentes nem se deve importar cadastros sem verificar essa pré-condição.

## Invariantes operacionais permanentes

| ID | Invariante | Proteção nesta etapa |
| --- | --- | --- |
| OP-1 | Limite de desafios ativos é respeitado; geração não concede recompensas | `LocalRewardCharacterizationTest`, `ChallengeFactoryTest` |
| OP-2 | Sem arquivos alterados elegíveis, o placeholder Dummy não é uma geração real recompensada | `LocalRewardCharacterizationTest` |
| OP-3 | Condições reais de conclusão permanecem separadas da política de recompensa | `MethodCoverageChallengeTest`, `GamApiMigrationRecoveryTest` |
| OP-4 | Method Coverage conclui por diminuição de linhas não cobertas, mesmo sem cobertura total; cobertura inalterada não conclui | `GamApiMigrationRecoveryTest` (10 → 9 linhas não cobertas) |
| OP-5 | Listas ativas/concluídas, etapas, tarefas e eventos operacionais continuam coerentes | `LocalRewardCharacterizationTest`, `QuestTest`, testes de quest tasks |
| OP-6 | Instâncias distintas com alvos iguais não compartilham identidade de conclusão | `GamApiMigrationRecoveryTest` |
| XP-1 | UUID v1 de statement depende do completionId persistido, e não de nome, e-mail, alvo ou data mutável | `XApiMigrationContractTest`, `XApiStatementMapperTest` |
| XP-2 | Payload completo e IRIs do contrato atual são preservados | fixture `src/test/resources/gamapi/method-coverage-v1.json` e `XApiMigrationContractTest` |
| XP-3 | Conclusão e origem sobrevivem no mesmo snapshot do usuário; falha da fila é recuperável | `GamApiMigrationRecoveryTest` |
| XP-4 | Uma gravação de usuário não confirmada não autoriza enfileirar a origem | `GamApiMigrationRecoveryTest` |
| XP-5 | Falta de e-mail reserva identidade, persiste origem bloqueada e permite gerar o primeiro JSON depois da correção | `GamApiMigrationRecoveryTest`, `XApiStatementMapperTest` |
| XP-6 | Depois de gerado, o JSON não muda com e-mail ou configuração; reenvios usam os mesmos bytes | `GamApiMigrationRecoveryTest`, `GamApiEventPublisherTest` |
| XP-7 | Reconciliação repetida não duplica fila nem reverte SENT; histórico sem origem não é importado | `GamApiMigrationRecoveryTest`, `XApiPendingEventStoreTest` |
| XP-8 | Arquivo outbox v1 sem metadados de retry continua legível e não é reescrito por registro idêntico | `XApiMigrationContractTest`, `GamApiEventPublisherTest` |
| XP-9 | Falha de transporte conserva PENDING, prazo e payload; sucesso confirmado conserva SENT | `GamApiMigrationRecoveryTest`, `GamApiEventPublisherTest` |

A fixture v1 é **sintética**, com e-mail example.org e completionId `b97f563d-0786-490e-a489-5318e76cf60f`. O UUID literal esperado é `e105f2e0-d798-3748-ba08-6f3b57a13233`, fixando o namespace atual `org.gamekins.gamapi:challenge-completed:v1:`. Não é um registro extraído dos serviços. Não atualizar essa fixture para acomodar uma mudança incompatível: um novo contrato precisa de versionamento explícito e não pode reconstruir eventos já persistidos.

O JSON informa conclusão e sucesso do **objetivo do desafio**, não cobertura de 100%. Não envia pontos locais. O object.id continua sendo a IRI do Challenge cadastrado; grouping contém aplicação e projeto com seus tipos próprios.

## Garantias e limites de persistência

- A origem e a conclusão são modificadas sob o monitor do usuário e persistidas no snapshot desse usuário. Nesta etapa o snapshot também mantém a pontuação local existente.
- A fila é outro arquivo: não existe transação distribuída entre os dois arquivos, a GamAPI e o Ralph.
- Após persistência da origem, falha no registro da fila é reparada pela reconciliação com a mesma identidade e JSON.
- Antes de qualquer save bem-sucedido do usuário, uma falha de processo pode perder a transição em memória; o estado durável anterior permanece. O teste de save com IOException seguido de `User.reload()` caracteriza esse limite, não simula queda completa de processo.
- Reload de usuário e abertura de novo store verificam recuperação do disco; não constituem reinicialização de um processo Jenkins real.
- Um 2xx sem confirmação local de SENT pode exigir reenvio. A entrega não é exactly-once; o receptor deve preservar idempotência.
- Os testes locais verificam não duplicação da origem/fila e reenvio idêntico. Não provam novamente o efeito de recompensa na GamAPI real. Nenhuma regra, endpoint ou teste do repositório GamAPI foi alterado nesta etapa.

## Mapa de testes que precisarão mudar intencionalmente

| Grupo | Expectativas temporárias que mudarão | O que preservar |
| --- | --- | --- |
| `LocalRewardCharacterizationTest` — bloco Legacy reward calculations | Créditos no campo score, total derivado, concessões locais e dependência antiga da tarefa | Movimentação de estados, ausência de duplicação e evidências da transição |
| `GamApiMigrationRecoveryTest` — verificações marcadas Legacy characterization | Igualdade de getScore com pontos do desafio | Conclusão, origem, persistência, identidade, payload e outbox |
| `GamApiCompletionRecorderTest`, `PublisherUtilTest` | Pontos locais após conclusão | Garantias de captura, concorrência, falhas e retomada |
| `AchievementTest`, `ProgressAchievementTest`, `BadgeAchievementTest`, `AchievementUtilTest`, `AchievementInitializerTest` | Concessão local e inicialização de recompensas no fluxo ativo | Compatibilidade de leitura dos dados antigos e extração de fatos ainda necessária |
| `SolveAchievementQuestTaskTest`, `QuestTaskFactoryTest` | Baseline local e geração do objetivo antigo | Regra explícita para tarefas existentes, persistência e novo objetivo testado |
| `ActionUtilTest`, `GamApiPointsUiTest`, `GamApiRankingReaderTest`, `GamApiBadgesUiTest` e testes JS de interface | Coexistência de tabelas/recompensas locais com externas | Permissões, identificação do participante, escopo de projeto/aplicação, estados de consulta e ordenação remota |
| Testes getScore de desafios, quests e quest tasks | Valores de recompensa locais | Critérios de geração, solvabilidade, progresso e conclusão |

Não confundir testes temporários com lixo a apagar em bloco: separar cada assert de recompensa dos asserts operacionais ao implementar o corte.

## Critérios de aceitação das próximas etapas

1. **Interface exclusivamente GamAPI:** nenhum ponto/ranking/achievement local nas páginas de recompensas, equipes ou pastas. Posição e pontos do job vêm do ranking do projeto, não do endpoint global de pontos. Participante fora do top 10 não é tratado como tendo zero. Estados vazio/desabilitado/indisponível permanecem explícitos; sem fallback local. Os vínculos dos participantes e filtros de insígnias são preservados.
2. **Dependência de conquistas:** especificar e testar migração de `SolveAchievementQuestTask` antiga e geração de seu substituto antes de parar concessões. Nenhuma comparação direta entre baseline local e contagem externa, nenhuma conclusão fictícia, nenhuma requisição HTTP no build.
3. **Corte das recompensas locais:** parar tanto os incrementos quanto os consumidores do cálculo derivado. Desafios e tarefas continuam concluindo; dados históricos continuam legíveis. Não trocar os métodos antigos por constantes nem apagar XML existente. Não voltar a conceder localmente quando a GamAPI estiver indisponível/desabilitada no modo externo.
4. **Novos tipos:** uma IRI configurada e Challenge/ProjectChallenge por tipo real suportado; generalizar captura sem mudar identidades/payloads antigos. Dummy continua excluído. Definir tratamento de quests/etapas/armazenados sem recompensar o mesmo fato em duplicidade.
5. **Novas atividades e regras:** builds e métricas têm contrato próprio, autoria e unidades verificáveis; não são Method Coverage artificial. Preservar POINTS_THRESHOLD e CHALLENGE_COMPLETED; ampliar somente os contratos necessários. Não alterar interpretação de statements históricos.
6. **Validação de migração:** testar falhas antes/depois dos saves, reload, reconciliação repetida, reenvio idêntico e concorrência. Testar projetos diferentes para evitar mistura de saldo global e saldo do projeto. E2E real somente com autorização específica, sem importar automaticamente conclusões anteriores ao corte.

## Execução isolada

As novas suites não agendam builds. `LocalRewardCharacterizationTest` usa estado real de GameUserProperty em memória, alvos simulados e intercepta notificações. `GamApiMigrationRecoveryTest` usa um JenkinsRule temporário, contas sintéticas válidas (senha de teste transformada pelo Jenkins em hash), relatório JaCoCo simulado e transporte mockado, sem acessar o Jenkins de demonstração. O endereço de configuração da fixture não corresponde a nenhum serviço real.

Os testes existentes de publicador usam mocks e/ou um servidor HTTP de teste em `127.0.0.1` com porta efêmera. Nenhum aponta para a GamAPI real. A suite antiga `GamApiCompletionRecorderTest` não integra a seleção desta etapa porque um cenário agenda um build em JenkinsRule; seus casos de recuperação relevantes são exercitados na nova suite sem agendamento.

Não executar `hpi:run`, scripts de replay, builds do job de demonstração nem testes end-to-end reais para validar esta etapa.

### Comandos executados e resultados

Compilação inicial e validação das três novas suites:

```powershell
mvn '-Dtest=LocalRewardCharacterizationTest,XApiMigrationContractTest,GamApiMigrationRecoveryTest' '-Djacoco.skip=true' test
```

Essa execução compilou produção e testes e revelou ajustes necessários nos fixtures: acesso ao vínculo protegido UserProperty/User, interceptação do método estático EventHandler.addEvent e a pré-condição de conta válida descrita acima. Os problemas foram corrigidos exclusivamente no código novo de teste. A sandbox inicialmente impediu o acesso ao cache Maven; as execuções autorizadas seguintes ocorreram fora dela, sem mudar seus alvos temporários de teste.

Após os ajustes, compilação de testes e execução isolada final da recuperação:

```powershell
mvn 'kotlin:test-compile@test-compile' surefire:test '-Dtest=GamApiMigrationRecoveryTest' '-Djacoco.skip=true'
```

Resultado: **6 cenários passaram**, zero falhas/erros. Log: `target/gamapi-migration-recovery-diagnostic.log`. As execuções intermediárias desse comando serviram ao diagnóstico do fixture; o resultado acima é da versão final com conta válida. Não houve mudança de produção para acomodar os testes.

Regressão final, reutilizando as classes já compiladas:

```powershell
mvn surefire:test '-Dtest=LocalRewardCharacterizationTest,XApiMigrationContractTest,GamApiMigrationRecoveryTest,PublisherUtilTest,ChallengeFactoryTest,MethodCoverageChallengeTest,QuestTest,SolveAchievementQuestTaskTest,QuestTaskFactoryTest,SolveChallengesQuestTaskTest,SolveChallengesWithoutRejectionQuestTaskTest,AchievementTest,ProgressAchievementTest,BadgeAchievementTest,AchievementUtilTest,AchievementInitializerTest,XApiStatementMapperTest,XApiPendingEventStoreTest,GamApiEventPublisherTest' '-Djacoco.skip=true'
```

Resultado: **BUILD SUCCESS, 288 testes aprovados, zero falhas/erros**. São 19 suites selecionadas e 290 nós testcase nos XMLs, dos quais 2 estão desabilitados previamente. Os 20 novos cenários (12 de caracterização local, 2 de contrato e 6 de recuperação) passaram integralmente.

Os cenários desabilitados preexistentes são `ChallengeFactoryTest — Inconsistent results needs to be checked` e `QuestTaskFactoryTest — Generate one QuestTask`. Não foram habilitados nem modificados. A geração probabilística coberta por esses casos não é declarada validada. A seleção também inclui containers FeatureSpec com asserts sem nós testcase próprios; a contagem foi conferida pelos nós XML, pois os atributos de suites/containers e o resumo Maven não representam corretamente os skips nessa combinação de versões.

Log final: `target/gamapi-migration-regression-tests.log`. Evidência sanitizada: [stage-1-tests.json](evidence/gamapi-migration/stage-1-tests.json).

A comparação SHA-256 confirmou **337 arquivos de produção sem alteração**, incluindo GameJobProperty.kt, além da configuração persistida e da fila do job real gamekins-demo. O repositório GamAPI permaneceu sem alterações. `git diff --check` passou. Não houve agendamento de builds, replay, concessão manual, mudança de UI, configuração de serviços ou commit. A Etapa 2 não foi iniciada.

## Etapa 2 — apresentação exclusivamente GamAPI

Implementação em 26/11/2026. Esta seção atualiza o estado da migração; os resultados da Etapa 1 acima são históricos. O corte das concessões internas ainda não foi feito e a Etapa 3 não foi iniciada.

### Leaderboard do job

- A única tabela de classificação usa `GET /projects/:projectId/leaderboard`, por meio do endpoint Jenkins `leaderboard/gamApiRanking`, do `GamApiRankingReader` e do cliente existentes.
- A página não apresenta mais a classificação local, Score, contagem de achievements locais, ranking de equipes ou coluna de pontos globais. Também não carrega GamApiPoints.js nem o antigo script de tabela/avatares LeaderboardActionOnload.js.
- GamApiRanking.js mantém posições, pontos e ordem recebidos. O plugin não ordena a classificação por saldo local nem acrescenta usuários ausentes com posição ou pontuação zero.
- A relação de participantes é uma **lista separada**, sem pontuação e sem posições, com nome, link do perfil e vínculo de equipe. Sua ordenação alfabética serve apenas à navegação. O DTO Participant não contém campos de recompensa; não são criados valores constantes para satisfazer UserDetails antigos.
- A interface identifica o limite de dez participantes e explica que ausência nessa lista não significa zero pontos.
- Em integração desabilitada, resultado vazio, projectId ausente, URL ausente ou indisponibilidade, o estado é exibido sem recuperar a tabela local. URL ausente tem o novo estado de consulta MISSING_CONFIGURATION; não há mudança no contrato xAPI.

O endpoint global `leaderboard/gamApiPoints`, GamApiPointsReader e GamApiPoints.js foram preservados por compatibilidade, mas **não são consumidos pelas páginas migradas**. O total global não é apresentado como saldo do projeto.

### Equipes e pastas

GamAPI não oferece classificação de equipes nem soma/classificação entre projetos. O vínculo de equipe continua aparecendo como informação cadastral no diretório do job, sem ranking.

A página de pastas tornou-se um diretório de links para os leaderboards dos jobs descendentes legíveis que efetivamente possuem a Action do Gamekins. Não executa consultas remotas durante a renderização, não soma pontos e não combina rankings. Pastas vazias têm mensagem explícita. Os projetos continuam tendo suas próprias configurações e estados; integração desabilitada em um job não gera uma classificação alternativa.

`ActionUtil.getUserDetails/getTeamDetails` e os getters legados equivalentes das Actions permanecem disponíveis, pois outros consumidores ainda podem depender deles. Os novos templates não os chamam. A remoção dessas saídas antigas será avaliada na Etapa 4, junto com as demais APIs públicas.

### Achievements do perfil

- O template contém somente o seletor de projeto, navegação para seu leaderboard e a lista de insígnias GamAPI.
- Foram retiradas as listas locais de achievements comuns, secretos, de progresso e badges, seus contadores e ações de apresentação associadas.
- A seleção é renderizada pelo servidor usando `getGamApiParticipantProjects()`: somente jobs existentes, com participação e permissão de leitura. Inclui integrações desabilitadas para que seu estado possa ser explicado, em vez de restaurar conquistas locais ou esconder silenciosamente o projeto.
- O JavaScript de navegação não usa jQuery, os containers locais removidos, getAchievementsCount, getCompletedAchievements, getBadgeAchievements, getProgressAchievements ou getUnsolvedAchievements. Não depende de User.current para permitir a navegação de um perfil legível.
- Mantém-se o evento `gamekins:project-selected`, consumido por GamApiBadges.js. Os caminhos de projetos aninhados são codificados por segmento e respeitam o contexto do Jenkins.
- O leitor existente consulta `GET /badges/earned?mbox=...` para o **dono do perfil**, valida o ator retornado no cliente e filtra por IRIs de aplicação e projeto no leitor.
- Nome, descrição e data são renderizados como texto quando disponíveis. Não há concessão no frontend, avaliação local de regras ou carregamento de imagens externas de insígnias.
- Carregamento, vazio, falta de configuração/e-mail, não participação, desabilitado e indisponibilidade continuam distintos. Sem projeto selecionado não há requisição. Trocar de projeto cancela a consulta anterior e impede que respostas atrasadas sobrescrevam a seleção atual.

Nenhuma página migrada inclui componentes de recompensas locais ou assinaturas de suas notificações. As notificações originais do backend para consumidores legados permanecem fora desta etapa.

### Permissões e limites

As consultas de ranking continuam exigindo Item.READ antes de consultar dados externos. O diretório de participantes exige a mesma permissão. A navegação de pastas valida a leitura tanto da pasta quanto dos jobs descendentes. Os metadados de projetos no perfil exigem Jenkins.READ e Item.READ; a consulta de insígnias conserva a verificação de participação.

Os caches e timeouts existentes foram mantidos: dados consultados podem permanecer em cache por 30 segundos. Uma falha posterior à expiração produz indisponibilidade, não uma recompensa local. O ranking continua limitado ao top 10, sem paginação nova. O projectId da configuração precisa corresponder ao projeto pretendido pelas IRIs; não foi criado um endpoint novo para validar essa correspondência. Não há agregação nova de multibranch/projetos.

A validação usa JenkinsRule temporário, dados sintéticos, mocks e servidores loopback de teste. Não comprova atualização da instância real que já esteja executando uma versão anterior do plugin; seu carregamento deverá ocorrer numa janela autorizada de atualização, sem presumir que este trabalho realizou deploy.

### Superfícies locais remanescentes para a Etapa 4

| Superfície | O que permanece nesta etapa |
| --- | --- |
| TaskAction/index.jelly — Challenges/Quests | Badges textuais de pontos locais de desafios e quest tasks atuais/concluídos. O fluxo operacional não foi alterado |
| CustomAPI.kt | Consultas legadas de score, achievements comuns, badges e progress achievements |
| GameUserProperty — endpoints antigos | Contadores e listas locais ainda acessíveis aos consumidores antigos; não usados pela nova página |
| ActionUtil, LeaderboardAction e FolderLeaderboardAction — getters antigos | Projeções locais com score e conquistas ainda disponíveis fora dos templates migrados |
| GameUserProperty.printToXML e Statistics | Exportações/histórico de score e contagens de conquistas locais |
| EventHandler, eventos de achievement e BuildFinishedEvent | E-mails/WebSocket originais de concessões locais para consumidores legados; sem assinatura nas páginas migradas |
| Estado persistido e avatares legados | Campos, listas e preferências mantidos para compatibilidade e processamento existente |

Não declarar a eliminação global das recompensas locais: esta etapa substitui sua apresentação no Leaderboard e Achievements e a agregação visual de pastas. PublisherUtil, cálculo de pontos, concessão de achievements, SolveAchievementQuestTask, captura de conclusão, mapper, outbox e publisher permanecem com seu comportamento anterior.

### Arquivos desta etapa e validação

Produção: LeaderboardAction.kt, FolderLeaderboardAction.kt, apenas o novo getter de navegação em GameUserProperty.kt, GamApiRankingReader.kt, os três templates index.jelly de LeaderboardAction/FolderLeaderboardAction/GameUserProperty e GameUserPropertyIndex.js/GamApiBadges.js/GamApiRanking.js.

Testes: adaptados GamApiPointsUiTest, GamApiBadgesUiTest, GamApiRankingReaderTest e os testes JS de ranking/insígnias; criados GamApiFolderUiTest e gamapi-profile-navigation.test.cjs. Os asserts de coexistência visual de recompensas locais foram substituídos; os asserts que preservam os pontos/conquistas internos foram mantidos. Os testes da Etapa 1 permanecem inalterados.

Os testes cobrem ausência de colunas e blocos locais, participante fora do ranking sem pontuação inventada, ordem externa, vínculos de equipe sem classificação, pastas e permissões, perfil sem projetos, ator/contexto das insígnias, configuração incompleta, indisponibilidade, navegação sem elementos legados, texto seguro e respostas atrasadas.

### Resultados da Etapa 2

**27 suites JVM: 360 testes aprovados, zero falhas/erros e 2 cenários antigos desabilitados** (362 nós testcase auditados). Os 20 novos cenários da Etapa 1 passaram integralmente. **18 testes JavaScript aprovados**, zero falhas/desabilitados. No total, 378 testes executados e aprovados; 2 cenários permaneceram desabilitados.

Os dois cenários antigos são os mesmos registrados na Etapa 1: `ChallengeFactoryTest — Inconsistent results needs to be checked` e `QuestTaskFactoryTest — Generate one QuestTask`. Seus fontes e razões históricas não foram alterados. Não se declara cobertura desses cenários.

A compilação de produção ocorreu no ciclo inicial `mvn ... test`. A validação ajustou o uso da API HtmlUnit nos novos asserts, a expressão Jelly da lista vazia de pastas e o fixture que registra o leaderboard pela GameJobProperty existente. A regressão final recopiou os recursos e recompilou todos os testes; não houve alteração adicional de cálculo/concessão para satisfazê-los.

Comando final JVM:

```powershell
mvn resources:resources 'kotlin:test-compile@test-compile' surefire:test '-Dtest=LocalRewardCharacterizationTest,XApiMigrationContractTest,GamApiMigrationRecoveryTest,PublisherUtilTest,ChallengeFactoryTest,MethodCoverageChallengeTest,QuestTest,SolveAchievementQuestTaskTest,QuestTaskFactoryTest,SolveChallengesQuestTaskTest,SolveChallengesWithoutRejectionQuestTaskTest,AchievementTest,ProgressAchievementTest,BadgeAchievementTest,AchievementUtilTest,AchievementInitializerTest,XApiStatementMapperTest,XApiPendingEventStoreTest,GamApiEventPublisherTest,ActionUtilTest,GamApiPointsUiTest,GamApiBadgesUiTest,GamApiFolderUiTest,GamApiRankingReaderTest,GamApiBadgesReaderTest,GamApiClientRankingTest,GamApiClientBadgesTest' '-Djacoco.skip=true'
```

Comando final JavaScript:

```powershell
node --test src/test/js/gamapi-points.test.cjs src/test/js/gamapi-ranking.test.cjs src/test/js/gamapi-badges.test.cjs src/test/js/gamapi-profile-navigation.test.cjs
```

Logs locais: `target/gamapi-stage2-regression-tests.log` e `target/gamapi-stage2-js-tests.log`. Evidência sanitizada, contagens por suite e manifesto dos arquivos alterados: [stage-2-tests.json](evidence/gamapi-migration/stage-2-tests.json). Nenhum HTML de perfil, e-mail, credencial ou conteúdo de evento real foi exportado como evidência.

Dos 337 arquivos de produção comparados com o início desta etapa, apenas os 10 arquivos de apresentação/consulta listados acima mudaram; os outros 327 permaneceram iguais. GameJobProperty.kt, ActionUtil.kt, PublisherUtil.kt, SolveAchievementQuestTask, GamApiClient, mapper, captura, store, reconciliação e publisher permaneceram sem alterações. A configuração do job real e sua fila também mantiveram os hashes anteriores. GamAPI permaneceu sem alterações e `git diff --check` passou.

Não foram executados builds Jenkins, envios reais, alterações de serviço/banco/Ralph ou commits. A Etapa 2 está concluída; a Etapa 3 não foi iniciada.

## Etapa 3 — geração independente de achievements e preservação das tarefas legadas

Esta seção atualiza o estado após as Etapas 1 e 2. A solução compatível é **interromper a geração de SolveAchievementQuestTask**, mantendo a classe e o comportamento das instâncias antigas. Não foi criado outro tipo de tarefa nem realizada migração dos registros persistidos. A Etapa 4 não foi implementada.

### Investigação do fluxo existente

| Ponto | Comportamento confirmado |
| --- | --- |
| QuestTaskFactory.chooseQuestTaskType | Antes desta etapa, incluía SolveAchievementQuestTask com peso 1, sem exigir integração GamAPI habilitada |
| Construtor SolveAchievementQuestTask | Captura o número de achievements comuns concluídos no projeto, em startNumberOfAchievements; não captura o total agregado de badges/progress achievements |
| isSolved | Compara a contagem atual com o baseline; se aumentou, registra solved e os achievements adicionais. Não consulta insígnias externas. Não incrementa currentNumber nesse algoritmo antigo |
| Associação ao usuário/projeto | Está nos mapas currentQuestTasks/completedQuestTasks da GameUserProperty e no usuário dono da propriedade. A tarefa antiga não armazena userId, IRI de aplicação ou IRI de projeto próprios |
| PublisherUtil.checkQuestTasks | Passa o dono da propriedade e o projeto à verificação, mantém progresso, move tarefas concluídas, emite eventos e credita a pontuação original |
| PublisherUtil.checkUser | Verifica achievements, quests e quest tasks; gera tarefas para a capacidade disponível e salva o usuário. O snapshot do usuário inclui as tarefas e seus campos |
| GameUserProperty.readResolve | Inicializa mapas de tarefas ausentes em XML antigo, preservando listas existentes; não chama o construtor da tarefa para refazer seu baseline nem transforma tarefas de achievements em insígnias |
| Quest | Mantém etapas de Challenge e currentStep, em fluxo separado. SolveAchievementQuestTask é uma QuestTask, não um Challenge usado como etapa de Quest |
| checkQuests | Verifica etapas/conclusão/solvabilidade e mantém as recompensas locais originais. Não foi alterado. A chamada de geração de novas Quests nesse fluxo já estava comentada e não foi reativada |

Outros consumidores diretos de achievements locais permanecem: PublisherUtil.checkAchievements e sua emissão de eventos; inicialização, compatibilidade e contadores na GameUserProperty; getters legados de ActionUtil/FolderLeaderboardAction; CustomAPI, exportações e notificações. A interface da Etapa 2 não voltou a consumi-los.

### Por que não criar uma tarefa de insígnia externa agora

GamApiBadgesReader é um leitor de apresentação, com timeout e cache em memória por 30 segundos. Não mantém um snapshot persistente operacional nem um baseline de insígnias destinado a quests. Usá-lo diretamente em isSolved introduziria HTTP no build e permitiria que disponibilidade/cache determinassem o progresso.

Uma tarefa externa correta seria possível se sua insígnia viesse de uma atividade independente, com consulta fora do build, snapshot durável e identificação de usuário/aplicação/projeto. Não há evidência de um ciclo obrigatório no modelo atual; o risco aparece se a insígnia aguardada depender justamente da conclusão da própria tarefa. Definir esse objetivo e acrescentar sincronização, estado persistido, política de falha e baseline seria uma ampliação arquitetural desnecessária para retirar a dependência da geração futura. Foi adotada a alternativa menor expressamente permitida: parar de gerar o tipo local.

Não existe, portanto, um novo snapshot de insígnias, consulta externa de progresso, comparação entre contagens locais e externas ou nova regra na GamAPI. Os testes de ator/aplicação/projeto e indisponibilidade dos leitores da Etapa 2 continuam protegendo suas consultas existentes; essas consultas não passam a concluir tarefas.

### Política de geração implementada

QuestTaskFactory deixou de incluir o tipo legado no sorteio e de construí-lo no caminho de geração. Não houve mudança na API pública da factory nem nos algoritmos de desafios comuns.

A política é da geração do fork e vale também para jobs sem integração habilitada. Desabilitar a GamAPI ou ocorrer uma indisponibilidade não restaura a geração do tipo legado. Não há flag nova, consulta externa ou fallback dependente da rede nessa escolha.

Os pesos relativos restantes foram preservados:

| Tipo elegível | Peso |
| --- | --- |
| AddMoreTestsQuestTask | 5 |
| CoverMoreBranchesQuestTask | 5 |
| CoverMoreLinesQuestTask | 5 |
| SolveChallengesQuestTask | 7 |
| SolveChallengesWithoutRejectionQuestTask | 2 |
| ReceiveChallengeQuestTask / SendChallengeQuestTask | 2 cada, somente com mais de um participante |

O conjunto soma 24 posições com um participante ou 28 com múltiplos participantes. A retirada do peso legado renormaliza as probabilidades; não se afirma que as probabilidades absolutas antigas são idênticas. Os testes percorrem todas as posições possíveis, independentemente da ordem do HashMap, sem depender de amostragem aleatória ou reabilitar o teste antigo de sorteio.

O limite de tarefas continua sendo respeitado. Uma tarefa antiga ativa continua ocupando seu slot; a factory não a remove, ignora ou conclui para abrir capacidade. Havendo capacidade livre, novos tipos independentes podem coexistir com ela.

### Tratamento das instâncias antigas — sem migração automática

- Classe, nome serializado, campos e condição antiga foram mantidos. O baseline não é recalculado, zerado ou convertido em quantidade de insígnias.
- Tarefas atuais continuam atuais, com created, solved, currentNumber, numberGoal e startNumberOfAchievements preservados. Registros concluídos conservam os achievements registrados e seus timestamps.
- Enquanto os achievements locais estiverem ativos, uma nova conquista comum do dono no mesmo projeto ainda pode concluir a tarefa pelo fluxo original. A recompensa local original pode ocorrer **somente por essa conclusão real**, não por recarga, geração ou compensação de migração.
- Conquistas de outro usuário ou de outro projeto não satisfazem a tarefa no fluxo de PublisherUtil, que respeita os mapas do proprietário/projeto. Uma insígnia GamAPI não é inserida nessa lista local.
- A identificação de aplicação não existe na tarefa antiga. Não foi inventada uma IRI nem reinterpretado um registro antigo como objetivo externo. Os vínculos originais de usuário e projeto devem ser mantidos em qualquer migração futura.
- As demais tarefas continuam progredindo e concluindo mesmo com uma tarefa legada pendente; quests em andamento não têm suas etapas ou seu progresso reiniciados.

**Limitação antes do corte da Etapa 4:** uma tarefa legada ainda pendente pode ficar sem possibilidade normal de progresso quando as concessões locais forem desativadas e continuar ocupando capacidade. Parar a geração futura não resolve automaticamente esse estoque. Esta implementação não elimina essa dependência histórica nem promete que todas as tarefas legadas serão concluídas antes do corte.

Antes de alterar esses registros, é necessária uma escolha explícita entre alternativas:

1. Adiar o corte para permitir conclusões naturais, reconhecendo que não há garantia de que todas ocorrerão.
2. Manter as pendências como legado preservado, aceitando objetivos sem progresso e slots ocupados depois do corte, com comunicação explícita dessa limitação.
3. Projetar uma operação autorizada de cancelamento/arquivamento com motivo e preservação do registro original, sem evento de conclusão nem compensação. O modelo atual não oferece um estado de cancelamento de QuestTask equivalente a uma conclusão; essa alternativa exige alteração de persistência e testes próprios.
4. Projetar substituição explícita por **outro objetivo**, preservando o original e registrando a decisão. Um objetivo externo exigiria baseline próprio verificado e independente da recompensa da tarefa; nunca converter o número antigo de achievements diretamente.

Nenhuma dessas alterações de estado foi aplicada. O modelo antigo também não possui um UUID próprio da tarefa; uma operação por instância precisará definir identificação/auditoria segura, sem presumir unicidade de timestamps ou de campos mutáveis. Essa decisão deve preceder uma migração persistente, não ser embutida silenciosamente em readResolve.

### Testes e compatibilidade

`QuestTaskGenerationPolicyTest` cobre todos os sorteios válidos, preservação dos outros pesos/tipos, geração pública sem ler achievements ou conceder pontos, respeito ao slot legado, coexistência com tarefa nova e progresso/conclusão de tarefa independente. Um guard no leitor de insígnias falha se o processamento passar a consultá-lo sincronamente.

`LegacyAchievementQuestPersistenceTest` carrega a fixture sintética `src/test/resources/gamapi/legacy-achievement-tasks-v1.xml`, com o formato de campos anterior à alteração. A fixture contém uma tarefa ativa com baseline 2 e uma concluída com seu achievement registrado. Elas são associadas aos mapas de usuários/projetos num JenkinsRule temporário e passam por User.save/User.reload.

Os testes verificam estado ativo e histórico, timestamps e baseline não nulos/não zerados, manutenção do progresso de outra tarefa e de Quest em andamento, ausência de conclusões e pontos artificiais, isolamento entre usuários/projetos, conclusão local legítima do legado uma única vez e continuidade de outras tarefas. Contas de teste possuem Details válidos; nenhum usuário real é modificado. Reload do modelo não é apresentado como reinicialização completa de processo.

Nenhum dos 20 cenários da Etapa 1 precisou mudar: eles continuam caracterizando o legado e as garantias operacionais. O comportamento substituído é **apenas a geração futura** do tipo antigo. A classe e os testes da condição antiga continuam válidos até que uma política explícita de registros existentes seja implementada.

### Resultado e evidências da Etapa 3

**35 suites JVM: 408 testes aprovados, zero falhas/erros e os mesmos 2 cenários antigos desabilitados** (410 nós testcase auditados). Os 11 cenários novos desta etapa e os 20 cenários de caracterização da Etapa 1 passaram. Os testes da interface da Etapa 2 também foram executados. **18 testes JavaScript aprovados**, zero falhas/desabilitados. Total: 426 testes executados/aprovados e 2 cenários desabilitados.

Os cenários desabilitados continuam sendo `ChallengeFactoryTest — Inconsistent results needs to be checked` e `QuestTaskFactoryTest — Generate one QuestTask`. Não foram alterados ou reabilitados. Os testes novos de escolha de tipos não assumem o índice fixo de HashMap que motivou a desativação do cenário antigo.

Comandos executados para os novos testes:

```powershell
mvn '-Dtest=QuestTaskGenerationPolicyTest,LegacyAchievementQuestPersistenceTest' '-Djacoco.skip=true' test
mvn 'kotlin:test-compile@test-compile' surefire:test '-Dtest=QuestTaskGenerationPolicyTest,LegacyAchievementQuestPersistenceTest' '-Djacoco.skip=true'
```

O primeiro ciclo compilou produção e apontou um acesso privado no teste do timestamp de Achievement. O teste foi corrigido para usar sua representação XML pública, sem alterar a classe. O segundo comando concluiu com os 11 cenários aprovados.

Regressão JVM final:

```powershell
mvn surefire:test '-Dtest=LocalRewardCharacterizationTest,XApiMigrationContractTest,GamApiMigrationRecoveryTest,PublisherUtilTest,ChallengeFactoryTest,MethodCoverageChallengeTest,QuestTest,SolveAchievementQuestTaskTest,QuestTaskFactoryTest,SolveChallengesQuestTaskTest,SolveChallengesWithoutRejectionQuestTaskTest,AchievementTest,ProgressAchievementTest,BadgeAchievementTest,AchievementUtilTest,AchievementInitializerTest,XApiStatementMapperTest,XApiPendingEventStoreTest,GamApiEventPublisherTest,ActionUtilTest,GamApiPointsUiTest,GamApiBadgesUiTest,GamApiFolderUiTest,GamApiRankingReaderTest,GamApiBadgesReaderTest,GamApiClientRankingTest,GamApiClientBadgesTest,QuestTaskGenerationPolicyTest,LegacyAchievementQuestPersistenceTest,AddMoreTestsQuestTaskTest,CoverMoreBranchesQuestTaskTest,CoverMoreLinesQuestTaskTest,SendChallengeQuestTaskTest,ReceiveChallengeQuestTaskTest,QuestTaskTest' '-Djacoco.skip=true'
```

Regressão JavaScript:

```powershell
node --test src/test/js/gamapi-points.test.cjs src/test/js/gamapi-ranking.test.cjs src/test/js/gamapi-badges.test.cjs src/test/js/gamapi-profile-navigation.test.cjs
```

Logs locais: `target/gamapi-stage3-policy-tests.log`, `target/gamapi-stage3-regression-tests.log` e `target/gamapi-stage3-js-tests.log`. Evidência sanitizada com comandos, contagens por suite e arquivos: [stage-3-tests.json](evidence/gamapi-migration/stage-3-tests.json). As contagens consideram nós testcase dos XMLs, incluindo os skips omitidos no resumo agregado Maven dessa combinação de versões.

A comparação de 337 arquivos de produção encontrou mudança apenas em **QuestTaskFactory.kt**. Os outros 336 permaneceram iguais, incluindo SolveAchievementQuestTask, GameUserProperty, PublisherUtil, GameJobProperty.kt, interface da Etapa 2, cliente, mapper, outbox, reconciliação e publisher. Configuração e fila do job real mantiveram seus hashes. GamAPI permaneceu sem alterações e `git diff --check` passou. Não houve build Jenkins, envio real, alteração de banco/serviço/Ralph ou commit.

Arquivos criados: `QuestTaskGenerationPolicyTest.kt`, `LegacyAchievementQuestPersistenceTest.kt`, a fixture `legacy-achievement-tasks-v1.xml` e a evidência JSON. Documentação atualizada neste arquivo. Nenhum teste antigo precisou mudar sua condição esperada.

### Pendências antes de implementar a Etapa 4

- Escolher explicitamente a política das tarefas legadas que continuarem ativas; não efetuar conversão ou arquivamento em readResolve. Esta etapa conclui a parte compatível de geração futura, não uma migração irreversível dos registros antigos.
- Retirar concessões locais e consumidores do score derivado, mantendo os estados de conclusão, etapas e tarefas. Não basta remover addScore.
- Tratar as saídas locais remanescentes inventariadas na Etapa 2 e preservar APIs/histórico conforme uma política de compatibilidade explícita.
- Manter classes/formatos necessários à leitura de dados antigos e as pré-condições de usuário reconhecido por realUser.
- Preservar identidade/payload xAPI, persistência da origem, outbox e recuperação. Ampliação de atividades ou novas regras externas continua sendo trabalho separado e não autoriza reinterpretar statements antigos.

A alternativa de parar a geração substitui a proposta inicial de gerar uma nova tarefa externa; o requisito de decidir o destino dos registros legados antes do corte permanece aberto. A Etapa 3 está concluída nesse escopo seguro. A Etapa 4 não foi iniciada.


## Etapa 4 — corte das recompensas locais

### Inventário obrigatório antes do corte

Inspeção exclusivamente de leitura dos arquivos `work/users/*/config.xml`, no home local anteriormente utilizado. Foram lidos dois XMLs, sem erros de análise ou referências de listas/tarefas não resolvidas. A declaração XML 1.1 foi adaptada apenas na cópia em memória do analisador; nenhum arquivo foi regravado. Foram inspecionados os mapas `currentQuestTasks` e `completedQuestTasks`, contando a classe serializada `org.gamekins.questtask.SolveAchievementQuestTask` por chave de projeto. Os hashes dos arquivos lidos permaneceram iguais.

| Projeto | Legadas ativas | Legadas concluídas |
| --- | ---: | ---: |
| gamekins-demo | 0 | 0 |

Evidência sanitizada: [stage-4-legacy-inventory.json](evidence/gamapi-migration/stage-4-legacy-inventory.json). Não contém nomes, e-mails nem conteúdo dos XMLs.

**Limite:** esse resultado cobre os arquivos persistidos naquele home, não o estado ainda não salvo na memória de um processo Jenkins nem outros homes. Não foi usado Console de Scripts, loader de usuários ou build para obter o inventário. Antes de atualizar um controlador, confirmar seu home efetivo e repetir a leitura de um snapshot consistente e atual. Se houver tarefas legadas ativas, parar antes da atualização e obter decisão explícita sobre preservação com slots ocupados ou futura operação auditável de cancelamento/arquivamento. Não existe migração automática nesta implementação.

### Política vigente e preservação operacional

- `PublisherUtil.checkSolved`, `checkQuests` e `checkQuestTasks` conservam verificação, transições e eventos operacionais, sem créditos nem compensação local. Quest incompleta continua sendo preservada como inacabada.
- `checkAchievements` não avalia condições, não avança progressos nem atualiza badges. Retorna a quantidade real de novas concessões: zero. A chave estatística `solvedAchievements` permanece para compatibilidade operacional; não é saldo substituto.
- `GameUserProperty.recordGamApiCompletion` mantém origem, desafio concluído e remoção da lista ativa no mesmo monitor/snapshot do usuário. Apenas a alteração do campo `score` foi retirada. Recorder, mapper, cliente, store, reconciliador e publisher permanecem iguais.
- `GameUserProperty.addScore` e `getScore` estão descontinuados e falham explicitamente com `UnsupportedOperationException`. O segundo não soma mais desafios/tarefas para produzir saldo. Nenhum retorna zero fictício. Consumidores internos ativos foram removidos ou substituídos.
- `Challenge`, `Quest` e `QuestTask.getScore` permanecem como metadados legados de compatibilidade, sem consumidores ativos de recompensa no fluxo, UI ou exportação de saldo. Suas fórmulas históricas não são importadas para a GamAPI.
- O campo serializado `score`, classes de achievements/tarefas e demais mapas persistidos permanecem. `completeAchievement` é API histórica descontinuada, sem chamador de produção no fluxo ativo; fixtures a usam para representar snapshots antigos. `AchievementUtil` e `AchievementInitializer` permitem interpretar os modelos antigos, mas não são executados para conceder recompensas pelo publisher. Definições iniciais não equivalem a conquistas concedidas.
- `readResolve` deixa de atualizar/remover recompensas conforme o catálogo local atual. Títulos, funções, timestamps, progressos e contagens salvos não são substituídos. `setUser` não apaga a lista histórica quando `realUser` for falso; a regra `realUser` para participar/progredir continua inalterada. A leitura ainda depende da disponibilidade das classes históricas, que foram preservadas.
- A classe/condição antiga de `SolveAchievementQuestTask` não foi convertida. Sem novas concessões comuns locais, uma pendência sem condição satisfeita permanece pendente e ocupa seu slot. Testes que inserem um achievement sintético depois do baseline verificam apenas a condição histórica; não representam um novo caminho de concessão em produção. Nenhuma tarefa é concluída por recarga ou pela migração.
- O corte vale também para integração desabilitada ou indisponível. Não há fallback local nem consulta de insígnias no caminho de conclusão de tarefas.

### Interfaces, contratos e notificações

**Contrato legado descontinuado:** os GETs `/gamekins/getScore`, `getCompletedAchievements`, `getUnsolvedAchievements`, `getBadgeAchievements`, `getProgressAchievements`, `getUsers` e `getTeams` retornam **HTTP 410 Gone**, com `error=LOCAL_REWARDS_RETIRED` e `rewardAuthority=GamAPI`, após verificação de leitura do job. O objeto JSON é a resposta direta, conforme `JsonHttpResponse` já utilizado por CustomAPI. Não devolvem coleções/balanços artificiais com HTTP 200.

Consumidores precisam tratar 410 e migrar para as consultas externas já disponíveis nas ações de ranking/insígnias, respeitando seus escopos e estados. Não há substituição por ranking de equipes/cross-project ou por pontos globais apresentados como pontos de projeto. Essa mudança intencional exige comunicação antes da implantação.

Getters legados de ActionUtil/Leaderboard/FolderLeaderboard falham explicitamente em lugar de calcular classificação local. A lista de destinatários usa `ActionUtil.getParticipants`: nome, equipe, URL, avatar e identidade Jenkins, sem pontos/conquistas ou ordenação por recompensa. O endpoint `getUserDetailsForSending` e a tela de envio continuam usando essa lista operacional.

Os endpoints operacionais de desafios/tarefas conservam estados e descrições, mas **retiram o campo JSON `score`**, inclusive em `getCurrentQuestTasks`, que não usava o filtro comum. Essa alteração de schema também é explícita. APIs de armazenamento, rejeição e envio de desafios não foram substituídas por APIs de recompensas.

`TaskAction/index.jelly` deixa de exibir pontos em desafios/tarefas atuais ou concluídos. Descrições, tipos, progresso, ações e listas permanecem. As telas de leaderboard/insígnias da Etapa 2 continuam exclusivamente GamAPI, com seus estados de indisponibilidade.

`EventHandler.addEvent` descarta os três tipos de notificação de recompensa local antes de enfileirar/iniciar sua execução. A geração de e-mails/WebSocket também ignora eventos históricos desses tipos se recebidos numa lista antiga. Notificações operacionais continuam funcionando; não se inventa confirmação de recompensa GamAPI.

`GameUserProperty.printToXML` remove o atributo de saldo atual do usuário. Exporta separadamente `HistoricalLocalRewards frozen="true" storedScore="..."` e `HistoricalLocalAchievements`, rotulados como histórico. Não deriva saldo de novos desafios. `Statistics.RunEntry` preserva contagens antigas e marca `localRewardCounters="historical"` na exportação; novas concessões locais registradas são zero. O XML persistido original não é transformado nesse formato de exportação.

### Alterações intencionais dos testes de caracterização

| Teste | Expectativa substituída | Verificações preservadas/adicionadas |
| --- | --- | --- |
| LocalRewardCharacterizationTest — campo/saldo | addScore concedia e getScore derivava outro total | APIs rejeitam uso; snapshot histórico 40 intacto após conclusões |
| mesmo — checkSolved | crédito local 3 | conclusão única, listas e evento iguais; sem crédito |
| mesmo — quest concluída | crédito 7 | etapas, conclusão única, eventos e ausência de origem xAPI adicional |
| mesmo — quest inviável | compensação 3 | etapas preservadas, estado inacabado, evento operacional |
| mesmo — quest task | crédito 2/saldo derivado 6 | progresso intermediário, conclusão/eventos uma vez, sem crédito |
| mesmo — achievements | concessões comum/progresso/badge e badge repetível | condições antigas satisfeitas não concedem nada; nenhuma notificação; repetição inofensiva |
| mesmo — armazenado/Dummy/geração | leitura de saldo derivado | saldo descontinuado; todos os estados/capacidade/eventos mantidos |
| GamApiMigrationRecoveryTest | recompensa local após Method Coverage | snapshot histórico preservado, inclusive 73; mesma identidade/payload/origem/fila; recuperação/retries |
| QuestTaskGenerationPolicyTest | recompensa da tarefa independente | mesma escolha, geração, progresso, limites e conclusão; sem crédito |
| LegacyAchievementQuestPersistenceTest | créditos durante progresso/conclusão | mesmos XMLs, baseline/timestamps, isolamento e slots; snapshot congelado |
| GamApiPointsUiTest | conferia saldo derivado 8 após abrir UI | lê o campo histórico 8 da fixture; UI e estados externos preservados |
| GamApiCompletionRecorderTest | créditos no snapshot/concorrência | expectativa sem crédito; demais verificações preservadas. Suite não executada nesta etapa: contém um build JenkinsRule. Recuperação validada em GamApiMigrationRecoveryTest sem builds |
| PublisherUtilTest — checkUser | contador solvedAchievements 1 | agora 0; todos os demais contadores mantidos; verifica que condição, concessão e addScore não são chamados |
| EventHandlerTest | enfileirar/notificar achievement | descarte dos três tipos locais; demais eventos/textos operacionais preservados; zero envio WebSocket de recompensas locais |

`HistoricalRewardsFixture` existe apenas nos testes: lê/semeia diretamente o campo congelado para representar dados anteriores ao corte, sem reintroduzir API de concessão em produção. Testes das fórmulas/classes históricas continuam válidos como compatibilidade, não como promessa de recompensas atuais.

`LocalRewardsRetirementTest` acrescenta oito cenários: rejeição explícita dos mecanismos antigos; sete contratos HTTP 410; JSON operacional sem score; destinatários sem recompensa; reload de definições fora do catálogo/tarefa legada intocada; exportação rotulada; renderização de desafios; fluxo completo checkUser com integração habilitada/desabilitada e endereço externo inacessível. Usa JenkinsRule temporário, sem agendar builds.

### Validação da Etapa 4

A compilação final `mvn -DskipTests compile` passou. A validação acumulada das **40 suites JVM selecionadas** terminou com **447 testes aprovados, zero falhas/erros e dois cenários antigos desabilitados** (449 nós testcase auditados). **18 testes JavaScript passaram**. São 465 testes executados/aprovados; não se afirma execução de toda a suíte do repositório.

A primeira regressão completa apontou uma única expectativa antiga de PublisherUtilTest: `solvedAchievements=1`, que agora deve ser zero. Somente essa expectativa foi atualizada, mantendo os demais contadores e acrescentando guards contra avaliação/concessão/addScore. A repetição dessa suite aprovou os 24 testes. Os resultados finais combinam as outras 39 suites da regressão com essa repetição, não um segundo comando completo de 40 suites.

O ciclo inicial dos testes novos também apontou erros nas fixtures (formato JSON direto de CustomAPI, ação Challenges desabilitada e função fictícia inválida para construir Achievement). As fixtures foram corrigidas para os contratos reais, sem mudança de produção para acomodá-las. LocalRewardsRetirementTest e EventHandlerTest passaram juntos com 16 testes; nove cenários são novos nesta etapa.

Comandos executados:

```powershell
mvn -DskipTests compile
mvn '-Dtest=LocalRewardCharacterizationTest,LocalRewardsRetirementTest,QuestTaskGenerationPolicyTest,LegacyAchievementQuestPersistenceTest,GamApiMigrationRecoveryTest,XApiMigrationContractTest,EventHandlerTest' '-Djacoco.skip=true' test
mvn 'kotlin:test-compile@test-compile' surefire:test '-Dtest=LocalRewardsRetirementTest,EventHandlerTest' '-Djacoco.skip=true'
# Regressão de 40 suites: lista completa reproduzível na evidência JSON.
mvn surefire:test '-Dtest=<40 suites listadas na evidência>' '-Djacoco.skip=true'
mvn 'kotlin:test-compile@test-compile' surefire:test '-Dtest=PublisherUtilTest' '-Djacoco.skip=true'
node --test src/test/js/gamapi-points.test.cjs src/test/js/gamapi-ranking.test.cjs src/test/js/gamapi-badges.test.cjs src/test/js/gamapi-profile-navigation.test.cjs
```

Os dois cenários antigos desabilitados continuam sendo ChallengeFactoryTest — “Inconsistent results needs to be checked” e QuestTaskFactoryTest — “Generate one QuestTask”. Nenhum foi alterado ou reabilitado. GamApiCompletionRecorderTest teve expectativas ajustadas e compiladas, mas não foi executado por conter um build JenkinsRule; as suites de recuperação/publisher/store foram executadas sem agendar builds.

Evidência sanitizada com comandos, resultados por suite e inventário completo de arquivos: [stage-4-tests.json](evidence/gamapi-migration/stage-4-tests.json). Logs em `target/gamapi-stage4-*.log`. A comparação com o início da etapa confirmou **13 arquivos de produção modificados e 324 preservados**. Todo o pacote de integração GamAPI, a classe SolveAchievementQuestTask, GameJobProperty.kt e os recursos das interfaces migradas na Etapa 2 permaneceram iguais. Os XMLs dos usuários mantiveram os hashes iniciais; configuração/fila do job mantiveram o baseline anterior. GamAPI não tem alterações no Git. `git diff --check` passou.

Arquivos criados nesta etapa: LocalRewardsRetirementTest.kt, HistoricalRewardsFixture.kt e as duas evidências JSON da Etapa 4. Modificações: fluxo/modelo/consumidores legados, notificação/exportação e TaskAction; comentários de metadados em Challenge/Quest/QuestTask; oito arquivos de testes existentes e dois documentos. A lista de 23 arquivos modificados está em `filesModifiedInThisStage` na evidência, separada das alterações preexistentes do workspace.


### Limites para implantação e próximas etapas

Nenhum HPI foi instalado na instância real, nenhum build foi executado, nenhum statement real foi enviado e nenhum dado Jenkins/PostgreSQL/Ralph foi modificado. O inventário persistido sem pendências não autoriza resolver tarefas que aparecerem depois. Antes da atualização: repetir inventário consistente e comunicar HTTP 410/remoção do campo operacional `score` aos consumidores. Não se garante progresso normal de uma tarefa antiga dependente de novas conquistas locais depois do corte.

Somente Method Coverage mantém o contrato xAPI v1 já implementado. Conclusões de outros desafios, etapas/quests, tarefas, envios e rejeições continuam sendo fatos operacionais locais, sem novos statements nem promessa de recompensa GamAPI nesta etapa. Regras externas novas dependerão de contratos/eventos verificados próprios, mantendo o catálogo Application/Project/Challenge/ProjectChallenge e sem reinterpretar UUIDs ou statements antigos. A Etapa 5 não foi iniciada.

## Etapa 5 — investigação antes da generalização

Inspeção de código realizada antes de alterar a captura. Nenhuma classe de desafio possui UUID persistente próprio. `equals` geralmente compara um alvo, não uma ocorrência; Test e Build chegam a considerar iguais quaisquer instâncias do mesmo tipo. Timestamps têm resolução de milissegundos e o instante `solved` é mutável. A identidade continua sendo um completionId aleatório reservado uma vez, salvo junto à transição do usuário.

| Tipo | Geração e verificação real | Evidência que pode ser preservada |
| --- | --- | --- |
| Method Coverage | Factory seleciona método JaCoCo com linhas não cobertas. isSolved exige menos missedLines, não cobertura total. | Tipo, alvo textual, modelo original e instante; contrato v1 existente. |
| Class Coverage | Factory usa classe com cobertura disponível. isSolved compara contagem de linhas fc com o baseline e exige aumento. | Alvo/classe, instante e representação do modelo, sem anunciar 100%. |
| Line Coverage | Factory seleciona linha nc/pc; código/fonte e GumTree acompanham deslocamentos. isSolved aceita span fc ou pc com conteúdo e número correspondentes. | Alvo textual da linha após acompanhamento, modelo e instante; nenhuma promessa de cobertura integral. |
| Branch Coverage | Factory seleciona linha com branches; GumTree acompanha mudanças. isSolved usa conteúdo/número e regras do title JaCoCo para detectar progresso de branches. | Alvo textual, baseline descrito, modelo e instante; não interpretar como todos os branches. |
| Test | Factory captura contagem de testes, usuário e commit. isSolved exige mesma branch, contagem JUnit maior e arquivos de teste alterados pelo participante desde o commit. | Branch/alvo, contagens existentes na representação do modelo e instante. |
| Build | Factory gera após resultado não SUCCESS atribuído ao participante; não é evento de qualquer build. isSolved exige Run.result == SUCCESS para uma instância ativa. | Desafio ativo, branch e instante; jamais emitir statement para builds sem desafio. |
| Mutation | Factory escolhe mutante PIT. isSolved exige execução PIT bem-sucedida e o mutante correspondente detected e KILLED. | Modelo com mutador/status/teste matador e alvo; não afirmar que todas as mutações foram resolvidas. |
| Smell | Factory escolhe issue SonarLint de arquivo fonte ou teste. isSolved exige arquivo existente e ausência de issue equivalente por regra/tipo/severidade e range ou conteúdo. | Regra/tipo/severidade/alvo do modelo e instante; não significa que o projeto esteja livre de smells. |
| Dummy | Placeholder quando não há candidato. isSolved retorna true para retirar o placeholder. | Não há conclusão recompensável; permanece excluído. |

Todos os oito tipos reais podem passar pelo checkSolved comum. Existem também verificações fora dele: checkStoredSolved rejeita um desafio resolvido durante armazenamento; checkSolvable rejeita os inviáveis; Quest.isCurrentStepSolved chama isSolved e atualiza o baseline da etapa seguinte. Nenhum desses caminhos será transformado automaticamente em origem xAPI. A captura continuará restrita a uma instância ativa, sob o monitor do usuário e com verificação de identidade por referência. Etapas e quests não recebem statements próprios. Uma instância compartilhada com uma quest pode ser verificada de novo, portanto a origem precisa congelar seus dados antes dessas mutações.

Os modelos têm particularidades persistentes: Coverage mantém details e métricas; Line/Branch têm sourceCode e readResolve para recuperação de código; Test referencia usuário/commit; Mutation substitui data pelo resultado verificado e possui readResolve; Smell mantém uma Issue polimórfica. Esses modelos já fazem parte do XML de usuários. Não serão reescritos nem terão algoritmos alterados. A nova origem acrescentará um snapshot de valores, evitando ler novamente o objeto mutável para materializar uma conclusão nova bloqueada.

Compatibilidade de origem: o campo antigo challenge é declarado MethodCoverageChallenge e pode aparecer no XML sem atributo class. Simplesmente mudar seu tipo para Challenge tornaria esses XMLs ambíguos. Ele será preservado como campo legado, com um campo adicional para a referência aos novos tipos e um acessor comum. Origens Method Coverage antigas sem snapshot continuarão pelo adaptador v1; payloads já materializados nunca serão recalculados.

Configuração proposta: manter o campo Method Coverage atual e acrescentar IRIs opcionais por tipo, sem valores de produção predefinidos. Uma IRI ausente deixa a nova conclusão registrada e bloqueada, sem usar a IRI de Method Coverage. IRIs inválidas ou compartilhadas por tipos diferentes serão rejeitadas no salvamento. Application/Project ficam congelados na origem; sua alteração não autoriza reatribuir uma pendência a outro contexto. Cadastro e pontuação continuam exclusivamente na GamAPI.

Implementação incremental: validar primeiro Class Coverage de ponta a ponta em JenkinsRule temporário; só então habilitar os outros tipos, com verificação real e testes por tipo. Nenhum serviço real será atualizado.

### Implementação e escopo efetivo da Etapa 5

**Integrados:** Method Coverage v1 (preservado), Class Coverage, Line Coverage, Branch Coverage, Test, Build e Mutation. São seis tipos novos. O desenvolvimento validou primeiro Class, depois Line, Branch, Test, Build e Mutation, mantendo os contratos anteriores nos incrementos.

**Não integrados:** Dummy continua sendo um placeholder sem recompensa. Smell permanece no fluxo local original e não gera origem xAPI. A decisão não foi baseada apenas na dificuldade de serializar Issue: `SmellUtil.getSmellsOfFile` descarta o resultado de `engine.analyze`, devolve somente as issues e pode apenas imprimir erros quando a lista está vazia. `SmellChallenge.isSolved` não recebe um sinal de sucesso do analisador. Uma lista vazia não distingue uma análise saudável de uma análise com erro; interpretar logs como protocolo seria frágil. Exportar esse resultado como fato verificado exigiria evoluir explicitamente o contrato do provedor/verificador. Esse trabalho não foi forçado nesta etapa. Há um aviso no listener quando uma integração habilitada encontra Smell; nenhuma IRI de outro tipo é usada. Os testes reproduzem a ambiguidade com observações simuladas e preservam o algoritmo local.

A captura continua exclusivamente em `PublisherUtil.checkSolved` através do recorder já existente; não foi adicionada assinatura de eventos em memória. O enum `GamApiChallengeType` é uma whitelist interna estável. Ter um run SUCCESS sem BuildChallenge ativo não produz evento. Tipos de terceiros não reconhecidos também seguem o caminho original sem exportação.

#### Origem persistente e snapshot de valores

O campo histórico `GamApiCompletionSource.challenge: MethodCoverageChallenge?` conserva seu nome e seu tipo JVM. Ele continua representando Method Coverage e lendo XMLs antigos sem atributo class. `completedChallenge: Challenge?` recebe os novos tipos; o acesso comum `challengeInstance()` mantém a referência exata usada na transição. A referência compartilhada com a lista de concluídos é preservada na recarga.

Novas capturas acrescentam `GamApiCompletionSnapshot`: tipo real, instante de conclusão, instante de criação apenas como evidência, nome/e-mail observados do participante, branch original, descrição textual e exportação opaca do modelo. As duas últimas são evidência local, não campos adicionais enviados à GamAPI. A representação guarda valores, não exige reflexão sobre propriedades privadas nem converte métricas em percentuais. A origem mantém também userId, jobFullName, projectName, branch observada e Application/Project IRIs capturadas.

O completionId continua sendo reservado com UUID.randomUUID uma vez, sob o monitor do usuário, somente depois de verificar que aquela referência ainda está ativa e que isSolved foi positivo. Origem, remoção da lista ativa e inclusão na lista concluída continuam no mesmo snapshot User.save. O campo histórico de pontos não é incrementado. Uma segunda verificação, mesmo com iterador antigo ou concorrência, não cria outra origem. Duas instâncias iguais por alvo, inclusive com o mesmo created, recebem completionIds diferentes.

O statement dos novos tipos usa um caminho do mapper baseado nesse snapshot. Alterar o objeto concluído depois da captura não muda o instante/alvo preservados; depois da primeira materialização persistida, o JSON é a autoridade imutável e jamais é reconstruído. O modelo original continua necessário para carregar o estado operacional do usuário; não foi substituído por um segundo catálogo.

#### Contrato Method Coverage v1 e demais identidades

- O adaptador público anterior `map(event, completionId)` continua sendo o caminho legado Method Coverage. Para os demais tipos usa-se `map(snapshot, completionId, challengeIri, email)`; não há fallback para o identificador Method Coverage.
- O namespace Method permanece literalmente `org.gamekins.gamapi:challenge-completed:v1:${completionId}`. O JSON e a fixture method-coverage-v1.json permanecem iguais. A condição nativa de redução de missedLines não mudou.
- Os novos tipos utilizam o namespace fixo `org.gamekins.gamapi:challenge-completed:v2:${completionId}`, também derivado exclusivamente do completionId persistido. Tipo, alvo, nomes, e-mail, IRIs e timestamps não entram como identidade.
- O envelope continua actor Agent, verb completed, object Activity/Challenge, result completion/success, timestamp e grouping Application/Project. O significado de success é a condição do desafio satisfeita, não cobertura integral, ausência global de problemas ou sucesso de todos os testes do projeto.
- Nenhum ponto local, percentual, contagem de branches ou conjunto de mutações é enviado. O JSON não declara que todas as linhas/branches/mutações foram resolvidas.
- Origens antigas sem snapshot continuam pelo adaptador v1 e por seus dados/IRIs persistidos, sem migração implícita. Não se pode retroativamente garantir um snapshot que a versão antiga nunca capturou. Payloads já materializados e eventos PENDING/SENT nunca são reescritos.

#### Configuração compatível por job

A seção continua em **job → Configure → Gamekins - GamAPI**. Os campos antigos e a associação Application/Project não são substituídos. Method Coverage IRI continua obrigatório quando enabled, conforme o contrato de configuração anterior. Os seis campos novos são opcionais, sem valores de produção predefinidos:

| Tipo | Campo de configuração |
| --- | --- |
| Method Coverage | methodCoverageChallengeIri (existente) |
| Class Coverage | classCoverageChallengeIri |
| Line Coverage | lineCoverageChallengeIri |
| Branch Coverage | branchCoverageChallengeIri |
| Test | testChallengeIri |
| Build | buildChallengeIri |
| Mutation | mutationChallengeIri |

Um campo novo ausente no XML antigo é lido como não configurado; não sobrescreve Method, projectId ou outros campos. Valores novos não vazios devem ser IRIs absolutas sem credenciais. Não podem repetir a IRI de outro tipo no mesmo job, nem confundir o Challenge com a Application, o Project ou o tipo de atividade Challenge. O salvamento valida também submissões que bypassam os checks da UI. A validação é local: não prova existência, associação ou semântica do registro na GamAPI, nem compara configurações de todos os jobs.

As classes futuras recuperam o identificador por `configuration.challengeIri(type)`. O mapper recebe o identificador resolvido explicitamente. A GamAPI não precisa receber ou conhecer nomes de classes Kotlin.

#### Pendência recuperável, outbox e consistência real

```mermaid
flowchart LR
  A[Instância ativa verificada] --> B[UUID e snapshot de valores]
  B --> C{IRI e ator disponíveis?}
  C -- Não --> D[Origem bloqueada e conclusão salvas no usuário]
  C -- Sim --> E[Origem, JSON e conclusão salvos no usuário]
  D --> F[Correção e reconciliação]
  F --> E
  E --> G[Outbox v1 do job]
  G --> H[Publisher existente]
  H -- 2xx confirmado --> I[SENT]
  H -- Falha --> G
```

Bloqueio da origem significa statementJson nulo, com motivo persistido e log sanitizado: MISSING_CHALLENGE_IRI, INVALID_CHALLENGE_IRI, CONFIGURATION_SCOPE_CHANGED, MISSING_PARTICIPANT_ID ou ACTOR_OR_MAPPING_DATA_INVALID. Não se fabrica JSON incompleto nem se registra um evento de outro tipo na fila.

Se a IRI do tipo estava ausente/inválida, a conclusão e seu completionId ficam no XML. Depois de corrigir a configuração, a reconciliação existente pode materializar o statement sem build adicional, desde que Application/Project continuem correspondendo ao contexto capturado. Trocar esses identificadores não autoriza reatribuir uma pendência a outro contexto: ela permanece bloqueada até uma correção explícita compatível. Uma IRI válida já capturada fica vinculada à ocorrência; mudar a configuração não reescreve payloads antigos.

Sem e-mail utilizável, nenhuma identificação é inventada. Para os novos tipos, um e-mail capturado inválido/ausente pode ser corrigido no mesmo usuário antes da primeira materialização; o nome capturado e o instante permanecem. Depois disso, novas mudanças no usuário não alteram o JSON. O adaptador legado mantém a validação v1.

A reconciliação periódica de 60 segundos, store, PendingXApiEvent, cliente e publisher não precisaram mudar. Continuam confirmando User.save antes de registrar a outbox e preservando o mesmo JSON/UUID nos retries. SENT não reabre por reconciliação repetida. Não existe transação entre o XML do usuário e o JSON do job: uma falha na segunda gravação é reparada pela origem da primeira. Se User.save não for confirmado, nada é enfileirado. O estado ainda somente em memória continua sujeito a perda numa queda, como no mecanismo anterior; isso não equivale a entrega exatamente uma vez no serviço externo.

Uma IRI sintaticamente válida mas não cadastrada/associada pode produzir JSON durável e receber erro da GamAPI: nesse caso é PENDING na outbox, sujeito ao retry existente, não uma origem esperando IRI. Não se troca sua IRI silenciosamente para corrigir o cadastro. Corrigir o catálogo/associação é responsabilidade externa.

Desafios armazenados resolvidos são rejeitados pelo caminho anterior, sem origem. Rejeitados não são recapturados. Etapas próprias de quests e quests completas não ganham statements; uma instância também compartilhada com uma quest tem apenas a origem da transição ativa. Não há varredura/importação de concluídos antigos, mesmo depois de habilitar um tipo ou a integração.


Particularidade adicional de Test: o modelo mantém o usuário e o commit usados na geração; o envio de desafios move o objeto entre listas armazenadas e não reescreve esse vínculo interno. O verificador continua usando esse usuário original na consulta de autoria. O actor exportado é o participante titular da transição ativa no Gamekins, como no evento de conclusão original; o statement não é uma prova geral de autoria de toda mudança de código. Transferência por si só não é conclusão, e desafios resolvidos durante armazenamento não são exportados. Essa semântica operacional não foi redefinida nesta etapa.

#### Cadastro externo necessário — orientação não executada

1. Manter a Application e o Project existentes e sua associação. Confirmar os identificadores registrados; não substituí-los por nomes de job ou classes Kotlin.
2. Para cada um dos seis novos tipos que se deseja habilitar, criar ou reutilizar um Challenge próprio na GamAPI. O controlador atual aceita **POST /challenges** com name, iri e points. A pontuação é um inteiro não negativo decidido na GamAPI, não no Gamekins. Escolher IRI explícita/estável, distinta entre atividades; não usar uma IRI ilustrativa de fixture como identificador de produção.
3. Associar o id desse Challenge ao id do Project existente usando **POST /projects/{projectId}/challenges** com challengeId no corpo. Esses são IDs retornados pela API, não IRIs; o campo do mapper recebe a IRI do Challenge. Não recriar entidades existentes para ajustar essa associação.
4. Preencher no Jenkins o campo correspondente com a mesma IRI registrada, preservando Application IRI, Project IRI e Method Coverage IRI. O projectId opcional da configuração continua sendo o UUID usado pelo leaderboard.
5. Nomear as atividades de acordo com as condições reais: melhorar cobertura de classe/método/branches, cobrir uma linha ao menos parcialmente, adicionar teste com autoria identificada, concluir um BuildChallenge por SUCCESS ou matar o mutante correspondente. Não registrar a promessa de cobertura completa quando o verificador exige apenas melhoria.

As rotas e os campos foram conferidos por leitura dos controladores/use cases locais da GamAPI; nenhum cadastro, PATCH de pontos, consulta ao banco ou envio real foi executado. Smell não pode ser habilitado simplesmente cadastrando uma IRI: precisa antes do contrato de análise verificável. Regras de badges e demais catálogos continuam intactos.

#### Testes, limites e arquivos da Etapa 5

A validação final passou em uma execução completa de **53 suites JVM**, com **646 testes aprovados, zero falhas/erros e dois cenários antigos desabilitados** (648 nós testcase auditados). **18 testes JavaScript passaram**. Total: 664 testes executados/aprovados e dois desabilitados. Cinquenta cenários são novos nesta etapa; a seleção também acrescentou os testes nativos dos tipos analisados. Não se afirma execução de toda a suíte do repositório.

A compilação final `mvn -DskipTests compile` passou. A regressão JVM usou `mvn '-Dtest=<53 classes>' '-Djacoco.skip=true' test`; a lista exata completa, os comandos incrementais e as contagens por classe estão na [evidência sanitizada stage-5-tests.json](evidence/gamapi-migration/stage-5-tests.json). JavaScript:

```powershell
node --test src/test/js/gamapi-points.test.cjs src/test/js/gamapi-ranking.test.cjs src/test/js/gamapi-badges.test.cjs src/test/js/gamapi-profile-navigation.test.cjs
```

Os mesmos dois cenários antigos permanecem desabilitados: ChallengeFactoryTest — “Inconsistent results needs to be checked” e QuestTaskFactoryTest — “Generate one QuestTask”. Nenhum foi reabilitado ou alterado para maquiar resultados. A auditoria usa os nós testcase dos XMLs porque o resumo agregado Maven dessa combinação de versões omite esses skips.

Cobertura nova:

- **GamApiClassCompletionTest (11):** verificador Class real; XML/origem/JSON persistentes; mapeamento tardio sem alterar instante/nome; falhas de fila e de gravação do usuário; retry idêntico e SENT; ausência de e-mail; troca indevida de contexto bloqueada; configuração inválida recuperável; diferentes participantes/projetos; Dummy/run sem desafio excluídos; concorrência de captura e ausência de importação histórica.
- **GamApiAdditionalTypesTest (30):** seis cenários por tipo novo restante (Line, Branch, Test, Build e Mutation), cobrindo condição negativa/positiva real, IRI própria, recarga, repetição, falta de IRI, snapshot imutável, falha entre os arquivos, rede, SENT, ator inválido/corrigido, instâncias iguais com created igual, falha User.save, armazenados/rejeitados/quest-only/disabled e instância compartilhada com quest.
- **GamApiChallengeConfigurationTest (4):** defaults compatíveis, IRIs opcionais/trim/validação, recusa de duplicações e ciclo Jelly → XML → reload, inclusive XML antigo sem os novos campos.
- **GamApiSourceCompatibilityTest (3):** origem Method antiga sem atributo class e com referência compartilhada, JSON literal v1/SENT intactos após recarga, snapshot Method também v1 e namespace v2 fixo para os demais, sem métricas ou evidência opaca no payload.
- **GamApiSmellBoundaryTest (2):** listas vazias com e sem erro simulado mantêm o fluxo local original, mas não geram origem/fila; diagnóstico visível de exclusão.

Nos ciclos iniciais, as fixtures precisaram corrigir o mock de um overload Kotlin não estático e os imports de JavaParser/Pair específicos do projeto. As falhas foram resolvidas nos testes, sem alteração dos verificadores para fazê-los passar. Cada incremento aprovado tem log próprio em `target/gamapi-stage5-*.log`.

Dois testes existentes tiveram ajustes compatíveis com a ampliação: PublisherUtilTest explicita ausência de configuração GamAPI no job mockado; LocalRewardsRetirementTest passa a esperar uma origem Build bloqueada por IRI ausente quando enabled, conservando todas as verificações de ausência de pontos/achievements e estado operacional. Nenhuma expectativa de recompensa local foi reativada.

Arquivos novos: GamApiChallengeType.kt, GamApiCompletionSnapshot.kt, as cinco suites acima, completion-source-method-v1.xml e a evidência JSON (nove arquivos). Arquivos modificados: GameUserProperty.kt, cinco componentes existentes em gamapi (source, recorder, mapper, configuração e descriptor), config.jelly, os dois testes existentes e os dois documentos (11 arquivos). A lista completa relativa ao repositório está na evidência, separada das alterações preexistentes.

Foram comparados 337 arquivos de produção anteriores: sete modificados e 330 preservados, além dos dois arquivos novos. Os modelos/factories/quests de desafios, PublisherUtil, GameJobProperty.kt, PendingXApiEvent, store, cliente, worker periódico, publisher e recursos das interfaces migradas permaneceram iguais ao início da etapa. A fixture method-coverage-v1.json manteve o SHA-256 6224143FC9A0A2A547BABF11B4E4A378261C0EBBE66F949ADC7A51A7FA4C556D. Quatro arquivos reais protegidos (usuários, configuração e fila do job) conservaram seus hashes. GamAPI permaneceu sem alterações no Git. `git diff --check` passou.


Os testes usam observações sintéticas de JaCoCo, Git, JUnit e PIT, verificadores reais dos modelos, homes JenkinsRule temporários e transportes simulados. Reload de XML não é apresentado como reinicialização de processo real nem como validação de recompensas numa GamAPI conectada. Métodos de verificação, factories, quests e política de recompensas locais da Etapa 4 não foram alterados; suas limitações originais de provedores e concorrência fora da captura continuam sendo do Gamekins.

GamApiCompletionRecorderTest, a suite antiga que contém build JenkinsRule e fixtures com URL real, não foi executada; foi compilada. As novas suites cobrem os cenários relevantes sem agendar builds nem usar o serviço real.

A ampliação termina nas novas conclusões capturadas dos tipos suportados. Não há deploy, modificação de jobs/fila reais, migração de históricos, alteração da GamAPI/Ralph/PostgreSQL, novo cálculo de pontos, regras de insígnias ou evento genérico de build/métricas. **A Etapa 6 não foi iniciada.**

## Diagnóstico pós-Etapa 5 — campos novos desaparecendo no Jenkins

Investigação de 27/11/2026, limitada à persistência/configuração. O problema relatado foi distinguido de um defeito no código atual: **a instância real mantém um descriptor anterior à Etapa 5 carregado**, enquanto o formulário exibe os recursos novos.

Evidências obtidas sem salvar qualquer dado real:

- O GET do validador Method Coverage retorna HTTP 200 sem redirecionamento. Os GETs dos seis novos validadores retornam HTTP 404. No JenkinsRule com o código atual e o mesmo Jenkins 2.426.1, todos os seis endpoints retornam 200.
- O config.xml real lido em modo somente leitura não contém valores para os seis novos campos. Não é apenas um input vazio escondendo um valor salvo.
- O arquivo de desenvolvimento work/plugins/gamekins.hpl referencia src/main/resources e target/classes. Recursos Jelly podem refletir mudanças do workspace, mas classes Java já carregadas não são substituídas apenas recompilando. Isso explica a combinação “campos novos visíveis / código de binding antigo”.
- A versão textual informada pelo plugin continua 0.7-SNAPSHOT de build privado. Esse rótulo não distingue as alterações locais das etapas; não serve como prova de que as classes novas foram carregadas.

O código atual foi inspecionado e validado: os setters Java gerados contêm DataBoundSetter na posição correta; os nomes de Jelly correspondem às propriedades/getters; o descriptor reconstrói e atribui as seis IRIs; não há readResolve que as apague. O textbox padrão do Jenkins lê instance[field], e os inputs atuais reabrem preenchidos sem precisar acrescentar value manualmente.

**Mecanismo da perda na versão carregada:** o formulário novo envia propriedades que o binding/descriptor antigo não conhece. Ao reconstruir a JobProperty, esse código não conserva os campos da Etapa 5; a gravação permanece sem os valores e a reabertura os mostra vazios. Trocar anotações ou duplicar valores em Jelly no código atual não corrige uma JVM que ainda executa a implementação anterior.

### Proteção acrescentada aos testes

GamApiChallengeConfigurationTest ganhou um cenário de edição real e fortaleceu o roundtrip existente com assertions diretas, além da comparação de beans:

1. Criar job temporário e configurar valores antigos, incluindo Project ID.
2. Verificar que os seis campos começam vazios e editar os inputs reais.
3. Salvar pelo formulário e conferir cada getter/IRI e os campos antigos.
4. Reabrir, conferir valores preenchidos, alterá-los e clicar em Aplicar.
5. Executar configRoundtrip e verificar novamente todos os valores.
6. Salvar/recarregar o job e conferir o XML e o formulário reaberto.
7. Carregar XML legado sem os seis campos, preservando Method Coverage.
8. Confirmar reflexão dos seis DataBoundSetter e disponibilidade dos seus validadores.
9. Manter os testes de campos opcionais vazios, IRIs inválidas e duplicadas.

Resultado: **16 testes aprovados, zero falhas/erros** nas suites GamApiChallengeConfigurationTest (5), GamApiJobPropertyTest (9) e XApiMigrationContractTest (2). A reprodução com assertions explícitas já passou antes de qualquer alteração de produção; o teste de edição confirmou Salvar e Aplicar. Não houve patch em GamApiJobProperty, descriptor ou config.jelly, pois a implementação atual já preserva os valores.

Comando executado:

```powershell
mvn 'kotlin:test-compile@test-compile' surefire:test '-Dtest=GamApiChallengeConfigurationTest,GamApiJobPropertyTest,XApiMigrationContractTest' '-Djacoco.skip=true'
```

Evidência sanitizada: [stage-5-config-roundtrip-tests.json](evidence/gamapi-migration/stage-5-config-roundtrip-tests.json). Logs locais: target/gamapi-form-fix-reproduction.log e target/gamapi-form-fix-tests.log.

### Aplicação futura na instância real

Será necessário carregar as classes atuais no Jenkins. No modo de desenvolvimento com .hpl, isso exige recompilar/carregar o workspace atualizado e reiniciar o processo correspondente; apenas recarregar a página ou os recursos não basta. Se a execução usar HPI instalado, o artefato deve ser gerado com o código atual e substituído antes da reinicialização. Não foi instalado nem reiniciado nada nesta investigação.

Depois de confirmar que os validadores novos respondem 200, os valores já perdidos precisarão ser preenchidos novamente: o XML atual não contém dados para restauração automática. Não se deve editar manualmente usuários, outbox ou histórico para resolver esse problema.

Todos os arquivos de produção mantiveram os hashes iniciais desta investigação. XMLs reais de usuários, configuração e fila também permaneceram iguais. Não houve build real, mudança na GamAPI, envio de statements, commit ou avanço para a Etapa 6.
