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
$env:APP_OPERATOR_USERNAME = 'andre'
$env:APP_OPERATOR_PASSWORD_HASH = Read-Host 'Hash BCrypt da senha de operador (custo 10 a 16)'
$env:APP_VIEWER_USERNAME = 'leitor'
$env:APP_VIEWER_PASSWORD_HASH = Read-Host 'Hash BCrypt da senha de leitor (custo 10 a 16)'
.\mvnw.cmd spring-boot:run
```

As migrations são executadas automaticamente. A aplicação usa a porta 8080.

## Contrato da API

O contrato [OpenAPI 3.0.3](https://spec.openapis.org/oas/v3.0.3.html) está em
[src/main/resources/static/openapi.json](src/main/resources/static/openapi.json)
e é servido pela aplicação em `GET /openapi.json`. Importe o arquivo em uma ferramenta
compatível com OpenAPI para explorar os endpoints, corpos, enums e respostas.
O servidor `/` usa a mesma origem da aplicação; para clientes externos, configure
`http://localhost:8080` ou o endereço real do ambiente. Não há Swagger UI embutido.

O [guia de uso e verificação](docs/API.md) apresenta um ciclo completo em PowerShell,
formas de resposta, erros e alcance dos testes HTTP.

O contrato é mantido junto ao código. A API exige HTTP Basic em `/api/**`, com CSRF nas escritas. Veja
[credenciais e exemplos autenticados](docs/SECURITY.md). Novas notas
registram a conta autenticada; notas legadas retornam `author: null`. Datas são locais e sem fuso; o contrato não as apresenta
como instantes RFC 3339. Respostas de erro usam `timestamp`, `status`, `error`,
`message` e `path`; erros de validação também incluem `fields` por campo.
As mensagens podem ser localizadas: clientes devem usar status HTTP e nomes dos campos.

## Autenticação

Mudança de contrato: chamadas a `/api/**` agora exigem HTTP Basic em cada requisição.
Configure as duas contas e hashes BCrypt por ambiente; não há credenciais padrão.
VIEWER pode consultar incidentes, notas e histórico; OPERATOR também cria incidentes,
registra notas e avança status. Outras rotas e métodos são negados por padrão. Use HTTPS
fora do desenvolvimento local. Obtenha `GET /api/csrf` autenticado antes de escrever,
preserve o cookie de sessão e envie o token no cabeçalho informado. Token ausente
ou inválido retorna 403; credenciais ausentes/inválidas retornam 401 quando a
requisição passa pela proteção CSRF. O contrato `/openapi.json` continua público.
Os trechos de endpoints abaixo ilustram os corpos; acrescente credenciais,
sessão e cabeçalho CSRF conforme [o guia](docs/SECURITY.md).

## Endpoints

| Método | Caminho | Resultado |
| --- | --- | --- |
| GET | `/api/me` | Consulta a própria conta e seus perfis (200 ou 401) |
| POST | `/api/incidents` | Cria um incidente com status `OPEN` (201) |
| GET | `/api/incidents` | Lista paginada por data de criação e ID decrescentes (200) |
| GET | `/api/incidents/{code}` | Busca pelo código (200 ou 404) |
| PATCH | `/api/incidents/{code}/status` | Atualiza o status (200) |
| GET | `/api/incidents/{code}/status-history` | Consulta as transições registradas (200 ou 404) |
| POST | `/api/incidents/{code}/notes` | Registra nota de investigação (201, 400 ou 404) |
| GET | `/api/incidents/{code}/notes` | Consulta notas paginadas (200, 400 ou 404) |

### Consultar incidentes

`GET /api/incidents?page=0&size=20` retorna um objeto com `content`, `page`,
`size`, `totalElements` e `totalPages`. A página começa em zero; o tamanho padrão
é 20, com mínimo 1 e máximo 100. Parâmetros inválidos retornam 400.
Uma página além do final retorna `content: []`. A ordenação é fixa por
`createdAt DESC, id DESC`, incluindo desempate entre datas iguais.
O desempate estabiliza registros existentes; inserções entre consultas podem
deslocar páginas, pois a paginação usa offset.

