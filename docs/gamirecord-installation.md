# Instalação e utilização da integração Gamekins + GamiRecord

Este fork usa o **Gamekins como aplicação educacional existente**. Jenkins executa
o plugin e os builds; Gamekins gera/verifica desafios; GamiRecord recebe conclusões xAPI,
aplica seu catálogo/regras e oferece consultas; Ralph LRS persiste atividades e recompensas.
O repositório gamekins-demo é apenas um projeto Java auxiliar para os testes de integração.

Este é um guia operacional para **uma instalação nova e isolada**, sem migração
XStream, aliases de nomes antigos ou importação da fila histórica. Os sete E2Es e
33 pontos anteriores pertencem à antiga GamAPI; não validam este novo contrato.
Consulte as [notas da refatoração](gamirecord-integration.md) para o contrato atual,
isolamento dos testes e a distinção entre a validação automatizada, o E2E manual
informado em 28/11/2026 e as evidências ainda pendentes dessa execução.

## Pré-requisitos conferidos

- JDK 17 e Maven: o POM usa Java 17 e packaging hpi. O ambiente validado utilizou
  Java 17.0.12 e Maven 3.9.16; não se estabelece outro mínimo Maven sem verificação.
- Jenkins **2.426.1 ou superior**, baseline declarado no POM. As dependências de
  plugins estão no POM; não instale versões arbitrárias para contornar conflitos.
- Projeto Java com Git, relatórios JaCoCo HTML/CSV e resultados JUnit. Kotlin tem
  suporte parcial no Gamekins original; os sete E2Es históricos usaram Java.
- GamiRecord e suas dependências provisionadas conforme a revisão do backend utilizada:
  Node/NestJS, PostgreSQL/Prisma e Ralph. Este repositório não instala esses serviços.
  No backend, DATABASE_URL e LRS_URL/LRS_USERNAME/LRS_PASSWORD pertencem à configuração
  do servidor, não aos campos do job nem ao Git deste plugin.
- Para Mutation: Maven acessível no agente, POM com seção build/plugins, configuração
  PIT válida e engine JUnit compatível. O padrão do plugin contém PIT 1.9.10 e bridge
  JUnit5 1.1.0. Não basta ter somente junit-jupiter-api: o diagnóstico do ambiente
  validado identificou a necessidade de junit-jupiter-engine no classpath de testes.
  Não se exige PIT para consultar recompensas ou usar os demais tipos.

O projeto deve realmente oferecer desafios elegíveis. Cobertura de 100%, rejeições
anteriores, autoria Git e cooldowns podem impedir candidatos; não se deve alterar
esses critérios para forçar uma conclusão.

## Compilar, instalar ou executar

Na raiz de um checkout deste fork, confira:

```text
java -version
mvn -version
mvn -DskipTests compile
mvn -DskipTests package
```

