# Fluxo de consultas da interface

```mermaid
sequenceDiagram
    participant N as Navegador - páginas existentes
    participant J as Actions do Jenkins
    participant C as Configuração do job / Mailer
    participant R as Leitores GamiRecord e cache
    participant H as GamiRecordClient
    participant A as GamiRecord - controllers e casos de uso
    participant P as PostgreSQL
    participant L as Ralph LRS
    N->>J: GET de leitura no próprio Jenkins
    J->>J: Conferir READ e participação quando aplicável
    J->>C: Resolver job habilitado e identidade do perfil/participante
    J->>R: Ler pontos, ranking ou insígnias
    alt Integração desabilitada ou configuração/identidade ausente
        R-->>J: Estado próprio, sem HTTP remoto
    else Resultado ainda válido no cache de 30 segundos
        R-->>J: Resultado da chave correta de API/ator/projeto
    else Nova consulta remota
        R->>H: GET com timeout de 2 segundos
        alt Pontos globais do ator
            H->>A: GET /statements/points/accumulated?mbox=valor-codificado
            A->>L: Ler earned-points do ator, com paginação
            A-->>H: points numérico, sem escopo de projeto
        else Ranking do projeto
            H->>A: GET /projects/projectId/leaderboard?limit=10
            A->>P: Resolver projeto por UUID e aplicação ativa
            A->>L: Ler completed e earned-points
            A->>A: Relacionar referência, ator e grouping; ordenar
            A-->>H: projectId, projectName, leaderboard
        else Insígnias do perfil
            H->>A: GET /badges/earned?mbox=valor-codificado
            A->>L: Ler earned-badge do ator
            A-->>H: Insígnias de todos os projetos e seus contextos
            H-->>R: Metadados sem mailbox
            R->>R: Filtrar projectIri e applicationIri exatos do job
        end
        H-->>R: Resposta validada ou falha
        R->>R: Guardar estado em cache limitado
        R-->>J: AVAILABLE, EMPTY ou estado de erro/configuração
    end
    J-->>N: JSON de apresentação sem mailbox
    N->>N: Renderizar texto seguro e estados próprios
```

Pontos: endpoint individual legado de leitura externa, cache por URL/mbox; não há
coluna de pontos globais na página atual. Ranking: Job → Leaderboard, cache por
URL/projectId, acompanhado de um diretório local sem classificação. Badges: User → Achievements,
seletor de projeto, cache por URL/mbox/projectIri/applicationIri. O navegador recebe
nome de exibição quando necessário, mas não o mailbox retornado pela GamiRecord.

As setas de cache não substituem a checagem de habilitação/permissões. Nenhum GET
concede recompensas. A renderização inicial do HTML não aguarda HTTP externo. Não
há polling contínuo; trocar o projeto nas insígnias cancela/invalida a resposta antiga.
Falha remota não é convertida em zero pontos nem em lista vazia de sucesso.

Fontes: [LeaderboardAction](../../src/main/kotlin/org/gamekins/LeaderboardAction.kt),
[GameUserProperty](../../src/main/kotlin/org/gamekins/GameUserProperty.kt),
[leitores](../../src/main/kotlin/org/gamekins/gamirecord/GamiRecordPointsReader.kt) e
[cliente](../../src/main/kotlin/org/gamekins/gamirecord/GamiRecordClient.kt).
