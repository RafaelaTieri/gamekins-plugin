# Relatório técnico consolidado — integração Gamekins + GamAPI + Ralph LRS

> Histórico: este documento descreve a prova anterior com **GamAPI**, atualmente
> denominada **GamiRecord**. Seus resultados e configurações não foram migrados.
> Para a implementação vigente, consulte [Gamekins + GamiRecord](gamirecord-integration.md).

> Endereços localhost/127.0.0.1 neste documento são exemplos locais ou referências
> históricas do ambiente de validação, não serviços públicos. Use os endpoints da sua
> instalação. Os resultados e identificadores históricos permanecem preservados.


**Consolidação vigente: 27/11/2026. Branch: feat/gamapi-integration.**
Este é o estado atual da prova de conceito. O levantamento de 24/11 foi preservado
no anexo histórico ao final; seus totais e funcionalidades não descrevem a versão atual.
As cinco auditorias anteriores são evidências antecedentes, não parcelas da nova regressão.

Revisão de publicação posterior à regressão: o [guia de instalação](gamapi-installation.md)
e o [inventário de seleção/privacidade](gamapi-publication-review.md) documentam a preparação
do repositório. Foram feitas apenas alterações Markdown; os resultados abaixo continuam
referentes ao mesmo código, sem uma nova execução de testes ou publicação da branch.

## 1. Objetivo e escopo

O Gamekins, plugin Jenkins, é a aplicação educacional existente usada como estudo
de caso: gera desafios, mantém seu estado e verifica conclusões. A GamAPI recebe
atividades xAPI, aplica seu catálogo e regras de recompensas e oferece consultas.
O Ralph LRS armazena conclusões e recompensas; o PostgreSQL mantém o catálogo e regras
da GamAPI. O gamekins-demo é apenas o projeto Java que provoca os desafios.

O objetivo demonstrado é a viabilidade técnica de integrar registro, consulta e
reutilização de atividades educacionais. Não foram medidos aprendizagem, motivação,
produtividade, desempenho comparativo ou conformidade normativa independente.
Quests e Quest Tasks não são exportadas. Não foram removidos o catálogo Challenge
e a relação ProjectChallenge da GamAPI nem implementadas novas funcionalidades nesta revisão.

## 2. Arquitetura e componentes

Gamekins → verificação original → origem persistente e statement xAPI → outbox do
job → publicador → GamAPI → Ralph → consultas de atividades, pontos, badges e ranking.
A GamAPI consulta catálogo/regras e também grava os statements de recompensa no Ralph.

| Responsabilidade | Componente do plugin |
| --- | --- |
| Verificação e captura síncrona | PublisherUtil.checkSolved(), GamApiCompletionRecorder.checkAndComplete() |
| Estado local e origem no mesmo snapshot | GameUserProperty.recordGamApiCompletion(), GamApiCompletionSource, GamApiCompletionSnapshot |
| Contrato e identidade do statement | XApiStatementMapper, GamApiChallengeType |
| Configuração persistida por job | GamApiJobProperty, descriptor e config.jelly |
| Arquivo e deduplicação | XApiPendingEventStore, PendingXApiEvent |
| Recuperação e envio independente do build | GamApiSourceReconciliation, GamApiEventPublisher, GamApiClient |
| Consultas e interface | LeaderboardAction, GameUserProperty, leitores Points/Badges/Ranking, scripts e Jelly |
| Navegação por pastas | FolderLeaderboardAction e seu Jelly; sem ranking agregado |

A lista em memória do EventHandler não é a outbox. O build realiza I/O local, mas
não espera pelo HTTP de publicação. As interfaces usam GET sob demanda.
[Arquitetura detalhada](diagrams/gamapi-architecture.md),
[fluxo de entrega](diagrams/gamapi-completion-delivery.md) e
[consultas](diagrams/gamapi-query-flows.md) foram atualizados nesta revisão:
score local é histórico e a UI apresenta recompensas da GamAPI.

## 3. Sete tipos e evidências reais

Os sete tipos foram concluídos em builds reais antecedentes, conforme o percurso
de validação e os registros preservados. Nenhum build foi executado nesta regressão.
As consultas atuais verificam os registros existentes, não repetem os E2Es.

| Tipo | Conclusões acessíveis | Statement representativo preservado |
| --- | ---: | --- |
| Method Coverage | 7 | 78c32cf5-f8e9-394d-97aa-4f9bed3ae1c0 |
| Line Coverage | 1 | 2037a8d5-fd0f-3be1-bfb1-41250288d565 |
| Branch Coverage | 1 | d756853d-a3dc-3646-a620-8a22b93a1aa8 |
| Class Coverage | 1 | 98172f10-0812-3da3-bbbc-366b2e021d38 |
| Test | 2 | 0d9346f2-5894-3390-a0cc-ee95b43caf72 |
| Build | 1 | f04a6db6-5a38-3997-b1bf-6ca66d7c1cfa |
| Mutation | 1 | 05a6ae75-9b70-3ba2-a227-3c6607b2a254 |
| Total | 14 | Sete tipos não significam apenas sete conclusões |

O primeiro [E2E de Method Coverage](gamapi-e2e-report.md) documenta builds #11/#13,
HTTP e idempotência. Os diagnósticos de [Branch Coverage](branch-coverage-completion.md),
[Test Challenge](test-challenge-context.md), [Build](build-challenge-e2e-plan.md) e
[Windows/PIT](windows-challenge-generation.md) descrevem código, regressões e planos
nas respectivas datas. Um plano nesses documentos não prova que foi executado:
a confirmação atual é a leitura dos registros, associada ao histórico de validação.
Não se inferem números de build apenas do timestamp xAPI.

## 4. Contrato exportado e identidade

| Campo | Conteúdo efetivo do mapper |
| --- | --- |
| id | UUID determinístico derivado do completionId persistido |
| actor | objectType Agent, nome e mbox mailto do usuário Jenkins |
| verb.id | http://adlnet.gov/expapi/verbs/completed |
| object | Activity com IRI configurada do desafio e tipo https://gamapi.dev/activity-types/challenge |
| result | completion=true e success=true |
| timestamp | Instante de conclusão em ISO |
| context.contextActivities.grouping | Aplicação e projeto, com suas IRIs e tipos próprios |

Classe, método, branch, commit, número do build, duração, código-fonte, pontuação e
métricas específicas não são exportados. O snapshot local pode conter branch,
descrição e evidência do modelo, mas esses dados não entram no statement.
A atividade identifica o cadastro; o UUID distingue ocorrências do mesmo tipo.

O recorder reserva completionId aleatório; o mapper deriva o statementId com namespace
v1 para Method Coverage e v2 para os demais. v1/v2 são contratos internos, sem um
campo version no payload. Após materialização, JSON e IDs são reutilizados.
A conclusão histórica anterior à outbox não tem result nem actor.objectType:
13 documentos têm o formato atual; o décimo quarto permanece sem transformação.

## 5. Pontuação, badges, ranking e autoridade

Em 27/11, consultas GET confirmaram 14 conclusões, 14 recompensas vinculadas, 33 pontos,
duas badges e o actor de teste em primeiro lugar no projeto, com 33 pontos.
A comparação direta com o Ralph confirmou igualdade dos 14 documentos completos
de conclusão retornados pela GamAPI; cada conclusão possui uma recompensa de pontos.
Os IDs das recompensas e seus context.statement.id permitem a correlação.

Badges: Coverage Champion (8c6506ff-d407-5c6b-b103-086f170a7ae3) e
Gamekins Integration Test (cd3c000e-9e1c-5013-a774-ddbbc23e3978).
O [E2E de badges](gamapi-badges-e2e-report.md) registra concessão por reprocessamento
de uma conclusão real já existente; não foi uma nova conclusão naquele experimento.

A autoridade de recompensas é a GamAPI. O campo score local é histórico;
addScore() e getScore(projectName) estão retirados de uso ativo, sem cálculo local
de ranking. A API antiga devolve 410 LOCAL_REWARDS_RETIRED. Os modelos e dados antigos
permanecem carregáveis. As mudanças prévias em Quest/QuestTask são compatibilidade
e retirada de dependência de achievements locais, não exportação desses recursos.

A página Leaderboard apresenta o ranking por projeto e um diretório local separado.
O endpoint individual de pontos globais continua disponível, mas não existe a antiga
coluna de pontos globais na tabela atual. Achievements apresenta badges da GamAPI.
O saldo global e o ranking têm escopos diferentes: coincidirem em 33 não é uma invariância.

As leituras possuem cache de 30 segundos, inclusive falhas. Badges usam URL, mbox,
Project IRI e Application IRI; ranking usa URL e projectId. Não há polling:
recarregar a página ou selecionar novamente o projeto é necessário para atualizar.
Falhas exibem indisponibilidade, sem fallback para zero ou recompensas históricas locais.

## 6. Persistência, recuperação e limites

A origem e a transição do desafio são salvas no snapshot do usuário antes do registro
em job.rootDir/gamapi/pending-events.json. Os arquivos não formam uma transação.
A origem persistida permite reparar a janela em que a fila ainda não existe.
Arquivo inválido provoca erro e é preservado; apenas arquivo ausente significa fila nova.
AtomicFileWriter grava snapshot temporário e confirma por commit; locks protegem um JVM.

A outbox atual contém 13 eventos SENT, zero PENDING, IDs únicos e payloads iguais às
origens. Uma conclusão é anterior à outbox. Hash verificado nesta etapa:
a699c6311305baea0881f11af410536cfe7be1ee82e994266aab2324812253fd.

O worker tem recorrência configurada de 60 segundos e até dez eventos por job/ciclo.
GETs usam timeout de dois segundos; POST usa dez, com conexão de cinco segundos.
Rede/timeout/500 adiam em pelo menos cinco minutos; 4xx, incluindo 400/409, em uma hora.
429 pausa o job; Retry-After válido pode ampliar prazos. 503 com Retry-After também
pode pausar o job. Não há limite de tentativas nem remoção automática de SENT.

A garantia é entrega ao menos uma vez após a persistência da origem, condicionada
à recuperação de armazenamento, configuração, serviço e continuidade do worker.
Não é exatamente uma vez. Perder a resposta ou o commit SENT pode causar novo envio
idêntico; evitar recompensa duplicada depende da idempotência por UUID na GamAPI.
Antes do primeiro snapshot confirmado, a transição pode se perder com a memória.
Somente HTTP 2xx confirma aceitação para o cliente, sem validação semântica do corpo.
[Auditoria histórica de resiliência](gamapi-resilience-report.md) explicita essas fronteiras.

