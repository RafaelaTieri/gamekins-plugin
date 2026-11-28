# Identidade e geração de TestChallenge

## Causa e escopo

O fork ainda implementava `TestChallenge.equals()` como igualdade entre quaisquer duas
instâncias do tipo. Em contrapartida, `hashCode()` dependia de commit, quantidade de
testes, objeto User, parâmetros, criação, conclusão e progresso. Objetos considerados
iguais podiam ter hashes diferentes; o hash também mudava durante o ciclo de vida.

`ChallengeFactory.generateChallenge()` consulta os rejeitados do `GameUserProperty`
do participante, na lista do `parameters.projectName`. Seu filtro
`rejectedChallenges.any { it.first == challenge }` reutilizava aquela igualdade global.
Assim, uma rejeição em outra branch do mesmo projeto bloqueava o novo candidato.
O mesmo problema atingia o filtro de armazenados.

Nos dados reais inspecionados **somente em leitura**, as duas rejeições de TestChallenge
do job `gamekins-demo` registram branches como hashes de commits, diferentes do nome
`gamapi-e2e`. Uma delas usa referência XStream para parâmetros compartilhados; essa
referência foi resolvida na inspeção. Os logs #23, #25 e #27 mostram a recusa de novos
candidatos em `gamapi-e2e`. Não se reinterpretaram os hashes como aliases de branches:
o modelo preserva os identificadores de contexto originalmente registrados.

Não foi encontrada uma regra documentada de rejeição global desse tipo em todas as
branches. O próprio texto do desafio e `isSolved()` definem um alvo por branch. A
correção preserva a rejeição no mesmo contexto e elimina seu alcance indevido para
outros contextos, além de corrigir o contrato entre igualdade e hash.

## Identificação preservada

Somente `TestChallenge.kt` muda em produção, nos métodos `equals()` e `hashCode()`.
Ambos usam a mesma chave lógica:

```text
(user.id, parameters.projectName, parameters.branch)
```

`projectName` é o escopo registrado pelo Gamekins: normalmente o nome completo do job;
em Multibranch pode representar o projeto pai, combinado com a branch. O participante
é o User capturado na criação, também utilizado pelo verificador de autoria.

Estado não faz parte dessa chave. Ele fica nas coleções de ativos, armazenados,
rejeitados e concluídos do usuário, separadas por projeto. Consequentemente:

- Mesma chave: rejeição e armazenamento continuam impedindo nova geração. Alterar
  commit, contagem JUnit, timestamp ou workspace não contorna essa decisão.
- Outra branch, projeto ou participante: os alvos são distintos.
- Um ativo equivalente continua impedindo duplicação. A fábrica mantém sua verificação
  adicional pelo texto do desafio, que contém a branch, dentro da lista daquele usuário
  e projeto. Não foi necessário mudar essa lógica.
- Concluídos não fazem parte do filtro de rejeição. Uma conclusão legítima pode permitir
  outra ocorrência, com novo baseline, que exigirá outro incremento posterior.

Não se acrescentam campos persistidos nem migração. As listas e motivos de rejeição,
timestamps e parâmetros existentes permanecem armazenados. Não se altera a identidade
de ocorrências xAPI: completionId/UUID/payload e deduplicação da integração continuam
sob as regras existentes, independentes desse hash lógico.

## Regra de conclusão, sem alteração

`TestChallenge.isSolved()` continua exigindo:

1. A mesma branch registrada na criação.
2. Quantidade JUnit atual estritamente maior que o baseline capturado ao gerar o desafio.
3. Ao menos um arquivo de teste alterado pelo participante no intervalo Git posterior
   ao commit capturado na geração.

A geração lê os XMLs JUnit do workspace. A conclusão prefere `TestResultAction` do run,
quando disponível, e utiliza XMLs como fallback. `GitUtil` associa autor por nome,
aliases Git ou e-mail do usuário e aplica o limite `searchCommitCount`. Seu percurso
também ignora commits cuja mensagem contém `merge`.

O critério existente combina **aumento agregado** de testes e **alteração de arquivo**
atribuída ao participante; não compara métodos JUnit por AST. Portanto, não comprova
isoladamente qual autor introduziu cada novo caso. Essa limitação foi documentada,
sem mudar a semântica de conclusão nesta correção. Relatórios desatualizados ou padrões
JUnit inconsistentes podem impedir um incremento válido de ser observado.

## Testes isolados

`TestChallengeContextTest` utiliza JenkinsRule temporário, repositórios JGit reais,
commits de autores distintos e XMLs JUnit de fixture. Não substitui GitUtil, JUnitUtil,
o verificador ou os filtros de geração. O peso do tipo é isolado no processo de teste
para retirar a aleatoriedade; o catálogo anterior é restaurado ao encerrar. O Run
simulado sem TestResultAction aciona o fallback XML real. A notificação de eventos é
substituída para isolar efeitos.

