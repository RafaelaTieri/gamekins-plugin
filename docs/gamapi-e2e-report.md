# Primeiro teste end-to-end real: Gamekins + GamAPI

> Endereços localhost/127.0.0.1 neste documento são exemplos locais ou referências
> históricas do ambiente de validação, não serviços públicos. Use os endpoints da sua
> instalação. Os resultados e identificadores históricos permanecem preservados.


## Resultado

O fluxo automático foi verificado do desafio à recompensa, usando os serviços reais.
O build **#11** gerou um novo MethodCoverageChallenge para `App.add(int, int)`.
O build **#13** concluiu o desafio, persistiu a origem e criou a pendência.
A rotina periódica enviou o statement, recebeu **HTTP 201** e persistiu **SENT**.
A pontuação acumulada na GamAPI passou de **2 para 4 pontos**.
Um único reenvio controlado do JSON original retornou **201** e manteve **4 pontos**.

| Evidência | Valor observado |
| --- | --- |
| Branch do plugin | `feat/gamapi-integration` |
| Job / participante | `gamekins-demo` / `gamekins-tester` |
| Build de geração | [#11](http://localhost:8081/jenkins/job/gamekins-demo/11/) — SUCCESS |
| Build de conclusão | [#13](http://localhost:8081/jenkins/job/gamekins-demo/13/) — SUCCESS |
| Testes no build de conclusão | 2 executados, zero falhas/erros |
| completionId | `f7541978-8743-4adb-8ae9-9cfe95200915` |
| UUID do statement | `78c32cf5-f8e9-394d-97aa-4f9bed3ae1c0` |
| UUID da recompensa | `e5d21363-130d-542a-8520-cd6722ac5438` |
| Recompensa desse statement | 2 pontos; um registro antes e depois do reenvio |
| Fila observada | PENDING após o build; SENT após o ciclo automático |
| Instante da conclusão | `2026-11-19T23:47:00.399Z` |
| Resposta automática no log HTTP | `2026-11-19T23:47:47.892Z` — HTTP 201 |
| SHA-256 do JSON original | `099f642fe4fca47498523694cde25c1031594d91b38de574d4e722e0f498724a` |

## Ambiente e configuração

O Jenkins 2.426.1 estava disponível em `http://localhost:8081/jenkins/`.
Foi reiniciado usando o mesmo diretório `work`, pois o processo antigo ainda mantinha
GameUserProperty sem os métodos novos, embora encontrasse classes novas em target/classes.
Após o reinício, foram confirmados o método de consulta das origens e o registro de
GamApiSourceReconciliation como trabalho periódico. Não foi necessário instalar um HPI:
este Jenkins de desenvolvimento usa as classes compiladas do repositório.

GamAPI (`http://localhost:3000`) e Ralph (`http://localhost:8100`) já estavam executando.
Os containers Ralph, Mongo, Elasticsearch, ClickHouse e Swift estavam disponíveis;
as dependências com healthcheck estavam saudáveis. O PostgreSQL respondeu à consulta
somente de leitura. As consultas autenticadas ao LRS e a consulta de pontos pela GamAPI
confirmaram o funcionamento entre os serviços. Nenhum banco ou volume foi recriado.

A propriedade GamAPI estava ausente no job. Ela foi adicionada pela API administrativa
do Jenkins com estes valores, mantidos após o teste:

| Campo | Valor |
| --- | --- |
| Integração | Habilitada |
| URL base | `http://localhost:3000` |
| Application IRI | `https://gamapi.dev/applications/gamekins` |
| Project IRI | `https://gamapi.dev/projects/gamekins-demo` |
| Method Coverage Challenge IRI | `https://gamapi.dev/challenges/method-coverage` |

Aplicação, projeto e desafio estavam ativos e associados no PostgreSQL da GamAPI.
O desafio estava cadastrado com recompensa de 2 pontos. O participante estava
cadastrado no Jenkins com e-mail; esse mesmo mbox foi usado nas consultas de pontos.
O endereço não é reproduzido neste relatório.

## Preparação e execução

O demo já tinha `main(String[])` coberto e uma conclusão antiga desse método.
Foram preservados esse código e seu teste. Acrescentou-se apenas o método estático
`add(int left, int right)`, que retorna a soma. Antes do teste novo, o JaCoCo confirmou
para `add` quatro instruções e uma linha não cobertas, com zero instruções cobertas.

Para respeitar a restrição de não criar commits, o build recebeu temporariamente
dois comandos de cópia dos arquivos App.java e AppTest.java do diretório do demo,
executados depois do checkout Git e antes de `mvn clean verify`. Isso fez o Jenkins
compilar o estado de trabalho real sem alterar seu histórico Git. O HEAD do demo
permaneceu `814ecdd7cb022c2ff94fc0a6300693bf4351b472`.

O build #6 falhou porque o processo reiniciado não permitia checkout de repositório
local. Foi habilitada a opção de ambiente `GitSCM.ALLOW_LOCAL_CHECKOUT` para o
repositório local confiável já configurado. O Gamekins criou e depois concluiu um
BuildChallenge pelo fluxo original; esse tipo não gerou evento GamAPI.

Os builds #7–#11 executaram ciclos normais de geração. Como o sorteio havia preenchido
as três vagas com outros alvos, o limite normal de desafios simultâneos foi elevado
temporariamente de 3 para 8. Não foram alterados pesos de tipos, escolhas aleatórias,
desafios por reflexão, condições de conclusão ou conteúdo de relatórios de cobertura.
O build #11 gerou naturalmente o MethodCoverageChallenge de `add(int, int)`.
Sua presença foi observada inicialmente na consulta feita depois do build #12.
A atribuição foi corrigida ao baixar o log completo do #11: a indicação `building=false`
usada na primeira consulta chegou antes do término do pós-processamento do publisher.
Para auditar a geração, foi usada a linha explícita `Added challenge ... method add(int, int)`
do console completo, e não apenas a primeira consulta do estado do build.
Até esse ponto, a GamAPI continuava com 2 pontos e não havia origem ou fila xAPI.

Somente então foi acrescentado `shouldAddTwoNumbers()` ao AppTest, verificando
`add(2, 3) == 5` e `add(2, -3) == -1`. O limite de desafios foi restaurado para 3.
O build #13 executou os dois testes, passou e alterou a cobertura de `add` para
quatro instruções e uma linha cobertas, com zero instruções/linhas não cobertas.

O log do Gamekins registrou a conclusão do desafio de método. Outros desafios de
linha e classe também foram concluídos pelo comportamento normal; os pontos locais
passaram de 3, antes desse build, para 8. Nenhum cálculo foi alterado. Somente a nova
conclusão de MethodCoverageChallenge produziu origem e evento GamAPI.

## Persistência, envio e recompensa

Foi verificada uma origem no `config.xml` do usuário Jenkins, com completionId,
vínculos de usuário/job e JSON. O JSON da origem no disco foi comparado exatamente
ao JSON de `<job.rootDir>/gamapi/pending-events.json`, com resultado idêntico.
As IRIs do payload coincidiram com as configuradas e cadastradas na GamAPI.

O arquivo real da fila é:

`work/jobs/gamekins-demo/gamapi/pending-events.json`

Logo após o build #13, a fila indicava PENDING e a consulta real ainda retornava 2 pontos.
Sem chamada manual ao publicador, o ciclo periódico registrou no log do cliente HTTP:

```text
REQUEST: http://localhost:3000/statements POST
RESPONSE: (POST http://localhost:3000/statements) 201 HTTP_1_1
```

Depois, a fila indicava SENT. A GamAPI confirmou o original por seu UUID e a consulta
de pontuação retornou 4. A consulta ao Ralph confirmou uma recompensa de 2 pontos
com StatementRef para o UUID original. Não se usou apenas o resultado do build como
critério de aprovação do teste.

## Idempotência

Foi feito **um** POST adicional para `/statements`, lendo exatamente statementJson
da fila, com os mesmos bytes de texto e UUID. Não se modificaram origem, fila, status
ou identificadores para provocar o reenvio.

O POST adicional retornou 201. A pontuação era 4 antes e continuou 4 depois.
O número de recompensas vinculadas ao original permaneceu um, com o mesmo UUID
`e5d21363-130d-542a-8520-cd6722ac5438`. Os bytes do arquivo da fila permaneceram iguais.

A primeira versão da auditoria assumiu formas de resposta incorretas: o GET por ID
retorna um envelope `statements`, e o POST retorna o statement de recompensa, não o
original. As verificações auxiliares foram ajustadas ao comportamento observado e
ao código real da GamAPI. Isso não exigiu novo POST nem alteração de código de produção.
O HTTP e as contagens de pontos/recompensas observados permaneceram os mesmos.

## Ajustes, restauração e limitações

- O primeiro comando de reinício tentou usar 8080 com `-Djetty.port=8081`. A versão
  instalada do plugin Maven exige `-Dport=8081`; a inicialização foi corrigida sem
  interromper o serviço que já ocupava 8080.
- Foi necessário reativar o checkout Git local após reiniciar. Para iniciar novamente
  este ambiente, usar a porta 8081 e habilitar a opção de checkout local confiável;
  essa opção de ambiente não é persistida pela configuração do job.
- A geração opcional de MutationChallenge apresentou uma falha preexistente no Windows:
  o ProcessBuilder do plugin tenta executar `mvn` diretamente. O diagnóstico foi
  registrado, mas esse código original não foi alterado nem necessário para a
  conclusão de MethodCoverageChallenge. Nenhuma correção de integração foi necessária.
- O comando original do job, `mvn clean verify`, foi restaurado, assim como o limite 3.
  As cópias temporárias foram retiradas do build. A integração continua habilitada.
  O logging temporário de requisições HTTP foi desativado após guardar a evidência do 201.
- As duas alterações do demo permanecem sem commit. Um checkout futuro não inclui
  essas alterações enquanto não forem versionadas ou reaplicadas pelo procedimento
  controlado de cópia. Os testes não foram apagados.
- Nenhum arquivo Kotlin de produção foi alterado nesta etapa. GameJobProperty.kt e
  suas alterações locais foram preservados; não houve commits automáticos.
- Nenhuma etapa ficou dependente de intervenção manual na interface. Para revisar
  a configuração, abrir Job → Configurar → Gamekins - GamAPI.
- Este teste demonstra uma entrega real e a idempotência de um reenvio. Não demonstra
  entrega exatamente uma vez nem elimina as limitações de disco, recuperação e
  ciclo de vida de jobs documentadas em gamapi-outbox.md.

As evidências relevantes foram preservadas fora de target antes de iniciar a Etapa 5:

- [Entrega e idempotência](evidence/gamapi-e2e/delivery-and-idempotency.json): UUIDs,
  pontuação 2→4, reenvio 4→4, contagem de recompensas e hash do JSON.
- [Origem no disco](evidence/gamapi-e2e/origin-on-disk.json): comparação exata com a fila,
  IRIs e confirmação de persistência.
- [Logs selecionados](evidence/gamapi-e2e/build-and-http-excerpts.log): geração no #11,
  conclusão no #13 e HTTP 201 automático.
- [Cobertura antes/depois](evidence/gamapi-e2e/coverage.json): contadores do método add.
- [Cadastros associados](evidence/gamapi-e2e/gamapi-registration.json): aplicação,
  projeto e desafio ativos, IDs e recompensa configurada.
- [Restauração do job](evidence/gamapi-e2e/restored-job-settings.json).

Esses arquivos contêm somente resultados e trechos necessários: não incluem e-mail,
credenciais, configurações completas de usuários/jobs ou corpos xAPI com dados do ator.
Não foram copiados scripts administrativos, backups de configuração ou logs completos.
Os originais em `target/e2e/` continuam temporários e podem ser removidos por Maven;
os registros persistidos do Jenkins/Ralph são independentes desse diretório.