## 7. Consulta e reutilização dos dados

| Endpoint GET | Disponível hoje | Processamento adicional ou limite |
| --- | --- | --- |
| /statements/all?mbox=... | Histórico de conclusões do actor | Não lista todos os verbos; filtros de projeto/período são do consumidor |
| /statements/points/accumulated?mbox=... | Total global de pontos | Não devolve a composição das recompensas |
| /badges/earned?mbox=... | Badges, data, contexto e conclusão disparadora | Filtragem de contexto no Gamekins; sem imagem |
| /projects/{projectId}/leaderboard?limit=10 | Ranking por projeto | Limite de 1 a 100 na API; Gamekins pede 10; sem paginação |
| /statements/{id} | Documento com UUID conhecido | Responde envelope statements; inexistente retorna HTTP 200 com lista vazia |

A consulta por UUID possui incompatibilidade entre o tipo declarado de objeto único
e o envelope repassado do LRS. O consumidor precisa tratar lista vazia e validar o ID.
Não houve HTTP 500 para o UUID ausente consultado nesta revisão.
Não existe listagem de recompensas individuais de pontos nos endpoints avaliados:
os 14 UUIDs foram descobertos no Ralph, não por uma funcionalidade inexistente da GamAPI.

A paginação do histórico do LRS é reunida pelo gateway; a API entrega a lista completa
sem cursor de paginação para o consumidor. A leitura atual coube em uma página por
categoria; não foi uma nova prova experimental de múltiplas páginas.

Uma aplicação externa pode ler histórico, pontos, badges e ranking sem classes
internas do Gamekins. Pode contar atividades por período/tipo e produzir visualizações
com processamento próprio. Não obtém o método concreto, código, desafios ativos,
rejeitados ou detalhes de aprendizagem a partir do payload atual.

| Critério | GamAPI | Ralph direto | Persistência Gamekins |
| --- | --- | --- | --- |
| Interface | HTTP/JSON específico | HTTP/xAPI | XML do usuário e JSON da outbox |
| Conhecimento necessário | Actor, IRIs, projeto e contratos | Verbos, referências e autenticação LRS | Modelo interno e caminhos Jenkins |
| Agregações | Pontos, badges projetadas e ranking | Consumidor seleciona e relaciona statements | Não é autoridade atual de recompensas |
| Estrutura de atividades | Documentos xAPI preservados | Documentos xAPI brutos | Snapshot interno e payload congelado |

Não há benchmark: a vantagem demonstrada é a disponibilidade de agregações e
interfaces de consulta, não superioridade de desempenho.

## 8. Regressão final e evidências

Execução nova, encerrada em 27/11/2026 às 20:56:57 (São Paulo): **284 testes JVM,
30 suítes, zero falhas, zero erros e zero ignorados; BUILD SUCCESS, 8 min 01 s**.
A fase Maven também compilou o plugin e os testes. JaCoCo foi desativado; não se
apresenta percentual de cobertura ou uma execução de toda a suíte original.

Comando JVM exato (PowerShell):

    mvn '-Dtest=GamApi*Test,XApi*Test,!GamApiCompletionRecorderTest,LocalRewardsRetirementTest,LocalRewardCharacterizationTest,QuestTaskGenerationPolicyTest,LegacyAchievementQuestPersistenceTest,PublisherUtilTest,EventHandlerTest,TestChallengeContextTest,BranchCoverageRegressionTest,ChallengeGenerationFailureTest,PitMavenRunnerTest' '-Djacoco.skip=true' test *> target/gamapi-final-regression.log; exit $LASTEXITCODE

| Suíte JVM executada nesta regressão | Testes | Falhas | Erros | Ignorados |
| --- | ---: | ---: | ---: | ---: |
| BranchCoverageRegressionTest | 15 | 0 | 0 | 0 |
| ChallengeGenerationFailureTest | 10 | 0 | 0 | 0 |
| TestChallengeContextTest | 15 | 0 | 0 | 0 |
| EventHandlerTest | 8 | 0 | 0 | 0 |
| GamApiAdditionalTypesTest | 30 | 0 | 0 | 0 |
| GamApiBadgesReaderTest | 7 | 0 | 0 | 0 |
| GamApiBadgesUiTest | 7 | 0 | 0 | 0 |
| GamApiChallengeConfigurationTest | 5 | 0 | 0 | 0 |
| GamApiClassCompletionTest | 11 | 0 | 0 | 0 |
| GamApiClientBadgesTest | 7 | 0 | 0 | 0 |
| GamApiClientPointsTest | 5 | 0 | 0 | 0 |
| GamApiClientRankingTest | 7 | 0 | 0 | 0 |
| GamApiEventPublisherTest | 19 | 0 | 0 | 0 |
| GamApiFolderUiTest | 3 | 0 | 0 | 0 |
| GamApiJobPropertyTest | 9 | 0 | 0 | 0 |
| GamApiMigrationRecoveryTest | 6 | 0 | 0 | 0 |
| GamApiPointsReaderTest | 9 | 0 | 0 | 0 |
| GamApiPointsUiTest | 8 | 0 | 0 | 0 |
| GamApiRankingReaderTest | 7 | 0 | 0 | 0 |
| GamApiSmellBoundaryTest | 2 | 0 | 0 | 0 |
| GamApiSourceCompatibilityTest | 3 | 0 | 0 | 0 |
| XApiMigrationContractTest | 2 | 0 | 0 | 0 |
| XApiPendingEventStoreTest | 15 | 0 | 0 | 0 |
| XApiStatementMapperTest | 8 | 0 | 0 | 0 |
| LegacyAchievementQuestPersistenceTest | 5 | 0 | 0 | 0 |
| LocalRewardCharacterizationTest | 12 | 0 | 0 | 0 |
| LocalRewardsRetirementTest | 8 | 0 | 0 | 0 |
| QuestTaskGenerationPolicyTest | 6 | 0 | 0 | 0 |
| PitMavenRunnerTest | 11 | 0 | 0 | 0 |
| PublisherUtilTest | 24 | 0 | 0 | 0 |
| **Total** | **284** | **0** | **0** | **0** |

As suítes foram inspecionadas antes da execução: fixtures e mocks para verificadores,
clientes HTTP simulados ou loopback em porta aleatória, JenkinsRule temporário e
arquivos temporários. O teste PIT injeta runner ou launcher simulado, sem executar
PIT no workspace real. Os testes de políticas legadas apenas protegem compatibilidade;
não implementam integração de quests.

GamApiCompletionRecorderTest foi explicitamente excluído: usa JenkinsRule, mas
configura localhost:3000 e agenda um build temporário em um cenário. Isso não prova
que gravaria no serviço real; impede assumir isolamento total do worker automático.
A seleção confirma sua ausência. Method Coverage e recuperação permanecem cobertos
por GamApiMigrationRecoveryTest e pelos testes de origem, mapper e outbox.
Não foram executadas suítes adicionais não inspecionadas nem testes de serviços externos.

Comando JavaScript, executado uma vez nesta etapa:

    node --test src/test/js/gamapi-points.test.cjs src/test/js/gamapi-badges.test.cjs src/test/js/gamapi-ranking.test.cjs src/test/js/gamapi-profile-navigation.test.cjs

| Arquivo JavaScript | Testes | Falhas | Erros | Ignorados |
| --- | ---: | ---: | ---: | ---: |
| gamapi-points.test.cjs | 3 | 0 | 0 | 0 |
| gamapi-badges.test.cjs | 6 | 0 | 0 | 0 |
| gamapi-ranking.test.cjs | 6 | 0 | 0 | 0 |
| gamapi-profile-navigation.test.cjs | 3 | 0 | 0 | 0 |
| **Total** | **18** | **0** | **0** | **0** |

Os testes JS usam VM e DOM simulado, sem HTTP real. As verificações JenkinsRule
cobrem endpoints/HTML/permissões e roundtrip, mas não são uma inspeção visual completa.
O HtmlUnit registrou TypeError de jQuery em lib/credentials/select/select.js do
Jenkins temporário, embora as asserções do formulário e os testes tenham passado.
Não se tratou essas mensagens como comprovação de falha na instância real.

Os comandos de regressão registrados acima produziram **284 testes JVM e 18 testes
JavaScript aprovados**, sem falhas, erros ou ignorados. O log de execução foi gerado
somente no ambiente local e não é publicado neste repositório.
SHA-256 do log (bytes UTF-16 gerados pelo PowerShell):
de41cb596b96204527603ebde1fd831550421a73ec4c3876e0bb8b9e27039b19.
Relatórios XML Surefire estão em target/surefire-reports. Alguns encerramentos Kotest
declaram zero na raiz; os 284 testcases dos 30 arquivos selecionados foram contados
e conferidos com o resumo final Maven. Relatórios de outras execuções não entraram na soma.
Target é ignorado e transitório; este Markdown conserva comandos, escopo e totais.

A conferência inicial/final protege 495 arquivos de código, configuração e evidências
não Markdown. Fingerprint de src e pom.xml (428 arquivos), calculado por SHA-256 da
concatenação ordenada de caminho POSIX, NUL, hash SHA-256 de cada arquivo e newline:
390eff9561da8320b2f2352d253db2ca7db9dee0195884defb18d45d6d898211.
O fingerprint não substitui arquivar/versionar o estado local.

As seleções antigas de 189/239/925 testes e as cinco auditorias anteriores têm
escopos e datas próprios. Não são somadas como uma execução final.
Testes com ferramentas simuladas não substituem os sete E2Es antecedentes.
Não foram repetidos builds, replays, reinícios ou quedas dos serviços reais.

| Evidência desta etapa | Resultado | Natureza |
| --- | --- | --- |
| GET de conclusões GamAPI e comparação Ralph | 14 documentos idênticos | Serviços reais, somente leitura |
| GET de pontos e leitura Ralph | 33; 14 recompensas, uma por conclusão | Serviços reais, somente leitura |
| GET de badges | Duas; nomes e concessões preservados | Serviços reais, somente leitura |
| GET de ranking | Posição 1, 33 pontos | Serviços reais, somente leitura |
| Leitura da outbox | 13 SENT e mesmo hash | Arquivo real, sem edição |
| GET por UUID inexistente | HTTP 200, statements vazio | Problema de contrato observado |
| Falha anterior ao snapshot, resposta perdida e commit SENT | Cobertura na regressão selecionada | Simulações isoladas, não falhas provocadas na instância real |

