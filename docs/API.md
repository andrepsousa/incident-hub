# Usar e conferir a API

Contrato importável: [openapi.json](../src/main/resources/static/openapi.json).
Com a aplicação iniciada, o mesmo arquivo está disponível em
`http://localhost:8080/openapi.json`. A API exige HTTP Basic e proteção CSRF nas escritas.
Configure as credenciais conforme [SECURITY.md](SECURITY.md).

## Percurso completo em PowerShell

Use PowerShell 7 e inicie a aplicação conforme o README. Estes comandos criam um incidente novo,
registram uma observação, avançam cada etapa do ciclo e consultam o resultado.
Use um ambiente de demonstração: o percurso grava dados persistentes.
Os códigos e IDs são retornados pelo servidor, portanto não reutilize um código fixo.

```powershell
$base = 'http://localhost:8080'
$credential = Get-Credential -UserName $env:APP_OPERATOR_USERNAME
$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$auth = @{
    Authentication = 'Basic'
    Credential = $credential
    WebSession = $session
    AllowUnencryptedAuthentication = $true # Somente localhost; use HTTPS fora dele.
}
$csrf = Invoke-RestMethod -Uri "$base/api/csrf" @auth
$auth.Headers = @{ $csrf.headerName = $csrf.token }
$body = @{
    title = 'QueueHandler sem consumir mensagens'
    description = 'Fila acumulando mensagens desde o inicio do turno.'
    severity = 'P2_HIGH'
    affectedService = 'QueueHandler'
} | ConvertTo-Json

$incident = Invoke-RestMethod @auth -Method Post -Uri "$base/api/incidents" `
    -ContentType 'application/json; charset=utf-8' -Body $body
$path = "$base/api/incidents/$($incident.code)"

$note = @{ content = 'Logs conferidos; fila sem consumidores.' } | ConvertTo-Json
Invoke-RestMethod @auth -Method Post -Uri "$path/notes" `
    -ContentType 'application/json; charset=utf-8' -Body $note

foreach ($status in @('INVESTIGATING', 'IDENTIFIED', 'MONITORING', 'RESOLVED', 'CLOSED')) {
    $update = @{ status = $status } | ConvertTo-Json
    Invoke-RestMethod @auth -Method Patch -Uri "$path/status" `
        -ContentType 'application/json' -Body $update
}

