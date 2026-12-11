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

Testes sem banco de dados:

```powershell
.\mvnw.cmd '-Dtest=IncidentStatusTransitionTest,IncidentStatusEndpointTest,CreateIncidentRequestValidationTest' test
```

A suite completa exige PostgreSQL isolado e usa o perfil `test`. As variaveis
`TEST_DB_*` sao obrigatorias e independentes de `DB_*`: a configuracao de
desenvolvimento nao e usada como fallback. Nunca aponte para um banco com dados reais.
Crie um banco vazio exclusivo para testes e configure:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
$env:TEST_DB_URL = 'jdbc:postgresql://localhost:55439/incidenthub_test'
$env:TEST_DB_USERNAME = 'incidenthub_test'
$env:TEST_DB_PASSWORD = Read-Host 'Senha do banco de teste' -MaskInput
.\mvnw.cmd verify
```

Flyway aplica as migrations e Hibernate valida o schema. Os testes verificam
criacao, codigos sequenciais, leitura apos commit, ciclo de status, rollback e duas
atualizacoes concorrentes para o mesmo status (uma deve falhar). Usam incidentes
com titulos unicos e nao limpam tabelas; descarte o banco isolado apos a execucao.

## Integracao continua

O workflow Java CI executa em pushes para main e em pull requests, usando Java 21
e um servico PostgreSQL 18 exclusivo do job. Executa Maven verify, incluindo as
migrations, os 58 testes e o empacotamento. Os relatorios ficam nos artefatos
mesmo quando uma verificacao falha. Nenhum segredo de producao e necessario.