Não foram ensaiados falta de energia, falha física do disco, múltiplos controladores,
migração destrutiva de jobs ou queda da GamAPI real. O agendamento de um minuto não
é uma promessa de latência máxima. Não foi feita nova inspeção visual em navegador.

## 9. Revisão do repositório e documentação

Estado inicial desta etapa: HEAD 5ca3967, branch feat/gamapi-integration,
29 arquivos rastreados modificados, 134 arquivos não rastreados (77 docs, 57 src),
nenhum arquivo em staging. A implementação ainda é um estado local não commitado:
HEAD sozinho não reproduz o protótipo.

| Área revisada | Resultado e encaminhamento |
| --- | --- |
| src/main/kotlin/org/gamekins/gamapi e recursos | Configuração, captura, mapper, outbox, worker e leituras coerentes; sem URL do demo fixada em produção |
| Actions, GameUserProperty, PublisherUtil, EventHandler, Statistics e CustomAPI | Retirada das recompensas locais e preservação histórica; sem novo contador concorrente |
| Test/Branch Coverage, fábrica, PIT/Mutation e GamePublisher | Correções anteriores necessárias aos cenários; não alteradas nesta etapa |
| Quest, QuestTask e geração legada | Mudanças anteriores de compatibilidade/corte de dependências; nenhum contrato xAPI de quests |
| GameJobProperty.kt | Alteração local preexistente preservada; não sobrescrita |
| Testes GamApi/XApi, migração e regressões nativas selecionadas | Inspeção de mocks, diretórios temporários e destinos HTTP antes da execução |
| target e work | Ignorados pelo Git; relatórios gerados de teste não são código a publicar |
| Logs em docs/evidence | Três logs históricos intencionais; não apagar como temporários |
| docs/gamapi-live-demo.md | Caminhos locais do roteiro antigo foram substituídos por placeholders na revisão de publicação; os JSON originais permanecem sob revisão. A nova varredura Markdown não encontrou e-mail pessoal; a indicação anterior foi corrigida |
| Relatório consolidado antigo | Method-only, quatro pontos, coluna global e coexistência local estavam desatualizados; preservados apenas como anexo histórico |
| Guias outbox e migração | Sequência histórica mantida; avisos remetem a este estado vigente |

Os logs de PIT/publicador encontrados são diagnósticos operacionais, não impressão
temporária de payloads. URLs locais nos testes são mocks/fixtures; a suíte de recorder
com URL real foi excluída por precaução. Não se apagou ou reverteu arquivo algum.
Há um TODO histórico de fallback em ChallengeFactory; não é um envio de depuração
nem uma funcionalidade implementada nesta revisão.

## 10. Limitações, trabalhos futuros e encerramento

| Constatação | Classificação e consequência |
| --- | --- |
| Consulta por UUID retorna envelope e 200 vazio | Incompatibilidade observada; tratar no consumidor, sem alterar a GamAPI neste escopo |
| GETs GamAPI/Jenkins locais acessíveis sem credenciais; Ralph exige autenticação | Observação do ambiente, não avaliação completa de segurança; autenticação/autorização para implantação futura |
| Actor por e-mail | Risco de troca, endereço compartilhado ou incorreto; sem comprovação de posse |
| projectId separado de projectIri/applicationIri | Risco de configuração de outro ranking; plugin valida ID retornado, mas não cruza o catálogo |
| Mesmo UUID/JSON em retries | Mecanismo comprovado; não impede duplicação semântica se um produtor inventar outro UUID |
| Primeiro snapshot ainda não salvo | Limite de durabilidade reproduzido em testes; não houve perda real observada |
| Cache e ausência de atualização automática | Comportamento atual; página aberta pode mostrar dados antigos |
| Nomes duplicados e deduplicação de badges delegada à API | Ambiguidade/defesa adicional possível, sem duplicação indevida na leitura real |
| Granularidade e filtros limitados | Métricas/alvos concretos e análises exigem evolução de contrato ou processamento externo |
| Outbox e origens sem retenção/limite de tentativas | Crescimento, custo e falhas permanentes exigirão política operacional e observabilidade |
| Vínculo por fullName e locks locais | Migração de jobs requer cuidado; múltiplos controladores não são suportados |
| working tree não versionada | Pendência de reprodutibilidade/publicação, não defeito de execução |
| BuildChallenge.equals/hashCode originais inconsistentes | Defeito identificado por inspeção: equals aceita qualquer BuildChallenge e hashCode usa parâmetros/tempos; risco em coleções hash. Não impediu o E2E observado; a captura usa referência e UUID persistido, sem depender desse hash |

**Sim: a integração está tecnicamente pronta como prova de conceito no escopo do TCC.**
Não foi identificado bloqueador que exija alteração de código para esse encerramento.

| Pergunta de encerramento | Avaliação |
| --- | --- |
| Os sete tipos continuam cobertos? | Sim; mapper, origem e verificadores nas suítes selecionadas, além dos registros reais antecedentes |
| Há evidências suficientes de registro xAPI? | Sim; 14 conclusões acessíveis e idênticas ao Ralph, 13 com origem/outbox |
| Os dados podem ser consultados pela GamAPI? | Sim; histórico, total, badges, ranking e UUID conhecido, com limites de contrato explícitos |
| Pontuação, badges e ranking são consistentes? | Sim; 33 pontos, duas badges e primeiro lugar com 33; global e projeto são escopos distintos |
| Persistência/recuperação são suficientes para o escopo? | Sim para as falhas isoladas ensaiadas após persistência; sem promessa de exactly-once ou tolerância física/distribuída |
| Existe problema de código que impeça concluir a PoC? | Nenhum demonstrado; defeito nativo Build equals/hashCode e limites de API foram documentados sem efeito bloqueador observado |
| O que ainda é necessário? | Revisão/aceite deste fechamento e preservação reprodutível do estado local; revisar dados pessoais antes de divulgar. Não há nova funcionalidade ou E2E obrigatório identificado |
| O que pode ficar como trabalho futuro? | Segurança, identidade, filtros, granularidade, atualização automática, retenção/observabilidade, migração e endurecimento de persistência/contratos |

Nenhum commit foi criado. As 29 alterações rastreadas e os 134 arquivos não rastreados
continuam sem staging; precisam de seleção e preservação deliberadas antes de publicação.
Somente seis Markdown existentes em docs foram editados nesta etapa. Nenhum arquivo
Kotlin, JavaScript, Jelly, XML, configuração real ou evidência histórica não Markdown
foi alterado pela revisão. O levantamento anterior foi preservado no anexo abaixo.

A redação acadêmica ainda deve citar fontes normativas e trabalhos relacionados,
registrar versões/revisões arquivadas e distinguir viabilidade técnica de benefícios
educacionais não medidos. Nenhuma apresentação, demonstração ou funcionalidade nova
foi preparada nesta etapa.

## Anexo histórico — levantamento de 24/11/2026

O texto abaixo foi preservado para rastreabilidade. Afirmações sobre suporte apenas
a Method Coverage, quatro pontos, uma badge e coexistência de pontuações descrevem
aquele estágio anterior. Não são o estado atual e não devem ser copiadas como conclusão final.

<details>
<summary>Abrir o relatório anterior, preservado como histórico</summary>

# Relatório técnico consolidado — integração Gamekins + GamAPI

**Data de consolidação:** 24/11/2026, horário de São Paulo.
**Branch de trabalho:** `feat/gamapi-integration`.
**Natureza:** base técnica para redação acadêmica, fundada em código e registros locais.

Este documento consolida implementação e experimentos existentes. Nesta etapa não
foram executados novos builds, testes funcionais, cadastros, reenvios ou alterações
de configuração dos serviços. As informações de estado dos serviços referem-se às
datas das evidências, não a uma nova inspeção operacional em 24/11.

Foram lidos integralmente [o guia de implementação](gamapi-outbox.md),
[o primeiro E2E](gamapi-e2e-report.md), [o E2E de insígnias](gamapi-badges-e2e-report.md)
e [a avaliação de robustez](gamapi-resilience-report.md). As afirmações foram
conferidas nas classes e evidências citadas. Os relatórios originais e suas evidências
permanecem preservados; seus títulos de etapas são históricos e não equivalem
necessariamente à numeração das etapas acadêmicas do TCC.

## 1. Introdução e motivação

O Gamekins é um plugin Jenkins que já gera desafios, identifica conclusões, mantém
pontuações, equipes e conquistas e apresenta resultados na interface do Jenkins.
O trabalho não parte da ausência desses mecanismos. Investiga como conectar essa
gamificação existente a uma API independente, a GamAPI, por eventos representados
em xAPI, conservando o comportamento local.

A motivação técnica é permitir que uma atividade reconhecida no ambiente de
integração contínua seja interpretada por um serviço externo de recompensas e que
os resultados desse serviço possam ser consultados no ambiente de origem. A divisão
permite reutilizar o catálogo, as regras e as consultas da GamAPI sem recriar essas
regras em Kotlin. O plugin conserva a responsabilidade de determinar se um desafio
foi concluído; a GamAPI conserva a responsabilidade de atribuir suas recompensas.

Interoperabilidade, desacoplamento e reutilização são critérios arquiteturais desta
proposta, não resultados de uma comparação quantitativa com o Gamekins isolado.
Não houve estudo de produtividade, aprendizagem, desempenho relativo ou superioridade
funcional. A fundamentação desses conceitos e a revisão de trabalhos relacionados
ainda precisam de fontes acadêmicas e normativas verificadas; não são substituídas
pelas evidências de funcionamento deste protótipo.

## 2. Objetivos e delimitação do desenvolvimento

### 2.1 Objetivo geral

Investigar e demonstrar a integração de conclusões de desafios do Gamekins com a
GamAPI, mediante statements xAPI persistidos e publicados de forma recuperável,
com consulta das recompensas externas no Jenkins e preservação das regras locais.

### 2.2 Objetivos específicos

| ID | Objetivo técnico | Situação demonstrada |
| --- | --- | --- |
| OE1 | Mapear aplicação, projeto, participante, desafio e conclusão para o contrato da GamAPI | Implementado para MethodCoverageChallenge |
| OE2 | Permitir configuração da integração por job, sem valores do demo no código | Implementado e validado com persistência Jenkins |
| OE3 | Preservar identidade e payload da conclusão para recuperação | Origem no usuário, outbox por job e reconciliação implementadas |
| OE4 | Publicar pendências em background com controle de falhas e duplicações locais | Publicador e política de retry executados em testes e um E2E automático |
| OE5 | Consultar pontos e ranking externos sem substituir o score local | Coluna global e ranking por projeto implementados |
| OE6 | Reutilizar insígnias concedidas pela GamAPI na página de conquistas | Leitura por ator com filtro de projeto/aplicação e concessão real demonstrada |
| OE7 | Avaliar recuperação, concorrência e falhas de comunicação/persistência | Cenários controlados A–H executados, com limites explícitos |
| OE8 | Manter evidências verificáveis e distinguir garantia de implementação de resultado observado | Relatórios, snapshots sanitizados, logs e auditoria de escopos disponíveis |

