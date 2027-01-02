# Medir o filtro de indicadores

O CI executa `scripts/report_plan_probe.py --project PROJETO` dentro do projeto
Compose descartável já iniciado pelo smoke. Não execute contra produção.
O experimento cria somente tabela/função temporárias na mesma sessão PostgreSQL,
com 100 mil incidentes sintéticos, mil serviços e datas distribuídas em 365 dias.
Usa o formato da tabela real (sem índices), ANALYZE e EXPLAIN ANALYZE/BUFFERS JSON.

Compara o mesmo agregado por status/severidade, filtrado por serviço (lower) e
janela de criação, antes/depois de um índice candidato em lower(affected_service),
created_at. Confere igualdade dos resultados e uso do índice na amostra seletiva.
Registra planos, custos, blocos e tempos no artefato report-query-plans do CI.
Não há gate de milissegundos: cache, hardware e amostragem alteram medições.

Dados são sintéticos, sem concorrência de produção ou custo de escrita medido.
A conclusão se limita a esse filtro seletivo; não prova melhoria para relatórios
sem filtro, ordenação por agregado, paginação profunda ou outras distribuições.
Uma migration só deve ser adicionada após examinar os resultados do experimento.

## Resultado e índice V6

CI [51948026034](https://github.com/andrepsousa/incident-hub/actions/runs/51948026034),
PostgreSQL 18.7, em 2026-12-26:

| Plano | Custo estimado total | Blocos locais lidos/encontrados | Execução observada |
| --- | ---: | ---: | ---: |
| Seq Scan | 5227,52 | 3226 | 17,937 ms |
| Bitmap Heap/Index Scan | 35,69 | 11 | 0,085 ms |

Os dois retornaram oito incidentes OPEN/P2_HIGH. Blocos são os contadores do nó
raiz, sem somar novamente os filhos; são locais porque a tabela é temporária.
Tempos são uma observação, não garantia nem meta de produção. O ensaio não mede
WAL, escrita, concorrência ou tamanhos de dados reais.

A V6 adiciona `idx_incidents_service_created` em
`(lower(affected_service), created_at)`, não único. Atende igualdade de serviço
ignorando caixa seguida de intervalo de criação, como usado nos indicadores.
Não otimiza por si só o agrupamento/ordenação dos relatórios sem filtro seletivo.
O otimizador continua livre para preferir varredura sequencial em tabelas pequenas.
O teste de upgrade V5→V6 confere os dados existentes, as chaves e a validade do
índice e aceita serviços repetidos com caixas diferentes após a migração.

A migration usa CREATE INDEX comum dentro da transação Flyway. A construção
bloqueia escritas na tabela; em bases grandes, planeje janela de manutenção antes
de iniciar a nova versão. Considere tamanho, custo de escrita e plano real do
ambiente antes de adotar implantação online com migração própria concorrente.
Próximo passo: medir cenários menos seletivos e custo de inserção antes de criar
novos índices; SLA ainda requer definição de calendário e fuso horário.

## Matriz de seletividade (2026-12-27)

O experimento agora distribui os mesmos 100 mil registros entre 500 serviços de
100 linhas e um serviço frequente de 50 mil linhas, com quatro severidades e seis
status. Compara cinco consultas antes/depois do índice: serviço raro com janela,
serviço raro sem janela, serviço frequente, somente janela e sem filtros.
Confere os agregados inteiros, não apenas totais; verifica também os totais de
100 mil linhas e 50 mil para o serviço frequente. Planos amplos ficam livres para
usar leitura sequencial: nenhuma asserção força índice ou tempo para esses casos.
Os números anteriores continuam sendo um resultado histórico da amostra uniforme,
não devem ser comparados como se viessem da nova distribuição.

## Escrita e espaço (2026-12-27)

`scripts/index_write_probe.py` é chamado apenas pelo smoke e aceita somente o
prefixo de projeto Compose descartável `incidenthub-smoke-*`. Nunca execute esses
experimentos em dados reais. Dentro de uma única transação, cria um schema UUID
com duas tabelas **logged** vazias com o formato, checks, PK e unicidade de código
dos incidentes. A candidata recebe também o índice de serviço/criação da V6.
Nenhum dado nem índice da tabela real é alterado. Ambas recebem exatamente os
mesmos 10 mil incidentes sintéticos e uma atualização de status/data em 100 deles.

EXPLAIN ANALYZE/BUFFERS/WAL captura cada INSERT e UPDATE executado; tamanhos são
lidos com pg_table_size/pg_indexes_size. O teste confere contagens, igualdade exata
das linhas por EXCEPT ALL nos dois sentidos, relações logged, WAL e espaço adicional
dos índices. ROLLBACK remove o schema/tabelas; a mesma sessão verifica a remoção.
Erro SQL encerra a conexão com rollback; o volume Compose inteiro também é
removido no finally do smoke. O artefato JSON inclui planos, tamanhos e cleanup.

Não há limite relativo de tempo/WAL nem conclusão de capacidade. A ordem fixa
baseline/candidata, cache, HOT, FPI, page splits, constraints e durabilidade do host
afetará os resultados. WAL inclui manutenção de tabela e de todos os índices,
não representa exclusivamente o índice V6. O ensaio mede inserção em tabelas
vazias e uma atualização curta, sem concorrência, latência HTTP, fsync por commit,
retenção, VACUUM ou base madura. Rollback descarta os dados, mas WAL já gerado
continua consumindo recursos do ambiente descartável. Números não são previsões
de produção nem justificativa automática para criar/remover índices.

A matriz foi aprovada no CI [52108495001](https://github.com/andrepsousa/incident-hub/actions/runs/52108495001).
Na amostra enviesada, a candidata usou Index Scan no serviço/janela (11 blocos)
e Bitmap no serviço raro sem janela (104). Serviço frequente, somente janela e
sem filtros continuaram usando Seq Scan (3283 blocos), com agregados preservados.
Isso delimita o alcance da V6 e não indica necessidade de outro índice.

## Predicado de idade na fila (2026-12-30)

O CI acrescenta `triage_plan_probe.py`: mesma forma de SELECT/campos/ordem/limite
da fila atual, na tabela temporária de 100 mil incidentes com distribuição
enviesada. PK, unicidade de código e índice V6 são recriados apenas nessa tabela.
Compara o predicado numérico de idade com um corte equivalente em `created_at`:
serviço raro sem limiar, raro com janela/severidade/200 dias, frequente com
severidade/200 dias, sem serviço/200 dias e int64 máximo (fallback numérico).
Confere a lista completa ordenada e limitada, inclusive idades, em cada par.
O JSON salva consultas e planos; não força scan, custo ou tempo específico.

A referência é local e fixa, sem conversão de fuso. O corte só é candidato quando
representável; casos extremos preservam o predicado numérico. O ensaio é sintético
e sem concorrência/escrita. Não adiciona índice real nem demonstra capacidade de
produção. Examine os planos antes de alterar a consulta da aplicação.

Resultado aprovado no CI [52750979131](https://github.com/andrepsousa/incident-hub/actions/runs/52750979131):
156 testes Java, 16 Python e smoke completos. No serviço raro com janela e 200 dias,
o plano numérico teve custo estimado 247,29 e 72 blocos locais; o corte usou Index
Scan, custo 51,16 e 16 blocos, com os mesmos nove itens. Sem serviço, ambos mantiveram
Seq Scan e 3283 blocos. Isso favorece reescrever o predicado, sem adicionar índice.
Amostra temporária, sem carga concorrente, cache controlado ou parâmetros JDBC
com plano genérico medido; não é promessa de latência/capacidade de produção.

A aplicação passa a calcular o corte local em Java e usar `created_at <= ?` quando
representável nos anos 0001–9999. Idade mínima continua inteira/inclusiva, preservando
microssegundos, idade zero e exclusão de futuras. O cálculo de idade permanece
na projeção; no caminho comum deixa de ser predicado por linha. Corte anterior ao ano 0001 ou overflow em Java usa o
predicado numérico anterior, inclusive para int64 máximo. A API, a ordem e os limites
permanecem iguais. Testes com PostgreSQL comparam IDs/ordem/idades com o SQL anterior
e verificam os extremos dos anos 0001/9999 sem contaminar outras consultas do teste.

## Paginas profundas (2027-01-01)

O CI compara offset e cursor nas profundidades 0, 1000 e 20000 sobre a mesma
tabela temporaria de 100 mil linhas, com datas empatadas por dia. Confere os 21
IDs/datas ordenados, incluindo lookahead. A fronteira e preparada fora da consulta
medida; nao se conta seu custo como custo do cursor (o cliente ja tem a posicao).
Planos/SQL ficam no artefato deep-cursor-probe.json. Usa indices atuais recriados
na tabela temporaria; nao adiciona indice real. Nao força scan nem tempo: empates
e ausencia de indice composto podem manter sort/scan amplo. Sem concorrencia,
carga JDBC generica ou garantia de latencia de producao.

## Candidato da triagem (2027-01-02)

A medicao profunda compara indices atuais e candidato parcial (created_at,id)
para os quatro estados do backlog. Agora projeta os campos reais da fila, evitando
conclusao baseada somente em index-only scan de IDs. A mesma fronteira e usada
nos dois estagios; 21 linhas ordenadas devem ser identicas em todos os pares.
O ensaio logged --triage-index compara V6 contra V6+candidato: WAL, espaco,
insercao e atualizacao OPEN->INVESTIGATING, com dados iguais e rollback.
Amostra sintetica, sem concorrencia, cache controlado ou promessa de latencia.
Nao criar migration sem revisar ganhos de leitura e custo de manutencao.

CI 53297760256 aprovado: filas iguais nos 12 planos. Cursor na posicao 20000:
indices atuais 6567 blocos/custo 9175,14; candidato 25 blocos/custo 37,10.
Offset com candidato ainda consultou 20122 blocos nessa profundidade: o indice
nao substitui a continuacao por cursor. Sao blocos locais de tabela temporaria,
nao garantia de latencia em ambiente real ou plano generico JDBC.

Escrita logged V6/V6+candidato (10 mil insercoes): WAL 5513125/6354425 bytes;
indices 1409024/1835008 bytes. Atualizacao de 100 estados: WAL 63216/71216.
Tempos observados de insercao 52/161 ms, sujeitos a cache/ordem/host; sem gate de
milissegundos. Ha custo de manutencao, inclusive por o predicado referenciar status.
A V7 acrescenta o indice parcial (created_at,id) para os quatro estados ativos,
sem remover V6. CREATE INDEX comum bloqueia escritas na construcao: em bases
grandes planeje janela de manutencao. Atualizacoes de estado mantem a participacao
no indice automaticamente. Teste de upgrade V6->V7 confere preservacao e definicao.
