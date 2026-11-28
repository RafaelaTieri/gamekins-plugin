# Avaliação de robustez, recuperação e confiabilidade — Etapa 6 do TCC

> Endereços localhost/127.0.0.1 neste documento são exemplos locais ou referências
> históricas do ambiente de validação, não serviços públicos. Use os endpoints da sua
> instalação. Os resultados e identificadores históricos permanecem preservados.


## Objetivo e escopo

A avaliação examina a integração existente sob falhas de transporte, HTTP,
persistência, configuração e concorrência. O objetivo é verificar preservação da
identidade, recuperação de pendências e independência da pontuação local, sem
acrescentar funcionalidades. Foram inspecionados cliente, publicador, reconciliação,
captura, modelo de origem, outbox, configuração, testes e relatórios anteriores.

Não houve alteração no código de produção, no demo, no cálculo de pontos ou nas
conquistas. Foram ampliados somente `GamApiEventPublisherTest.kt` e
`GamApiCompletionRecorderTest.kt`; os demais testes existentes foram reutilizados.
Não se criou outra classe de teste ou abstração de produção para repetir cenários.

## Ambiente e metodologia

Execução entre 23 e 24/11/2026, horário de São Paulo. Ambiente: Windows 11 amd64,
Oracle Java 17.0.12, Maven 3.9.16, Kotlin 1.9.10, Node v24.13.0. Jenkins de
desenvolvimento 2.426.1, GamAPI 0.0.1/NestJS 11.2.1, PostgreSQL e Ralph disponíveis.
As versões do PostgreSQL/Ralph não foram medidas nesta execução. A aplicação utiliza
Jenkins `localhost:8081/jenkins`, GamAPI `localhost:3000` e Ralph `localhost:8100`.
[Versões registradas](evidence/gamapi-resilience/environment.json).

Foram separadas três categorias:

1. **Automatizada e isolada:** JenkinsRule com diretório temporário, arquivos reais,
   AtomicFileWriter com falhas injetadas, servidor HTTP em loopback/porta aleatória,
   mocks de transporte e relógio controlado. A captura usa um MethodCoverageChallenge
   real com dados de cobertura simulados, como no teste existente. Não depende da
   GamAPI de desenvolvimento nem grava no JENKINS_HOME real.
2. **Componentes reais:** consultas HTTP GET e SQL em transação READ ONLY para
   confirmar estado e preservação dos serviços existentes. Não se enviou POST de
   statements nesta etapa. A idempotência real já demonstrada no E2E foi analisada
   como evidência histórica, explicitamente distinta de nova injeção de falha real.
3. **Não executada:** desligamento da GamAPI real, reinício/kill do Jenkins real,
   alteração de sua fila, falta de energia/disco físico, múltiplos controladores,
   migração/renomeação de jobs ou perda de resposta forçada na GamAPI real.

Nenhum comando `clean`, reset de banco, exclusão de volume ou limpeza de target foi
executado. As evidências anteriores já estavam preservadas em docs/evidence; não
foram sobrescritas pelos novos testes. Auxiliares de auditoria ficaram em target,
e somente métricas/resultados sanitizados foram copiados para a pasta permanente.
Não se copiaram XMLs completos, corpos xAPI com ator, credenciais ou propriedades
de ambiente dos relatórios Surefire.

## Comandos e resultado global

```text
mvn -DskipTests compile
mvn -Dtest=GamApi*Test,XApi*Test,PublisherUtilTest,EventHandlerTest,MethodCoverageChallengeTest,ActionUtilTest -Djacoco.skip=true test
node --test src/test/js/gamapi-points.test.cjs src/test/js/gamapi-ranking.test.cjs src/test/js/gamapi-badges.test.cjs
```

**Compilação aprovada; 189 testes JVM e 13 JavaScript passaram**, sem falhas, erros
ou skips. A suíte JVM foi selecionada para esta avaliação; sua contagem não é
comparável à seleção anterior de 239 testes, que incluía outras classes de achievements.
O JaCoCo foi desativado pela incompatibilidade de instrumentação de dependências
HtmlUnit já identificada. Isso não suprimiu a execução dos testes.

