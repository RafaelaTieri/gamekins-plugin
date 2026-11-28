# Teste real de concessão de insígnia — Gamekins + GamAPI

> Endereços localhost/127.0.0.1 neste documento são exemplos locais ou referências
> históricas do ambiente de validação, não serviços públicos. Use os endpoints da sua
> instalação. Os resultados e identificadores históricos permanecem preservados.


## Objetivo e procedimento preparado antes das escritas

Comprovar concessão real pela GamAPI, persistência no Ralph e leitura pelo perfil
Achievements do Jenkins, preservando pontos, conquistas locais, origem e fila xAPI.
Branch: `feat/gamapi-integration`. Serviços locais: Jenkins 2.426.1 em
`http://localhost:8081/jenkins/`, GamAPI em `http://localhost:3000`, Ralph em
`http://localhost:8100`. Os serviços já estavam disponíveis; não se planeja reset,
reinicialização de banco, exclusão de volumes ou mudança de código de produção.

A inspeção confirmou que CreateStatementUseCase reutiliza a recompensa existente
em reenvios e, mesmo assim, chama ProcessEarnedBadgesUseCase. A alternativa prevista
no pedido é usada: **reprocessar o evento real já registrado**, sem novo desafio,
build, UUID ou mudança no demo. O disparo automático original já foi comprovado
no [primeiro E2E](gamapi-e2e-report.md); este experimento estende sua evidência até
a insígnia, sem afirmar que houve uma nova conclusão automática nesta execução.

### Estado inicial, obtido somente por leitura

- Aplicação/projeto/desafio ativos e associados no PostgreSQL.
- Projeto `gamekins-demo`: ID `afdc60e3-c4ef-4c43-a471-e638d20eb5cc`.
- Application IRI `https://gamapi.dev/applications/gamekins`.
- Project IRI `https://gamapi.dev/projects/gamekins-demo`.
- Method Coverage IRI `https://gamapi.dev/challenges/method-coverage`, recompensa 2 pontos.
- Participante do perfil `gamekins-tester`, e-mail explícito correspondente ao ator
  do statement (endereço omitido de todas as evidências).
- GamAPI: **4 pontos**, posição **1**, único participante retornado no ranking do
  projeto (limite 100). Dois registros de recompensa de pontos para esse ator;
  um deles vinculado ao statement escolhido. **Zero concessões de insígnia** no Ralph
  e no GET da GamAPI. Catálogo do projeto sem badges/regras para reutilizar.
- Jenkins: **8 pontos locais, 12 achievements originais**, uma origem persistente,
  evento em **SENT**, zero builds em execução/fila.

As consultas SQL foram executadas dentro de transação `READ ONLY`. As consultas
ao Ralph filtram exclusivamente o ator do experimento; o ranking foi sanitizado
para posição, pontos e indicação booleana de correspondência ao participante.
Nenhum dado pessoal de outros participantes é usado para produzir a concessão.

### Escritas previstas, contratos e efeitos

1. `POST /badges`: cadastrar `Gamekins Integration Test`, descrição
   `Insígnia de validação da integração entre Gamekins e GamAPI.`, IRI
   `https://gamapi.dev/projects/gamekins-demo/badges/integration-test`, projectId
   acima e ruleOperator `ALL`. O endpoint grava o catálogo no PostgreSQL; sem
   regras, nenhuma concessão é possível. Não se atribui imagem inexistente.
2. `POST /badges/:badgeId/rules`: cadastrar `CHALLENGE_COMPLETED` com challengeId
   `86aa1141-9593-429e-b7c9-f13b9aab4810`. Não há limiar de pontos ou número de eventos:
   exige que o histórico do ator nesse projeto/aplicação contenha a IRI desse desafio.
3. `POST /statements`: enviar **o JSON original da fila**, byte a byte, preservando
   o UUID. A GamAPI deve reutilizar a recompensa de pontos existente e conceder
   uma insígnia via seu fluxo normal, sem escrita direta no Ralph ou concessão SQL.
