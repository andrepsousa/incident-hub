# IncidentHub: contexto e continuidade

## Finalidade

Construir uma API de gestao de incidentes de sistemas para registrar falhas em servicos,
acompanhar a investigacao, registrar a resolucao e consultar o historico operacional.
O projeto tambem serve como portfolio de backend Java, com problemas proximos de
sustentacao de sistemas: filas paradas, indisponibilidade de APIs e falhas de ingestao.

Stack atual: Java 21, Spring Boot 4.1.1, Maven, PostgreSQL, JPA, Flyway e Bean Validation.

## Estado confirmado

- Criacao com codigo sequencial, listagem e busca por codigo.
- Validacao dos dados e tratamento global de erros.
- Atualizacao de status por PATCH, com fluxo sequencial:
  OPEN -> INVESTIGATING -> IDENTIFIED -> MONITORING -> RESOLVED -> CLOSED.
- Registro de updatedAt/resolvedAt e bloqueio da linha ao mudar o status.
- Servico afetado obrigatorio, incluindo rejeicao de texto vazio ou so com espacos.
- Testes de dominio, endpoint de status e validacao da criacao sem depender do banco.
- Suite de persistencia com perfil `test` e conexao exclusiva por `TEST_DB_*`:
  criacao, sequencia, ciclo de status, rollback e atualizacoes concorrentes.
- Listagem paginada: page=0, size=20, limite 100, ordenacao createdAt/id DESC.
  Resposta com content e metadados; parametros invalidos retornam 400.
- Filtros combinaveis por status, severity e affectedService; servico exato,
  sem diferenciar caixa, com espacos externos removidos. Totais ja filtrados.
- Historico persistido em cada transicao valida, com status anterior/novo e data
  igual a updatedAt. Migration V3; status e historico compartilham a transacao.
- GET /api/incidents/{code}/status-history consulta as transicoes por ID crescente.
  Sem transicoes retorna []; codigo inexistente retorna 404; nao recria eventos antigos.

- POST /api/incidents/{code}/notes registra notas imutaveis com conteudo obrigatorio
  ate 5000 caracteres, espacos externos removidos, ID e createdAt. Migration V4.
  Nao altera estado do incidente; permitido inclusive apos fechamento.

- GET /api/incidents/{code}/notes lista notas paginadas (padrao 20, maximo 100),
  ordenadas por createdAt/id ASC, totais por incidente e 404 para codigo ausente.

## Prioridades

| Ordem | Entrega | Criterio de conclusao |
| --- | --- | --- |
| 1 | Testes reais com PostgreSQL e CI | Migrations, persistencia e transacoes verificadas em banco isolado; build automatizado |
| 2 | Paginacao e filtros | Consultas por status, severidade e servico, com limites e ordenacao estavel |
| 3 | Historico de transicoes | Cada alteracao grava status anterior, novo status e data na mesma transacao |
| 4 | Notas de investigacao | Comentarios por incidente, com validacao e ordenacao |
| 5 | Documentacao da API | Contratos e exemplos coerentes com os endpoints implementados |
| 6 | Autenticacao e autorizacao | Acesso identificado, permissoes e testes de acesso negado |
| 7 | Operacao reproduzivel | Docker, health check, configuracao externa e instrucoes de execucao |
| 8 | Indicadores operacionais | Tempos de resolucao e incidentes por status, servico e severidade |

Reavaliar a ordem conforme dependencias, bugs e mudancas reais no repositorio.
Nao adicionar mensageria ou infraestrutura sem uma necessidade concreta do produto.

## Rotina de desenvolvimento

- Meta solicitada: pelo menos dois commits uteis por dia, inclusive fins de semana,
  considerando America/Sao_Paulo. Usar as datas reais dos commits.
- Antes de editar, ler este arquivo, README, instrucoes aplicaveis, status do Git
  e commits recentes. Conferir o codigo atual; este documento nao substitui a leitura.
- Escolher uma entrega pequena do roadmap e separa-la em mudancas coerentes e
  verificaveis. Testes e documentacao devem acompanhar o comportamento entregue.
- Cada commit deve contribuir com funcionalidade, correcao, teste relevante ou
  documentacao necessaria. Nao criar commits vazios, mudancas cosmeticas repetidas,
  reverts artificiais ou alteracoes de data para preencher a meta.