Foram acrescentados **cinco cenários**, mantendo os existentes: recuperação composta
503/reload/desabilitação/reabilitação, reconciliação durante HTTP em andamento,
perda real de resposta num servidor controlado, limites/formatos de Retry-After e
URL inválida carregada fora do formulário. O cenário existente de 4xx passou a
incluir 403 e 100 ciclos extras antes do prazo para verificar ausência de tentativas
e logs adicionais. Não houve regressão de produção ou alteração de política.

As métricas do outbox/publicador são gravadas pelos testes **após suas asserções**.
Os nomes dos cenários do inventário foram extraídos do fonte e conferidos contra
as contagens por suíte reportadas pelo Maven. Esse inventário não é um trace JUnit
independente por caso: o adaptador utilizado também produz relatórios de suíte com
zero no encerramento. O total final de execução vem do resumo Maven.

- [Resumo e comandos](evidence/gamapi-resilience/execution-summary.json).
- [Resumo Maven](evidence/gamapi-resilience/maven-summary.log).
- [Suítes e cenários de integração](evidence/gamapi-resilience/integration-cases.json).

## Matriz experimental

Todas as linhas abaixo de A–H foram exercitadas na suíte isolada aprovada. A coluna
de situação não transforma mocks ou JenkinsRule no Jenkins de desenvolvimento.

| Cenário | Condição inicial e falha | Resultado esperado | Resultado observado | Situação |
| --- | --- | --- | --- | --- |
| A — API indisponível | Uma origem/pendência; HTTP 503 local | Não perder conclusão, pontos ou JSON; conservar PENDING | Captura sem HTTP; primeiro envio falha; snapshot conserva origem/UUID/JSON e score 2 | Aprovado, isolado |
| A — Jenkins operacional | Endpoint local falhando | Execução Jenkins não depende do HTTP | Build Freestyle vazio SUCCESS, sem nova chamada à API; verificação de conclusão via PublisherUtil também passou | Aprovado; limites abaixo |
| B — recuperação | PENDING com retry persistido, depois HTTP 204 | Só reenviar no prazo; persistir SENT | Antes do prazo: zero nova tentativa; no prazo: mesmo JSON; ciclo seguinte não envia | Aprovado, relógio controlado |
| C1 — resposta perdida | Servidor registra UUID e fecha sem resposta | Manter PENDING e reenviar identidade original | Dois POSTs idênticos, um ID distinto no registro do servidor; depois SENT | Aprovado, servidor controlado; não é motor GamAPI |
| C1 — transporte simulado | Mock registra chamada e lança IOException | Mesma identidade na tentativa seguinte | Teste existente de resposta perdida passou | Aprovado, mock |
| C2 — 2xx sem commit SENT | HTTP 204; AtomicFileWriter.commit lança IOException | Evento em disco permanece recuperável | PENDING após falha; segunda aceitação idêntica persiste SENT | Aprovado, HTTP local/disco injetado |
| D1 — origem sem fila | Snapshot de usuário salvo; escrita da fila falha | Reconciliar a origem do disco | User.reload + reconciliação recuperam mesma conclusão/ID/JSON/pontos, inclusive via worker | Aprovado, JenkinsRule |
| D2 — PENDING/retry/SENT | Recriar stores e carregar usuário | Preservar estados e prazos | PENDING e deadline sobrevivem; SENT não volta a pendente e não é reenviado | Aprovado, reconstrução de objetos |
| D3 — identidade sem JSON | E-mail ausente, depois corrigido | Reservar ID e mapear sem recontar pontos | Mesma identidade após reload; primeiro JSON válido fica imutável | Aprovado, JenkinsRule |
| D4 — falha antes do snapshot | save do usuário falha antes de gravar, seguido de reload | Mostrar o limite de durabilidade | A transição apenas em memória desaparece; último snapshot mantém desafio ativo e não contém conclusão/origem/pontos novos | Limitação reproduzida, não perda de produção |
| E — desabilitação | Conclusão nova desabilitada ou pendência anterior | Fluxo local original; nada de HTTP; preservar pendência | Fluxo original e score passam; fila anterior intacta; reabilitação recupera envio | Aprovado |
| F — 400/401/403 | Erro HTTP local | Espera mínima de uma hora e dados preservados | PENDING, deadline +3.600.000 ms, sem novo HTTP/log em 100 ciclos extras | Aprovado; também 409/422 |
| F — 429/500/503 | Retry-After em segundos/data, ausente, curto, inválido ou overflow | Respeitar mínimos e pausa conforme política | Prazos/evento/pausa persistidos; recuperação e ausência de envio antecipado verificadas | Aprovado |
| F — timeout/conexão | HttpTimeoutException injetada e conexão local recusada | PENDING, retry +5 min | Payload preservado e diagnóstico sem corpo privado | Aprovado; timeout não aguardado em tempo real |
| G — concorrência | Dois ciclos, registros simultâneos e reconciliação durante HTTP | Não enviar em paralelo/corromper/reverter SENT | Segundo ciclo não entra; registro/reconciliação não aguardam rede; um source e um SENT | Aprovado |
| G — deduplicação/conflito | Mesmo completionId, JSON conflitante, IDs por job | Repetição idêntica retorna registro; conflito é rejeitado | Testes existentes de stores concorrentes, isolamento e conflito passaram | Aprovado |
| G — lote | 12 eventos elegíveis, ou falha permanente seguida de outro evento | Máximo 10 por ciclo; não bloquear evento saudável | 10 + 2; falha 422 mantém só o primeiro pendente e permite SENT no segundo | Aprovado |
| H — consultas/UI | API falha, JSON inválido, e-mail ausente, integração desabilitada | Estados próprios, dados locais intactos, permissões | Distinções zero/indisponível, vazio/falha, escopo, cache, HTML, leitura autorizada e JS seguro passaram | Aprovado, testes isolados |
| Configuração/armazenamento | URL inválida fora do formulário; snapshots corrompidos | Nenhum HTTP inválido; não substituir arquivo por fila vazia | Guarda retém pendência; store rejeita corrupção e preserva conteúdo; formulário rejeita valores inválidos | Aprovado |

