# Fluxo de recuperação após falhas

```mermaid
flowchart TD
    W["Ciclo do GamiRecordSourceReconciliation"] --> ENABLED{"Integração habilitada no job?"}
    ENABLED -->|"não"| KEEP["Conservar origens e fila; seguir outros jobs"]
    ENABLED -->|"sim"| SRC["Reconciliar origens existentes pelo usuário e fullName do job"]
    SRC --> JSON{"Origem tem JSON?"}
    JSON -->|"não"| MAP["Tentar mapear com completionId reservado e IRIs salvas"]
    MAP --> VALID{"Mapeamento disponível?"}
    VALID -->|"não"| BLOCK["Conservar essa origem bloqueada; continuar as demais"]
    VALID -->|"sim"| SAVE["Confirmar snapshot do usuário se houver estado ainda não salvo"]
    JSON -->|"sim"| SAVE
    SAVE --> SAVED{"Snapshot confirmado?"}
    SAVED -->|"não"| LOCAL["Reter transição em memória; logar; não copiar essa origem"]
    SAVED -->|"sim"| REG["Registrar origem na fila de forma idempotente"]
    REG --> REGOK{"Fila gravada ou registro idêntico existente?"}
    REGOK -->|"não"| RETAIN["Manter origem persistida para nova reconciliação"]
    REGOK -->|"sim"| PUB["Etapa de publicação: ler fila persistida"]
    BLOCK --> PUB
    LOCAL --> PUB
    RETAIN --> PUB
    PUB --> DUE{"Há PENDING elegível e job sem pausa?"}
    DUE -->|"não"| WAIT["Aguardar próximo ciclo; não alterar JSON ou prazos"]
    DUE -->|"sim"| LOCK{"Obteve lock de publicação?"}
    LOCK -->|"não"| WAIT
    LOCK -->|"sim"| SEND["Enviar até 10 eventos elegíveis; sem lock de disco durante HTTP"]
    SEND --> RESULT{"Resultado da tentativa"}
    RESULT -->|"HTTP 2xx"| SENT{"Commit de SENT confirmado?"}
    SENT -->|"sim"| DONE["Conservar SENT para deduplicação; não reenviar"]
    SENT -->|"não"| UNCERTAIN["Aceitação remota incerta localmente; PENDING pode ser reenviado"]
    RESULT -->|"4xx comum"| HOUR["Persistir retry de no mínimo 1 hora"]
    RESULT -->|"429 ou 503 com Retry-After"| PAUSE["Persistir retry e pausa do job; mínimo 5 min ou prazo posterior"]
    RESULT -->|"rede, timeout e demais não 2xx"| RETRY["Persistir retry transitório de no mínimo 5 min"]
    HOUR --> WAIT
    PAUSE --> WAIT
    RETRY --> WAIT
    UNCERTAIN --> WAIT
    WAIT -.->|"ciclo posterior"| W
```

O desenho agrupa operações por origem/job; uma origem bloqueada não impede a publicação
de outras pendências já confirmadas. `register` pode recuperar também SENT sem revertê-lo.
Fila corrompida ou I/O falho é conservado e diagnosticado; não vira fila vazia.
Se gravar o retry falhar, o prazo pode não persistir e pode haver nova tentativa no
próximo ciclo. Os mínimos não se aplicam à falha de commit SENT. Uma requisição inválida
que lance IllegalArgumentException recebe espera de uma hora, não a rota transitória.

O ciclo é configurado para 60 segundos, mas não é prazo máximo de recuperação. Antes
do primeiro snapshot bem-sucedido não existe origem durável a restaurar após queda
do processo. O desenho não implica transação entre os arquivos ou exactly-once.

Fontes: [recorder](../../src/main/kotlin/org/gamekins/gamirecord/GamiRecordCompletionRecorder.kt),
[store](../../src/main/kotlin/org/gamekins/gamirecord/XApiPendingEventStore.kt),
[publicador](../../src/main/kotlin/org/gamekins/gamirecord/GamiRecordEventPublisher.kt) e
[garantias e limites atuais](../gamirecord-outbox.md).
