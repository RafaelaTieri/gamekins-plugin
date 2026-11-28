# Conclusão de Branch Coverage

## Diagnóstico

O problema envolve dois predicados em `BranchCoverageChallenge.kt`:

1. O construtor e `updateLine()` armazenavam `lineContent` com entidades HTML.
   `JacocoUtil.replaceSpecialEntities()` **codifica** os caracteres; não os decodifica.
   Já `Element.text()` devolve o texto decodificado. `isSolved()` comparava os dois
   formatos diretamente: `number &gt; 0` não é igual a `number > 0`.
2. Depois de a verificação de conclusão falhar, `isSolvable()` procurava somente
   `span.pc`, sem exigir o ID da linha mapeada. A transição para `span.fc` podia
   então invalidar um alvo legitimamente coberto.

O fluxo existente de `PublisherUtil.checkUser()` já chama `checkSolved()` antes de
`checkSolvable()`. Com integração habilitada, `GamApiCompletionRecorder` chama o
predicado nativo dentro de `checkSolved()`. Sem reconhecimento da conclusão, não há
origem xAPI; a passagem seguinte rejeita o desafio com o motivo `Not solvable`.
Não foi necessário mudar a ordem nem esses componentes.

A inspeção **somente de leitura** dos logs #21/#22 confirmou a geração e a rejeição
relatadas. O registro persistido do desafio rejeitado contém
`if (number &gt; 0) {`, com indentação/quebra de linha, baseline 1/2 e
`solvedCoveredBranches = 0`. O campo herdado `solved` pode estar preenchido em um
registro rejeitado: `CoverageChallenge.setRejectedTime()` também escreve esse campo;
isso não comprova uma conclusão nem uma recompensa.

O relatório atual do workspace contém `L6`, `fc bfc` e
`All 2 branches covered.`. Ele é posterior ao build #22; não foi encontrado HTML
JaCoCo arquivado no diretório desse build. Não se apresenta o relatório atual como artefato histórico de
#22. A causa é sustentada pelo código, pelo estado persistido e pela reprodução
automatizada da transição com a mesma condição `number > 0`.

## Correção

Somente `BranchCoverageChallenge.kt` muda em produção. Os campos persistidos continuam
os mesmos; não há migração ou varredura de desafios antigos.

- Comparações normalizam as duas representações HTML e ignoram apenas espaços nas
  extremidades. O ID deve ser o da linha indicada pelo GumTree.
- A conclusão exige a mesma branch, mapeamento existente, conteúdo preservado,
  contadores JaCoCo válidos, o mesmo total de branches e pelo menos um branch coberto
  a mais que no baseline. Não depende apenas da cor de cobertura de instruções.
- Os títulos `N of M branches missed.`, `All M branches missed.` e
  `All M branches covered.` são interpretados explicitamente. Ausência de título
  deixa de ser presumida como cobertura total. A ordem das classes CSS não importa.
- `isSolvable()` aceita o alvo mapeado em `pc`, `fc` ou `nc`, com identidade e total
  preservados. Cobertura total não significa impossibilidade; cobertura regredida
  também pode melhorar posteriormente.
- Um deslocamento da condição pode ser acompanhado pelo GumTree. Conteúdo diferente,
  condição removida, total de branches alterado ou relatório sem o alvo não produzem
  conclusão. Uma linha igual em outra posição não substitui o alvo mapeado.
- Reavaliação de uma conclusão preserva seu timestamp. O fluxo existente remove o
  desafio ativo e impede uma segunda origem/outbox para a mesma instância.

As fixtures antigas foram ajustadas para fornecer mapeamentos positivos quando simulam
uma conclusão válida. O teste de solvabilidade que instanciava acidentalmente
`LineCoverageChallenge` passou a instanciar `BranchCoverageChallenge`. Expectativas de
conclusão sem qualquer contador de branches foram substituídas por rejeição dessa
evidência insuficiente. A regra nativa de incremento continua sendo **pelo menos um**:
0/2 → 1/2 já resolve o desafio; não se exige cobertura total.

