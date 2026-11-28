# Arquitetura geral da integração

```mermaid
flowchart LR
    subgraph J["Controlador Jenkins / Gamekins"]
        CFG["GamiRecordJobProperty - configuração por job"]
        CORE["Geração e conclusão originais - PublisherUtil"]
        REC["GamiRecordCompletionRecorder e XApiStatementMapper"]
        USER[("config.xml do usuário: conclusão e origem; score histórico preservado")]
        QUEUE[("gamirecord/pending-events.json por job")]
        WORK["GamiRecordSourceReconciliation - AsyncPeriodicWork"]
        PUB["GamiRecordEventPublisher"]
        UI["Leaderboard e Achievements existentes"]
        READ["Actions e leitores de pontos, ranking e badges"]
        HTTP["GamiRecordClient"]
        CORE --> REC
        CFG --> REC
        REC --> USER
        REC --> QUEUE
        USER --> WORK
        WORK -->|"reconciliação idempotente"| QUEUE
        WORK --> PUB
        QUEUE --> PUB
        CFG --> PUB
        PUB -->|"JSON persistido"| HTTP
        UI -->|"AJAX para o Jenkins"| READ
        CFG --> READ
        READ -->|"GET sob demanda / cache"| HTTP
    end
    subgraph G["GamiRecord - NestJS / TypeScript"]
        POST["POST /statements"]
        UC["Validação, idempotência, pontos e regras de insígnias"]
        GET["GET de pontos, ranking e insígnias"]
        ADMIN["Controllers de cadastro e regras"]
        POST --> UC
    end
    PG[("PostgreSQL: Application, Project, Challenge, Badge e regras")]
    LRS[("Ralph LRS: completed, earned-points e earned-badge")]
    HTTP -->|"publicação assíncrona ao build"| POST
    HTTP -->|"consultas sem concessão"| GET
    UC -->|"consultar catálogo e regras"| PG
    UC -->|"consultar e escrever statements"| LRS
    GET -->|"consultar statements"| LRS
    GET -->|"ranking: resolver projeto e aplicação"| PG
    ADMIN -->|"cadastrar definições"| PG
```

As setas representam responsabilidades, não transações distribuídas. O snapshot do
usuário e a fila são arquivos diferentes. Não há HTTP no caminho de captura do build;
há I/O local síncrono. Os GETs de pontos e badges não precisam consultar o catálogo
PostgreSQL; a seta GET → PostgreSQL refere-se à resolução do ranking.

O Docker é parte do ambiente documentado do Ralph e suas dependências. As caixas
não afirmam que Jenkins ou GamiRecord foram executados em containers.

Fontes: [captura](../../src/main/kotlin/org/gamekins/gamirecord/GamiRecordCompletionRecorder.kt),
[worker](../../src/main/kotlin/org/gamekins/gamirecord/GamiRecordSourceReconciliation.kt),
[cliente](../../src/main/kotlin/org/gamekins/gamirecord/GamiRecordClient.kt) e
[notas da integração atual](../gamirecord-integration.md).
