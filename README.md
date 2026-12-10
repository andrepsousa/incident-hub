# IncidentHub

API de gestão de incidentes com Java 21, Spring Boot, PostgreSQL, JPA e Flyway.

O propósito, as próximas entregas e as regras para continuar o desenvolvimento estão
em [PROJECT_CONTEXT.md](PROJECT_CONTEXT.md).

## Executar

Configure um PostgreSQL e defina as variáveis no PowerShell:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
$env:DB_URL = 'jdbc:postgresql://localhost:5433/incidenthub'
$env:DB_USERNAME = 'incidenthub_user'
$env:DB_PASSWORD = Read-Host 'Senha do banco' -MaskInput
.\mvnw.cmd spring-boot:run
```

As migrations são executadas automaticamente. A aplicação usa a porta 8080.

## Endpoints

| Método | Caminho | Resultado |
| --- | --- | --- |
| POST | `/api/incidents` | Cria um incidente com status `OPEN` (201) |
| GET | `/api/incidents` | Lista por data de criação decrescente (200) |
| GET | `/api/incidents/{code}` | Busca pelo código (200 ou 404) |
| PATCH | `/api/incidents/{code}/status` | Atualiza o status (200) |

### Criar um incidente

```powershell
$body = @{
    title = 'QueueHandler sem consumir mensagens'
    description = 'Fila acumulando mensagens desde o inicio do turno.'
    severity = 'P2_HIGH'
    affectedService = 'QueueHandler'
} | ConvertTo-Json

$incident = Invoke-RestMethod -Method Post `
    -Uri 'http://localhost:8080/api/incidents' `
    -ContentType 'application/json; charset=utf-8' -Body $body
$incident
```

### Atualizar o status

O fluxo permitido é sequencial:

`OPEN → INVESTIGATING → IDENTIFIED → MONITORING → RESOLVED → CLOSED`

```powershell
$body = @{ status = 'INVESTIGATING' } | ConvertTo-Json
Invoke-RestMethod -Method Patch `
    -Uri "http://localhost:8080/api/incidents/$($incident.code)/status" `
    -ContentType 'application/json' -Body $body
```

Cada mudança atualiza `updatedAt`. Ao entrar em `RESOLVED`, a aplicação preenche
`resolvedAt`, preservando esse valor ao fechar o incidente. `CLOSED` é terminal.
As atualizações bloqueiam a linha durante a transação para serializar alterações concorrentes.

| Situação | HTTP |
| --- | --- |
| Incidente inexistente | 404 |
| Salto, retrocesso ou repetição de status | 409 |
| Status ausente/nulo, enum desconhecido ou JSON inválido | 400 |

## Testes

Testes das transições e do endpoint, sem banco de dados:

```powershell
.\mvnw.cmd '-Dtest=IncidentStatusTransitionTest,IncidentStatusEndpointTest' test
```

Suíte completa, incluindo inicialização da aplicação e migrations, exige PostgreSQL
disponível e as variáveis de conexão configuradas:

```powershell
.\mvnw.cmd verify
```