**Mudança no contrato:** a listagem anteriormente retornava um array direto.
Clientes devem passar a ler os incidentes em `content`.

```powershell
Invoke-RestMethod 'http://localhost:8080/api/incidents?page=0&size=10'
```

Os filtros opcionais `status`, `severity` e `affectedService` podem ser combinados
(condição AND). Os valores de status e severidade usam os nomes dos enums,
por exemplo `OPEN` e `P1_CRITICAL`; valores desconhecidos retornam 400.
O serviço usa comparação exata, ignora maiúsculas/minúsculas e remove espaços
nas extremidades do parâmetro. Serviço vazio ou maior que 100 caracteres retorna 400.
Os totais da resposta consideram os filtros aplicados antes da paginação.

```powershell
Invoke-RestMethod 'http://localhost:8080/api/incidents?status=OPEN&severity=P1_CRITICAL&affectedService=QueueHandler&page=0&size=10'
```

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

Cada transição válida grava `fromStatus`, `toStatus` e `changedAt` no histórico,
na mesma transação da atualização. Uma falha desfaz ambos; requisições inválidas
e conflitos não geram entradas. `changedAt` corresponde ao `updatedAt` do incidente.
O histórico começa com as transições efetuadas após a migration V3; não há
reconstrução de mudanças anteriores nem entrada inicial para a criação em `OPEN`.

### Consultar o histórico de status

```powershell
Invoke-RestMethod "http://localhost:8080/api/incidents/$($incident.code)/status-history"
```

A resposta é um array de objetos com `id`, `fromStatus`, `toStatus` e `changedAt`,
ordenados pelo ID crescente de gravação, inclusive quando as datas forem iguais.
Um incidente sem transições registradas retorna `[]`; código inexistente retorna 404.
O fluxo atual permite no máximo cinco transições por incidente, portanto esta
consulta não usa paginação. As datas seguem o formato local usado pela API,
sem informação de fuso horário.

| Situação | HTTP |
| --- | --- |
| Incidente inexistente | 404 |
| Salto, retrocesso ou repetição de status | 409 |
| Status ausente/nulo, enum desconhecido ou JSON inválido | 400 |

### Registrar notas de investigação

`POST /api/incidents/{code}/notes` recebe `{"content":"Logs conferidos; fila sem consumidores."}`.
Retorna 201 com `id`, `content`, `createdAt` e `author` (conta autenticada). O conteúdo é obrigatório, não pode
conter apenas espaços e tem limite de 5000 caracteres antes da remoção dos espaços
externos. Dados inválidos retornam 400; incidente inexistente retorna 404.
Notas são acréscimos ao registro, permitidos em qualquer status, inclusive `CLOSED`.
Não alteram status, `updatedAt`, `resolvedAt` ou histórico de transições. Não há
edição ou remoção. O autor vem da autenticação, não do corpo da requisição;
notas anteriores à migration V5 mantêm `author: null`.
Datas usam o mesmo formato local sem fuso dos demais endpoints.

### Consultar notas

`GET /api/incidents/{code}/notes?page=0&size=20` retorna `content`, `page`, `size`,
`totalElements` e `totalPages`. A ordenação é cronológica por `createdAt ASC, id ASC`,
com desempate estável por ID quando as datas coincidem. Os totais e os registros
pertencem apenas ao incidente solicitado. Sem notas, `content` é `[]`; página além
do final também retorna lista vazia, mantendo o total. Código inexistente retorna 404.
A página começa em zero, o tamanho padrão é 20 e o limite é 100. Parâmetros
inválidos ou offset acima do limite suportado retornam 400. Assim como na listagem
de incidentes, consultas em momentos diferentes não constituem um snapshot.