O pacote é **target/gamekins.hpi**. -DskipTests evita execução de testes, mas não substitui validação. Compile em um
checkout/cópia nova, com saída de build vazia: não reutilize target ou work da prova
histórica, pois classes compiladas antigas podem permanecer no pacote. Não use clean
na árvore histórica para contornar isso. A [regressão atual](gamirecord-integration.md#testes-e-compilação)
usa servidores controlados; o worker automático do teste de recorder foi cancelado.

Para instalação, use o upload de plugin nas configurações **Manage Jenkins →
Manage Plugins/Plugins → Advanced**, como nas instruções originais do README.
Ao atualizar uma instalação existente, programe o reinício necessário; não substitua
o pacote desta branch por uma release upstream esperando encontrar a integração.

Para desenvolvimento, o comando existente é:

```text
mvn hpi:run
```

Use a URL e o contexto informados no console. A porta padrão do HPI é 8080;
o parâmetro port foi conferido no descriptor do HPI 3.50. Exemplo opcional de porta:

```text
mvn hpi:run -Dport=8081
```

Use um checkout e JENKINS_HOME destinados a desenvolvimento; não inicie outra instância
sobre os dados de uma instância em execução. Os diretórios target e work não devem
ser publicados. Este guia não manda apagar esses diretórios.

## Preparar o catálogo da GamiRecord

Os exemplos seguintes são **contratos HTTP para uma instalação própria**, não comandos
executados nesta revisão. Substitua valores e não recadastre entidades de um ambiente
existente. IRIs identificam atividades; não precisam apontar para páginas navegáveis.
Use o mesmo catálogo para POST /statements e consultas.

| Ordem | Endpoint administrativo | Corpo JSON de exemplo |
| --- | --- | --- |
| 1 | POST /applications | {"name":"Gamekins","iri":"https://github.com/RafaelaTieri/GamiRecord/xapi/applications/gamekins"} |
| 2 | POST /projects | {"name":"Projeto de testes","iri":"https://github.com/RafaelaTieri/GamiRecord/xapi/projects/project-a","applicationId":"<UUID_DA_APLICACAO>"} |
| 3 | POST /challenges | {"name":"Method Coverage","iri":"https://github.com/RafaelaTieri/GamiRecord/xapi/challenges/method-coverage","points":2} |
| 4 | POST /projects/{projectId}/challenges | {"challengeId":"<UUID_DO_DESAFIO>"} |

Guarde os IDs retornados e as IRIs; são identificadores diferentes. Crie ou reutilize
um Challenge distinto para cada tipo que deseja exportar e associe cada um ao projeto.
O seed atual da GamiRecord cadastra somente Gamekins, project-a e Branch Coverage
com 5 pontos. Não presume os demais seis tipos: cadastre/associe explicitamente
os tipos que pretende usar, com UUIDs retornados pela nova instância.
O valor points é decidido pelo catálogo, não pelo getScore local do Gamekins.
Aplicação, projeto, desafio e associação devem estar ativos; o plugin não cria nem
valida remotamente esses cadastros ao salvar a configuração.

Exemplos de IRIs, sem significado de defaults do plugin:

| Tipo | IRI de exemplo |
| --- | --- |
| Method Coverage | https://github.com/RafaelaTieri/GamiRecord/xapi/challenges/method-coverage |
| Class Coverage | https://github.com/RafaelaTieri/GamiRecord/xapi/challenges/class-coverage |
| Line Coverage | https://github.com/RafaelaTieri/GamiRecord/xapi/challenges/line-coverage |
| Branch Coverage | https://github.com/RafaelaTieri/GamiRecord/xapi/challenges/branch-coverage |
| Test | https://github.com/RafaelaTieri/GamiRecord/xapi/challenges/test |
| Build | https://github.com/RafaelaTieri/GamiRecord/xapi/challenges/build |
| Mutation | https://github.com/RafaelaTieri/GamiRecord/xapi/challenges/mutation |

Badges exigem definições e regras na GamiRecord; habilitar o plugin não cria insígnias.
Os contratos e a concessão antecedente estão no [relatório histórico de badges, obtido com a antiga GamAPI](gamapi-badges-e2e-report.md).
Não utilize a IRI de tipo https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/challenge como object.id.

## Configurar o job Jenkins

A propriedade é aplicável a jobs Freestyle, Maven e Pipeline; no caso Multibranch,
a configuração pertence aos jobs de branch. Pastas oferecem navegação, não uma
configuração única de outbox ou ranking agregado. O E2E validado foi Freestyle.

Em **job → Configure**, na seção **Gamekins**:

1. Marque **Activate Gamekins**, **Show Challenges** e, se quiser a classificação,
   **Show Leaderboard**.
2. Selecione o usuário em **Choose User** e inclua-o no projeto por equipe
   (**Add User to Team**) ou participação individual (**Participate alone**).
3. Confira limites de desafios e configurações avançadas necessárias ao projeto.
4. Em Freestyle/Maven não Pipeline, adicione o publisher Gamekins em **Post-build Actions**:
   **Root folder of JaCoCo results** = `**/target/site/jacoco/` e
   **Path to jacoco.csv** = `**/target/site/jacoco/jacoco.csv`.
   Aqui `**/` é o prefixo literal usado pelo plugin a partir do workspace.
5. O comando de build do seu projeto precisa gerar os relatórios. mvn clean verify
   só os produz se o POM configurar os plugins correspondentes. JUnitUtil usa a ação
   JUnit quando disponível e, como fallback, arquivos TEST-*.xml no workspace.

Em Pipeline, use o passo existente, adaptando caminhos:

```groovy
post {
    always {
        gamekins jacocoCSVPath: '**/target/site/jacoco/jacoco.csv',
                 jacocoResultsPath: '**/target/site/jacoco/'
    }
}
```

Na seção separada **Gamekins - GamiRecord**:

| Campo real | Valor necessário |
| --- | --- |
| Enable GamiRecord integration | Habilitar após preparar catálogo e participante; padrão desabilitado |
| GamiRecord base URL | URL acessível pelo controlador Jenkins, com prefixo da API se houver; sem /statements, query, fragmento ou credenciais |
| Application IRI | IRI da Application cadastrada |
| Project IRI | IRI do Project cadastrado |
| GamiRecord project ID | UUID do mesmo Project; opcional para publicação, necessário para ranking |
| Method Coverage challenge IRI | IRI do Challenge cadastrado; obrigatória quando habilitado |
| Class/Line/Branch Coverage, Test, Build e Mutation challenge IRI | Cada IRI distinta do catálogo; preencher os tipos utilizados |

As seis IRIs adicionais são opcionais no formulário; uma conclusão de tipo sem IRI
fica bloqueada e recuperável na origem. IRIs inválidas ou duplicadas são rejeitadas.
O plugin não cruza projectId com Project/Application IRI: confira essa relação.
Salve e reabra a configuração para conferir os valores.

Não há campo de senha/token da GamiRecord nem envio de Authorization no cliente atual.
Não coloque credenciais na URL. A prova histórica validou uma API local acessível sem autenticação;
um backend autenticado requer evolução específica do cliente antes de usá-lo.

## Configurar o participante

Crie uma conta Jenkins válida e configure explicitamente seu e-mail pelo campo do
plugin Mailer em **usuário → Configure**, por exemplo usuario@example.com.
Não dependa de endereço inferido automaticamente do login.

No mesmo perfil, o Gamekins oferece **Git Names**: informe os nomes de autor usados
nos commits, um por linha. O algoritmo original também considera nome e e-mail;
evite ambiguidades entre participantes. Esse reconhecimento Git é distinto do actor xAPI,
que usa o e-mail Jenkins na conclusão. Inclua o usuário no job conforme acima.
A página Challenges usa a sessão do participante; não desabilite segurança para acessá-la.

Alterar o e-mail pode passar a consultar outro actor. Statements já materializados
conservam o endereço capturado. Endereço compartilhado associa usuários ao mesmo actor.

## Captura, envio e persistência

Somente conclusões novas de instâncias ativas dos sete tipos são exportadas.
Não há importação automática de histórico, desafios armazenados/rejeitados ou quests.
O build verifica a condição original; o recorder reserva completionId e salva a origem
junto à conclusão no usuário. O mapper materializa UUID e JSON estáveis.

A fila fica em **<job.rootDir>/gamirecord/pending-events.json**. Cada job tem sua fila;
PENDING significa envio não confirmado e SENT significa HTTP 2xx confirmado em disco.
O worker reconcilia e publica independentemente de novos builds, com recorrência
configurada de um minuto. Não é garantia de latência máxima.

A entrega é ao menos uma vez após a persistência da origem. Resposta perdida ou falha
ao gravar SENT pode provocar reenvio idêntico; idempotência depende do UUID na GamiRecord.
Não edite a fila, regenere UUIDs, apague SENT ou reenvie manualmente para testar.
[Detalhes e limites da outbox](gamirecord-outbox.md).

## Consultar e diagnosticar

- **Job → Leaderboard**: ranking GamiRecord do projeto, top 10; diretório local é separado.
  Não há ranking local por equipe nem coluna atual de saldo global.
- **Usuário → Achievements → projeto**: badges concedidas pela GamiRecord.
- O endpoint Jenkins **<job.url>/leaderboard/gamiRecordPoints?userId=<ID_JENKINS>**
  mantém consulta global do participante, com participação e READ do job.
- Consultas diretas GamiRecord existentes: GET /statements/all?mbox=<MBOX_CODIFICADO>,
  /statements/points/accumulated?mbox=<MBOX_CODIFICADO>,
  /badges/earned?mbox=<MBOX_CODIFICADO>, /projects/{projectId}/leaderboard?limit=10
  e /statements/{id}. Codifique, por exemplo, mailto:usuario@example.com na query.
  O total é global; o ranking é por projeto, podendo diferir.
- Há cache de 30 segundos e não há atualização automática. Recarregue a página ou
  selecione novamente o projeto. Falha aparece como Unavailable, não como zero.
- READ do job é exigido. Consulte o console do build para captura/configuração e os
  logs do trabalho periódico **Gamekins GamiRecord source reconciliation** para publicação.
  Busque o prefixo **[Gamekins GamiRecord]** e o UUID. Inspecione a fila somente em leitura.
- Falhas de rede/500 aguardam pelo menos cinco minutos; 400/409 uma hora; 429 pode
  pausar o job e respeitar Retry-After. Não há limite de tentativas. Corrija a causa,
  preserve os registros e aguarde nova elegibilidade; SENT não prova sozinho a recompensa.
- Falta de e-mail/IRI preserva origem bloqueada; falha de disco é registrada e a cópia
  para a fila só ocorre após confirmar o snapshot do usuário.

A consulta por UUID atualmente devolve um envelope statements; ID inexistente pode
retornar HTTP 200 com lista vazia. Não existe listagem de recompensas individuais de
pontos nos endpoints avaliados. Não há imagens de badges, filtros analíticos prontos,
migração automática de jobs ou garantia para múltiplos controladores no mesmo diretório.
As origens e SENT crescem sem retenção automática, e a janela anterior ao primeiro
snapshot confirmado não é durável. Todos os limites estão no
[relatório consolidado](gamirecord-integration.md#limitações-e-nova-validação).

## Publicação e privacidade

URLs localhost citadas nos relatórios são referências locais históricas, não serviços
públicos. UUIDs preservados são evidências, não credenciais. Não publique JENKINS_HOME,
work, target, .env, chaves ou payloads reais com e-mail.
Consulte as [notas da nova integração](gamirecord-integration.md) antes de publicar;
esta revisão não fez staging, commit ou push.
