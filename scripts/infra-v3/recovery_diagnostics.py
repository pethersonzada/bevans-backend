#!/usr/bin/env python3
"""Local, read-only diagnostic helper for a reviewed V3 broker integration.
No installation, privilege escalation, SQL from callers, secrets or raw logs.
Never expose CLI path/connection arguments directly as MCP arguments.
"""
import argparse
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
from collections import Counter

SOURCE = "vanapp"
TARGET = "bevans_mcp_restore_test"
PG_BIN = Path("/usr/lib/postgresql/14/bin")
PG_ENV = {"PATH": "/usr/bin:/bin", "LC_ALL": "C", "PGCLIENTENCODING": "UTF8",
          "PGPASSFILE": "/dev/null", "PGCONNECT_TIMEOUT": "5",
          "PGOPTIONS": "-c default_transaction_read_only=on -c statement_timeout=15000 -c lock_timeout=3000"}
SERVICES = {"backend": "bevans-production.service", "mcp": "bevans-infra-mcp.service",
            "nginx": "nginx.service", "postgresql": "postgresql.service"}
SCHEMA_FILTER = r"n.nspname NOT LIKE 'pg\_%' AND n.nspname <> 'information_schema'"
COUNT_SQL = f"""
SELECT format('SELECT json_build_array(%L,%L,count(*)) FROM ONLY %I.%I',
              n.nspname,c.relname,n.nspname,c.relname)
FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
WHERE c.relkind IN ('r','p') AND {SCHEMA_FILTER} ORDER BY n.nspname,c.relname
\gexec
"""
CONSTRAINT_SQL = f"""
SELECT json_build_array(n.nspname,t.relname,c.conname,c.contype,c.convalidated,pg_get_constraintdef(c.oid))
FROM pg_constraint c JOIN pg_class t ON t.oid=c.conrelid
JOIN pg_namespace n ON n.oid=t.relnamespace WHERE {SCHEMA_FILTER};
"""
INDEX_SQL = f"""
SELECT json_build_array(n.nspname,t.relname,i.relname,x.indisvalid,x.indisready,pg_get_indexdef(i.oid))
FROM pg_index x JOIN pg_class t ON t.oid=x.indrelid JOIN pg_class i ON i.oid=x.indexrelid
JOIN pg_namespace n ON n.oid=t.relnamespace WHERE {SCHEMA_FILTER};
"""
SEQUENCE_SQL = f"""
SELECT json_build_array(n.nspname,c.relname,s.seqtypid::regtype::text,s.seqstart,s.seqincrement,
s.seqmax,s.seqmin,s.seqcache,s.seqcycle)
FROM pg_sequence s JOIN pg_class c ON c.oid=s.seqrelid
JOIN pg_namespace n ON n.oid=c.relnamespace WHERE {SCHEMA_FILTER};
"""
SEQUENCE_STATE_SQL = f"""
SELECT format('SELECT json_build_array(%L,%L,last_value,is_called) FROM %I.%I',
              n.nspname,c.relname,n.nspname,c.relname)
FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
WHERE c.relkind='S' AND {SCHEMA_FILTER} ORDER BY n.nspname,c.relname
\gexec
"""

# Fixed probes, not a complete migration ledger. Presence does not prove DDL equivalence.
MIGRATION_SQL = """
WITH expected(migration, object_name) AS (VALUES
 ('025','idx_notificacoes_usuario_visiveis'),
 ('038','mapbox_directions_lease'),('038','mapbox_directions_recibo'),('038','mapbox_directions_identidade'),
 ('039','reservas_atualizacao'),('039','escritas_atualizacao'),('039','idx_escritas_atualizacao_expira'),
 ('040','mapbox_excursao_navegacao'),('040','mapbox_excursao_directions_lease'),
 ('040','mapbox_excursao_directions_recibo'),('040','mapbox_excursao_directions_identidade'))
SELECT json_build_array(migration,object_name,to_regclass(format('%I.%I','public',object_name)) IS NOT NULL)
FROM expected
UNION ALL SELECT json_build_array('025','notificacoes.ocultada_em', EXISTS (
 SELECT 1 FROM information_schema.columns WHERE table_schema='public'
 AND table_name='notificacoes' AND column_name='ocultada_em' AND data_type='timestamp with time zone'));
"""
ACL_SQL = """
SELECT json_build_array('public_connect', EXISTS (
 SELECT 1 FROM aclexplode(coalesce(datacl,acldefault('d',datdba))) AS a
 WHERE a.grantee=0 AND a.privilege_type='CONNECT'))
FROM pg_database WHERE datname=current_database();
SELECT json_build_array('other_sessions',count(*)) FROM pg_stat_activity
WHERE datname=current_database() AND pid<>pg_backend_pid();
"""

