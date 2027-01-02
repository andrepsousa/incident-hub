"""CI only: unique Compose project, test fixtures, disposable database/volume."""
import base64
import json
import os
from pathlib import Path
import subprocess
import time
import urllib.request
import urllib.error
import uuid
import tempfile
import sys

env = os.environ.copy()
fixtures = dict(line.split('=', 1) for line in Path('src/test/resources/application-test.properties').read_text().splitlines()
                if line.startswith('app.security.'))
for role in ('operator', 'viewer'):
    env[f'APP_{role.upper()}_USERNAME'] = fixtures[f'app.security.{role}.username']
    env[f'APP_{role.upper()}_PASSWORD_HASH'] = fixtures[f'app.security.{role}.password-hash']
env['DB_PASSWORD'] = 'container-test-only'
env['APP_PORT'] = '18080'
project = 'incidenthub-smoke-' + uuid.uuid4().hex[:12]
command = ['docker', 'compose', '-p', project]

def compose(*args):
    return subprocess.run(command + list(args), env=env, check=True, capture_output=True, text=True).stdout

def get(path, credentials=None):
    headers = {}
    if credentials:
        headers['Authorization'] = 'Basic ' + base64.b64encode(credentials.encode()).decode()
    request = urllib.request.Request('http://127.0.0.1:18080' + path, headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as error:
        return error.code, json.load(error)

try:
    compose('up', '--build', '--wait', '--wait-timeout', '240')
    container = compose('ps', '-q', 'app').strip()
    user = subprocess.check_output(['docker', 'inspect', '--format', '{{.Config.User}}', container], text=True).strip()
    assert user == '10001:10001', user
    for service, memory, cpus, pids in [('app', 1024**3, 1500000000, 256), ('db', 512*1024**2, 1000000000, 128)]:
        service_id = compose('ps', '-q', service).strip()
        settings = json.loads(subprocess.check_output(['docker', 'inspect', '--format', '{{json .HostConfig}}', service_id], text=True))
        assert settings['Memory'] == memory, service
        assert settings['MemorySwap'] == memory, service
        assert settings['NanoCpus'] == cpus, service
        assert settings['PidsLimit'] == pids, service
    print('Resource smoke passed: memory, CPU, process and swap limits enforced')
    health = get('/actuator/health')
    assert health == (200, {'status': 'UP'}), health
    assert get('/api/me')[0] == 401
    assert get('/api/me', 'operator-test:test-operator-only') == (200, {'username': 'operator-test', 'roles': ['OPERATOR']})
    def sql(database, query):
        return compose('exec', '-T', 'db', 'psql', '-X', '-v', 'ON_ERROR_STOP=1', '-U', 'incidenthub',
                       '-d', database, '-At', '-c', query).strip()

    sql('incidenthub', """INSERT INTO incidents (id,code,title,description,severity,status,affected_service,created_at,updated_at)
        VALUES ('00000000-0000-0000-0000-000000000009','BACKUP-CI','Backup probe','Recovery verification',
        'P2_HIGH','INVESTIGATING','QueueHandler',now(),now());
        INSERT INTO incident_notes (incident_id,content,created_at,author) VALUES
        ('00000000-0000-0000-0000-000000000009','Legacy note',now(),NULL),
        ('00000000-0000-0000-0000-000000000009','Authenticated note',now(),'operator-test');
        INSERT INTO incident_status_history (incident_id,from_status,to_status,changed_at) VALUES
        ('00000000-0000-0000-0000-000000000009','OPEN','INVESTIGATING',now());
        SELECT nextval('incident_code_seq');""")
    queries = ["SELECT row_to_json(i)::text FROM incidents i WHERE code='BACKUP-CI'",
               "SELECT json_agg(n ORDER BY id)::text FROM incident_notes n",
               "SELECT json_agg(h ORDER BY id)::text FROM incident_status_history h",
               "SELECT count(*) FROM flyway_schema_history WHERE success"]
    original = [sql('incidenthub', query) for query in queries]
    with tempfile.TemporaryDirectory() as directory:
        archive = str(Path(directory) / 'recovery.dump')
        cli = [sys.executable, 'scripts/database_backup.py', '--project', project]
        subprocess.run(cli + ['backup', archive], env=env, check=True)
        assert subprocess.run(cli + ['backup', archive], env=env, capture_output=True).returncode != 0
        subprocess.run(cli + ['restore', archive, 'restore_smoke'], env=env, check=True)
        assert original == [sql('restore_smoke', query) for query in queries]
        assert sql('restore_smoke', "SELECT nextval('incident_code_seq')") == '2'
        assert subprocess.run(cli + ['restore', archive, 'restore_smoke'], env=env, capture_output=True).returncode != 0
        assert original == [sql('incidenthub', query) for query in queries]
    print('Backup smoke passed: incidents, notes/authors, history, migrations and sequence restored; overwrite refused')
    subprocess.run([sys.executable, 'scripts/report_plan_probe.py', '--project', project], env=env, check=True)
    subprocess.run([sys.executable, 'scripts/index_write_probe.py', '--project', project], env=env, check=True)
    subprocess.run([sys.executable, 'scripts/triage_plan_probe.py', '--project', project], env=env, check=True)
    subprocess.run([sys.executable, 'scripts/deep_cursor_probe.py', '--project', project], env=env, check=True)
    subprocess.run([sys.executable, 'scripts/index_write_probe.py', '--project', project, '--triage-index'], env=env, check=True)
    compose('stop', 'db')
    for attempt in range(40):
        status, body = get('/actuator/health')
        if status == 503:
            assert body == {'status': 'DOWN'}, body
            break
        time.sleep(2)
    else:
        raise AssertionError('Health did not detect unavailable PostgreSQL')
    compose('start', 'db')
    for attempt in range(40):
        if get('/actuator/health') == (200, {'status': 'UP'}):
            break
        time.sleep(2)
    else:
        raise AssertionError('Health did not recover')
    print('Container smoke passed: non-root, authenticated API, DB outage and recovery')
except subprocess.CalledProcessError as failure:
    # Do not emit Compose configuration or environment secrets.
    print('Container command failed:', failure.cmd[:4])
    print((failure.stderr or '')[-6000:])
    raise
finally:
    compose('down', '--volumes', '--remove-orphans')