4. Reenviar o mesmo JSON uma segunda vez para testar idempotência da concessão e
   dos pontos; confirmar contagens por consulta direta ao Ralph, não somente pelo
   GET de badges, que deduplica resultados.

O catálogo e a regra são por projeto, **não restritos a um ator**. A criação não
varre históricos nem altera recompensas de outros participantes. O POST escolhido
avalia somente o ator do statement. A regra ficará ativa e poderá conceder a mesma
insígnia de teste a participantes futuros desse projeto que satisfaçam a condição;
isso é um efeito conhecido do cadastro, não uma regra de produção ocultada.
Não há endpoint administrativo de ativação/desativação no controller inspecionado;
não se fará mudança SQL para removê-la silenciosamente após a validação.

As definições/regras ficam no PostgreSQL (Badge/BadgeRule). Concessões são statements
`https://gamapi.dev/verbs/earned-badge` no Ralph, com UUID determinístico por
projectId/mbox/badgeIri, ator original e grouping copiado da conclusão. A GamAPI
consulta concessões anteriores e usa escrita idempotente. GET `/badges/earned`
consulta pelo mesmo mbox, preserva escopo e devolve metadados do statement, sem imagem.

## Conclusão real reutilizada

O build #11 gerou o MethodCoverageChallenge de `App.add(int, int)`; o build #13
concluiu-o com `shouldAddTwoNumbers()`, verificando `add(2,3)==5` e `add(2,-3)==-1`.
Código/testes continuam presentes no demo e não serão modificados nesta etapa.
O primeiro E2E preserva cobertura, logs e HTTP 201 do envio automático original.

| Identidade | Valor |
| --- | --- |
| completionId | `f7541978-8743-4adb-8ae9-9cfe95200915` |
| Statement original | `78c32cf5-f8e9-394d-97aa-4f9bed3ae1c0` |
| Recompensa de pontos existente | `e5d21363-130d-542a-8520-cd6722ac5438` |
| SHA-256 do JSON reenviado | `099f642fe4fca47498523694cde25c1031594d91b38de574d4e722e0f498724a` |
| Estado da fila | SENT, sem edição manual |

## Evidências iniciais

- [Estado Jenkins](evidence/gamapi-badges-e2e/jenkins-before.json).
- [Catálogo e vínculos antes](evidence/gamapi-badges-e2e/catalog-before.json).
- [Pontos, ranking, recompensas e concessões antes](evidence/gamapi-badges-e2e/remote-before.json).

Os resultados das operações e validações serão registrados abaixo somente após
serem observados. Este trecho registra o plano e seus efeitos antes das escritas.

## Resultado executado

O experimento foi realizado em **23/11/2026, horário de São Paulo** (timestamps
das evidências em UTC, dia 24). A concessão ocorreu pelo processamento normal da
GamAPI após um reenvio controlado do evento real do build #13. Não houve novo build,
modificação do demo, conclusão artificial ou concessão direta no Ralph/PostgreSQL.

| Operação/resultado | Observado |
| --- | --- |
| Cadastro `POST /badges` | HTTP 201 |
| ID do cadastro da insígnia | `62a7297a-1940-4a75-96cd-82684c36537d` |
| Cadastro `POST /badges/:id/rules` | HTTP 201 |
| ID da regra CHALLENGE_COMPLETED | `e935d9d9-a902-43cb-aea1-c85314fddfd9` |
| Primeiro POST do evento original nesta etapa | HTTP 201, retornou a recompensa de pontos já existente |
| UUID da concessão earned-badge | `cd3c000e-9e1c-5013-a774-ddbbc23e3978` |
| Timestamp da concessão no Ralph | `2026-11-24T02:29:31.622255+00:00` |
| Nome | Gamekins Integration Test |
| Descrição | Insígnia de validação da integração entre Gamekins e GamAPI. |
| Referência à conclusão | `78c32cf5-f8e9-394d-97aa-4f9bed3ae1c0` |
| GET GamAPI earned após visibilidade | HTTP 200, total 1 |
| Reenvio posterior de idempotência | HTTP 201, mesmo JSON e UUID |
| Concessões no Ralph antes → após concessão → após idempotência | **0 → 1 → 1** |
| Pontos acumulados antes → após concessão → após idempotência | **4 → 4 → 4** |
| Registros earned-points do ator | **2 → 2 → 2**, mesmos UUIDs |
| Recompensas de pontos da conclusão escolhida | **1 → 1 → 1**, mesmo UUID |
| Ranking do projeto | Posição 1, 4 pontos, mesmo participante |
| Conclusões no Ralph no escopo do ator/projeto | 2, sem criar uma conclusão nova |
| Score local / achievements originais | **8 / 12**, inalterados |
| Origem e fila | Mesma origem/JSON; fila SENT com SHA-256 inalterado |

