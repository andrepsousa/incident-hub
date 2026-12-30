"""CI-only synthetic EXPLAIN experiment. Writes only session-local temporary objects."""
import argparse
import json
from pathlib import Path
import subprocess

AGGREGATE = 'select status,severity,count(*) as amount from report_probe '
WINDOW = "created_at >= timestamp '2025-06-01' and created_at < timestamp '2025-07-01'"
QUERIES = {
    'selective_service_window': AGGREGATE + "where lower(affected_service)=lower('Service-042') and " + WINDOW,
    'selective_service': AGGREGATE + "where lower(affected_service)=lower('Service-042')",
    'common_service': AGGREGATE + "where lower(affected_service)=lower('Shared-Service')",
    'window_only': AGGREGATE + 'where ' + WINDOW,
    'unfiltered': AGGREGATE,
}
QUERIES = {name: sql + ' group by status,severity' for name, sql in QUERIES.items()}


def sample(stage):
    return '\n'.join(f"""select json_build_object('stage','{stage}','scenario','{name}',
    'postgres',current_setting('server_version'),
    'plan',pg_temp.capture_plan($query${query}$query$),
    'rows',(select coalesce(json_agg(r order by status,severity),'[]') from ({query}) r))::jsonb::text;"""
                     for name, query in QUERIES.items())


FIXTURE_SQL = """
CREATE TEMP TABLE report_probe (LIKE incidents INCLUDING DEFAULTS INCLUDING CONSTRAINTS);
INSERT INTO report_probe (id,code,title,description,severity,status,affected_service,created_at,updated_at)
SELECT ('00000000-0000-0000-0000-'||lpad(i::text,12,'0'))::uuid,
       'PROBE-'||i,'Synthetic probe',repeat('x',128),
       (ARRAY['P1_CRITICAL','P2_HIGH','P3_MEDIUM','P4_LOW'])[1+i%4],
       (ARRAY['OPEN','INVESTIGATING','IDENTIFIED','MONITORING','RESOLVED','CLOSED'])[1+i%6],
       CASE WHEN i%1000 < 500 THEN 'Service-'||lpad((i%1000)::text,3,'0') ELSE 'Shared-Service' END,
       timestamp '2025-01-01' + (i%365)*interval '1 day' + (i%86400)*interval '1 second',
       timestamp '2025-01-01'
FROM generate_series(1,100000) i;
ANALYZE report_probe;
CREATE FUNCTION pg_temp.capture_plan(query text) RETURNS json LANGUAGE plpgsql AS $$
DECLARE result json;
BEGIN EXECUTE 'EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) ' || query INTO result; RETURN result; END $$;
"""

SQL = FIXTURE_SQL + sample('baseline') + """
CREATE INDEX probe_service_created ON report_probe (lower(affected_service),created_at);
ANALYZE report_probe;
""" + sample('candidate')


def nodes(plan):
    yield plan
    for child in plan.get('Plans', []):
        yield from nodes(child)


def validate(results):
    pairs = {(result['stage'], result['scenario']): result for result in results}
    assert len(results) == len(pairs) == 2 * len(QUERIES), 'Missing or duplicate scenarios'
    for name in QUERIES:
        before, after = (pairs[(stage, name)] for stage in ('baseline', 'candidate'))
        assert before['rows'] == after['rows'] and before['rows'], 'Result mismatch: ' + name
    selective = pairs[('candidate', 'selective_service_window')]
    assert any(n.get('Index Name') == 'probe_service_created' for n in nodes(selective['plan'][0]['Plan']))
    assert sum(row['amount'] for row in pairs[('baseline', 'unfiltered')]['rows']) == 100000
    assert sum(row['amount'] for row in pairs[('baseline', 'common_service')]['rows']) == 50000
    # Broad scenarios deliberately have no scan-type or timing assertion: the planner chooses.


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project', required=True)
    args = parser.parse_args()
    output = subprocess.run(['docker','compose','-p',args.project,'exec','-T','db',
                             'psql','-X','-qAt','-v','ON_ERROR_STOP=1','-U','incidenthub','-d','incidenthub'],
                            input=SQL,text=True,capture_output=True,check=True).stdout
    results = [json.loads(line) for line in output.splitlines() if line.startswith('{')]
    validate(results)
    payload = {'syntheticRows':100000,'distinctServices':501,'commonServiceRows':50000,
               'queries':QUERIES,'results':results}
    target = Path('target/report-plan-probe.json')
    target.parent.mkdir(exist_ok=True)
    target.write_text(json.dumps(payload,indent=2)+'\n')
    for result in results:
        root = result['plan'][0]['Plan']
        scans = [n['Node Type'] for n in nodes(root) if 'Scan' in n['Node Type']]
        print('Plan probe:',result['stage'],result['scenario'],'scans=',scans,'cost=',root['Total Cost'],
              'localBlocks=',root.get('Local Hit Blocks',0)+root.get('Local Read Blocks',0),
              'executionMs=',result['plan'][0]['Execution Time'])
    print('Report plan probe passed: five scenarios preserve results; selective candidate index selected')


if __name__ == '__main__':
    main()