### 2.3 Planejamento documentado e implementação efetiva

O conjunto analisado não contém um pré-projeto acadêmico aprovado que permita
reproduzir literalmente os objetivos inicialmente submetidos à instituição. Os
objetivos acima são uma reconstrução técnica do percurso documentado e devem ser
comparados ao projeto acadêmico original antes da redação definitiva.

O guia registra pontos em uma primeira etapa de interface e descreve ranking e
insígnias como próximos passos naquele momento. Esses dois recursos foram depois
implementados. Essa evolução não autoriza tratar como concluídas possibilidades
mais amplas: outros tipos de desafio, substituição dos achievements originais,
administração completa de integrações, múltiplos controladores e entrega exactly-once
não foram implementados. O experimento atual é um estudo funcional e de recuperação
com escopo delimitado, não a migração completa da gamificação do Gamekins.

## 3. Tecnologias e versões verificadas

| Tecnologia | Uso efetivo | Versão ou estado da informação | Fonte |
| --- | --- | --- | --- |
| Jenkins | Execução do plugin, jobs, usuários, UI e trabalho periódico | 2.426.1 como baseline e versão registrada do ambiente | [pom.xml](../pom.xml), [ambiente](evidence/gamapi-resilience/environment.json) |
| Gamekins | Plugin original e fork com integração | `0.7-SNAPSHOT` no POM; não é um release independente certificado | [pom.xml](../pom.xml) |
| Kotlin | Código do plugin e testes | 1.9.10 declarada | [pom.xml](../pom.xml) |
| Java / JDK HTTP Client | Runtime e comunicação HTTP | Java 17.0.12 registrado; o alvo Kotlin referencia `maven.compiler.release` | [ambiente](evidence/gamapi-resilience/environment.json), [cliente](../src/main/kotlin/org/gamekins/gamapi/GamApiClient.kt) |
| Maven / HPI | Compilação, testes e Jenkins de desenvolvimento | Maven 3.9.16 registrado; parent Jenkins plugin 4.75 no POM | [ambiente](evidence/gamapi-resilience/environment.json), [pom.xml](../pom.xml) |
| Jackson Kotlin | Serialização xAPI e snapshots; validação de respostas | Módulo 2.15.2 declarado | [pom.xml](../pom.xml) |
| GamAPI / NestJS | API de catálogo, processamento e consultas | GamAPI 0.0.1; NestJS 11.2.1 registrado, faixa `^11.0.1` declarada | package.json (GamAPI: `package.json`), [ambiente](evidence/gamapi-resilience/environment.json) |
| TypeScript | Implementação da GamAPI | Faixa `^5.7.3` declarada; não se apresenta como versão exata instalada | package.json (GamAPI: `package.json`), tsconfig (GamAPI: `tsconfig.json`) |
| PostgreSQL / Prisma | Persistência do catálogo e regras | Provider PostgreSQL confirmado; versão do servidor não registrada. Prisma/client com faixas declaradas no package.json | schema (GamAPI: `prisma/schema.prisma`), package.json (GamAPI: `package.json`) |
| xAPI | Estrutura dos eventos e registros de recompensa | Gateways enviam cabeçalho `X-Experience-API-Version: 2.0.0`; não houve ensaio independente de conformidade normativa | gateway (GamAPI: `src/statements/infra/statements.http.gateway.ts`), [mapper](../src/main/kotlin/org/gamekins/gamapi/XApiStatementMapper.kt) |
| Ralph LRS | Armazenamento e consulta de statements | Versão/digest da imagem executada não registrados | [E2E](gamapi-e2e-report.md), Compose (Ralph LRS: `docker-compose.yml`) |
| Docker / Compose | Ambiente do Ralph e dependências | Versão do engine não registrada; imagem Ralph parametrizada, padrão `development` no Compose | Compose (Ralph LRS: `docker-compose.yml`) |
| JUnit Platform / Kotest / JenkinsRule / HtmlUnit | Testes JVM e páginas Jenkins isoladas | Kotest 5.6.2 e Surefire 3.1.2 declarados; há APIs JUnit usadas pelo harness; não se fixa aqui versão transitiva de JUnit/HtmlUnit | [pom.xml](../pom.xml), [teste de perfil](../src/test/kotlin/org/gamekins/gamapi/GamApiBadgesUiTest.kt) |
| MockK | Simulação de componentes e transporte | Artefatos declarados 1.13.5 e 1.13.1 no POM; não sintetizados como uma única versão | [pom.xml](../pom.xml) |
| Node test / VM | Testes do JavaScript da interface | Node v24.13.0 registrado; `node:test` e VM com DOM simulado | [ambiente](evidence/gamapi-resilience/environment.json), [testes JS](../src/test/js/gamapi-badges.test.cjs) |
| Jest | Ferramentas presentes na GamAPI | Faixa `^30.0.0` declarada; suas execuções não integram as contagens JVM/JS relatadas aqui | package.json (GamAPI: `package.json`) |

O Compose do Ralph também declara Elasticsearch 8.8.1, MongoDB 5.0.9, ClickHouse
23.1.1.3077-alpine e uma imagem Swift. São declarações de infraestrutura, não uma
medição das versões efetivamente em execução. No E2E, os containers e serviços
necessários estavam disponíveis. Não se afirma que Jenkins e GamAPI foram executados
em Docker: o Jenkins de desenvolvimento foi iniciado por `mvn hpi:run`.

As referências textuais à GamAPI e ao Ralph identificam arquivos por caminhos relativos
à raiz do respectivo repositório; não dependem de links para checkouts irmãos.
Na exportação do TCC, registre também as revisões efetivamente arquivadas desses
repositórios. Não foi identificado neste relatório
um commit único e imutável que represente todo o estado local ainda não commitado.

## 4. Arquitetura e fronteiras entre sistemas

### 4.1 Responsabilidades

| Sistema | Responsabilidade verificada | O que não foi transferido para ele |
| --- | --- | --- |
| Gamekins/Jenkins | Gerar desafios, verificar conclusão, manter usuário/participação, score e achievements locais; capturar origem e publicar/consultar dados externos | Não passa a executar as regras de concessão da GamAPI |
| GamAPI | Validar statements, resolver catálogo, calcular recompensas de pontos, avaliar regras de badges, garantir idempotência e oferecer consultas | Não executa testes Java nem decide a cobertura do método do Gamekins |
| Ralph LRS | Conservar statements originais e de recompensa e responder às consultas dos gateways | Não é o catálogo relacional de projetos/desafios/regras |
| PostgreSQL | Manter entidades de configuração da GamAPI, relações e regras | O schema analisado não armazena as concessões earned-badge em uma tabela própria |

O schema contém User, Application, Project, Challenge, ProjectChallenge, Badge e
BadgeRule. A integração não cria automaticamente um User PostgreSQL correspondente
ao usuário Jenkins: nos statements e consultas, o participante é identificado pelo
mbox do ator. A relação Application → Project e a associação ProjectChallenge
permitem resolver a recompensa para o contexto recebido.

A captura ocorre no processamento local do build e executa I/O local. O envio
HTTP ocorre em `AsyncPeriodicWork`, depois de reconciliar as origens, sem manter
locks do usuário/outbox durante a rede. A interface faz consultas somente sob
demanda, por endpoints do próprio Jenkins; os leitores não são chamados pelo build.

### 4.2 Diagramas Mermaid

Os quatro diagramas têm fontes Mermaid em Markdown, prontos para adaptação em figuras:

1. [Arquitetura geral](diagrams/gamapi-architecture.md).
2. [Conclusão e publicação](diagrams/gamapi-completion-delivery.md).
3. [Recuperação após falhas](diagrams/gamapi-failure-recovery.md).
4. [Consultas e interface](diagrams/gamapi-query-flows.md).

As caixas indicam responsabilidades, não transações distribuídas ou deployment
inteiramente em containers. O fluxo de eventos não representa EventHandler como
consumidor HTTP: sua lista original é transitória e ChallengeSolvedEvent.run() é vazio.
Os blocos Mermaid e os links foram revisados nesta consolidação; não foi executado
um motor de renderização Mermaid. A exportação final em figuras deve conferir a
renderização no editor escolhido, sem tratar o desenho como evidência de execução.

### 4.3 Contratos de comunicação utilizados

| Endpoint GamAPI | Identificador/entrada | Saída e uso no plugin |
| --- | --- | --- |
| `POST /statements` | JSON xAPI completo, ID estável | Retorna statement de pontos. O publicador usa somente status 2xx para tentar salvar SENT |
| `GET /statements/points/accumulated?mbox=...` | Mailbox codificado | `{points:number}`, total do ator entre projetos |
| `GET /projects/:projectId/leaderboard?limit=10` | ID de persistência do projeto | `{projectId,projectName,leaderboard:[{position,name,mbox,points}]}`; plugin apresenta top 10 sem mailbox |
| `GET /badges/earned?mbox=...` | Mailbox codificado | `{mbox,total,badges:[...]}`; plugin filtra projeto/aplicação e omite mailbox |
| `POST /badges` e `POST /badges/:badgeId/rules` | Definição da insígnia e regra | Usados administrativamente no experimento; não pela UI de leitura do plugin |

Os controllers também possuem criação de aplicação/projeto, associação de desafios
ao projeto e consultas de statements. Não foi encontrado endpoint GET de resolução
de projectIri para projectId no controller de projetos inspecionado. Por isso o
plugin recebe esse ID por configuração, sem reutilizar arbitrariamente uma IRI.

## 5. Mapeamento entre entidades e identificadores

