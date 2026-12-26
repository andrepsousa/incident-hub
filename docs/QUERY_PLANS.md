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