### Alcance da verificação de builds e reinicialização

O build durante a falha foi **um Freestyle vazio no JenkinsRule**, não um novo build
do demo com cobertura real. A conclusão MethodCoverage foi exercitada pelo método
original checkSolved/PublisherUtil com cobertura Jacoco simulada e persistência
real em diretório temporário. Isso verifica separação do HTTP e preservação da
transição local, sem alegar um novo E2E Java completo durante uma queda real.

User.reload, desserialização do config.xml e novos XApiPendingEventStore reconstroem
as instâncias e verificam os dados em disco. O método execute do worker real é
invocado com relógio/controladores de teste; não se esperam 60 segundos para o timer.
Isso verifica a lógica que o agendamento usa, **não** um reinício físico do controlador
ou uma medição de sua inicialização. Não houve reboot/kill do Jenkins real.

## Métricas observadas e valores configurados

| Experimento | Métrica | Valor e natureza |
| --- | --- | --- |
| 503 → recuperação | Eventos/origens | 1 / 1, contados no teste isolado |
| 503 → recuperação | Tentativas, falhas, sucessos | 2, 1 HTTP 503, 1 HTTP 204, observados no servidor local |
| 503 → recuperação | PENDING restaurados / SENT finais | 1 / 1, após reload/store novo |
| 503 → recuperação | Score isolado antes/depois | 2 / 2, sem duplicação |
| 503 → recuperação | Build vazio | SUCCESS; duração registrada 569 ms nesta execução, não benchmark |
| 503 → recuperação | Distância lógica falha → recuperação | 300.000 ms com relógio injetado; não cinco minutos de relógio real |
| Perda de resposta HTTP | POSTs / IDs processados distintos | 2 / 1, servidor controlado que registra IDs; não recompensas GamAPI |
| Falha de commit SENT | Aceitações HTTP | 2; primeira sem confirmação em disco, segunda com SENT |
| Reconciliação concorrente | Envios / origens / SENT | 1 / 1 / 1 |
| 4xx | Ciclos/tentativas por código | 101 / 1, incluindo falha inicial e 100 ciclos no mesmo instante lógico |
| 4xx | Logs extras antes do prazo | 0, comparação do conteúdo do listener |
| Retry-After | Casos-limite novos | 7, além dos cenários existentes em segundos e data HTTP |
| Lote | Envios em dois ciclos | 10 + 2, teste existente |
| Recorrência do worker | Intervalo | 60.000 ms configurados; não latência garantida |
| Retry transitório / 4xx comum | Mínimos | 300.000 / 3.600.000 ms configurados e conferidos em disco |
| Serviços reais nesta avaliação | POSTs de statements / novas concessões | 0 / 0; consultas somente de leitura |
| Serviços reais antes/depois | Pontos / insígnias | 4 / 1, inalterados |
| Jenkins real antes/depois | Pontos / achievements locais | 8 / 12, inalterados |