## Regressão e escopo

`BranchCoverageRegressionTest` usa arquivos HTML/CSV temporários, JavaParser e GumTree
reais. Cobre aumento, estagnação, ausência de cobertura, desaparecimento, deslocamento,
alteração e exclusão da condição, outra branch, contadores ausentes/alterados,
representação HTML de registros antigos, `fc` com branches ainda parciais e timestamp.
Seu teste com JenkinsRule temporário exercita `PublisherUtil`, persistência do usuário,
statement v2, outbox, reload e reconciliação repetida sem duplicação. Não agenda builds
nem envia statements reais.

Os comandos e resultados finais ficam em
[evidence/branch-coverage-tests.json](evidence/branch-coverage-tests.json).
`GamApiCompletionRecorderTest` não é executado: contém build agendado e uma URL de
serviço real. As alternativas isoladas cobrem captura, persistência e recuperação.

Não se alteram PIT, projeto de demonstração, configurações ou usuários reais, GamAPI,
Ralph, contratos v1/v2, IRIs, UUIDs, snapshots, outbox, reconciliador, publicador ou
recompensas locais/remotas. Não há commit nem recuperação retroativa do desafio rejeitado.

## Limites e validação E2E posterior

GumTree continua sendo o mapeador existente, com correspondências heurísticas. A regra
é conservadora: alteração textual da condição, mesmo uma refatoração semanticamente
equivalente, não comprova continuidade do alvo. Mantêm-se as premissas existentes de
relatórios JaCoCo atualizados no workspace correto e de relatórios HTML no formato
suportado. Não se acrescentou comprovação de commit/data de geração do relatório.

Para validar depois de atualizar/reiniciar o Maven HPI com o mesmo `JENKINS_HOME`:

1. Em cenário autorizado, gerar um **novo** desafio para uma condição com 1/2 branches
   na branch correta. Registrar a linha, baseline, pontuação remota e estado da fila.
2. Acrescentar o teste que percorre o caminho faltante, sem alterar a condição, e executar
   o build autorizado. Confirmar `fc bfc`, `All 2 branches covered.` e mensagem de
   conclusão, sem rejeição por impossibilidade.
3. Confirmar a origem persistida e o mesmo JSON/UUID na fila do job, envio automático,
   status `SENT`, armazenamento no Ralph e incremento esperado na GamAPI.
4. Reexecutar o build e confirmar ausência de nova conclusão/recompensa. Usar o fluxo
   existente; não fabricar statements, editar a fila nem reativar o registro rejeitado.

Nenhuma dessas etapas reais é executada nesta tarefa. A compilação não substitui
automaticamente as classes já carregadas na JVM do Jenkins.


## Resultados executados (27/11/2026)

As duas execuções finais Maven recompilaram o plugin e terminaram com `BUILD SUCCESS`:

```powershell
mvn '-Dtest=BranchCoverageRegressionTest,BranchCoverageChallengeTest,GamApiAdditionalTypesTest' '-Djacoco.skip=true' test
mvn '-Dtest=*,!GamApiCompletionRecorderTest' '-Djacoco.skip=true' test
```

- Focal: 3 suítes, 67 aprovados, nenhum ignorado/erro/falha.
- Ampla: 69 suítes, 925 aprovados, nenhum erro/falha. Os XMLs contêm 932 registros de
  casos, incluindo 7 ignorados legados; o console Maven resume 926/1 ignorado. As
  contagens de ignorados diferem entre o console e os XMLs do Kotest, mas o total
  aprovado coincide: 925. Os 15 cenários novos passaram nas duas execuções.
- O diagnóstico inicial revelou fixtures antigas incompatíveis com a exigência de
  mapeamento e contadores válidos e um erro no receptor da reflexão do teste novo.
  Foram corrigidos e as execuções finais acima passaram.
- Comparação final: somente o arquivo de produção declarado mudou; os arquivos reais
  observados de configuração, usuário e outbox estão idênticos ao início. PIT,
  GameJobProperty, componentes GamAPI e fixture golden Method Coverage v1 preservados.
