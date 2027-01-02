"""CI-only offset/keyset equivalence and plans on temporary, tied synthetic rows."""
import argparse
import json
from pathlib import Path
import subprocess
from report_plan_probe import FIXTURE_SQL, nodes

DEPTHS = (0, 1000, 20000)
BASE = "select id,code,title,severity,status,affected_service,created_at from report_probe where status in ('OPEN','INVESTIGATING','IDENTIFIED','MONITORING')"
ORDER = ' order by created_at,id'


def experiment_sql():
    sql = FIXTURE_SQL + """
UPDATE report_probe SET created_at=date_trunc('day',created_at);
ALTER TABLE report_probe ADD PRIMARY KEY(id), ADD UNIQUE(code);
CREATE INDEX probe_service_created ON report_probe(lower(affected_service),created_at);
ANALYZE report_probe;
"""
    for depth in DEPTHS:
        if depth:
            sql += f'CREATE TEMP TABLE boundary_{depth} AS '+BASE+ORDER+f' offset {depth-1} limit 1;\n'
    for stage in ('baseline','candidate'):
        if stage == 'candidate':
            sql += "CREATE INDEX probe_backlog_created_id ON report_probe(created_at,id) WHERE status in ('OPEN','INVESTIGATING','IDENTIFIED','MONITORING'); ANALYZE report_probe;"
        for depth in DEPTHS:
            for variant in ('offset','cursor'):
                query = BASE
                if variant == 'cursor' and depth:
                    query += f' and (created_at,id) > (select created_at,id from boundary_{depth})'
                query += ORDER + (f' offset {depth}' if variant == 'offset' else '') + ' limit 21'
                sql += f"""select jsonb_build_object('stage','{stage}','depth',{depth},'variant','{variant}',
    'query',$query${query}$query$,'plan',pg_temp.capture_plan($query${query}$query$),
    'rows',(select json_agg(r order by created_at,id) from ({query}) r))::text;
    """
    return sql


def validate(results):
    pairs={(r['stage'],r['depth'],r['variant']):r for r in results}
    assert len(results)==len(pairs)==4*len(DEPTHS), 'Incomplete/duplicate plans'
    for depth in DEPTHS:
        reference=pairs[('baseline',depth,'offset')]['rows']
        assert len(reference)==21
        for stage in ('baseline','candidate'):
            for variant in ('offset','cursor'):
                assert pairs[(stage,depth,variant)]['rows']==reference, 'Different ordered lookahead rows'



def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project',required=True)
    args=parser.parse_args()
    output=subprocess.run(['docker','compose','-p',args.project,'exec','-T','db','psql','-X','-qAt',
                           '-v','ON_ERROR_STOP=1','-U','incidenthub','-d','incidenthub'],
                          input=experiment_sql(),text=True,capture_output=True,check=True).stdout
    results=[json.loads(line) for line in output.splitlines() if line.startswith('{')]
    validate(results)
    Path('target').mkdir(exist_ok=True)
    Path('target/deep-cursor-probe.json').write_text(json.dumps(results,indent=2)+'\n')
    for result in results:
        root=result['plan'][0]['Plan']
        print('Deep cursor:',result['stage'],result['depth'],result['variant'],'cost=',root['Total Cost'],
              'blocks=',root.get('Local Hit Blocks',0)+root.get('Local Read Blocks',0),
              'scans=',[n['Node Type'] for n in nodes(root) if 'Scan' in n['Node Type']])
    print('Deep cursor probe passed: tied ordered rows and lookahead preserved at three depths')


if __name__=='__main__':
    main()