Os cenários cobrem igualdade/hash, diferenças de contexto, estabilidade durante
atualização/conclusão/rejeição, preservação do histórico após save/reload, bloqueio de
rejeições equivalentes mesmo com outro commit/contador, armazenamento, ativos,
conclusões sucessivas com baseline novo e remoção do ativo da branch correta. A
conclusão é testada com ausência de incremento, ausência de commit posterior, outro
autor, alteração somente em produção, participante correto e branch diferente.

Os XMLs representam resultados do provedor JUnit; não se executam Maven nem testes do
projeto de demonstração. Commits de teste existem exclusivamente nos repositórios
temporários. Nenhum commit é criado nos repositórios de trabalho do usuário.

Comandos, resultados e comparações de hashes ficam em
[evidence/test-challenge-context-tests.json](evidence/test-challenge-context-tests.json).

## Procedimento E2E posterior

1. Atualizar/reiniciar o Maven HPI com o mesmo `JENKINS_HOME`. A compilação não substitui
   classes já carregadas. Confirmar integração habilitada e IRI de TestChallenge válida,
   cadastrada e associada na GamAPI, sem trocar o catálogo nem fabricar statements.
2. Confirmar o contexto efetivo: participante correto, projeto e branch `gamapi-e2e`.
   Verificar capacidade disponível, peso positivo do tipo e alterações recentes
   atribuídas ao participante. Manter relatórios JUnit atuais e consistentes.
3. Executar um build normal elegível e aguardar a geração real. A seleção é ponderada:
   não se garante TestChallenge em uma única execução. Registrar o commit e a contagem
   de geração. Se houver rejeição **nesse mesmo contexto**, respeitá-la e escolher outro
   contexto real, como outra branch de trabalho, job ou participante; não editar o histórico.
4. Somente depois da geração, acrescentar um teste JUnit útil, com nova asserção sobre
   comportamento do projeto. Commitar com nome/e-mail reconhecidos para o participante
   e executar o build normal. Um teste já incluído no build de geração pertence ao
   baseline e não satisfaz o desafio sozinho. Cobertura JaCoCo de 100% não impede esse
   incremento JUnit.
5. Confirmar conclusão, origem persistida, statement v2 na fila, envio automático,
   `SENT`, armazenamento no Ralph e recompensa conforme a regra remota. Registrar o
   saldo antes e depois; não assumir que a recompensa remota é igual a `getScore()` local.
6. Reexecutar sem novo teste e confirmar ausência de nova recompensa da mesma ocorrência.
   Uma nova ocorrência eventualmente gerada terá outro baseline e precisará de outro
   incremento posterior. Não confundir sua geração com nova conclusão.

O saldo informado de 21 pontos não foi consultado nem alterado nesta tarefa. Nenhuma
etapa E2E acima é executada aqui. Não se apagam, reativam ou reenviam desafios históricos,
nem se alteram dados reais do Jenkins, GamAPI, Ralph, demo ou outbox.

## Resultados executados (27/11/2026)

```powershell
mvn '-Dtest=TestChallengeContextTest,TestChallengeTest,ChallengeFactoryTest,GamApiAdditionalTypesTest' '-Djacoco.skip=true' test
mvn '-Dtest=*,!GamApiCompletionRecorderTest' '-Djacoco.skip=true' test
```

Ambas as execuções recompilaram o plugin e terminaram com `BUILD SUCCESS`:

- Focal: 4 suítes, 60 aprovados e 1 caso legado ignorado. Nesse checkpoint havia 14
  cenários novos de contexto; a versão final acrescenta a caracterização de nova
  ocorrência após conclusão e amplia a verificação de remoção por branch.
- Ampla final: 70 suítes, 940 aprovados, nenhum erro/falha. Os XMLs contêm 947 registros
  de casos, incluindo 7 ignorados legados; o console resume 941/1 ignorado. A quantidade
  aprovada coincide em ambos. Todos os 15 cenários novos passaram na versão final.
- `GamApiCompletionRecorderTest` foi compilado, mas excluído da execução por conter
  build agendado e URL de serviço real. A captura e recuperação isoladas existentes
  foram executadas, incluindo `GamApiAdditionalTypesTest`.
- A comparação final confirmou somente `TestChallenge.kt` modificado em produção,
  `isSolved()` idêntico ao original e os arquivos reais observados de configuração,
  usuários e outbox idênticos aos do início. GameJobProperty, fábrica, componentes
  GamAPI e fixture golden Method Coverage v1 permanecem preservados.
