# Demonstração ao vivo: Gamekins + GamAPI

> Endereços localhost/127.0.0.1 neste documento são exemplos locais ou referências
> históricas do ambiente de validação, não serviços públicos. Use os endpoints da sua
> instalação. Os resultados e identificadores históricos permanecem preservados.


> Nota de publicação: caminhos do exemplo foram anonimizados com %DEMO_REPO%,
> que representa o diretório do projeto auxiliar. O bloco deixou de ser transcrição
> byte a byte do comando histórico; UUIDs, datas e evidências originais não foram alterados.
> Este roteiro é histórico e não está sendo preparado ou executado nesta revisão.


Preparação verificada em 25/11/2026. Nenhum build foi executado nesta preparação e nenhum teste de conclusão foi adicionado. Foi reutilizado um desafio real pendente, conforme permitido, sem criar outro método nem alterar o plugin.

## Estado preparado

| Item | Valor confirmado |
| --- | --- |
| Jenkins / job | `http://localhost:8081/jenkins/job/gamekins-demo/` |
| Participante | `gamekins-tester`, participante ativo e com e-mail configurado |
| Desafio escolhido | `MethodCoverageChallenge`: cobrir o construtor implícito `App()` de `br.edu.tcc.App` |
| Build que gerou o desafio | **#7**, confirmado no log original |
| Branch registrada | `814ecdd7cb022c2ff94fc0a6300693bf4351b472` (HEAD atual do demo) |
| Identificação no modelo | `created=1795131636497`, `solved=0` |
| Cobertura anterior | Construtor: 1 linha não coberta, 0 cobertas no relatório JaCoCo do workspace |
| Último build / próximo número | #13 SUCCESS / #14, se ninguém executar outro antes |
| Limite / desafios ativos | 3 / 3, todos pendentes |
| Pontos GamAPI antes | **4** |
| Pontos originais Gamekins antes | **8** |
| Insígnias GamAPI antes | 1; não se promete outra insígnia por repetir a regra |

Há também um desafio antigo para o mesmo construtor, gerado no build #4, e um `TestChallenge`. **Um único teste pode concluir os dois desafios de cobertura.** No job Freestyle, a verificação original de cobertura não isola esses dois desafios pela branch registrada. Cada conclusão suportada terá sua própria identidade. Não assumir aumento de apenas 2 pontos: se ambos forem reconhecidos, os dois desafios de cobertura representam 4 pontos adicionais na GamAPI. Confirmar os valores efetivos após a apresentação; outros desafios e conquistas podem afetar a pontuação local.

## Exibir o desafio mantendo a autenticação desativada

A configuração atual foi mantida: `SecurityRealm$None` e checkout local liberado. `GitSCM.ALLOW_LOCAL_CHECKOUT = true` apenas permite o checkout Git local; não autentica o participante.

**Não é necessário habilitar autenticação para processar a conclusão e publicar o evento.** `GamePublisher.perform` percorre `User.getAll()` e chama `PublisherUtil.checkUser` para os participantes cadastrados, independentemente do usuário da sessão. A página **Challenges**, porém, usa `User.current()` e, nessa sessão anônima, mostra a mensagem de não participação. O cadastro de `gamekins-tester` não cria uma sessão autenticada. Essa é uma limitação de exibição da página original, não um bloqueio do fluxo de integração.