# Explicitly inspect metadata only; counts and sequence state are not row contents.
def run(argv, *, sql=None, env=None, timeout=30):
    result = subprocess.run([str(x) for x in argv], input=sql, text=True,
                            encoding="utf-8", stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                            env=env or {"PATH": "/usr/bin:/bin", "LC_ALL": "C"},
                            timeout=timeout, check=True)
    return result.stdout

def pg_args(database):
    if database not in (SOURCE, TARGET):
        raise ValueError("database_not_allowed")
    return ["-h", "/var/run/postgresql", "-p", "5432", "-U", "postgres", "-w", "-d", database]

def rows(database, sql):
    raw = run([PG_BIN/"psql", "-XqAt", "-v", "ON_ERROR_STOP=1", *pg_args(database)],
              sql="BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;\nSET LOCAL search_path=pg_catalog;\n"+sql+"\nROLLBACK;\n",
              env=PG_ENV)
    return sorted((json.loads(line) for line in raw.splitlines() if line.strip()),
                  key=lambda x: json.dumps(x, sort_keys=True))

def normalize_schema(data):
    return "\n".join(line for line in data.splitlines()
                     if not re.match(r"^\\(?:un)?restrict\s", line)
                     and not line.startswith(("-- Dumped from database version ", "-- Dumped by pg_dump version ")))

def collect(database):
    schema = run([PG_BIN/"pg_dump", *pg_args(database), "--schema-only", "--no-owner",
                  "--no-privileges", "--no-tablespaces", "--lock-wait-timeout=3s"],
                 env=PG_ENV, timeout=45)
    return {"schema": normalize_schema(schema), "tables": rows(database, COUNT_SQL),
            "constraints": rows(database, CONSTRAINT_SQL), "indexes": rows(database, INDEX_SQL),
            "sequences": rows(database, SEQUENCE_SQL), "sequence_state": rows(database, SEQUENCE_STATE_SQL)}

def summarize(a, b):
    result = {"schema_equal": a["schema"] == b["schema"], "scope": "structural_no_owner_acl_tablespace",
              "point_in_time_proof": False, "live_counts_may_drift": True,
              "sequence_state_may_drift": True}
    for key in ("tables", "constraints", "indexes", "sequences", "sequence_state"):
        left, right = a[key], b[key]
        result[key] = {"source_items": len(left), "restored_items": len(right), "equal": left == right}
    result["tables"]["source_rows"] = sum(row[2] for row in a["tables"])
    result["tables"]["restored_rows"] = sum(row[2] for row in b["tables"])
    result["indexes"]["invalid_restored"] = sum(not (row[3] and row[4]) for row in b["indexes"])
    result["constraints"]["unvalidated_restored"] = sum(not row[4] for row in b["constraints"])
    return result

def stable_file(path, *, gzip_check=False, max_expanded=2*1024**3):
    # Caller must supply a root-pinned, allowlisted path from trusted configuration.
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    with os.fdopen(fd, "rb") as f:
        first = os.fstat(f.fileno())
        if not stat.S_ISREG(first.st_mode):
            raise ValueError("not_regular_file")
        digest = hashlib.sha256()
        for chunk in iter(lambda: f.read(1024*1024), b""):
            digest.update(chunk)
        result = {"bytes": first.st_size, "sha256": digest.hexdigest()}
        if gzip_check:
            f.seek(0)
            expanded = 0
            with gzip.GzipFile(fileobj=f, mode="rb") as g:
                for chunk in iter(lambda: g.read(1024*1024), b""):
                    expanded += len(chunk)
                    if expanded > max_expanded:
                        raise ValueError("expanded_size_limit")
            if not expanded:
                raise ValueError("empty_backup")
            result.update(gzip_integrity=True, expanded_bytes=expanded, restore_proven=False)
        last = os.fstat(f.fileno())
        current = os.stat(path, follow_symlinks=False)
        fingerprint = lambda s: (s.st_dev, s.st_ino, s.st_size, s.st_mtime_ns, s.st_ctime_ns)
        if fingerprint(first) != fingerprint(last) or fingerprint(last) != fingerprint(current):
            raise ValueError("file_changed")
        return result

def journal_summary(service):
    if service not in SERVICES:
        raise ValueError("service_not_allowed")
    raw = run(["/usr/bin/journalctl", "--no-pager", "-q", "-u", SERVICES[service],
               "-n", "100", "-o", "json", "--output-fields=PRIORITY"], timeout=10)
    priorities = Counter()
    for line in raw.splitlines():
        value = str(json.loads(line).get("PRIORITY", "unknown"))
        priorities[value if value in tuple(map(str,range(8))) else "unknown"] += 1
    return {"entries": sum(priorities.values()), "priority_counts": dict(priorities), "raw_messages": False}


