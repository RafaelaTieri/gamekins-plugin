# Fluxo de conclusão e envio

```mermaid
sequenceDiagram
    participant B as Build / GamePublisher
    participant P as PublisherUtil.checkSolved
    participant R as GamiRecordCompletionRecorder
    participant M as XApiStatementMapper
    participant U as GameUserProperty / User.save
    participant F as Snapshot do usuário
    participant Q as XApiPendingEventStore
    participant E as EventHandler original
    participant W as GamiRecordSourceReconciliation
    participant H as GamiRecordEventPublisher / GamiRecordClient
    participant A as GamiRecord
    participant L as Ralph LRS
    B->>P: Verificar desafios ativos
    P->>R: checkAndComplete
    alt Tipo não suportado ou integração desabilitada
        R-->>P: null - delegar ao fluxo original
        P->>P: Verificar isSolved no caminho original
        P->>U: Conclusão pelo caminho local; sem concessão de pontos locais
    else Um dos sete tipos suportados e integração habilitada
        R->>R: Conferir instância ativa e executar isSolved original
        R->>R: Reservar completionId único
        R->>M: Mapear snapshot e completionId; preservar Method Coverage v1
        M-->>R: JSON com UUID determinístico ou falha de mapeamento
        R->>U: Registrar origem e conclusão sob monitor do usuário
        U->>F: Salvar o mesmo snapshot
        alt Snapshot confirmado e JSON disponível
            R->>Q: register(completionId, JSON)
            Note over F,Q: Sem transação entre arquivos; origem permite reparar falha da fila
        else Save falha ou JSON ausente
            Note over R,Q: Não enfileirar estado não confirmado; conservar identidade para reconciliação
        end
        R-->>P: Conclusão local reconhecida
    end
    P->>E: Emitir ChallengeSolvedEvent original
    Note over E: Lista em memória não é a outbox nem o publicador HTTP
    Note over W: Trabalho em background, separado do build
    W->>W: Reconciliar origens existentes
    W->>H: Publicar pendências elegíveis do job
    H->>Q: Ler PENDING e prazos persistidos
    H->>A: POST /statements com o JSON original
    A->>L: Confirmar ou registrar original e recompensa de pontos
    A->>A: Avaliar regras de insígnias do projeto/ator
    opt Insígnia elegível ainda não concedida
        A->>L: Registrar earned-badge idempotente
    end
    A-->>H: HTTP 2xx e statement de pontos
    H->>Q: Persistir SENT
    Note over H,Q: Se a resposta ou o commit SENT falhar, pode haver reenvio idêntico
```

O detalhamento omite o caminho sem conclusão (`false`) para legibilidade; nesse caso
não há nova origem nem evento. Falha de mapeamento produz origem com JSON nulo,
não um statement inválido. A atualização preserva o score histórico, sem concessão local.
O fluxo HTTP mostrado é o caminho aceito; falhas e retries estão no diagrama de
recuperação. A GamiRecord também lê o PostgreSQL para catálogo/regras, como na arquitetura.

Fontes: [PublisherUtil](../../src/main/kotlin/org/gamekins/util/PublisherUtil.kt),
[recorder](../../src/main/kotlin/org/gamekins/gamirecord/GamiRecordCompletionRecorder.kt),
[mapper](../../src/main/kotlin/org/gamekins/gamirecord/XApiStatementMapper.kt),
[publicador](../../src/main/kotlin/org/gamekins/gamirecord/GamiRecordEventPublisher.kt).