| Conceito | Origem Gamekins/Jenkins | Representação na integração/GamAPI | Distinção relevante |
| --- | --- | --- | --- |
| Aplicação | Integração configurada para o plugin | Activity em grouping com applicationIri; catálogo Application | A IRI não é a URL HTTP de acesso à GamAPI |
| Projeto | Job e seu fullName, além de projectName/branch do processamento | Activity em grouping com projectIri; catálogo Project | Nome Jenkins, IRI e UUID PostgreSQL são identificadores diferentes |
| Participante | User.id, fullName e Mailer.UserProperty | Agent com name e mbox | UUID/ID Jenkins não substitui e-mail do ator; não há provisionamento de User da GamAPI |
| Tipo de desafio | Instâncias MethodCoverageChallenge | object.id configurado como IRI do desafio cadastrado | É uma atividade compartilhada por conclusões desse tipo, não uma IRI nova por método Java |
| Conclusão local | Transição de uma instância ativa para concluída | GamApiCompletionSource com completionId reservado e vínculo com usuário/job | Instâncias com alvos iguais não são a mesma conclusão |
| Statement original | Mapeamento de ChallengeSolvedEvent | ID derivado de namespace textual fixo e completionId; verb completed | UUID do statement não é o completionId nem o UUID do projeto |
| Recompensa de pontos | Não deriva do score local | earned-points, valor do catálogo e StatementRef ao original | Possui UUID próprio; o POST não devolve o original como confirmação |
| Insígnia concedida | Não deriva dos achievements locais | earned-badge para badgeIri, ator e contexto | Possui ID de cadastro PostgreSQL e UUID de concessão no LRS distintos |

O mapper usa o verb `http://adlnet.gov/expapi/verbs/completed` e tipos de atividade
`https://gamapi.dev/activity-types/challenge`, `educational-application` e `project`
sob o mesmo prefixo. Result contém completion/success verdadeiros; timestamp vem do
instante de conclusão. Nome do método, caminhos de arquivos, score local e IDs
internos Jenkins não são exportados como novos campos xAPI pelo mapper atual.

O modelo original não fornecia identidade persistente suficiente por conclusão:
timestamps são mutáveis ou não exclusivos, igualdade compara o alvo e o evento pode
ser reconstruído. O recorder reserva um UUID aleatório **uma vez para a nova conclusão**;
o mapper deriva dele, de forma determinística, o UUID do statement usando
`UUID.nameUUIDFromBytes`. Depois de salvo, completionId e JSON são reutilizados.
Não se gera um UUID aleatório a cada retry.

Na GamAPI, GeneratePointsStatementUseCase deriva a identidade da recompensa do
statement original. AwardBadgeUseCase deriva a identidade da concessão de
projectId/mbox/badgeIri. O helper do backend é uma implementação distinta da derivação
do mapper; não se presume que ambos usem o mesmo namespace ou algoritmo.

## 6. Implementação e decisões arquiteturais

### 6.1 Componentes e arquivos de origem

| Classe/componente | Responsabilidade | Camada | Arquivo de origem |
| --- | --- | --- | --- |
| GamApiClient / GamApiHttpException | POST de statements, GETs, timeouts, validação de respostas e erro com status/Retry-After | Adaptador HTTP Jenkins | [GamApiClient.kt](../src/main/kotlin/org/gamekins/gamapi/GamApiClient.kt) |
| XApiStatementMapper | JSON xAPI apenas para MethodCoverageChallenge e ID determinístico | Mapeamento | [XApiStatementMapper.kt](../src/main/kotlin/org/gamekins/gamapi/XApiStatementMapper.kt) |
| GamApiJobProperty | Configuração por job e projectId opcional | Configuração Jenkins | [GamApiJobProperty.kt](../src/main/kotlin/org/gamekins/gamapi/GamApiJobProperty.kt) |
| GamApiJobPropertyDescriptor | Binding, aplicabilidade e validação de campos | Configuração/UI | [descriptor](../src/main/kotlin/org/gamekins/gamapi/GamApiJobPropertyDescriptor.kt) |
| GamApiCompletionRecorder | Captura da transição local e reconciliação da origem | Aplicação/local | [recorder](../src/main/kotlin/org/gamekins/gamapi/GamApiCompletionRecorder.kt) |
| GamApiCompletionSource | Identidade, contexto, desafio e JSON opcional no usuário | Modelo persistido | [source](../src/main/kotlin/org/gamekins/gamapi/GamApiCompletionSource.kt) |
| PendingXApiEvent | Snapshot de completionId, statementId, JSON, status e prazo | Modelo da fila | [evento](../src/main/kotlin/org/gamekins/gamapi/PendingXApiEvent.kt) |
| XApiPendingEventStore | Leitura/escrita atômica por arquivo, deduplicação e prazos | Persistência local | [store](../src/main/kotlin/org/gamekins/gamapi/XApiPendingEventStore.kt) |
| GamApiSourceReconciliation | Reconciliar origens e executar publicação periodicamente | Background Jenkins | [worker](../src/main/kotlin/org/gamekins/gamapi/GamApiSourceReconciliation.kt) |
| GamApiEventPublisher | Enviar elegíveis, aplicar retry e confirmar SENT | Aplicação/publicação | [publicador](../src/main/kotlin/org/gamekins/gamapi/GamApiEventPublisher.kt) |
| GamApiPointsReader | Ler acumulado global e manter estados/cache | Consulta | [pontos](../src/main/kotlin/org/gamekins/gamapi/GamApiPointsReader.kt) |
| GamApiRankingReader | Ler top 10 do projeto configurado | Consulta | [ranking](../src/main/kotlin/org/gamekins/gamapi/GamApiRankingReader.kt) |
| GamApiBadgesReader | Ler concessões e aplicar escopo de projeto/aplicação | Consulta | [badges](../src/main/kotlin/org/gamekins/gamapi/GamApiBadgesReader.kt) |
| PublisherUtil | Ponto de captura antes do fluxo original de conclusão; mantém emissão de eventos | Fluxo original adaptado | [PublisherUtil.kt](../src/main/kotlin/org/gamekins/util/PublisherUtil.kt) |
| GameUserProperty | Armazenar origem com conclusão/score; endpoint e metadados de badges do perfil | Persistência/UI Jenkins | [GameUserProperty.kt](../src/main/kotlin/org/gamekins/GameUserProperty.kt) |
| LeaderboardAction | Endpoints AJAX de pontos/ranking com READ e participação quando aplicável | UI Jenkins | [LeaderboardAction.kt](../src/main/kotlin/org/gamekins/LeaderboardAction.kt) |
| ActionUtil.UserDetails | Disponibilizar ID Jenkins para consulta do participante | Adaptação de UI | [ActionUtil.kt](../src/main/kotlin/org/gamekins/util/ActionUtil.kt) |
| Jelly e scripts GamAPI | Seções condicionais, leitura assíncrona e texto seguro | Frontend | [leaderboard](../src/main/resources/org/gamekins/LeaderboardAction/index.jelly), [perfil](../src/main/resources/org/gamekins/GameUserProperty/index.jelly), [scripts](../src/main/webapp/scripts/GamApiBadges.js) |

No backend, as fronteiras principais são verificáveis em
CreateStatementUseCase (GamAPI: `src/statements/application/create-statement.use.case.ts`),
IdempotentStatementUseCase (GamAPI: `src/idempotency/application/idempotent-statement.use.case.ts`),
GeneratePointsStatementUseCase (GamAPI: `src/statements/application/generate-points-statement.use.case.ts`),
ProcessEarnedBadgesUseCase (GamAPI: `src/badges/application/process-earned-badges.use.case.ts`),
AwardBadgeUseCase (GamAPI: `src/badges/application/award-badge.use.case.ts`) e
schema Prisma (GamAPI: `prisma/schema.prisma`). Os casos de uso delegam persistência
do catálogo a gateways Prisma e operações de statements a gateways HTTP do Ralph.

### 6.2 Configuração e compatibilidade

O formulário Job → Configure → Gamekins - GamAPI recebe enabled, baseUrl,
applicationIri, projectIri, methodCoverageChallengeIri e projectId. A integração
fica desabilitada por padrão e a propriedade ausente equivale a desabilitada.
Quando habilitada, a URL precisa ser HTTP(S) absoluta e as três IRIs precisam ser
absolutas. Credenciais embutidas nas URLs/IRIs são rejeitadas mesmo desabilitada.
Não foram acrescentados campos de senha ou token.

Isso não significa ausência de dados pessoais na persistência: o JSON xAPI conserva
nome e mailbox necessários ao ator, em arquivos do JENKINS_HOME, cuja proteção e
backup são responsabilidades operacionais. Os valores foram omitidos das evidências
publicáveis. Credenciais do Ralph são configuração do backend GamAPI e não campos
novos do formulário Jenkins; seus valores não foram copiados para este relatório.

O projectId opcional é validado como UUID completo e normalizado. XML antigo sem
esse campo continua compatível: publicação e pontos não precisam dele, enquanto
ranking informa MISSING_PROJECT. O formulário é aplicável a Freestyle, WorkflowJob
e tipos Maven previstos pelo descriptor; isso não equivale a validar todos eles
por E2E. A demonstração real utilizou Freestyle. Não há herança de configuração
de pastas ou resolução automática de IRI para UUID.

### 6.3 Captura, snapshot e outbox

PublisherUtil consulta o recorder antes de executar o caminho original. Com tipo
não suportado ou integração desabilitada, o recorder devolve null e o fluxo anterior
permanece responsável por conclusão e score. Com uma instância ativa suportada,
o recorder executa isSolved, reserva o ID e registra origem/conclusão/pontos sob o
monitor do usuário, usando o valor original de challenge.getScore(). Não há recálculo
dos pontos locais a partir de recompensas externas.

User.save confirma o snapshot da origem junto ao estado GameUserProperty. Somente
então o recorder tenta registrar o JSON na outbox do job. A origem mantém usuário,
fullName do job, projectName, branch, referência ao desafio, IRIs capturadas e JSON.
Seu armazenamento é o config.xml do usuário Jenkins; o da fila é
`<job.rootDir>/gamapi/pending-events.json`. A escrita da fila usa AtomicFileWriter,
mas **não existe transação entre os dois arquivos**.

Falta de e-mail ou erro de mapeamento conserva a origem com JSON nulo e identidade
reservada. A reconciliação tenta produzir o primeiro JSON após correção dos dados.
Depois de produzido e salvo, ele não é recalculado por alterações de perfil/configuração.
BulkChange é detectado para não confundir um save adiado com confirmação em disco.
Antes de qualquer snapshot bem-sucedido, a transição ainda pode existir somente em
memória; essa janela não foi eliminada.

No store, mesmo completionId e mesmo JSON retornam o registro existente, inclusive
SENT. JSON diferente para esse completionId ou reutilização do statementId em outra
conclusão são conflitos. Só arquivo ausente significa fila nova; corrupção/formato
incompatível causa erro sem substituir o conteúdo por uma fila vazia. SENT é retido
para deduplicação. Não há retenção/compactação automática.