def process_identity(pid):
    # A trusted broker must discover the PID from port 8080; never accept it remotely.
    if type(pid) is not int or pid <= 1:
        raise ValueError("invalid_pid")
    p = Path("/proc")/str(pid)
    expected = Path("/home/ubuntu/bevans-backend/target/bevans-backend-0.0.1-SNAPSHOT.jar")
    import pwd
    if p.stat().st_uid != pwd.getpwnam("ubuntu").pw_uid:
        raise ValueError("unexpected_process_owner")
    def proc_stat(path):
        # Linux comm can contain spaces and parentheses; fields after the last ')' are stable.
        fields = (path/"stat").read_text().rsplit(")",1)[1].split()
        return int(fields[1]), fields[19]
    parent,start = proc_stat(p)
    argv = (p/"cmdline").read_bytes().split(b"\0")
    if b"-jar" not in argv or argv.index(b"-jar")+1 >= len(argv):
        raise ValueError("java_jar_not_found")
    if os.fsdecode(argv[argv.index(b"-jar")+1]) != str(expected) or expected.resolve() != expected:
        raise ValueError("jar_not_allowlisted")
    if Path(os.readlink(p/"exe")).name != "java":
        raise ValueError("not_java")
    cwd = Path(os.readlink(p/"cwd"))
    env_names = {item.split(b"=",1)[0] for item in (p/"environ").read_bytes().split(b"\0") if b"=" in item}
    pm2_parent = False
    for _ in range(16):
        if parent <= 1:
            break
        pp=Path("/proc")/str(parent)
        try:
            comm=(pp/"comm").read_text().strip()
            cmd=(pp/"cmdline").read_bytes().split(b"\0",1)[0]
            pm2_parent |= comm.startswith("PM2") or cmd.startswith(b"PM2")
            parent,_=proc_stat(pp)
        except FileNotFoundError:
            break
    # Read PID files only; do not invoke PM2 CLI (which may start a daemon).
    pm2_pid_match=False
    for f in Path("/home/ubuntu/.pm2/pids").glob("vanapp-api-*.pid"):
        try:
            if f.is_file() and not f.is_symlink() and f.stat().st_size<=32:
                pm2_pid_match |= f.read_text().strip()==str(pid)
        except OSError:
            continue
    fields=("User","WorkingDirectory","ExecStart","Environment","EnvironmentFiles","Restart","NoNewPrivileges","ActiveState","MainPID")
    raw=run(["/usr/bin/systemctl","show","--no-pager","--property="+",".join(fields),
             "bevans-production.service"],timeout=10)
    unit=dict(line.split("=",1) for line in raw.splitlines() if "=" in line)
    file_info=stable_file(expected)
    if proc_stat(p)[1] != start:
        raise ValueError("process_identity_changed")
    return {"pid":pid,"jar_file":file_info,"loaded_jar_bytes_proven":False,
            "pm2_ancestor_detected":pm2_parent,"pm2_vanapp_api_pid_file_matches":pm2_pid_match,
            "working_directory_matches_unit":unit.get("WorkingDirectory")==str(cwd),
            "unit_user_matches":unit.get("User")=="ubuntu",
            "unit_references_current_jar":str(expected) in unit.get("ExecStart",""),
            "unit_environment_file_configured":bool(unit.get("EnvironmentFiles")),
            "unit_inline_environment_configured":bool(unit.get("Environment")),
            "process_environment_variable_count":len(env_names),
            "unit_no_new_privileges":unit.get("NoNewPrivileges")=="yes",
            "unit_inactive":unit.get("ActiveState")=="inactive",
            "unit_restart_disabled":unit.get("Restart")=="no",
            "java_arguments_and_environment_equivalence_proven":False}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="op", required=True)
    sub.add_parser("compare")
    sub.add_parser("migration-probes")
    sub.add_parser("restore-access")
    p = sub.add_parser("process-identity")
    p.add_argument("pid", type=int)
    for name in ("hash", "gzip-check"):
        p = sub.add_parser(name)
        p.add_argument("path", type=Path)
    p = sub.add_parser("journal-summary")
    p.add_argument("service", choices=SERVICES)
    a = parser.parse_args()
    try:
        if a.op == "compare":
            result = summarize(collect(SOURCE), collect(TARGET))
        elif a.op == "migration-probes":
            result = {"source": rows(SOURCE, MIGRATION_SQL), "restored": rows(TARGET, MIGRATION_SQL),
                      "presence_only": True, "schema_assumed": "public"}
        elif a.op == "restore-access":
            result = dict(rows(TARGET, ACL_SQL))
        elif a.op == "process-identity":
            result = process_identity(a.pid)
        elif a.op == "journal-summary":
            result = journal_summary(a.service)
        else:
            result = stable_file(a.path, gzip_check=a.op == "gzip-check")
        print(json.dumps({"ok": True, "result": result}, sort_keys=True))
    except (OSError, ValueError, subprocess.SubprocessError, EOFError, KeyError):
        # Never forward command line, SQL error, path, environment or raw data.
        print(json.dumps({"ok": False, "error": "diagnostic_failed"}))
        return 1
    return 0

if __name__ == "__main__":
    sys.exit(main())
