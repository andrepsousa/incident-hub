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