A regra foi satisfeita pelo histórico real de Method Coverage no projeto/aplicação.
O catálogo não tinha outras insígnias/regras ativas a serem concedidas incidentalmente.
O POST de statements retorna o statement de pontos, **não** o earned-badge; por isso
o status HTTP e o corpo dessa resposta não foram tratados como prova da concessão.
A prova foi a leitura posterior no Ralph e no endpoint de badges.

### Visibilidade posterior ao POST

A primeira leitura, feita imediatamente após HTTP 201, retornou zero insígnias.
O verificador parou numa asserção e **não reenviou** o evento para tentar corrigir
isso. Uma nova consulta somente de leitura, às `02:29:44.661Z`, já encontrou uma
concessão (timestamp `02:29:31.622255+00:00`). As leituras subsequentes confirmaram-na.
Isso mostra que o aceite da escrita não garante visibilidade imediata nas consultas
do LRS. Nenhuma mudança no publicador ou mecanismo de retry foi feita para esse
comportamento. As evidências preservam tanto a leitura inicial vazia quanto a
confirmação posterior; a primeira asserção não é apresentada como falha de concessão.

### Ralph, identidade, escopo e idempotência

As consultas diretas ao Ralph utilizaram `agent` do participante e verb earned-badge,
percorrendo todas as páginas e conferindo o ator novamente no retorno. Foi encontrado
**um único statement**, com badgeIri esperado, referência à conclusão original e
grouping correspondendo à aplicação e ao projeto configurados. Não dependemos da
deduplicação de GET /badges/earned para afirmar unicidade.

Antes do segundo POST, a concessão já estava visível. O reenvio utilizou exatamente
o JSON da fila (SHA-256 acima), sem reserialização nem UUID novo. Após ele, a lista
completa de concessões permaneceu idêntica, incluindo UUID e timestamp; os dois
UUIDs de recompensas de pontos também permaneceram iguais e o acumulado ficou 4.
Insígnia e pontos são recompensas distintas: não houve acréscimo de pontos pela
concessão e não houve alteração artificial do score local.

### Consulta e interface Jenkins

`GET /badges/earned` retornou a insígnia com nome/descrição acima, earnedAt, ID da
concessão, triggerStatementId e IRIs corretas. O e-mail da resposta foi removido
das evidências. A página `/user/gamekins-tester/achievements/` respondeu HTTP 200,
preservou as quatro seções originais de achievements e incluiu GamAPI badges.

O endpoint do perfil `gamApiBadges?projectName=gamekins-demo` respondeu HTTP 200,
**AVAILABLE**, com **uma** insígnia. Nome/descrição e lista completa foram comparados
com o retorno real da GamAPI após filtro de projeto/aplicação. Não há itens fora
do escopo nem mailbox nesse retorno. O cache de 30 segundos foi respeitado; nenhum
registro ou configuração foi alterado para invalidá-lo.