Para mostrar o desafio real durante a reunião, abrir [Gerenciar Jenkins → Console de Scripts](http://localhost:8081/jenkins/script), colar a consulta abaixo e executar. Ela **somente lê os dados**, sem chamar verificações de conclusão, salvar usuários, gerar desafios ou disparar builds:

```groovy
import jenkins.model.Jenkins
import groovy.json.JsonOutput
def j = Jenkins.get()
def job = j.getItemByFullName('gamekins-demo')
def user = hudson.model.User.getById('gamekins-tester', false)
def type = j.pluginManager.getPlugin('gamekins').classLoader.loadClass('org.gamekins.GameUserProperty')
def property = user.getProperty(type)
println JsonOutput.prettyPrint(JsonOutput.toJson([
 job: job.fullName, participant: user.id, localPoints: property.getScore(job.fullName),
 lastBuild: job.lastBuild.number, building: job.lastBuild.building,
 currentChallenges: property.getCurrentChallenges(job.fullName).collect {
  [type: it.class.simpleName, description: it.toEscapedString(), created: it.getCreated(), solved: it.getSolved(), points: it.getScore()]
 }
]))
```

Localizar `created=1795131636497`, descrição `App()` da branch `814ecdd…`, e `solved=0` na lista `currentChallenges`. Essa consulta foi executada e validada na configuração atual. É a alternativa de exibição no Jenkins para esta demonstração; não se afirma que a página Challenges está mostrando o participante. O console e o leaderboard responderam HTTP 200. Não é necessário alterar a segurança global, criar credenciais nem simular identidade de sessão.

## Configuração e código usados pelo próximo build

Integração habilitada no job, com:

- URL base: `http://localhost:3000`.
- Aplicação: `https://gamapi.dev/applications/gamekins`.
- Projeto: `https://gamapi.dev/projects/gamekins-demo`.
- Desafio: `https://gamapi.dev/challenges/method-coverage`.
- Project ID: `afdc60e3-c4ef-4c43-a471-e638d20eb5cc`.

O SCM continua Git, branch `*/main`. O HEAD não contém todas as alterações locais usadas no experimento. Para incluir a alteração de teste **sem commit**, foi salvo temporariamente em **Configurar → Build → Executar comando em lote do Windows**:

```bat
@echo off
copy /Y "%DEMO_REPO%\src\main\java\br\edu\tcc\App.java" "%WORKSPACE%\src\main\java\br\edu\tcc\App.java" >nul
if errorlevel 1 exit /b 1
copy /Y "%DEMO_REPO%\src\test\java\br\edu\tcc\AppTest.java" "%WORKSPACE%\src\test\java\br\edu\tcc\AppTest.java" >nul
if errorlevel 1 exit /b 1
call mvn clean verify
```

Depois do checkout, isso copia somente esses dois arquivos **do demo para o workspace**, sem escrever no diretório original. A configuração foi conferida no disco, mas ainda não executada. Depende de o agente continuar na mesma máquina e ter acesso aos caminhos. Não há triggers automáticos configurados. O limite de desafios e a configuração GamAPI foram preservados.

Após a reunião, restaurar esse campo inteiro para o comando original `mvn clean verify` e salvar. A restauração volta a usar somente o código versionado pelo checkout; não remove as alterações locais do demo.

## Durante a apresentação — somente então concluir

1. Confirmar os serviços e executar a consulta somente de leitura acima para mostrar os desafios do participante. Abrir o [leaderboard](http://localhost:8081/jenkins/job/gamekins-demo/leaderboard/). Registrar novamente os pontos, pois os valores acima são uma fotografia da preparação.
2. Explicar que `main` e `add` já são testados, mas chamar métodos estáticos não executa o construtor. Mostrar na saída da consulta o desafio pendente para `App()`.
3. **Somente durante a reunião**, adicionar dentro da classe em `%DEMO_REPO%\src\test\java\br\edu\tcc\AppTest.java`, preservando os testes anteriores:

   ```java
   @Test
   void shouldInstantiateApp() {
       org.junit.jupiter.api.Assertions.assertNotNull(new App());
   }
   ```

   O import de `Test` já existe; a referência completa de `assertNotNull` dispensa outro import. Esse exemplo está apenas neste documento e **não foi aplicado** ao projeto.

4. Salvar o arquivo e clicar uma vez em **Construir agora / Build Now** no job. Usar o número efetivamente atribuído; espera-se #14 apenas se não houver builds intermediários. Não é necessário criar commit para este procedimento.
5. Abrir o console e observar o Maven/JaCoCo e as mensagens de conclusão do Gamekins. Conferir a atualização da pontuação local e repetir a consulta de leitura: o desafio deve sair de `currentChallenges`. Correlacionar com os registros de conclusão e logs. Não considerar o sucesso do Maven como prova de envio HTTP.
6. Aguardar o ciclo de reconciliação/publicação em segundo plano (período de 60 segundos). Conferir o log **Gamekins GamAPI source reconciliation**, os registros de origem no usuário e `work/jobs/gamekins-demo/gamapi/pending-events.json`. Comparar com a fotografia anterior e registrar os **novos** `completionId`, UUIDs de statement e status `SENT`, sem editar o arquivo. O evento antigo já enviado não comprova esta nova conclusão.
7. Correlacionar os UUIDs com os logs da GamAPI e a resposta HTTP real, se disponível nos logs. `SENT` significa que o cliente recebeu 2xx e conseguiu persistir a confirmação; o arquivo não garante o código HTTP exato. Consultar os pontos e demonstrar a recompensa na GamAPI. A consulta usada na preparação foi `GET /statements/points/accumulated?mbox=<mailto do participante codificado na URL>`; usar o e-mail já configurado, sem projetá-lo desnecessariamente. Não fazer POST manual.
8. Atualizar o leaderboard para mostrar pontos/ranking externos. As consultas podem manter cache por 30 segundos. Em **Achievements** do participante, selecionar `gamekins-demo` para ver insígnias GamAPI; a insígnia já existente pode continuar sendo a única.
9. Registrar build, UUID(s), status, evidência de aceitação e pontos finais. Se houver falha de rede, preservar o estado e investigar os logs; o retry transitório existente aguarda 5 minutos. Não limpar fila, reiniciar bancos nem fabricar sucesso.

## Evidências da preparação e limites

Arquivos em [evidence/gamapi-live-demo](evidence/gamapi-live-demo/): `before.json`, `after.json`, `pending-proof.json`, `coverage-and-source.json`, `challenge-creation.log` e `prepared-build-command.json`. A verificação sem autenticação está em `no-auth-verification.json`.

Foram comparados os hashes de `App.java`, `AppTest.java`, `GameJobProperty.kt` e da fila xAPI; todos permaneceram iguais. Pontos, origens e último build também permaneceram iguais. Não houve envio manual, execução de testes, build, modificação de regras, commit ou alteração de código de produção. Os repositórios plugin e demo já tinham alterações locais; elas foram preservadas. O repositório GamAPI estava sem alterações na inspeção.

O cenário de cobertura está preparado e persistido, com consulta dos desafios validada no Console de Scripts sem autenticação. A página Challenges continua dependente de sessão autenticada, mas não será usada para selecionar o participante nesta demonstração. As etapas de conclusão, envio e recompensa desta nova demonstração serão executadas na reunião; não são resultados desta preparação.
