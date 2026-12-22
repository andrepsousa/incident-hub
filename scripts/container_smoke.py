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
    health = get('/actuator/health')
    assert health == (200, {'status': 'UP'}), health
    assert get('/api/me')[0] == 401
    assert get('/api/me', 'operator-test:test-operator-only') == (200, {'username': 'operator-test', 'roles': ['OPERATOR']})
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
    print(failure.stderr[-6000:])
    raise
finally:
    compose('down', '--volumes', '--remove-orphans')