Artefatos gerados pelos testes:
[recuperação](evidence/gamapi-resilience/outage-recovery.json),
[resposta perdida](evidence/gamapi-resilience/lost-http-response.json),
[commit SENT](evidence/gamapi-resilience/failed-sent-commit.json),
[concorrência](evidence/gamapi-resilience/concurrent-reconciliation.json),
[4xx e logs](evidence/gamapi-resilience/permanent-errors.json) e
[Retry-After](evidence/gamapi-resilience/retry-after.json).

Não foram medidas médias, percentis, capacidade de carga, tempo de retomada de um
serviço real ou tempo de reboot. O ciclo é sequencial, com até dez POSTs por job e
timeout de dez segundos por envio, de modo que filas/jobs lentos podem atrasar o
ciclo. A recorrência de um minuto não é promessa de latência máxima de recuperação.

Como referência **histórica**, no primeiro E2E o timestamp da conclusão foi
23:47:00.399Z, o log do início do envio foi 23:47:46.892Z e o HTTP 201 foi
23:47:47.892Z: intervalos de **46.493 ms (46,493 s)** e **47.493 ms (47,493 s)**,
respectivamente. São
uma amostra observada em 19/11/2026, incluindo pós-processamento/agendamento/rede;
não o tempo puro de serialização nem nova medição desta avaliação. A origem não
possui um timestamp separado de criação da pendência para medir esse intervalo.
[Logs históricos preservados](evidence/gamapi-e2e/build-and-http-excerpts.log).

## Componentes reais e idempotência

O snapshot real antes/depois confirma que a insígnia e sua regra CHALLENGE_COMPLETED
continuam ativas, com mesmos IDs e campos, sem qualquer cadastro/alteração nesta
avaliação. Pontos 4, posição 1 e uma concessão no Ralph permaneceram iguais.
O Jenkins manteve o mesmo completionId, JSON, origem, score, achievements e fila SENT.
As verificações novas não introduziram replays para gerar resultados favoráveis.

- [Jenkins antes](evidence/gamapi-resilience/live-jenkins-before.json) e
  [depois](evidence/gamapi-resilience/live-jenkins-after.json).
- [Serviços reais antes](evidence/gamapi-resilience/live-remote-before.json) e
  [depois](evidence/gamapi-resilience/live-remote-after.json), com regra e concessão.
- [Preservação](evidence/gamapi-resilience/preservation.json): conferência de hashes
  dos 19 arquivos do E2E de insígnias, fila, origem e GameJobProperty.kt.
- [Consultas reais da interface](evidence/gamapi-resilience/live-ui.json): HTML e
  endpoints de pontos/ranking/badges retornaram 200 e AVAILABLE, sem injetar queda
  nos serviços reais. Não houve inspeção visual em navegador.

A idempotência da **GamAPI real** é corroborada pelo experimento anterior:
[POST com mesmo UUID](evidence/gamapi-badges-e2e/replay-post.json),
[antes](evidence/gamapi-badges-e2e/replay-before.json) e
[depois](evidence/gamapi-badges-e2e/replay-after.json). Dois registros de pontos
permaneceram com os mesmos IDs (um vinculado ao evento escolhido), o acumulado ficou
4 e a concessão earned-badge permaneceu única. Esses são reenvios reais previamente
executados, **não** falhas de resposta ou disco injetadas na GamAPI real agora.

Os testes C1/C2 comprovam a lógica local de nova tentativa com corpo/UUID idênticos.
O registro de IDs no servidor controlado não é uma segunda implementação da GamAPI
nem prova independente de suas regras de recompensa. A combinação da lógica local
com a idempotência real previamente observada sustenta a análise, sem afirmar que
o experimento remoto completo de perda de resposta foi realizado.

## Garantias, limitações e riscos

1. **Após snapshot confirmado do usuário:** conclusão, score e origem compartilham
   esse snapshot. A fila é outro arquivo, sem transação entre ambos. A origem
   persistida permite recuperar a janela antes de enfileirar; essa recuperação foi
   reproduzida em testes. As outras mutações originais do plugin não viraram uma
   transação global por causa dessa integração.