### 6.4 Reconciliação, envio e idempotência

GamApiSourceReconciliation tem atraso inicial e recorrência configurados em 60 segundos.
Ele percorre origens existentes, resolve jobs por fullName e chama reconcile; depois
publica filas de jobs habilitados, inclusive sem uma origem carregada naquele instante.
A origem não é removida após copiar e pode reparar falha posterior ao snapshot.
Não se varrem desafios históricos para inventar novas origens.

O publicador lê até dez pendências elegíveis por job/ciclo, com lock de publicação
compartilhado por caminho canônico no mesmo JVM. Envia o JSON salvo, sem mapper.
O cliente usa timeout de conexão de cinco segundos e de dez segundos no POST.
Somente retorno 2xx permite tentar markSent; o corpo não valida adicionalmente a
concessão. A lista transitória de EventHandler continua existindo, mas não é o
mecanismo de transporte ou recuperação da integração.

| Resultado | Tratamento persistido ou limitação |
| --- | --- |
| 2xx e gravação confirmada | SENT, sem novo envio nos ciclos seguintes |
| Falha de rede, timeout e erros transitórios | PENDING, espera mínima de 300.000 ms |
| 4xx comum, exceto 429 | PENDING, espera mínima de 3.600.000 ms |
| 429 ou 503 com Retry-After | Pausa por job e prazo mínimo de cinco minutos ou prazo posterior indicado |
| 2xx seguido de falha ao salvar SENT | Pode repetir no ciclo seguinte; não recebe automaticamente o mínimo de cinco minutos |
| Falha ao salvar o próprio retry | Prazo pode não persistir; nova tentativa pode ocorrer no próximo ciclo |

Retry-After aceita segundos ou data HTTP; valores inválidos/overflow não ampliam o
prazo. O ciclo sequencial e outros jobs podem atrasar a retomada: um minuto não é
limite superior de latência. Não há limite de tentativas, dead-letter queue, backoff
exponencial ou UI de desbloqueio de erros permanentes.

A GamAPI procura original/recompensa existentes e usa identidades estáveis para
as escritas no LRS. Mesmo com recompensa de pontos já existente, ainda avalia regras
de badges. Isso tornou possível o E2E de insígnias por reprocessamento do evento real.
Essas etapas também não constituem uma transação distribuída de todas as recompensas.
Perda de resposta ou confirmação local pode exigir novo envio: **não há exactly-once
delivery**, nem garantia de finalização diante de falhas permanentes.

Para insígnias, as condições existentes são POINTS_THRESHOLD e CHALLENGE_COMPLETED,
combinadas por ALL ou ANY. O contexto considera pontos válidos vinculados a conclusões
do ator no projeto/aplicação e as IRIs de desafios concluídos. Insígnias inativas ou
sem regras não são concedidas. Essas decisões são da GamAPI, conforme
EvaluateBadgeRulesUseCase (GamAPI: `src/badges/application/evaluate-badge-rules.use.case.ts`);
o plugin apenas consulta o resultado, sem converter seus achievements em novas regras.

### 6.5 Consultas e interfaces

| Recurso | Escopo e identidade | Apresentação | Chave do cache |
| --- | --- | --- | --- |
| Pontos | Todos os projetos do ator, por mbox | Coluna GamAPI points em Job → Leaderboard | URL/mbox |
| Ranking | Projeto por UUID; GamAPI verifica contexto das conclusões/recompensas | Seção GamAPI project ranking, separada da ordenação local | URL/projectId |
| Badges | GET por ator, depois filtro exato de projectIri e applicationIri | Seção GamAPI badges em User → Achievements, por seletor de job | URL/mbox/projectIri/applicationIri |

Os leitores têm cache em memória de 30 segundos, limitado a 256 entradas cada,
incluindo falhas, e GET com timeout de dois segundos. O navegador tem cancelamento
após dez segundos. A coluna de pontos limita suas consultas simultâneas a quatro.
Não há polling contínuo: a página é recarregada ou o seletor de badges é acionado.
Trocar de projeto limpa/cancela a consulta antiga de badges e invalida respostas tardias.

LeaderboardAction exige READ do job e confirma participação para a consulta individual.
O perfil exige Jenkins.READ, READ do job e participação de seu proprietário. O browser
não escolhe livremente URL base ou mailbox. O servidor não devolve mailbox ao frontend;
nomes de exibição ainda podem ser apresentados conforme o recurso. Jelly usa escape
por padrão e os scripts usam textContent, sem interpretar HTML remoto.

Zero válido é diferente de UNAVAILABLE; lista vazia válida é diferente de falha.
Configuração/e-mail ausentes e integração desabilitada também têm estados próprios.
A interface local permanece independente. Badges sem contexto exato não são atribuídos
ao projeto; o endpoint não fornece imagem, então a UI usa símbolo decorativo neutro,
sem carregar badgeIri ou URLs externas como imagens. Não há segunda lógica de concessão.

## 7. Metodologia de testes e delimitação das contagens

### 7.1 Categorias

| Categoria | Dependências utilizadas | Alcance da evidência |
| --- | --- | --- |
| Unitários | Kotest/MockK, eventos/desafios e transporte simulados | Mapeamento, estados, validação, cache e política lógica |
| Integração automatizada | JenkinsRule/HtmlUnit, arquivos temporários, HTTP loopback, AtomicFileWriter | Binding/configuração, snapshots, endpoints, locks e falhas locais |
| E2E de eventos | Jenkins, demo Java, GamAPI, PostgreSQL e Ralph reais | Uma conclusão nova e seu envio automático, recompensa e reenvio controlado |
| E2E de insígnias | Catálogo/regra reais e reenvio do evento real anterior | Concessão normal no Ralph e leitura do badge, sem novo build naquela etapa |
| Falhas controladas | Relógio injetado, servidor que falha/fecha conexão, exceções de disco/transporte | Recuperação local; não falhas destrutivas nos serviços reais |
| Interface | HTML/endpoints reais, HtmlUnit, Node VM com DOM simulado | Dados e renderização programática; não inspeção visual independente em navegador |

### 7.2 Seleções de testes verificadas

| Validação histórica | JVM / JS aprovados | Escopo documentado |
| --- | --- | --- |
| Pontos | 69 / 3 | Cliente/leitor/UI, mapper, publicador e ActionUtil |
| Ranking | 93 / 7 | Seleção anterior ampliada para ranking e configuração |
| Badges | 239 / 13 | Leitura/UI de badges e regressões, incluindo quatro classes de achievements |
| Robustez | 189 / 13 | Todos os testes GamApi*/XApi* e regressões de conclusão/eventos/desafio de método/ActionUtil |

Os dois últimos totais foram reconferidos nos logs de execução ainda disponíveis,
e seus resumos/seleções foram preservados em uma
[auditoria de escopos](evidence/gamapi-consolidation/test-scope-audit.json), sem rodar
novos testes. A seleção de 239 contém AchievementTest, BadgeAchievementTest,
ProgressAchievementTest e AchievementUtilTest, ausentes na de 189. Esta última contém
GamApiCompletionRecorderTest, XApiPendingEventStoreTest, PublisherUtilTest,
EventHandlerTest e MethodCoverageChallengeTest, ausentes naquela seleção de 239.
Logo, não são conjuntos encaixados: a diferença numérica não demonstra regressão.
Além dos filtros, a etapa de robustez acrescentou cinco cenários aos testes existentes;
as duas execuções também representam momentos diferentes do desenvolvimento.

Os comandos completos estão no Apêndice A e nos relatórios de origem. O uso de
`-Djacoco.skip=true` contornou a incompatibilidade de instrumentação com dependências
HtmlUnit; não significa que testes foram ignorados. Os resumos aprovados registram
zero falhas, erros e skips. Não se calcula um percentual de cobertura a partir dessas
contagens. Jest presente na GamAPI não foi somado aos testes JVM ou Node relatados.

## 8. Resultados experimentais consolidados

### 8.1 Linha principal de evidências

| Resultado observado | Evidência primária | Natureza e limite |
| --- | --- | --- |
| Build #11 gerou MethodCoverageChallenge para App.add(int,int) | [trechos do console](evidence/gamapi-e2e/build-and-http-excerpts.log) | Serviço real; atribuição corrigida a partir do log completo, não de building=false |
| Build #13 concluiu o desafio com teste Java real | [cobertura antes/depois](evidence/gamapi-e2e/coverage.json), [console](evidence/gamapi-e2e/build-and-http-excerpts.log) | Quatro instruções/uma linha não cobertas passaram a cobertas; dois testes Java aprovados |
| Origem persistida e JSON idêntico ao da fila | [snapshot sanitizado](evidence/gamapi-e2e/origin-on-disk.json) | Um registro observado, com IRIs e completionId confirmados |
| Envio automático HTTP 201 e fila PENDING → SENT | [log HTTP](evidence/gamapi-e2e/build-and-http-excerpts.log), [entrega](evidence/gamapi-e2e/delivery-and-idempotency.json) | Caminho automático verificado, sem chamada manual ao publicador |
| GamAPI 2 → 4 pontos; replay manteve 4 e uma recompensa do evento | [entrega/idempotência](evidence/gamapi-e2e/delivery-and-idempotency.json) | Saldo inicial 2 já existia; o envio novo atribuiu 2 pontos |
| Pontos e ranking externos lidos no Jenkins com score local preservado | [ranking real](evidence/gamapi-ranking/live-audit.json), [leituras reais](evidence/gamapi-resilience/live-ui.json) | HTTP 200, AVAILABLE, posição 1/4 pontos; score local 8 |
| Insígnia real Gamekins Integration Test concedida por CHALLENGE_COMPLETED | [cadastro](evidence/gamapi-badges-e2e/badge-created.json), [regra](evidence/gamapi-badges-e2e/rule-created.json), [Ralph/GET](evidence/gamapi-badges-e2e/award-observed.json) | Um grant do ator/contexto corretos; concessão por replay do evento real anterior |
| Replay não duplicou insígnia nem pontos | [antes](evidence/gamapi-badges-e2e/replay-before.json), [POST](evidence/gamapi-badges-e2e/replay-post.json), [depois](evidence/gamapi-badges-e2e/replay-after.json) | Um earned-badge, mesmos dois registros earned-points, saldo 4 |
| Metadados da insígnia disponíveis na UI do perfil | [endpoint/HTML](evidence/gamapi-badges-e2e/jenkins-after.json), [renderização](evidence/gamapi-badges-e2e/render-and-failure.json) | AVAILABLE, nome/descrição corretos; JS real executado em DOM simulado |
| Recuperação 503 → 204 com mesmo JSON/UUID | [métrica de teste](evidence/gamapi-resilience/outage-recovery.json) | Uma pendência, duas tentativas, SENT; 300.000 ms de relógio lógico |
| Resposta perdida e falha de commit SENT permitem nova tentativa | [resposta perdida](evidence/gamapi-resilience/lost-http-response.json), [commit](evidence/gamapi-resilience/failed-sent-commit.json) | HTTP controlado e falha injetada; não são recompensas de uma GamAPI real |
| Concorrência, retry e preservação dos dados reais | [reconciliação concorrente](evidence/gamapi-resilience/concurrent-reconciliation.json), [4xx](evidence/gamapi-resilience/permanent-errors.json), [preservação](evidence/gamapi-resilience/preservation.json) | Testes isolados e auditoria real somente de leitura, claramente separados |

