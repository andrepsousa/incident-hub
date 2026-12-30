"""CI-only: compare actual triage predicates on session-local synthetic rows/indexes."""
import argparse
from datetime import datetime, timedelta
import json
from pathlib import Path
import subprocess
from report_plan_probe import FIXTURE_SQL, nodes

REFERENCE = datetime(2025, 12, 31, 12, 0, 0, 123456)
SCENARIOS = {
    'rare_zero': dict(service='Service-042', age=0, limit=20),
    'rare_aged': dict(service='Service-042', age=200*86400, limit=20, severity='P3_MEDIUM',
                      created_from='2025-05-01T00:00:00', created_before='2025-12-31T00:00:00'),
    'common_aged': dict(service='Shared-Service', age=200*86400, limit=20, severity='P3_MEDIUM'),
    'all_aged': dict(age=200*86400, limit=100),
    'huge_age': dict(age=9223372036854775807, limit=20),
}


def query(scenario, variant):
    ref = REFERENCE.isoformat()
    predicates = ["status in ('OPEN','INVESTIGATING','IDENTIFIED','MONITORING')"]
    if 'service' in scenario:
        predicates.append("lower(affected_service)=lower('"+scenario['service']+"')")
    if 'severity' in scenario:
        predicates.append("severity='"+scenario['severity']+"'")
    if 'created_from' in scenario:
        predicates.append("created_at >= timestamp '"+scenario['created_from']+"'")
    if 'created_before' in scenario:
        predicates.append("created_at < timestamp '"+scenario['created_before']+"'")
    try:
        cutoff = REFERENCE - timedelta(seconds=scenario['age'])
    except OverflowError:
        cutoff = None
    if variant == 'cutoff' and cutoff is not None:
        predicates.append("created_at <= timestamp '"+cutoff.isoformat()+"'")
    else:
        predicates += ["created_at <= timestamp '"+ref+"'",
                       "extract(epoch from (timestamp '"+ref+"'-created_at)) >= "+str(scenario['age'])]
    return ("select id,code,title,severity,status,affected_service,created_at,extract(epoch from (timestamp '"
            +ref+"'-created_at)) as age_seconds from report_probe where "+' and '.join(predicates)
            +' order by created_at asc,id asc limit '+str(scenario['limit']))


def experiment_sql():
    sql = FIXTURE_SQL + """
ALTER TABLE report_probe ADD PRIMARY KEY (id), ADD UNIQUE (code);
CREATE INDEX probe_service_created ON report_probe (lower(affected_service),created_at);
ANALYZE report_probe;
"""
    for name, scenario in SCENARIOS.items():
        for variant in ('numeric', 'cutoff'):
            statement = query(scenario, variant)
            sql += f"""select json_build_object('scenario','{name}','variant','{variant}',
'plan',pg_temp.capture_plan($query${statement}$query$),
'rows',(select coalesce(json_agg(r order by created_at,id),'[]') from ({statement}) r))::jsonb::text;
"""
    return sql


def validate(results):
    pairs = {(r['scenario'],r['variant']):r for r in results}
    assert len(results) == len(pairs) == 2*len(SCENARIOS), 'Incomplete or duplicate matrix'
    for name, scenario in SCENARIOS.items():
        before, after = (pairs[(name,variant)] for variant in ('numeric','cutoff'))
        assert before['rows'] == after['rows'], 'Different ordered triage rows: '+name
        assert len(before['rows']) <= scenario['limit']
        assert bool(before['rows']) == (name != 'huge_age'), 'Unexpected fixture coverage: '+name
    # Scan choices and relative cost/time remain observations, never forced thresholds.


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project',required=True)
    args = parser.parse_args()
    output = subprocess.run(['docker','compose','-p',args.project,'exec','-T','db',
                             'psql','-X','-qAt','-v','ON_ERROR_STOP=1','-U','incidenthub','-d','incidenthub'],
                            input=experiment_sql(),text=True,capture_output=True,check=True).stdout
    results = [json.loads(line) for line in output.splitlines() if line.startswith('{')]
    validate(results)
    payload = dict(reference=REFERENCE.isoformat(),scenarios=SCENARIOS,results=results,
                   queries={name:{v:query(s,v) for v in ('numeric','cutoff')} for name,s in SCENARIOS.items()})
    target = Path('target/triage-plan-probe.json')
    target.parent.mkdir(exist_ok=True)
    target.write_text(json.dumps(payload,indent=2)+'\n')
    for result in results:
        root = result['plan'][0]['Plan']
        print('Triage plan:',result['scenario'],result['variant'],
              'scans=',[n['Node Type'] for n in nodes(root) if 'Scan' in n['Node Type']],
              'cost=',root['Total Cost'],'blocks=',root.get('Local Hit Blocks',0)+root.get('Local Read Blocks',0),
              'executionMs=',result['plan'][0]['Execution Time'],'rows=',len(result['rows']))
    print('Triage plan probe passed: five scenarios preserve exact ordered limited rows')


if __name__ == '__main__':
    main()