2. **Antes do primeiro snapshot:** a transição pode existir só em memória. A perda
   foi reproduzida por falha no save e reload; o estado antigo restaura o desafio
   ativo. Não há garantia de preservar a identidade ainda não gravada após uma
   interrupção nesse ponto. Não se trata de perda ocorrida no ambiente real.
3. **Pós-processamento remoto:** perder a resposta ou o commit SENT pode levar a
   novo envio. O UUID/JSON estável permite idempotência, mas **não há exactly-once
   delivery**. A conclusão do envio depende da recuperação de armazenamento, API,
   configuração e continuidade do worker. Erros permanentes podem ficar pendentes
   indefinidamente; não há limite de tentativas ou dead-letter queue.
4. **Retry e logs:** falhas HTTP/transporte respeitam os mínimos medidos. A falha
   de gravar SENT pode repetir no próximo ciclo, sem espera de cinco minutos; se
   o armazenamento continuar falhando, HTTP e diagnóstico podem se repetir a cada
   ciclo. Também falhas de fila/URL inválida anteriores à política de retry geram
   diagnóstico por ciclo. O teste de ausência de logs repetidos refere-se a eventos
   HTTP 4xx já adiados, não a qualquer erro possível. Não foi alterada essa política.
5. **Um controlador:** locks compartilham estado no mesmo JVM, não entre processos.
   Não há suporte a dois controladores escrevendo no mesmo diretório. As 64 faixas
   de locks podem serializar stores ou fazer um ciclo concorrente de outro job
   esperar/pular por colisão; não misturam dados. Não foi feito ensaio distribuído.
6. **Nome de job:** vínculos de origem usam fullName. Renomear, mover, excluir ou
   reutilizar nomes exige migração administrativa; não foi exercitado destrutivamente
   no job real. Trata-se de risco arquitetural identificado, não perda observada.
7. **Erros administrativos:** IRIs/cadastros/URL/permissões incorretos podem exigir
   correção administrativa; o original mapeado não deve ser reescrito silenciosamente.
   Falta de e-mail antes do mapeamento pode ser corrigida no perfil, preservando o ID.
   Arquivo corrompido é rejeitado e conservado; não há reparo automático de disco.
8. **Cobertura funcional:** captura somente MethodCoverageChallenge. Outros tipos
   seguem o comportamento local e não geram origem GamAPI. Não se importam conclusões
   históricas automaticamente. Os testes confirmam essa restrição.
9. **I/O e consultas:** remover HTTP do build não remove o custo síncrono dos
   snapshots locais. O outbox regrava o histórico completo e retém SENT; não há
   avaliação de retenção/desempenho em grande escala. Consultas da UI têm timeout,
   cache e estados próprios, mas dependem do serviço para obter novos dados.
10. **API/LRS:** unicidade de recompensa depende da idempotência da GamAPI/Ralph.
    Escrita aceita pode não ficar imediatamente visível nas consultas, como observado
    no E2E de insígnias. Não foram ensaiadas concorrência remota, partição prolongada,
    perda física de disco, alterações de relógio do controlador ou falta de energia.

As falhas de transporte/disco foram injetadas e produziram os resultados esperados.
**Não foi identificado defeito novo de produção que exigisse correção nesta etapa.**
O limite antes do primeiro snapshot e os reenvios após confirmação incerta foram
confirmados, não eliminados. A avaliação não deve ser interpretada como certificação
de tolerância a desastres ou validação de todas as possíveis falhas.

## Conclusão técnica e próximos ensaios

A **Etapa 6 pode ser considerada concluída no escopo experimental controlado**:
os cenários A–H possuem cobertura executada, os dados reais foram preservados e os
limites são explicitados. A persistência da origem reduz a janela entre conclusão
durável e fila; o retry preserva a identidade; o controle local impede envios
simultâneos por job; e o uso da idempotência remota evita atribuir uma garantia de
entrega única ao transporte.

Ensaios futuros, caso o TCC pretenda sustentar conclusões mais amplas, incluem kill
de um **controlador descartável** com restauração completa, proxy isolado diante de
uma GamAPI/Ralph também descartáveis para perda de confirmação real e avaliação de
carga/retensão. Não são resultados desta etapa nem motivo para alterar os dados
existentes. Não houve intervenção manual, reinício real, remoção da insígnia/regra,
nova dependência ou commit automático.