O JavaScript efetivamente servido pelo Jenkins foi comparado ao arquivo local e
executado em Node VM com DOM simulado, usando **os metadados da concessão real**.
Ele produziu um item com nome/descrição corretos, data e símbolo neutro, sem imagem
externa nem interpretação de HTML. No mesmo teste, uma falha de rede simulada
produziu UNAVAILABLE e lista vazia, sem quebrar o carregamento da seção. Os 13 testes
JavaScript de pontos/ranking/badges foram repetidos e passaram.

**Não houve inspeção visual em navegador nem desligamento da GamAPI real.** A
indisponibilidade foi simulada no teste do frontend; o HTML e os dados foram
verificados contra os serviços reais. Para a conferência visual restante, abrir
[Achievements](http://localhost:8081/jenkins/user/gamekins-tester/achievements/),
selecionar gamekins-demo e verificar Gamekins Integration Test na seção GamAPI badges.
Se uma aba antiga ainda exibir o vazio anterior, aguardar o TTL e recarregar/selecionar
novamente o projeto. Nenhuma intervenção manual foi necessária para a concessão.

## Operações que alteraram dados e preservação

- Dois POSTs administrativos criaram **uma definição e uma regra** no PostgreSQL.
- Dois POSTs de statements reutilizaram a conclusão real e sua recompensa de pontos;
  somente o primeiro criou a concessão earned-badge, pela GamAPI, no Ralph.
- Todas as demais operações foram consultas, verificações e escrita de documentação
  ou evidências sanitizadas no repositório do plugin.

Sem mudanças no código de Gamekins/GamAPI/demo, novas dependências, commits,
alteração do mecanismo de publicação, edição de origens/fila ou recálculo de conquistas.
GameJobProperty.kt manteve SHA-256
`335ed1717701ac83973e6d52787e198cb9847c88ead565e71a731f41680e313f`.
As evidências anteriores permanecem preservadas. Não houve necessidade de recompilar
ou repetir testes JVM para este experimento sem alteração de código; a última suíte
da implementação permanece a de 239 testes JVM aprovada, sem ser apresentada como
uma nova execução nesta etapa.

O cadastro e sua regra **continuam ativos no projeto**, com os efeitos futuros
descritos no plano. Não foram apagados após o teste. O caminho de uma nova conclusão
com envio automático não foi repetido nesta etapa; seu vínculo é a conclusão real
documentada no primeiro E2E, o mesmo JSON/UUID e a referência gravada na concessão.

## Índice das evidências sanitizadas

Além dos três snapshots iniciais:

- [Cadastro HTTP da insígnia](evidence/gamapi-badges-e2e/badge-created.json) e
  [regra](evidence/gamapi-badges-e2e/rule-created.json).
- [Catálogo após configuração](evidence/gamapi-badges-e2e/catalog-configured.json) e
  [estado sem concessão após cadastrar a regra](evidence/gamapi-badges-e2e/remote-configured-before-award.json).
- [POST de concessão](evidence/gamapi-badges-e2e/award-post.json),
  [leitura imediata](evidence/gamapi-badges-e2e/award-after.json),
  [concessão observada no Ralph/GamAPI](evidence/gamapi-badges-e2e/award-observed.json) e
  [visibilidade posterior](evidence/gamapi-badges-e2e/read-visibility.json).
- [Antes da idempotência](evidence/gamapi-badges-e2e/replay-before.json),
  [POST](evidence/gamapi-badges-e2e/replay-post.json) e
  [depois](evidence/gamapi-badges-e2e/replay-after.json).
- [Perfil Jenkins e preservação](evidence/gamapi-badges-e2e/jenkins-after.json) e
  [renderização com dados reais/falha simulada](evidence/gamapi-badges-e2e/render-and-failure.json).
- [Estado remoto final](evidence/gamapi-badges-e2e/remote-final.json) e
  [catálogo final](evidence/gamapi-badges-e2e/catalog-final.json).

Os auxiliares temporários usados para consultar/cadastrar/testar ficaram em target;
não são parte do plugin nem pontos de entrada automáticos. Não copiaram e-mails,
credenciais, configs completos ou o JSON original com ator para a documentação.
