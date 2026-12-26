"""CI-only synthetic EXPLAIN experiment. Writes only session-local temporary objects."""
import argparse
import json
from pathlib import Path
import subprocess

QUERY = """select status,severity,count(*) as amount from report_probe
where lower(affected_service)=lower('Service-042')
and created_at >= timestamp '2025-06-01' and created_at < timestamp '2025-07-01'
group by status,severity"""

def sample(stage):
    return f"""select json_build_object('stage','{stage}','postgres',current_setting('server_version'),
    'plan',pg_temp.capture_plan($query${QUERY}$query$),
    'rows',(select coalesce(json_agg(r order by status,severity),'[]') from ({QUERY}) r))::jsonb::text;"""

SQL = """
CREATE TEMP TABLE report_probe (LIKE incidents INCLUDING DEFAULTS INCLUDING CONSTRAINTS);
INSERT INTO report_probe (id,code,title,description,severity,status,affected_service,created_at,updated_at)
SELECT ('00000000-0000-0000-0000-'||lpad(i::text,12,'0'))::uuid,
       'PROBE-'||i,'Synthetic probe',repeat('x',128),'P2_HIGH','OPEN',
       'Service-'||lpad((i%1000)::text,3,'0'),
       timestamp '2025-01-01' + (i%365)*interval '1 day' + (i%86400)*interval '1 second',
       timestamp '2025-01-01'
FROM generate_series(1,100000) i;
ANALYZE report_probe;
CREATE FUNCTION pg_temp.capture_plan(query text) RETURNS json LANGUAGE plpgsql AS $$
DECLARE result json;
BEGIN EXECUTE 'EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) ' || query INTO result; RETURN result; END $$;
""" + sample('baseline') + """
CREATE INDEX probe_service_created ON report_probe (lower(affected_service),created_at);
ANALYZE report_probe;
""" + sample('candidate')

def nodes(plan):
    yield plan
    for child in plan.get('Plans', []):
        yield from nodes(child)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project', required=True)
    args = parser.parse_args()
    output = subprocess.run(['docker','compose','-p',args.project,'exec','-T','db',
                             'psql','-X','-qAt','-v','ON_ERROR_STOP=1','-U','incidenthub','-d','incidenthub'],
                            input=SQL,text=True,capture_output=True,check=True).stdout
    results = [json.loads(line) for line in output.splitlines() if line.startswith('{')]
    assert len(results) == 2, output
    before, after = results
    assert before['rows'] == after['rows'] and before['rows'], 'Result mismatch or empty sample'
    assert any(n.get('Index Name') == 'probe_service_created' for n in nodes(after['plan'][0]['Plan']))
    payload = {'syntheticRows':100000,'services':1000,'query':QUERY,'results':results}
    target = Path('target/report-plan-probe.json')
    target.parent.mkdir(exist_ok=True)
    target.write_text(json.dumps(payload,indent=2)+'\n')
    for result in results:
        root = result['plan'][0]['Plan']
        scans = [n['Node Type'] for n in nodes(root) if 'Scan' in n['Node Type']]
        print('Plan probe:',result['stage'],'scans=',scans,'cost=',root['Total Cost'],
              'localBlocks=',root.get('Local Hit Blocks',0)+root.get('Local Read Blocks',0),
              'executionMs=',result['plan'][0]['Execution Time'],'rows=',result['rows'])
    print('Report plan probe passed: identical results; candidate index selected on synthetic data')

if __name__ == '__main__':
    main()
