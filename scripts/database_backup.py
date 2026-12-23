"""Logical backups of the Compose database; restore only into a new restore_* database."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import uuid

ROOT = Path(__file__).resolve().parents[1]

def destination_name(name):
    if not re.fullmatch(r'restore_[a-z0-9_]{1,40}', name):
        raise ValueError('Destination must be a new database named restore_[a-z0-9_]{1,40}')
    return name

def command(project, *args):
    base = ['docker', 'compose']
    if project:
        base += ['-p', project]
    return base + ['exec', '-T', 'db'] + list(args)

def run(project, *args, **kwargs):
    return subprocess.run(command(project, *args), cwd=ROOT, check=True, **kwargs)

def backup(path, project=None):
    path = Path(path).resolve()
    if path.exists():
        raise FileExistsError('Backup already exists; choose a new filename')
    temporary = path.with_name(path.name + '.' + uuid.uuid4().hex + '.partial')
    descriptor = os.open(temporary, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
    try:
        with os.fdopen(descriptor, 'wb') as output:
            run(project, 'pg_dump', '-U', 'incidenthub', '-d', 'incidenthub', '-Fc', stdout=output)
            output.flush()
            os.fsync(output.fileno())
        # Atomic publication without replacing an existing destination (same filesystem).
        os.link(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)

def restore(path, database, project=None):
    destination_name(database)
    with Path(path).open('rb') as archive:
        run(project, 'pg_restore', '--list', stdin=archive, stdout=subprocess.DEVNULL)
        archive.seek(0)
        # createdb fails if the destination exists. Never clean/drop an existing database.
        run(project, 'createdb', '-U', 'incidenthub', '--', database)
        try:
            run(project, 'pg_restore', '--exit-on-error', '--single-transaction', '--no-owner', '--no-privileges',
                '-U', 'incidenthub', '-d', database, stdin=archive)
        except subprocess.CalledProcessError:
            print('Restore failed; the new destination is retained for inspection. Source was not changed.')
            raise

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project', help='Same Compose project used to start the database')
    actions = parser.add_subparsers(dest='action', required=True)
    dump = actions.add_parser('backup')
    dump.add_argument('file')
    load = actions.add_parser('restore')
    load.add_argument('file')
    load.add_argument('database', type=destination_name)
    args = parser.parse_args()
    if args.action == 'backup':
        backup(args.file, args.project)
    else:
        restore(args.file, args.database, args.project)

if __name__ == '__main__':
    main()