```powershell
$body = @{ content = 'Logs conferidos; fila sem consumidores.' } | ConvertTo-Json
Invoke-RestMethod -Method Post `
    -Uri "http://localhost:8080/api/incidents/$($incident.code)/notes" `
    -ContentType 'application/json; charset=utf-8' -Body $body
Invoke-RestMethod "http://localhost:8080/api/incidents/$($incident.code)/notes?page=0&size=20"
```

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
migrations, todos os testes e o empacotamento. Os relatorios ficam nos artefatos
mesmo quando uma verificacao falha. Nenhum segredo de producao e necessario.

## Saúde operacional

`GET /actuator/health` é público e retorna somente o status agregado (200 UP;
503 quando uma dependência como o banco está indisponível). Não expõe detalhes,
componentes ou credenciais. Outros caminhos de gestão continuam negados.
O desligamento é gracioso, com até 20 segundos por fase.

## Docker

Veja [operação com Docker Compose](docs/OPERATIONS.md). Após configurar as mesmas
credenciais externas, `docker compose up --build --wait` inicia API e PostgreSQL
18.7 com volume persistente e healthcheck. A API fica restrita ao localhost.

O [guia operacional](docs/OPERATIONS.md) também inclui backup lógico, restauração
em banco novo e limites de recursos conferidos pelo CI.

## Indicadores operacionais

`GET /api/reports/summary?affectedService=QueueHandler` retorna `total`, `byStatus`
e `bySeverity`, incluindo grupos com zero. VIEWER e OPERATOR podem consultar.
O filtro opcional usa correspondência exata sem diferenciar caixa e remove espaços
externos. Sem filtro, inclui todos os incidentes; a janela temporal é opcional.

`GET /api/reports/resolution?affectedService=QueueHandler` retorna `resolvedCount`,
`averageSeconds`, `minimumSeconds` e `maximumSeconds`. Considera somente RESOLVED/CLOSED
com `resolvedAt >= createdAt`. Duração é até a resolução, não até o fechamento;
amostras ausentes ou negativas ficam excluídas. Sem amostras, durações são null.
Segundos podem ter fração. As datas são locais sem fuso; mudanças de relógio podem
afetar o cálculo. Não há SLA nesta versão. Cada endpoint usa uma
consulta agregada; leituras separadas não compartilham snapshot. VIEWER/OPERATOR
podem consultar, sem alterar incidentes ou histórico.

Os indicadores aceitam `createdFrom` (inclusivo) e `createdBefore` (exclusivo),
ambos opcionais, por `createdAt`. Use ISO local sem offset, como
`2026-12-25T00:00:00`. Inicio >= fim, datas invalidas, vazias ou com offset retornam
400. No relatório de resolução, o período seleciona a criação, não a resolução.

`GET /api/reports/services?page=0&size=20` agrupa por nome exato armazenado,
incluindo diferenças de caixa. Aceita os mesmos filtros de serviço e criação.
Retorna `content`, `page`, `size`, `totalElements` (grupos) e `totalPages`.
Cada grupo contém `affectedService`, `total`, `resolvedCount` e `averageSeconds`.
Ordena por total decrescente e nome em collation C crescente. Size máximo 100;
página além do fim retorna lista vazia. Count e página compartilham uma transação
repeatable-read; páginas consultadas em momentos distintos não formam snapshot.

Os [planos de consulta medidos](docs/QUERY_PLANS.md) descrevem o índice V6 para
filtros de serviço/período, os limites da amostra sintética e a janela necessária
para construção do índice em bases existentes.

`GET /api/reports/backlog` conta somente os estados atuais OPEN, INVESTIGATING,
IDENTIFIED e MONITORING, por status e severidade. Retorna o mesmo formato de
summary (`total`, `byStatus`, `bySeverity`), com zeros em todos os grupos ausentes,
inclusive RESOLVED/CLOSED. Aceita os mesmos filtros de serviço e criação.
A classificação usa o status atual, independentemente de `resolvedAt`; não é
reconstrução histórica nem métrica SLA. VIEWER/OPERATOR podem consultar.