### 8.2 Identidades e resultados do caso real

| Identificador | Valor observado |
| --- | --- |
| completionId | `f7541978-8743-4adb-8ae9-9cfe95200915` |
| Statement completed | `78c32cf5-f8e9-394d-97aa-4f9bed3ae1c0` |
| Recompensa earned-points | `e5d21363-130d-542a-8520-cd6722ac5438` |
| Project ID no PostgreSQL | `afdc60e3-c4ef-4c43-a471-e638d20eb5cc` |
| ID do cadastro da insígnia | `62a7297a-1940-4a75-96cd-82684c36537d` |
| UUID da concessão earned-badge no Ralph | `cd3c000e-9e1c-5013-a774-ddbbc23e3978` |

Os valores pertencem à demonstração e às suas evidências; não são constantes de
ambiente nos componentes da integração. Não se reproduzem e-mails ou credenciais.

O score local passou de 3 para 8 no build #13, que também concluiu desafios de linha
e classe pelo comportamento original. A integração seleciona apenas MethodCoverageChallenge
e a GamAPI usa a recompensa de seu catálogo. Assim, 8 pontos locais e 4 pontos externos
não representam uma falha de sincronização: são pontuações com regras e cobertura
diferentes, que não foram artificialmente igualadas. A contagem local registrada
como 12 é o total agregado calculado pelo método original de achievements, incluindo
seus marcos/badges; não uma contagem de concessões GamAPI.

No E2E da insígnia, cadastrar a definição/regra não concedeu imediatamente a recompensa.
O processamento normal do POST de statements a concedeu. A regra é por projeto e
permaneceu ativa; pode beneficiar participantes futuros que satisfaçam a condição.
O experimento não inseriu um grant diretamente no banco ou no Ralph.

### 8.3 Tempos e recuperação: o que pode ser afirmado

Os logs do primeiro E2E permitem calcular 46.493 ms (46,493 s) entre o timestamp
da conclusão e o início HTTP e 47.493 ms (47,493 s) até o HTTP 201. É uma amostra
histórica, incluindo pós-processamento/agendamento/rede. Não é média, percentil,
latência pura de serialização ou tempo medido desde uma criação separada da pendência.
[Cálculo rastreável](evidence/gamapi-resilience/execution-summary.json).

A recuperação controlada avançou o relógio em 300.000 ms até a elegibilidade e
verificou a não tentativa antes desse prazo. Não esperou cinco minutos reais e
não mediu tempo de retomada de um serviço de produção. O build Freestyle de 569 ms
nesse teste era vazio, em JenkinsRule, não uma medição de desempenho do Gamekins.

A primeira consulta após o POST de concessão ainda retornou zero badges. Uma leitura
posterior confirmou um grant sem novo POST por esse motivo. Isso demonstra visibilidade
posterior nas leituras observadas; não identifica por si só o mecanismo interno ou
um prazo garantido de indexação do Ralph. Ver [sequência preservada](evidence/gamapi-badges-e2e/read-visibility.json).

## 9. Discussão técnica

A separação preserva a decisão de conclusão no Gamekins e permite reutilizar a
GamAPI para interpretar o evento como pontos e insígnias. O contrato por IRIs e
ator facilita a correlação entre sistemas sem exigir que ambos compartilhem os
mesmos IDs internos. A concessão real por reprocessamento também mostra que o backend
pode aplicar regras externas sem recriar um achievement local equivalente.

O desacoplamento tem custos: catálogo e configuração precisam ser coerentes, a
identidade deve ser preservada, a comunicação pode falhar depois de um efeito remoto
e a leitura exige distinguir ausência de dados de indisponibilidade. O snapshot de
origem e a outbox aumentam armazenamento, I/O e complexidade operacional. O sistema
não passou a funcionar sem dependências externas; suas funções locais permanecem
separadas das recompensas externas e de sua disponibilidade.

Manter score local e externo lado a lado evita uma substituição prematura, mas
exige explicação de escopo ao usuário. Pontos globais do ator não calculam o ranking
por projeto. Insígnias sem contexto não podem ser atribuídas automaticamente ao job.
Essas distinções são parte da interface e do modelo, não meras diferenças de rótulo.

Não foi demonstrado que essa arquitetura seja sempre preferível ao Gamekins isolado.
Se não houver necessidade de interoperabilidade ou reutilização externa, os custos
de comunicação, catálogo, operação e persistência podem não se justificar. Os resultados
sustentam viabilidade técnica no escopo ensaiado, não vantagem universal ou melhoria
de aprendizagem/motivação de participantes.

## 10. Limitações e inconsistências documentais reconciliadas

### 10.1 Limitações arquiteturais

| Limitação | Consequência e evidência/estado |
| --- | --- |
| Captura apenas de MethodCoverageChallenge ativo | Outros tipos, quests/desafios armazenados e histórico não são importados automaticamente; [recorder](../src/main/kotlin/org/gamekins/gamapi/GamApiCompletionRecorder.kt) |
| Sem transação entre usuário e fila | Origem durável permite reparar a janela entre arquivos, mas não é atomicidade distribuída; [teste](../src/test/kotlin/org/gamekins/gamapi/GamApiCompletionRecorderTest.kt) |
| Falha antes do primeiro snapshot | Transição apenas em memória pode desaparecer, com desafio ativo restaurado; reproduzida de forma controlada, não no ambiente real |
| Um controlador e locks locais | Não coordenam múltiplos JVMs; colisões das 64 faixas podem adiar jobs, sem misturar seus dados |
| fullName do job como vínculo | Renomeação, movimentação ou reutilização de nome requer migração administrativa não implementada |
| Confirmação incerta e dependência remota | Podem ocorrer reenvios; idempotência depende da GamAPI/Ralph; não há exactly-once |
| Erro permanente/armazenamento indisponível | Pode exigir intervenção; não há reparo automático ou limite de tentativas. Falhar SENT pode repetir HTTP/log por ciclo |
| Histórico acumulado | Snapshots regravam a fila inteira e retêm SENT/origens; carga e retenção prolongadas não foram avaliadas |
| Configuração por job | Sem herança de pasta, sincronização de catálogo ou validação automática de associação projectId/projectIri |
| Identidade pelo e-mail | Alterar o cadastro muda consultas futuras, não reescreve statements ou une históricos anteriores |
| Escopo/metadata das consultas | Pontos são globais; ranking top 10 por UUID; badges sem contexto são excluídos e não há imagem no retorno |
| Conjunto experimental limitado | Um demo e um participante real; não houve estudo populacional, escala ou comparação de desempenho |

O PostgreSQL e o Ralph não compõem uma transação comum com os arquivos Jenkins.
Mesmo no backend, original, pontos e insígnias são operações separadas com idempotência,
não um commit único de todos os efeitos. Efeitos remotos podem existir antes da
confirmação local ou de sua visibilidade imediata em consultas.

### 10.2 Diferenças de redação/histórico que não devem virar afirmações incorretas

1. **239 versus 189:** filtros e classes diferentes, não uma série de execuções de
   uma suíte fixa. A auditoria identificou as diferenças concretas; não há evidência
   de regressão a partir dessa redução numérica.
2. **Roadmap histórico:** trechos do guia dizem que projectId, ranking ou badges
   ainda seriam implementados. Eles descrevem etapas anteriores. O código atual
   contém projectId opcional e as duas visualizações; o relatório não usa essas
   frases históricas como descrição do estado final.
3. **Numeração de etapas:** o guia incremental chama ranking de Etapa 6 e badges de
   Etapa 7; a organização acadêmica chama robustez de Etapa 6 e consolidação de
   Etapa 7. Os documentos não foram renumerados para ocultar seu histórico.
4. **Política de e-mail:** o mapper exige o valor não vazio retornado por Mailer.address,
   mas não verifica hasExplicitlyConfiguredAddress. Os leitores de pontos/badges
   fazem essa verificação. Portanto, a leitura do envio como uma garantia geral de
   que nunca haverá endereço inferido pelo Mailer seria excessiva. O E2E usou e-mail
   explicitamente configurado; não foi alterada essa diferença de implementação.
5. **Resposta do POST:** o campo histórico replayReturnedSameStatementId=false não
   demonstra duplicação. A primeira auditoria comparou com o ID do original, mas o
   endpoint retorna a recompensa de pontos. Contagem/ID da recompensa e saldo foram
   preservados; o próprio artefato registra a correção de interpretação.
6. **Exibição e serviços reais:** HTML, endpoints e JavaScript com dados reais foram
   verificados; os artefatos registram visualBrowserInspection=false. Não há captura
   visual independente para sustentar uma afirmação de inspeção em navegador.
7. **Reinicialização e tempo:** User.reload/store novo não são reboot físico. Relógio
   controlado de cinco minutos não é uma queda real de cinco minutos da GamAPI.

### 10.3 Problemas observados e cenários ainda não executados

Foram observados e documentados: montagem inicial incorreta da URL do perfil, ajuste
de elemento HTML de status, desserializador incorreto no teste de XML legado e
interpretação inicial incorreta dos envelopes HTTP nas auditorias. Foram corrigidos
no percurso ou nos auxiliares, antes das execuções aprovadas. A falha Windows na
geração opcional de MutationChallenge foi registrada como preexistente e não corrigida
pela integração. Esses fatos não são novos experimentos desta consolidação.