- Preservar alteracoes de Andre. Nao resetar, sobrescrever historico ou fazer force push.
- Executar as verificacoes adequadas antes de commitar. Nao chamar um teste com
  repositorio simulado de teste de persistencia ou concorrencia.
- Se houver bloqueio real de acesso, ambiente ou produto, registrar o que impediu
  a entrega; nao declarar commits que nao foram criados.
- Atualizar contexto e pendencias quando houver uma mudanca relevante, sem criar
  um commit separado apenas para repetir um resumo diario.
- Ao terminar, informar commits, comportamento entregue, testes e proxima entrega.

## Publicacao automatica no GitHub

Andre autorizou o envio automatico em 2026-12-10. A rotina deve desenvolver,
validar, criar commits e publicar em `origin/main` no repositorio abaixo.

- Usar a branch `main` neste checkout. Conferir o remoto e buscar o estado atual
  com `git fetch origin` antes de editar e novamente antes de publicar.
- Com o checkout limpo e sem commits locais pendentes, sincronizar com
  `git merge --ff-only origin/main`. Preservar arquivos e commits do usuario.
- Antes do push, conferir que `origin/main` e ancestral de `HEAD`, revisar o diff
  e confirmar que as verificacoes apropriadas passaram. Se a suite de banco ainda
  nao puder rodar, informar essa limitacao, sem apresentar testes parciais como completos.
- Publicar com `git push origin HEAD:main`, sem force. Se houver divergencia,
  falha de autenticacao, conflito ou rejeicao, preservar os commits locais e relatar
  o bloqueio. Nao alterar protecoes da branch ou credenciais para contornar a rejeicao.
- Confirmar o SHA remoto apos o envio e informar quais commits foram publicados.
  Um agendamento ativo nao substitui a confirmacao de cada push.
- A tarefa diaria continua seguindo o roadmap e a meta de dois commits uteis.
  O envio usa o acesso autenticado existente; nao salvar tokens no repositorio.

### Alternativa quando o Git local nao consegue autenticar

Neste ambiente o Git Credential Manager apresentou acesso negado. A integracao
conectada ao GitHub conseguiu criar commits em nome de Andre Pereira, com o email
noreply da conta `andrepsousa`. Usar essa integracao como alternativa ao push local;
nao tentar acessar o armazenamento de credenciais se houver acesso negado.

1. Ler a referencia remota `refs/heads/main` e guardar o SHA esperado.
2. Para cada entrega validada, criar a arvore com `create_tree`, usando a arvore
   anterior como base, e criar o commit com `create_commit`, encadeando os pais.
   Se houver commits locais pendentes, reproduzir as mudancas de cada um na ordem
   original. Os SHAs novos podem diferir; manter conteudo e mensagens coerentes,
   com as datas reais geradas pelo GitHub, e conferir a autoria retornada.
3. Confirmar que cada arvore corresponde ao conteudo testado. Atualizar `main`
   somente com `update_ref`, `force=false` e `expected_sha` igual ao SHA lido.
   Se a referencia tiver mudado, reler e avaliar; nao sobrescrever o novo historico.
4. Confirmar o SHA publicado no GitHub e buscar os objetos com `git fetch origin`.
   Se os commits locais tiverem SHAs diferentes, preservar a branch local com um
   nome de arquivo historico e criar uma nova `main` rastreando `origin/main`, apenas
   com checkout limpo. Nao usar reset, force ou descartar trabalho do usuario.
5. Antes de repetir uma tentativa, comparar arvore e historico remotos para evitar
   republicar uma entrega ja concluida. Commits criados sem atualizar a referencia
   remota ainda nao representam uma publicacao concluida.

## Ambiente e pendencias

Checkout de trabalho atual:
`C:\Users\Andre Pereira\OneDrive\Documentos\ChatGPT\André\incident-hub`.
Usar o caminho do checkout confirmado no ambiente, sem criar uma segunda copia.

Repositorio remoto: https://github.com/andrepsousa/incident-hub.git.
Branch de desenvolvimento e publicacao automatica: `main`.
O trabalho inicial veio de `feat/incident-status-transitions`, integrado por fast-forward.
O checkout original em IdeaProjects ficou intacto por restricoes de escrita.
O envio automatico foi autorizado; confirmar o estado remoto a cada execucao.