Invoke-RestMethod @auth $path
Invoke-RestMethod @auth "$path/status-history"
Invoke-RestMethod @auth "$path/notes?page=0&size=20"
Invoke-RestMethod @auth "$base/api/incidents?status=CLOSED&severity=P2_HIGH&affectedService=QueueHandler&page=0&size=20"
```

A criação retorna 201 e `status: OPEN`. Cada PATCH válido retorna 200.
Ao final, o incidente está `CLOSED`, com `resolvedAt` preenchido e cinco eventos
no histórico. O `resolvedAt` persistido em `RESOLVED` é preservado no fechamento.
Os exemplos de requisição do OpenAPI são usados nos testes HTTP reais; o teste
adiciona um serviço único para conferir filtros e totais sem misturar outros dados.

## Formas das respostas

Incidentes retornam `id` (UUID), `code`, `title`, `description`, `severity`, `status`,
`affectedService`, `createdAt`, `updatedAt` e `resolvedAt`. O último campo é `null`
antes de resolver o incidente. Não há cabeçalho Location prometido na criação.

A criação de nota retorna `id` (inteiro), `content`, `createdAt` e `author`. A consulta usa:

```json
{
  "content": [
    {
      "id": 42,
      "content": "Logs conferidos; fila sem consumidores.",
      "createdAt": "2026-12-19T09:30:00.123456",
      "author": "andre"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

IDs e datas acima são ilustrativos. O servidor determina os valores reais.
A listagem de incidentes usa os mesmos metadados, com incidentes em `content`.
A consulta de histórico retorna um array direto com `id`, `fromStatus`, `toStatus`
e `changedAt`. Sem transições, retorna `[]`.

As datas representam o relógio local da aplicação, sem `Z` nem offset.
Não acrescente um fuso presumido ao interpretá-las. O banco persiste microssegundos;
respostas de criação/alteração podem apresentar nanossegundos antes da releitura.
O código sequencial é global: não há garantia de sequência sem lacunas nem reinício anual.

## Erros que o cliente deve tratar

| Requisição | HTTP | Comportamento |
| --- | --- | --- |
| POST com título ou nota em branco | 400 | `fields` indica o campo rejeitado |
| JSON malformado, enum desconhecido ou paginação inválida | 400 | Erro de requisição, sem alteração de estado |
| Buscar, anotar ou atualizar código inexistente | 404 | Erro com o caminho solicitado |
| Saltar de OPEN para RESOLVED, repetir ou retroceder status | 409 | Estado e histórico preservados |
| Consultar notas com página além do final | 200 | `content: []`, mantendo o total do incidente |

Exemplo de validação (a mensagem por campo pode variar com a localização):

```json
{
  "timestamp": "2026-12-19T09:30:00.123456",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/api/incidents",
  "fields": { "title": "must not be blank" }
}
```

`fields` só aparece nos erros de Bean Validation. Os demais erros tratados usam
os cinco campos comuns. Baseie o tratamento no status HTTP e nos nomes dos campos,
sem comparar frases exatas. O contrato descreve os erros tratados dos endpoints,
sem prometer o mesmo corpo para erros de infraestrutura ou HTTP não suportado.

## O que os testes conferem

`OpenApiContractTest` compara as operações documentadas aos mappings reais, os campos aos
records Java, os enums ao domínio e a resolução das referências locais. Não é um
validador genérico da especificação OpenAPI.

`IncidentHttpContractTest` usa MockMvc no contexto completo da aplicação, serviços
transacionais e PostgreSQL real do perfil `test`. Confere a publicação do arquivo,
os exemplos, propriedades das respostas, filtros/totais, ciclo completo, histórico,
notas após fechamento e erros 400/404/409 sem efeitos colaterais. Não inicia um
socket HTTP externo e não substitui um teste de proxy, TLS ou infraestrutura.

Execute com Maven wrapper e `TEST_DB_*` apontando para um banco vazio isolado,
conforme o README. O CI já fornece esse banco e executa `verify` completo.
Os testes HTTP incluem a cadeia real de segurança, credenciais de teste e tokens
CSRF obtidos pelo endpoint. As contas VIEWER podem consultar; somente OPERATOR escreve com CSRF.
Novas notas registram a conta autenticada; notas legadas mantêm `author: null`.
A autoria é um snapshot do nome da conta, sem inferir pessoas ou reescrever o passado.
Gestão de contas individuais permanece uma evolução futura.

## Backlog atual

`GET /api/reports/backlog?affectedService=QueueHandler` retorna `total`, `byStatus`
e `bySeverity` para OPEN/INVESTIGATING/IDENTIFIED/MONITORING. RESOLVED e CLOSED
ficam excluídos e aparecem com zero no mapa. `resolvedAt` não define a seleção.
Os filtros opcionais `createdFrom` inclusivo e `createdBefore` exclusivo selecionam
a criação, com a mesma validação dos demais indicadores. A consulta é agregada e
não altera incidentes. Use as credenciais VIEWER/OPERATOR dos exemplos autenticados.

## Idade do backlog atual

`GET /api/reports/backlog-age?asOf=2026-12-28T12:00:00&affectedService=QueueHandler`
usa a referência local explícita para calcular segundos desde `createdAt`.
Retorna `asOf`, `eligibleCount`, `averageSeconds`, `minimumSeconds`, `maximumSeconds`.
Só considera o backlog **atual** com criação <= referência; não reproduz a situação
histórica nessa data. Pode retornar menos amostras que `/backlog`, pois exclui
criações futuras relativas à referência. Idade zero conta; sem amostras, idades null.
`asOf` ausente, inválido, com offset, ano fora de 0001–9999 ou precisão além de
microssegundos retorna 400 JSON. Os filtros de serviço/criação são os mesmos.
VIEWER/OPERATOR podem ler; uma consulta SQL agregada, sem efeitos no incidente.
Não representa necessariamente segundos UTC em mudanças de relógio, nem aplica SLA.

## Fila de triagem por idade

`GET /api/reports/backlog-oldest?asOf=2026-12-29T12:00:00&limit=20` retorna
`asOf`, `limit` e `content`, limitado a 1–100 incidentes (padrão 20). Ordem fixa:
criação crescente e UUID crescente no desempate. Só inclui estados atuais do
backlog com criação <= referência, inclusive idade zero; `resolvedAt` não define
inclusão. Referência e filtros opcionais de serviço/criação seguem backlog-age.
Cada item contém `id`, `code`, `title`, `severity`, `status`, `affectedService`,
`createdAt`, `ageSeconds`. Sem dados retorna `content: []`. Consulta única de
leitura, sem efeitos no incidente; VIEWER/OPERATOR. Não oferece total/offset
nem garante snapshot entre chamadas. Limite/referência/filtros inválidos dão 400.

Para focar a fila, acrescente `severity=P1_CRITICAL&minAgeSeconds=3600`.
Severidade é igualdade exata de enum e idade mínima é inteira, não negativa e
inclusiva; frações persistidas são comparadas sem arredondamento. Sem limiar,
zero preserva os recém-criados. Os filtros são AND e antecedem o limite, mantendo
a mesma ordem. Valores inválidos retornam 400 JSON. Um limiar int64 muito alto
usa comparação numérica quando o corte sair da faixa, sem subtrair esse intervalo
no PostgreSQL (evita overflow de TIMESTAMP). O limiar não é uma meta SLA e não altera o status do incidente.

### Continuar a triagem

Use `afterCreatedAt` e `afterId` juntos, copiados do último item recebido, mantendo
`asOf`, filtros e limite. A consulta seleciona `(created_at,id)` estritamente maior
que a posição, sem offset; uma página vazia encerra a navegação. A data exige ano
0001–9999, microssegundos e ausência de offset; UUID deve ter formato canônico
(maiúsculas aceitas). Par incompleto ou inválido retorna 400 JSON.
A posição não depende da existência atual do incidente e não fica vinculada aos
filtros no servidor. Mudanças de estado e inserções continuam visíveis; não é
snapshot histórico. Inserções anteriores à posição não reaparecem adiante.

A resposta agora acrescenta `hasMore`, `nextAfterCreatedAt` e `nextAfterId`.
Se houver outro item elegível na mesma consulta, `hasMore=true` e a próxima posição
é o último item **devolvido**, nunca a linha extra. Copie os campos `nextAfter*`
para `afterCreatedAt`/`afterId`; repita referência e filtros. Sem outro item,
`hasMore=false` e os dois campos são null, mesmo que a página esteja cheia.
O servidor busca `limit+1` linhas (máximo 101) na mesma consulta e corta o item extra;
a resposta continua limitada a 100. Uma mudança posterior pode esvaziar a próxima
página: o sinal não é promessa de snapshot. Campos novos são aditivos ao contrato.

Os filtros de criação dos indicadores (`createdFrom`/`createdBefore`) aceitam
anos de 0001 a 9999. Ano zero, negativo ou expandido fora dessa faixa retorna
400 JSON antes do acesso JDBC, incluindo nos indicadores de backlog e triagem.