As falhas de transporte/disco e a perda antes do snapshot foram reproduzidas em
ambiente controlado. A leitura imediatamente vazia após o grant foi observada em
serviços reais. Não foram reproduzidos falta de energia, falha física de disco,
múltiplos controladores, migração de jobs, perda de confirmação forçada na GamAPI
real ou reinício físico com restauração integral. Não se apresenta nenhum deles
como garantia validada.

## 11. Trabalhos futuros e pendências para a redação acadêmica

### 11.1 Evoluções possíveis, não implementadas

Estender o mapeamento a outros desafios requer definir semântica, identidade e
testes por tipo, sem reaproveitar igualdade de alvo como identidade de conclusão.
Uma administração mais ampla poderia tratar migração de jobs, catálogo, erros
permanentes, retenção, resolução IRI/UUID e metadados de imagens com validação de URL.

A recuperação pode ser investigada com controlador descartável reiniciado de fato,
proxy e GamAPI/Ralph isolados para falhas de confirmação, backups coerentes e
eventuais alternativas transacionais de armazenamento. Ensaios de carga podem avaliar
custo de snapshots, filas extensas, limites por job, timeouts e volume de consultas.

Usar a GamAPI como fonte principal de recompensas integradas é uma possibilidade,
não o estado atual. Exigiria decisão de produto/pesquisa, política de transição das
pontuações, coerência de identidade, disponibilidade e avaliação com usuários. Não
se propõe eliminar os achievements locais com base somente neste protótipo.

### 11.2 Informações ainda a confirmar

- Pré-projeto aprovado e redação original dos objetivos, para alinhar OE1–OE8 à
  proposta institucional, sem reescrever retrospectivamente o planejamento.
- Repositórios/revisões imutáveis do plugin, GamAPI, demo e Ralph; estado final
  contém alterações locais sem commit. Não criar commits é uma restrição deste percurso.
- Versões/digests efetivos de PostgreSQL, Ralph e Docker, e resoluções de dependências
  quando necessárias para reprodução integral. Faixas do package.json não são versões
  exatas instaladas.
- Capturas visuais sanitizadas do leaderboard e do perfil, após conferência manual,
  se forem necessárias como figuras de interface no TCC.
- Fontes acadêmicas/normativas para CI, Jenkins, gamificação, interoperabilidade,
  xAPI/LRS e confiabilidade distribuída; revisão de trabalhos relacionados e método
  de pesquisa conforme as exigências do curso. Nenhuma referência foi inventada.
- Validação normativa do statement completo e condições de uso de dados pessoais;
  proteção/redação de evidências não equivale a certificação de conformidade ou
  aprovação ética institucional.

### 11.3 Evidências que podem virar material do TCC

| Material sugerido | Fonte existente | Cuidado de interpretação |
| --- | --- | --- |
| Figuras de arquitetura e sequências | [quatro diagramas](diagrams/gamapi-architecture.md) e links da seção 4 | Diagramas de implementação, não resultados de benchmark |
| Tabela antes/depois de cobertura | [coverage.json](evidence/gamapi-e2e/coverage.json) | Mostrar contadores medidos, sem generalizar a qualidade dos testes |
| Trecho de geração/conclusão/envio | [logs selecionados](evidence/gamapi-e2e/build-and-http-excerpts.log) | Conservar build e timestamp; não expor payload/ator |
| Tabela de pontos e idempotência | [entrega](evidence/gamapi-e2e/delivery-and-idempotency.json), [replay de badge](evidence/gamapi-badges-e2e/replay-after.json) | Distinguir recompensa do evento, acumulado global e score local |
| Tabela da concessão real | [award-observed.json](evidence/gamapi-badges-e2e/award-observed.json) | A concessão veio de reprocessamento do evento real, não de novo build |
| Matriz de robustez e métricas | [relatório](gamapi-resilience-report.md), [métricas](evidence/gamapi-resilience/outage-recovery.json) | Rotular HTTP local/mocks e tempo lógico; não chamar de indisponibilidade real |
| Figuras de interface | HTML/JSON e [renderização registrada](evidence/gamapi-badges-e2e/render-and-failure.json) como roteiro | Ainda faltam capturas visuais verificadas; não usar DOM simulado como screenshot real |
| Tabela de seleção de testes | [auditoria de escopos](evidence/gamapi-consolidation/test-scope-audit.json) | Não somar execuções históricas sobrepostas como testes distintos |

## 12. Conclusão técnica

As evidências demonstram uma integração funcional limitada a MethodCoverageChallenge:
uma conclusão reconhecida pelo Gamekins gerou origem persistida, JSON xAPI e envio
automático à GamAPI, com recompensa no Ralph e confirmação local. O reenvio preservou
o saldo e a recompensa; em experimento posterior, o mesmo evento real permitiu uma
concessão de insígnia pela regra externa, também sem duplicação no replay.

Pontos, ranking e insígnias foram disponibilizados nas páginas existentes do Jenkins
com escopos distintos e sem substituir as regras locais. A recuperação e as falhas
controladas demonstram preservação de identidade e possibilidade de retomar pendências
após falhas específicas, não tolerância irrestrita a desastres ou entrega exatamente
uma vez. A durabilidade continua condicionada ao snapshot, ao armazenamento, ao ciclo
de vida dos jobs e à idempotência remota.

A contribuição verificável é a integração e a avaliação documentada dessas fronteiras.
As afirmações acadêmicas mais amplas sobre benefícios educacionais, produtividade
ou superioridade da arquitetura exigem pesquisa e experimentos adicionais. Este
relatório oferece a base técnica e a rastreabilidade para essa redação sem ampliar
as garantias além do que foi implementado e observado.

## Apêndice A — Comandos e escopos das execuções principais

Os comandos abaixo documentam execuções anteriores; **não foram executados novamente
nesta consolidação**. Em PowerShell, os argumentos com propriedades são apresentados
entre aspas para preservar os valores.

```powershell
# Compilação registrada nas etapas de implementação e robustez
mvn -DskipTests compile

# Seleção de implementação de badges: 239 testes JVM
mvn '-Dtest=GamApiClientBadgesTest,GamApiBadgesReaderTest,GamApiBadgesUiTest,GamApiClientRankingTest,GamApiRankingReaderTest,GamApiClientPointsTest,GamApiPointsReaderTest,GamApiPointsUiTest,GamApiJobPropertyTest,GamApiEventPublisherTest,XApiStatementMapperTest,ActionUtilTest,AchievementTest,BadgeAchievementTest,ProgressAchievementTest,AchievementUtilTest' '-Djacoco.skip=true' test

# Seleção de robustez: 189 testes JVM
mvn '-Dtest=GamApi*Test,XApi*Test,PublisherUtilTest,EventHandlerTest,MethodCoverageChallengeTest,ActionUtilTest' '-Djacoco.skip=true' test

# Seleção frontend comum às validações finais: 13 testes JavaScript
node --test src/test/js/gamapi-points.test.cjs src/test/js/gamapi-ranking.test.cjs src/test/js/gamapi-badges.test.cjs
```

Os comandos das seleções de 69/3 e 93/7 permanecem no guia nas respectivas seções
históricas. A [auditoria nova](evidence/gamapi-consolidation/test-scope-audit.json)
preserva os totais e as classes identificadas nos dois logs principais; os logs
temporários completos continuam sujeitos ao ciclo de vida de target.

## Apêndice B — Rastreabilidade entre objetivos, código, testes e evidências

| Objetivo específico | Implementação | Teste realizado | Evidência | Resultado e limite |
| --- | --- | --- | --- | --- |
| OE1 — Mapear entidades e evento | XApiStatementMapper e GamApiCompletionSource | XApiStatementMapperTest; evento real do #13 | [origem](evidence/gamapi-e2e/origin-on-disk.json), [inventário de testes](evidence/gamapi-resilience/integration-cases.json) | Contrato produzido com IRIs configuradas; só MethodCoverageChallenge |
| OE2 — Configurar por job | GamApiJobProperty, descriptor e config.jelly | GamApiJobPropertyTest: defaults, binding, validação e XML antigo | [execução](evidence/gamapi-resilience/execution-summary.json), [projectId persistido](evidence/gamapi-ranking/live-audit.json) | Defaults desabilitados e persistência; associação IRI/UUID é administrativa |
| OE3 — Recuperar identidade/payload | Recorder, GameUserProperty e store | GamApiCompletionRecorderTest/XApiPendingEventStoreTest, incluindo falhas de snapshots | [recuperação](evidence/gamapi-resilience/outage-recovery.json), [matriz](gamapi-resilience-report.md) | Retoma estado confirmado; janela antes do primeiro snapshot permanece |
| OE4 — Publicar e repetir com segurança | Worker, publicador e cliente | GamApiEventPublisherTest; envio automático e replay reais | [HTTP real](evidence/gamapi-e2e/build-and-http-excerpts.log), [resposta perdida local](evidence/gamapi-resilience/lost-http-response.json), [commit SENT](evidence/gamapi-resilience/failed-sent-commit.json) | Identidade preservada; idempotência remota e exactly-once são conceitos distintos |
| OE5 — Ler pontos/ranking | Leitores, LeaderboardAction e scripts | Clientes/readers/UI; HTML e endpoints reais | [ranking](evidence/gamapi-ranking/live-audit.json), [UI real](evidence/gamapi-resilience/live-ui.json) | Global 4 e ranking 1/4, score local 8; sem inspeção visual registrada |
| OE6 — Reutilizar badges | GamApiBadgesReader, endpoint do perfil e JS; regras na GamAPI | Testes de badges e E2E de concessão/replay | [grant](evidence/gamapi-badges-e2e/award-observed.json), [UI](evidence/gamapi-badges-e2e/jenkins-after.json), [renderização](evidence/gamapi-badges-e2e/render-and-failure.json) | Uma concessão e metadata correta, sem lógica de achievement duplicada |
| OE7 — Avaliar robustez | Store, recorder, worker, publisher e leitores | Seleção de 189 JVM/13 JS e métricas dos cinco novos cenários | [resumo](evidence/gamapi-resilience/execution-summary.json), [4xx](evidence/gamapi-resilience/permanent-errors.json), [concorrência](evidence/gamapi-resilience/concurrent-reconciliation.json) | Cenários controlados aprovados; sem queda física ou múltiplos controladores |
| OE8 — Consolidar e preservar provas | Relatórios e evidências sanitizadas | Conferência documental de código/logs e escopos | [preservação histórica](evidence/gamapi-resilience/preservation.json), [auditoria atual](evidence/gamapi-consolidation/test-scope-audit.json) | Evidência observada distinguida de inferência, simulação e trabalho futuro |

</details>
