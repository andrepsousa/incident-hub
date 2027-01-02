"""CI-only logged write experiment; every synthetic schema/table is rolled back."""
import argparse
import json
from pathlib import Path
import subprocess
import uuid


def experiment_sql(schema, triage_index=False):
    # Schema is generated internally, never supplied by a caller.
    tables = {stage: schema + '.' + stage for stage in ('baseline', 'candidate')}
    setup = '\n'.join(f'''CREATE TABLE {table} (LIKE incidents INCLUDING DEFAULTS INCLUDING CONSTRAINTS);
ALTER TABLE {table} ADD PRIMARY KEY (id), ADD UNIQUE (code);'''
                      for table in tables.values())
    statements = []
    for operation in ('insert', 'update'):
        for stage, table in tables.items():
            if operation == 'insert':
                query = f'''INSERT INTO {table}
(id,code,title,description,severity,status,affected_service,created_at,updated_at)
SELECT ('00000000-0000-0000-0000-'||lpad(i::text,12,'0'))::uuid,
'WRITE-'||i,'Synthetic write',repeat('x',128),'P2_HIGH','OPEN','Service-'||(i%100),
timestamp '2025-01-01' + i*interval '1 second',timestamp '2025-01-01'
FROM generate_series(1,10000) i'''
            else:
                query = f"UPDATE {table} SET status='INVESTIGATING',updated_at=timestamp '2025-01-02' WHERE affected_service='Service-42'"
            statements.append(f"INSERT INTO measured VALUES ('{stage}','{operation}',pg_temp.write_plan($query${query}$query$));")
    stats = ','.join(f"""'{stage}',jsonb_build_object('rows',(select count(*) from {table}),
'updatedRows',(select count(*) from {table} where status='INVESTIGATING'),
'tableBytes',pg_table_size('{table}'::regclass),'indexesBytes',pg_indexes_size('{table}'::regclass),
'logged',(select relpersistence='p' from pg_class where oid='{table}'::regclass))"""
                     for stage, table in tables.items())
    candidate_indexes = f"CREATE INDEX write_service_created ON {tables['candidate']} (lower(affected_service),created_at);"
    if triage_index:
        candidate_indexes += f"CREATE INDEX baseline_service_created ON {tables['baseline']} (lower(affected_service),created_at);"
        candidate_indexes += f"CREATE INDEX write_backlog_created_id ON {tables['candidate']}(created_at,id) WHERE status in ('OPEN','INVESTIGATING','IDENTIFIED','MONITORING');"
    return f"""BEGIN;
SET LOCAL statement_timeout='60s';
CREATE SCHEMA {schema};
{setup}
{candidate_indexes}
CREATE TEMP TABLE measured(stage text,operation text,plan json);
CREATE FUNCTION pg_temp.write_plan(query text) RETURNS json LANGUAGE plpgsql AS $$
DECLARE result json;
BEGIN EXECUTE 'EXPLAIN (ANALYZE, BUFFERS, WAL, FORMAT JSON) ' || query INTO result; RETURN result; END $$;
{chr(10).join(statements)}
SELECT jsonb_build_object('postgres',current_setting('server_version'),
'plans',(select json_agg(m order by operation,stage) from measured m),
'stats',jsonb_build_object({stats}),
'equalRows',not exists(
    (select * from {tables['baseline']} except all select * from {tables['candidate']})
    union all
    (select * from {tables['candidate']} except all select * from {tables['baseline']})
))::text;
ROLLBACK;
SELECT jsonb_build_object('schemaRemoved',not exists(select 1 from pg_namespace where nspname='{schema}'))::text;
"""


def validate(payload, cleanup):
    assert cleanup == {'schemaRemoved': True}, 'Probe schema was not rolled back'
    assert payload['equalRows'], 'Different persisted rows after the same writes'
    for stage in ('baseline', 'candidate'):
        stats = payload['stats'][stage]
        assert stats['logged'] and stats['rows'] == 10000 and stats['updatedRows'] == 100, stats
    assert payload['stats']['candidate']['indexesBytes'] > payload['stats']['baseline']['indexesBytes']
    plans = {(p['stage'], p['operation']): p for p in payload['plans']}
    assert len(plans) == len(payload['plans']) == 4
    for stage in ('baseline', 'candidate'):
        for operation in ('insert', 'update'):
            root = plans[(stage, operation)]['plan'][0]['Plan']
            assert root['WAL Bytes'] > 0, 'Expected WAL from logged writes'
    # No relative timing/WAL threshold: cache, HOT, page splits and FPI change results.


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project', required=True)
    parser.add_argument('--triage-index', action='store_true')
    args = parser.parse_args()
    if not args.project.startswith('incidenthub-smoke-'):
        parser.error('Only the disposable incidenthub-smoke-* Compose project is supported')
    schema = 'write_probe_' + uuid.uuid4().hex
    output = subprocess.run(['docker','compose','-p',args.project,'exec','-T','db',
                             'psql','-X','-qAt','-v','ON_ERROR_STOP=1','-U','incidenthub','-d','incidenthub'],
                            input=experiment_sql(schema,args.triage_index),text=True,capture_output=True,check=True).stdout
    records = [json.loads(line) for line in output.splitlines() if line.startswith('{')]
    assert len(records) == 2, 'Expected measurement and rollback confirmation'
    payload, cleanup = records
    validate(payload, cleanup)
    payload['cleanup'] = cleanup
    target = Path('target/triage-index-write-probe.json' if args.triage_index else 'target/index-write-probe.json')
    target.parent.mkdir(exist_ok=True)
    target.write_text(json.dumps(payload,indent=2)+'\n')
    for result in payload['plans']:
        plan = result['plan'][0]
        print('Write probe:',result['stage'],result['operation'],'executionMs=',plan['Execution Time'],
              'walBytes=',plan['Plan']['WAL Bytes'])
    print('Write probe sizes:',json.dumps(payload['stats'],sort_keys=True))
    print('Index write probe passed: equal logged rows; WAL captured; schema rolled back')


if __name__ == '__main__':
    main()