Em 2026-12-11, os 58 testes passaram com PostgreSQL 18.6 temporario na porta 55439,
incluindo persistencia, rollback e concorrencia. O banco foi encerrado ao terminar.
O `verify` local chegou ao empacotamento, mas falhou por dependencias do plugin JAR
ausentes no cache offline; a rede local nao resolve GitHub/Maven Central.
Nao apresentar esse resultado como build completo. O banco de desenvolvimento
nao foi utilizado. Os testes com Spring carregam apenas o listener de injecao,
pois usam beans reais e nao precisam de instrumentacao dinamica do Mockito.

Comandos PowerShell para os testes independentes do banco:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
.\mvnw.cmd '-Dtest=IncidentStatusTransitionTest,IncidentStatusEndpointTest,CreateIncidentRequestValidationTest' test
```

Para a suite completa, configurar TEST_DB_URL, TEST_DB_USERNAME e TEST_DB_PASSWORD
para um banco de teste isolado e executar `.\mvnw.cmd verify`. O perfil `test`
nao usa DB_URL/DB_USERNAME/DB_PASSWORD como fallback. Os testes nao apagam tabelas;
descartar o banco temporario ao terminar.

## CI e proxima entrega

O workflow .github/workflows/ci.yml executa verify em Java 21 com PostgreSQL 18
isolado em pushes para main e pull requests; publica os relatorios de testes.
Confirmar o resultado do workflow no GitHub antes de considerar o build aprovado.
Paginacao e filtros implementados em 2026-12-15; historico de transicoes em
2026-12-17, com gravacao transacional e endpoint de consulta.
Documentacao da API: contrato OpenAPI e guia docs/API.md com exemplos verificados.
Autenticacao e autorizacao implementadas; autoria de notas em conclusao.
Proxima prioridade do roadmap apos validar autoria: operacao reproduzivel.
O CI de 2026-12-11 foi confirmado como aprovado no GitHub antes desta entrega.
Em 2026-12-15, Maven test passou com 75 testes e PostgreSQL 18.6 temporario,
incluindo filtros combinados, totais filtrados, paginacao e desempate por ID.
O banco temporario foi encerrado. Confirmar verify no CI desta publicacao.
O CI da publicacao de 2026-12-15 foi confirmado como aprovado antes desta entrega.
Em 2026-12-17, a gravacao do historico passou em 76 testes com PostgreSQL 18.6
isolado, incluindo rollback conjunto e concorrencia sem eventos duplicados.
Com o endpoint de consulta, a suite completa passou em 80 testes. O PostgreSQL
temporario foi encerrado. Confirmar o empacotamento no CI desta publicacao.
Se o checkout Windows estiver ausente, usar checkout temporario do mesmo remoto
e Java 21/PostgreSQL isolado ou PR draft com CI antes do fast-forward em main.
Preservar o checkout original; nao declarar publicacao antes de confirmar a referencia.

Em 2026-12-18, o CI anterior (run 50061035603) foi confirmado como aprovado.
Checkout Windows indisponivel: desenvolvimento em checkout temporario Linux do mesmo
remoto, preservando o original. Criacao de notas pronta para verificacao no CI com
PostgreSQL 18; consulta ordenada e paginada e a proxima parte desta entrega.

Consulta de notas inclui testes de isolamento por incidente, paginas/totais, desempate
por ID e prioridade da data na ordenacao. Teste adicional verifica notas apos CLOSED
sem alterar resolucao ou historico. O Maven local nao baixou a distribuicao; a
verificacao completa desta entrega depende do CI PostgreSQL 18 no PR draft.

Criacao de notas e teste de preservacao do estado persistido aprovados no run
50297120468: Maven verify completo, 91 testes, PostgreSQL 18 isolado e empacotamento.
O teste compara duas leituras do banco para respeitar a precisao de microssegundos.
A consulta paginada segue no mesmo PR, com verificacao propria antes da publicacao.

Em 2026-12-19, main confirmada em b7b2387 e CI 50297593778 aprovado:
104 testes, quatro migrations e empacotamento em Java 21/PostgreSQL 18.7 isolado.
Notas de investigacao concluidas em 2026-12-18; nao repetir essa entrega.
O checkout Windows segue indisponivel; foi reutilizado o checkout temporario Linux
limpo do mesmo remoto, com fetch e merge --ff-only antes de editar.
Contrato OpenAPI 3.0.3 adicionado em src/main/resources/static/openapi.json,
servido em GET /openapi.json. Documenta os sete endpoints atuais, paginacao,
filtros, limites, erros e datas locais sem fuso; nenhuma autenticacao ficticia.
Testes de consistencia conferem rotas, enums, DTOs e referencias locais do contrato.
Verificacao completa desta entrega sera feita pelo workflow com PostgreSQL isolado.

Contrato e consistencia aprovados no CI 50487622930 em 2026-12-19:
Maven verify completo com 107 testes, migrations e empacotamento.
Segunda entrega: IncidentHttpContractTest verifica o contrato servido e os exemplos
no contexto HTTP completo com servicos/repositorios reais e PostgreSQL isolado.
Cobre criacao, filtros, notas, ciclo completo, historico, estado preservado e erros.
Guia docs/API.md documenta o percurso PowerShell, formatos, precisao temporal e
limites da verificacao (MockMvc sem socket; nao e um validador OpenAPI generico).
Confirmar o CI desta segunda entrega e a referencia remota antes de declarar publicacao.

Em 2026-12-20, main 5ab76b6 confirmada com CI 50488005327 aprovado (110 testes).
Checkout temporario Linux limpo reutilizado, fetch e merge --ff-only; Windows preservado.
Primeira etapa de seguranca: Spring Security HTTP Basic em /api/**, BCrypt externo
obrigatorio, sem senha/usuario padrao. CSRF padrao preservado, com GET /api/csrf e
cookie de sessao apenas para o token; credenciais exigidas em cada requisicao.
Erros 401/403 em JSON e OpenAPI/documentacao atualizados. O contrato segue publico.
Testes HTTP passam pela cadeia de filtros real; persistencia e concorrencia continuam
exigindo PostgreSQL isolado. Proxima parte: permissoes de leitor e operador.

Segunda etapa de 2026-12-20: conta VIEWER externa para consultas, OPERATOR para
escritas. As duas contas exigem hashes BCrypt e nomes distintos ignorando caixa.
Autorizacao explicita por caminho/metodo, com negacao padrao para outras rotas.
Testes de leitor usam credenciais e CSRF reais e verificam 403 sem efeitos em
incidentes, notas e historico, mesmo com cabecalho de perfil forjado. O operador
mantem o ciclo HTTP completo coberto. Credenciais de fixture apenas no perfil test.
Proxima entrega dentro de seguranca: autoria individual de notas e ciclo de contas;
operacao reproduzivel segue depois, conforme o roadmap.

Primeira etapa aprovada no CI 50625966391: Maven verify completo com 119 testes,
PostgreSQL 18.7 isolado, quatro migrations e empacotamento. Confirmar o CI
da etapa de permissoes antes do fast-forward em main.

Em 2026-12-21, main 67cc603 e CI 50626290692 confirmados: 122 testes,
PostgreSQL 18.7 isolado, migrations e empacotamento. Zero commits de hoje antes
edicao; checkout Linux existente limpo reutilizado apos fetch/merge --ff-only.
Primeira entrega: GET /api/me retorna username e roles da propria conta autenticada,
sem credenciais ou lista de contas. VIEWER e OPERATOR permitidos; cookies sozinhos
nao autenticam. OpenAPI, guia e testes de identidade/negacao acompanham a mudanca.
Proxima parte desta entrega: autoria das novas notas a partir da identidade real;
notas legadas permanecem sem autoria atribuida artificialmente.

Segunda entrega de 2026-12-21: migration V5 adiciona author nullable sem preencher
notas antigas. Novas notas exigem autor no dominio e o endpoint usa o Principal
real, sem aceitar autoria do corpo ou de cabecalhos do cliente. DTO, OpenAPI e guias
incluem o campo; author null sinaliza exclusivamente legado com autoria desconhecida.
Testes cobrem autor persistido, legado, rollback, identidade e tentativas de fornecer
outro autor, alem do fluxo completo protegido por Basic/CSRF. Autoria e snapshot
da conta, nao prova de pessoa fisica; gestao dinamica de contas nao foi adicionada.

A verificacao de upgrade usa um schema novo no TEST_DB isolado: aplica V1-V4,
insere nota legada, aplica V5 e confere preservacao de ID, conteudo e data com
author null. Nao usa clean/drop nem apaga tabelas; o CI descarta o banco ao terminar.

Consulta de identidade aprovada no CI 50800801382: Maven verify completo,
124 testes, PostgreSQL 18.7 isolado e empacotamento. A autoria segue com
verificacao propria antes da publicacao em main.

Em 2026-12-22, main a461ccb e CI 50801605525 aprovados (129 testes).
Checkout Linux existente limpo reutilizado apos fetch/ff-only; Windows preservado.
Primeira entrega operacional: Actuator health publico e minimo, demais caminhos
de gestao negados, encerramento gracioso. Testes passam pela cadeia real de seguranca.
Proxima parte: imagem Java 21 nao-root, Compose PostgreSQL isolado e smoke no CI.

Segunda entrega de 2026-12-22: Dockerfile multi-stage com wrapper/Java 21 e JRE
nao-root, Compose PostgreSQL 18.7 sem porta externa e volume persistente.
CI acrescenta smoke de container em projeto/volume unicos: UID, autenticacao,
saude publica minima, indisponibilidade/recuperacao real do banco e limpeza final.
Ambiente local sem Docker; nao declarar imagem validada sem esse CI aprovado.
Guia OPERATIONS.md documenta configuracao, persistencia e limites de implantacao.

Primeiro smoke iniciou a imagem mas rejeitou o corpo de saude esperado. Main
permanece inalterada; diagnostico do status/corpo publico adicionado antes de retentar.

Diagnostico confirmou grupos liveness/readiness automaticos no container. Probes
automaticas desabilitadas explicitamente para manter contrato publico somente status;
teste reforcado para rejeitar groups. CI completo e smoke precisam passar novamente.

Em 2026-12-23, main 20bb6c7 e CI 51059206681 aprovados: 130 testes e smoke
real de container. Checkout Linux limpo reutilizado apos fetch/ff-only; Windows preservado.
Primeira entrega: CLI Python de pg_dump custom e restore somente em banco restore_*
novo; sem clean/drop ou overwrite. Smoke do CI compara dados, autoria, historico,
migrations e sequencia restaurados, verifica recusas e preservacao da origem.
Backups ignorados no Git/contexto Docker; guia documenta protecao e limites.
Proxima parte: limites de memoria/CPU/processos do Compose com verificacao real.

Segunda entrega: limites reais de memoria/CPU/PIDs/swap no Compose (app 1 GiB/1,5 CPU,
db 512 MiB/1 CPU). Smoke inspeciona HostConfig e executa o fluxo operacional sob
os limites. Valores iniciais locais, sem alegacao de dimensionamento por carga.
Confirmar CI completo de recuperacao e limites antes de publicar; proxima prioridade
apos operacao local: indicadores operacionais, mantendo TLS/backup externo como limites.

Em 2026-12-24, main 607a557 e CI 51333451940 aprovados: 130 testes,
backup/restore e limites reais. Checkout Linux limpo reutilizado; Windows preservado.
Indicadores primeira parte: GET /api/reports/summary com contagens por status e
severidade, zeros para grupos ausentes, filtro opcional por servico. Consulta SQL
agregada unica; acesso VIEWER/OPERATOR. Proxima parte: duracoes de resolucao.

Segunda parte: GET /api/reports/resolution calcula count/media/min/max de segundos
entre criacao e resolvedAt para RESOLVED/CLOSED com intervalo nao negativo.
Sem amostras: zero e duracoes null. Filtro por servico igual ao summary. SQL agregado,
sem carregar entidades; testes usam timestamps persistidos controlados, CLOSED,
fracao, exclusao de intervalos invalidos, acesso real e contrato OpenAPI atualizado.
Limitacao: datas locais sem fuso, sem janela temporal/SLA. Proxima evolucao: filtros
temporais dos indicadores e agrupamento por servico, com limites de cardinalidade.

Em 2026-12-25, main 234b977 e CI 51585944686 aprovados (136 testes e smoke).
Checkout Linux limpo reutilizado apos fetch/ff-only; Windows preservado.
Primeira entrega: janelas opcionais createdFrom inclusivo / createdBefore exclusivo
na criacao, compartilhadas por summary/resolution; validacao estrita ISO local
sem offset e inicio < fim. Testes reais verificam fronteiras e erros HTTP.

Segunda entrega de 2026-12-25: GET /api/reports/services com grupos exatos,
paginacao limitada a 100, totais de grupos filtrados e ordenacao total DESC/nome C ASC.
Count e pagina compartilham repeatable-read. Filtros temporais/servico reutilizados;
media segue elegibilidade da resolucao. Testes cobrem desempate, grupos por caixa,
fronteiras, totais, paginas vazias, limites e autenticacao HTTP real.
Proxima prioridade: avaliar indices com EXPLAIN e dados representativos antes de
ampliar consultas; continuam limites de datas locais e ausencia de regras SLA.

Em 2026-12-26, main 5e44bd8 e CI 51786025939 aprovados (141 testes e smoke).
Checkout Linux limpo reutilizado apos fetch/ff-only; Windows preservado.
Primeira entrega: experimento EXPLAIN com 100 mil linhas sinteticas/mil servicos,
tabela temporaria isolada e comparacao de indice candidato (lower(servico),created_at).
Planos JSON publicados como artefato; resultados antes/depois devem ser identicos.
Nao adicionar indice real sem conferir medicao; sem alegacao de benchmark de producao.

O primeiro CI do experimento passou 141 testes Java, mas revelou JSON multilinha
no psql. A captura agora serializa jsonb compacto por linha; o smoke preserva
a excecao original mesmo quando o subprocesso nao capturou stderr. Revalidar
o experimento completo antes de decidir a migracao de indice.

Experimento corrigido aprovado no CI 51948026034: 141 testes e smoke completos.
Seq Scan custo 5227,52/3226 blocos locais; candidato Bitmap custo 35,69/11 blocos,
mesmos oito resultados. Medicao sintetica, sem garantia de tempo em producao.
Entrega seguinte: V6 cria indice nao unico (lower(affected_service),created_at).
Upgrade V5-V6 testado em schema novo com dados existentes e servicos de caixas
variadas; teste anterior fixa explicitamente sua fronteira V4-V5. Documentacao
registra bloqueio de escritas da construcao comum e limites do experimento.
Confirmar CI completo antes da publicacao; proximo passo: seletividade menor e
custo de escrita antes de adicionar indices, sem inventar regra SLA/fuso.

Em 2026-12-27, main cc47c73 e CI 51948721552 confirmados aprovados (142 testes
Java, smoke e planos). Checkout Linux existente limpo reutilizado apos fetch/ff;
Windows ausente preservado. Sem commits do dia antes de iniciar.
Primeira entrega: matriz EXPLAIN com cinco cenarios e distribuicao enviesada
(50 mil linhas no servico frequente, 500 servicos raros), status/severidades
variados. Agregados devem ser iguais antes/depois; planos amplos nao sao forcados
a usar indice. Proxima parte: custo de escrita/tamanho do indice em dados isolados.

Segunda entrega de 2026-12-27: experimento de escrita logged em schema UUID dentro
de transacao com rollback, executado somente no Compose descartavel do smoke.
Compara 10 mil INSERTs e UPDATE de 100 linhas, com PK/unique/checks iguais, com e
sem indice V6. Captura EXPLAIN WAL/BUFFERS/tempo e tamanho de tabela/indices;
confere dados exatos iguais, cardinalidade e remocao do schema. Nenhum novo indice
real nem migration. Testes Python verificam rejeicao de resultados invalidos;
persistencia continua dependendo do PostgreSQL real no CI. Limitacoes de cache,
ordem, WAL agregado, durabilidade e carga sintetica documentadas. Proximo passo:
retomar indicadores uteis de backlog/idade, sem adotar SLA ou fuso implicitamente.

Matriz da primeira entrega aprovada no CI 52108495001: 142 testes Java, 5 Python,
smoke completo e cinco agregados preservados. Indice usado nos filtros raros;
servico frequente, janela isolada e consulta geral mantiveram Seq Scan.

Em 2026-12-28, main d689c34 e CI 52109168151 confirmados aprovados: 142 testes
Java, 11 Python e smoke completo. Checkout Linux limpo reutilizado apos fetch/ff;
Windows indisponivel preservado; nenhum commit do dia antes de iniciar.
Primeira entrega: GET /api/reports/backlog conta estados atuais ainda nao resolvidos
(OPEN/INVESTIGATING/IDENTIFIED/MONITORING), com mapas completos de status/severidade
e mesmos filtros de servico/criacao. RESOLVED/CLOSED sempre excluidos pelo estado,
nao por resolvedAt. Consulta unica e somente leitura; OpenAPI/guia e testes reais
cobrem estados, filtros/fronteiras, zeros, preservacao e acesso das duas contas.
Proxima parte: idade do backlog com referencia local explicita, sem pressupor SLA.

Segunda entrega de 2026-12-28: GET /api/reports/backlog-age calcula media/min/max
em segundos locais, com asOf explicito obrigatorio (0001-9999, microssegundos,
sem offset). Seleciona estados atuais do backlog criados ate a referencia, inclui
idade zero e exclui futuras; eligibleCount pode diferir do backlog total. Amostra
vazia retorna zero/null. Mesmos filtros; consulta unica sem alterar linhas.
Testes reais cobrem todos os estados, fracao, limite de microssegundo, referencia,
janela, zeros, preservacao, autenticacao e erros JSON. OpenAPI e guias acompanham.
Nao e snapshot historico, conversao de fuso ou SLA. Proximo passo: lista limitada
dos incidentes mais antigos para transformar o indicador em fila de triagem.

Contagem do backlog aprovada no CI 52296545883: 145 testes Java, 11 Python,
empacotamento e smoke completos com PostgreSQL 18.7 isolado. Idade segue com
validacao propria antes de publicar as duas entregas na main.

Em 2026-12-29, main 96bf3d6 e CI 52297479663 confirmados aprovados: 149 testes
Java, 11 Python e smoke completo. Checkout Linux existente limpo apos fetch/ff;
Windows ausente preservado; zero commits do dia antes da edicao.
Primeira entrega: GET /api/reports/backlog-oldest lista ate 100 incidentes atuais
ainda nao resolvidos, ordem createdAt/id ASC, idade por referencia asOf explicita.
Reutiliza validacao de referencia/filtros; uma consulta limitada, sem total/cursor.
Testes reais verificam todos os estados, fronteiras, desempate, limite efetivo,
preservacao e acesso das duas contas. OpenAPI/guia acompanham a entrega.
Proxima parte: filtros de severidade e idade minima para focar a triagem.

Segunda entrega de 2026-12-29: fila aceita severity (enum exato) e minAgeSeconds
inteiro nao negativo, padrao zero. Filtros AND aplicados no SQL antes do limite;
limiar inclusivo usa segundos numericos exatos sem subtrair intervalo enorme de
asOf. Testes reais cobrem fronteiras de microssegundo, ordenacao/limite apos filtro,
combinacao com servico/janela, zeros, Long.MAX_VALUE, erros HTTP e preservacao.
Sem prioridade automatica por severidade ou SLA. Proximo passo: avaliar o plano
real desta nova consulta antes de considerar outro indice ou paginacao por cursor.

Fila inicial aprovada no CI 52521928991: 153 testes Java, 11 Python, Maven verify
completo e smoke real PostgreSQL/Docker. Filtros seguem com CI proprio antes de
publicar as duas entregas na main.

Em 2026-12-30, main 506b0ac e CI 52523041487 confirmados aprovados (156 testes
Java, 11 Python e smoke completo). Checkout Linux limpo reutilizado apos fetch/ff;
Windows ausente preservado; nenhum commit do dia antes de editar.
Primeira entrega: EXPLAIN da fila em cinco cenarios, comparando idade numerica com
corte equivalente em created_at. Usa PK/unique/V6 temporarios e 100 mil linhas,
confere toda a fila ordenada/limitada e publica SQL/planos JSON. Int64 maximo usa
fallback numerico; nenhum novo indice real. Testes Python conferem rejeicao de
matriz incompleta, ordem diferente e cobertura vazia. Aplicar corte na API somente
apos conferir os resultados e preservar extremos/fronteiras de microssegundo.

Experimento aprovado no CI 52750979131: 156 testes Java, 16 Python e smoke.
Fila rara/janela/200 dias: custo estimado 247,29->51,16 e blocos locais 72->16,
mesmos nove itens. Consulta ampla manteve Seq Scan/3283 blocos; sem promessa de
producao. Segunda entrega: corte por created_at quando Java representa ano >=0001;
overflow ou ano anterior preserva predicado numerico. Sem migration/indice novo.
Testes reais comparam IDs/ordem/idades com SQL anterior e validam anos 0001/9999,
microssegundos e Long.MAX_VALUE. Fixture ano9999 usa rollback para nao interferir
na ordenacao global de outros testes. Proximo passo: paginacao por cursor da fila
apenas se houver necessidade de consultar alem dos primeiros 100 incidentes.

Em 2026-12-31, main ffb072a e CI 52752318526 confirmados aprovados (158 testes
Java, 16 Python e smoke completo). Checkout Linux limpo apos fetch/ff, Windows
preservado indisponivel; nenhum commit do dia antes de editar.
Primeira entrega: fila aceita afterCreatedAt/afterId juntos, posicao exclusiva
na ordem createdAt/id ASC, sem offset e mantendo filtros/limite. UUID canonico e
data local microssegundos validados; nao exige que o incidente ainda exista.
Testes reais percorrem 205 itens com datas empatadas, cruzam filtros, mudancas de
estado/insercao anterior e validam HTTP/seguranca. Nao e snapshot nem posicao
vinculada aos filtros. Proxima parte: sinalizar mais resultados e proxima posicao.

Segunda entrega de 2026-12-31: resposta da fila acrescenta hasMore e nextAfterCreatedAt/
nextAfterId. Uma consulta busca limit+1 (maximo 101), devolve ate limit e posiciona
a continuacao no ultimo item devolvido, nao no extra. Final/vazio retorna false/null,
inclusive pagina cheia sem outro item. Testes reais cobrem empate, limite 100,
filtros antes do sinal e navegacao HTTP usando campos recebidos pelas duas contas.
Contrato aditivo, sem total/snapshot. Proximo passo: medir planos de paginas profundas
com cursor antes de considerar indice adicional; sem garantir desempenho por suposicao.

Continuacao inicial aprovada no CI 52965265733: 162 testes Java, 16 Python,
empacotamento e smoke completos com PostgreSQL isolado. Metadados de proxima pagina
seguem com CI proprio antes de publicar as duas entregas na main.

Em 2027-01-01, main 81c8f8f e CI 52966177981 aprovados (165 Java, 16 Python
e smoke). Checkout Linux limpo reutilizado apos fetch/ff, Windows preservado.
Primeira entrega: medicao de paginas 0/1000/20000 com datas empatadas, offset versus
cursor e 21 itens iguais (inclui lookahead). Objetos temporarios, sem novo indice
real ou garantia de desempenho. Proxima parte: robustez das datas dos filtros.

Segunda entrega de 2027-01-01: valida anos 0001-9999 em todos os filtros temporais
dos indicadores antes do JDBC, evitando erro de banco para anos expandidos.
Testes HTTP percorrem seis rotas e os dois limites; teste PostgreSQL aceita
fronteiras suportadas. Proximo passo: conferir planos profundos antes de indice.

Em 2027-01-02, main 934c28b e CI 53139425781 aprovados (167 Java, 20 Python).
Checkout Linux existente limpo apos fetch/ff; Windows preservado. Primeira entrega:
mede candidato parcial created_at/id para backlog nas paginas profundas com campos
reais, comparando indices atuais/candidato e escrita logged V6/V6+candidato.
Dados e ordem iguais, rollback e artefatos; avaliar antes de migration.

Experimento aprovado no CI 53297760256: cursor profundo 6567->25 blocos locais,
filas iguais; WAL insercao 5513125->6354425, indices 1409024->1835008 bytes.
Segunda entrega: V7 indice parcial created_at/id para quatro estados do backlog,
com upgrade V6-V7 testado sem alterar dados/constraints existentes. V6 preservada.
Construcao bloqueia escritas, exige planejamento em bases grandes. Sem promessa
universal de latencia. Proximo passo: verificar plano JDBC parametrizado e revisitar
custos de transicoes de estado sob carga representativa antes de mais indices.