`GET /api/reports/backlog-age?asOf=2026-12-28T12:00:00` retorna `asOf`,
`eligibleCount`, `averageSeconds`, `minimumSeconds` e `maximumSeconds` para o backlog
atual criado até a referência (inclusive). `asOf` é obrigatório, local sem offset,
ano 0001–9999 e precisão de microssegundos; inválidos retornam 400. Aceita os mesmos
filtros de serviço/criação. Idade zero é incluída; criações posteriores à referência
são excluídas. Sem amostras, contagem zero e idades null. As idades são segundos
locais, sujeitos a mudanças de relógio. `asOf` não reconstrói o estado passado:
a seleção usa o status atual. Não há cálculo de SLA nem conversão de fuso.

`GET /api/reports/backlog-oldest?asOf=2026-12-29T12:00:00&limit=20` retorna uma fila
limitada do backlog atual: `asOf`, `limit` e `content`. Padrão 20, máximo 100;
ordena `createdAt ASC, id ASC` e calcula `ageSeconds` por incidente. Cada item traz
ID, código, título, severidade, estado, serviço e criação. Aceita os mesmos filtros
de serviço/criação e referência do backlog-age, excluindo criações futuras.
VIEWER/OPERATOR podem ler. Sem total ou offset; resultados entre chamadas
podem mudar. Não reconstrói passado nem define SLA ou prioridade por severidade.

A fila `/api/reports/backlog-oldest` também aceita `severity=P1_CRITICAL` e
`minAgeSeconds=3600` (inteiro não negativo, padrão zero). Os dois filtros se
combinam com serviço/criação antes do limite. Idade mínima é inclusiva e compara
segundos exatos, sem arredondar frações. Severidade é enum exato; vazio/desconhecido,
idade negativa, fracionária ou fora de int64 retornam 400. A ordem continua por
criação, sem reclassificar severidades. O limiar ajuda a triagem; não define SLA.

A consulta de triagem usa um corte em `createdAt` para a idade mínima quando ele
cabe na faixa da referência; casos extremos mantêm comparação numérica segura.
Veja a [medição e seus limites](docs/QUERY_PLANS.md). A mudança preserva os filtros,
a ordem e o contrato; não acrescenta índice nem estabelece garantia de latência.

Para continuar além dos primeiros 100 itens, envie juntos `afterCreatedAt` e
`afterId` do último item recebido. A posição é exclusiva na ordem criação/UUID
crescente, sem offset; mantenha `asOf` e os mesmos filtros. Par incompleto ou inválido
retorna 400. A posição não precisa continuar existindo no backlog. Não há snapshot
entre chamadas: mudanças de estado e novas inserções podem alterar o conjunto;
itens inseridos antes da posição já percorrida não aparecem nas páginas seguintes.

A resposta da fila também inclui `hasMore`, `nextAfterCreatedAt` e `nextAfterId`.
Quando `hasMore=true`, use os dois campos `nextAfter*` na chamada seguinte; eles
apontam para o último item devolvido. No fim, `hasMore=false` e ambos são null,
inclusive para página cheia sem outro resultado. Uma única consulta busca no máximo
101 linhas, devolvendo até o limite solicitado; não faz contagem total.

Os filtros de criação dos indicadores (`createdFrom`/`createdBefore`) aceitam
anos de 0001 a 9999. Ano zero, negativo ou expandido fora dessa faixa retorna
400 JSON antes do acesso JDBC, incluindo nos indicadores de backlog e triagem.

A V7 inclui índice parcial `(created_at,id)` do backlog para a navegação mais antiga
primeiro. Há custo adicional de escrita e espaço, medido em amostra sintética no
[guia de planos](docs/QUERY_PLANS.md). A construção comum do índice bloqueia escritas;
planeje janela de manutenção em bases existentes grandes antes de iniciar a versão.
