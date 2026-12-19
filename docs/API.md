# Usar e conferir a API

Contrato importável: [openapi.json](../src/main/resources/static/openapi.json).
Com a aplicação iniciada, o mesmo arquivo está disponível em
`http://localhost:8080/openapi.json`. A API atual não exige credenciais.

## Percurso completo em PowerShell

Inicie a aplicação conforme o README. Estes comandos criam um incidente novo,
registram uma observação, avançam cada etapa do ciclo e consultam o resultado.
Use um ambiente de demonstração: o percurso grava dados persistentes.
Os códigos e IDs são retornados pelo servidor, portanto não reutilize um código fixo.

```powershell
$base = 'http://localhost:8080'
$body = @{
    title = 'QueueHandler sem consumir mensagens'
    description = 'Fila acumulando mensagens desde o inicio do turno.'
    severity = 'P2_HIGH'
    affectedService = 'QueueHandler'
} | ConvertTo-Json

$incident = Invoke-RestMethod -Method Post -Uri "$base/api/incidents" `
    -ContentType 'application/json; charset=utf-8' -Body $body
$path = "$base/api/incidents/$($incident.code)"

$note = @{ content = 'Logs conferidos; fila sem consumidores.' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "$path/notes" `
    -ContentType 'application/json; charset=utf-8' -Body $note

foreach ($status in @('INVESTIGATING', 'IDENTIFIED', 'MONITORING', 'RESOLVED', 'CLOSED')) {
    $update = @{ status = $status } | ConvertTo-Json
    Invoke-RestMethod -Method Patch -Uri "$path/status" `
        -ContentType 'application/json' -Body $update
}

Invoke-RestMethod $path
Invoke-RestMethod "$path/status-history"
Invoke-RestMethod "$path/notes?page=0&size=20"
Invoke-RestMethod "$base/api/incidents?status=CLOSED&severity=P2_HIGH&affectedService=QueueHandler&page=0&size=20"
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

A criação de nota retorna `id` (inteiro), `content` e `createdAt`. A consulta usa:

```json
{
  "content": [
    {
      "id": 42,
      "content": "Logs conferidos; fila sem consumidores.",
      "createdAt": "2026-12-19T09:30:00.123456"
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

`OpenApiContractTest` compara as sete operações aos mappings reais, os campos aos
records Java, os enums ao domínio e a resolução das referências locais. Não é um
validador genérico da especificação OpenAPI.

`IncidentHttpContractTest` usa MockMvc no contexto completo da aplicação, serviços
transacionais e PostgreSQL real do perfil `test`. Confere a publicação do arquivo,
os exemplos, propriedades das respostas, filtros/totais, ciclo completo, histórico,
notas após fechamento e erros 400/404/409 sem efeitos colaterais. Não inicia um
socket HTTP externo e não substitui um teste de proxy, TLS ou infraestrutura.

Execute com Maven wrapper e `TEST_DB_*` apontando para um banco vazio isolado,
conforme o README. O CI já fornece esse banco e executa `verify` completo.
Autenticação, permissões e autoria identificada permanecem como próxima etapa.
