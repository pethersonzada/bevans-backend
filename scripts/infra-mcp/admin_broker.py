#!/usr/bin/env python3
"""Local privilege boundary. No arbitrary shell, SQL, path, PID or unit."""
import datetime as dt
import fcntl
import hashlib
import json
import os
from pathlib import Path
import pwd
import re
import shutil
import socket
import ssl
import stat
import struct
import subprocess
import sys
import tempfile
import time
import urllib.parse
import uuid

ROOT = Path("/var/lib/bevans-infra-admin")
INSTALL = Path("/opt/bevans-infra-admin")
POLICY = Path("/etc/bevans-infra-admin/policy.json")
SOCKET = "/run/bevans-infra-admin.sock"
UNITS = {"nginx": "nginx.service", "postgresql": "postgresql.service",
         "mcp": "bevans-infra-mcp.service", "backend": "bevans-backend.service"}
MAX_REQUEST = 65536
MAX_RESPONSE = 65536
MAX_BACKUPS = 3
CRITICAL = ("nginx_reload","tls_renew","publisher_disable","backend_restart",
            "backend_deploy","backend_rollback","mcp_update")

def controlled():
    # Root installation directory; never import a module from staging or caller paths.
    if str(INSTALL) not in sys.path:
        sys.path.insert(0,str(INSTALL))
    import controlled_ops
    return controlled_ops

def broker_module():
    return sys.modules[__name__]
BACKUP_FILES = ("database.dump", "schema.sql", "counts.json", "roles.sql",
                "tablespaces.json", "databases.json", "metadata.json", "toc.txt", "sha256.json")
PLAN_FIELDS = {"frontendSha", "backendSha", "jarSha256", "versionCode", "channel"}
HEX40 = re.compile(r"[0-9a-f]{40}")
HEX64 = re.compile(r"[0-9a-f]{64}")
JOB_ID = re.compile(r"[a-f0-9]{32}")
PG_IDENT = re.compile(r"[A-Za-z_][A-Za-z0-9_]{0,62}")
SAFE_ENV = {"PATH": "/usr/sbin:/usr/bin:/sbin:/bin", "LANG": "C.UTF-8",
            "LC_ALL": "C.UTF-8", "PGPASSFILE": "/dev/null", "PGCONNECT_TIMEOUT": "5"}

class Refused(Exception):
    pass

def require(ok, reason):
    if not ok:
        raise Refused(reason)

def keys(obj, expected):
    require(type(obj) is dict and set(obj) == set(expected), "invalid_arguments")

def run(argv, *, timeout=10, check=True, input_text=None, stdout=subprocess.PIPE):
    # All argv constructed internally, never shell=True or caller-provided executables.
    result = subprocess.run(argv, input=input_text, stdout=stdout,
        stderr=subprocess.DEVNULL, text=True, timeout=timeout, env=SAFE_ENV,
        cwd="/", check=False)
    if check:
        require(result.returncode == 0, "command_failed")
    return result

def safe_file(path):
    st = path.lstat()
    require(stat.S_ISREG(st.st_mode) and st.st_uid == 0 and
            not st.st_mode & 0o022 and st.st_nlink == 1, "unsafe_file")
    return path

def read_json(path):
    safe_file(path)
    require(path.stat().st_size <= MAX_REQUEST, "file_too_large")
    return json.loads(path.read_text(encoding="utf-8"))

def atomic_json(path, value):
    data = (json.dumps(value, sort_keys=True, separators=(",", ":")) + "\n").encode()
    require(len(data) <= MAX_REQUEST, "file_too_large")
    if path.exists() or path.is_symlink():
        safe_file(path)
    fd, name = tempfile.mkstemp(prefix=".write-", dir=path.parent)
    try:
        with os.fdopen(fd, "wb") as f:
            f.write(data)
            f.flush()
            os.fsync(f.fileno())
        os.replace(name, path)
        dfd = os.open(path.parent, os.O_DIRECTORY)
        try:
            os.fsync(dfd)
        finally:
            os.close(dfd)
    finally:
        if os.path.exists(name):
            os.unlink(name)
    return hashlib.sha256(data).hexdigest()

def digest(path):
    h = hashlib.sha256()
    with safe_file(path).open("rb") as f:
        for part in iter(lambda: f.read(1024 * 1024), b""):
            h.update(part)
    return h.hexdigest()

def unit_name(name):
    require(type(name) is str and name in UNITS, "unit_not_allowed")
    return UNITS[name]

def service_status(name):
    unit = unit_name(name)
    result = run(["/usr/bin/systemctl", "show", "--no-pager",
        "--property=LoadState,ActiveState,SubState,MainPID,Result",
        "--", unit], check=False)
    fields = dict(line.split("=", 1) for line in result.stdout.splitlines() if "=" in line)
    require("LoadState" in fields and "ActiveState" in fields, "systemd_query_failed")
    return {"unit": unit, "load": fields["LoadState"], "active": fields["ActiveState"],
            "sub": fields.get("SubState"), "pid": int(fields.get("MainPID") or 0),
            "result": fields.get("Result")}

def logs(name, limit):
    require(type(limit) is int and 1 <= limit <= 50, "invalid_limit")
    result = run(["/usr/bin/journalctl", "--no-pager", "--quiet",
        "--unit", unit_name(name), "--lines", str(limit), "--output=json",
        "--output-fields=__REALTIME_TIMESTAMP,PRIORITY,MESSAGE"])
    # Do not return raw messages: Java/HTTP/DB logs can contain PII and credentials.
    entries = []
    for line in result.stdout.splitlines():
        item = json.loads(line)
        msg = item.get("MESSAGE", "")
        msg = msg.lower() if isinstance(msg, str) else ""
        category = next((category for pattern, category in [
            ("outofmemory", "memory"), ("oom", "memory"), ("permission denied", "permission"),
            ("connection refused", "connection"), ("timeout", "timeout"),
            ("constraint", "database_constraint"), ("exception", "exception"),
            ("failed", "failure"), ("started", "started"), ("stopped", "stopped")
        ] if pattern in msg), "other")
        timestamp = item.get("__REALTIME_TIMESTAMP", "")
        priority = item.get("PRIORITY", "")
        entries.append({"timestamp_us": timestamp if str(timestamp).isdigit() else None,
                        "priority": int(priority) if str(priority) in list("01234567") else None,
                        "category": category})
    return {"unit": unit_name(name), "events": entries, "raw_messages": False}

def backend_identity():
    result = run(["/usr/bin/ss", "-H", "-lntp", "sport = :8080"])
    pids = set(re.findall(r'"java",pid=(\d+)', result.stdout))
    require(len(pids) == 1, "backend_process_ambiguous")
    pid = int(next(iter(pids)))
    proc = Path("/proc") / str(pid)
    require((proc / "comm").read_text().strip() == "java", "not_java")
    uid = proc.stat().st_uid
    require(uid != 0, "backend_runs_as_root")
    env = dict(x.decode(errors="replace").split("=", 1)
               for x in (proc / "environ").read_bytes().split(b"\0") if b"=" in x)
    # Reject ambiguous Spring overrides instead of guessing effective configuration.
    args = (proc / "cmdline").read_bytes().split(b"\0")
    require(not any(x.startswith((b"--spring.datasource.", b"-Dspring.datasource."))
                    for x in args), "datasource_override")
    require(not env.get("SPRING_APPLICATION_JSON"), "spring_json_override")
    require(not env.get("SPRING_CONFIG_LOCATION") and not env.get("SPRING_CONFIG_ADDITIONAL_LOCATION"),
            "spring_external_config_unverified")
    require(not any("spring.datasource" in env.get(x, "") for x in
                    ("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS")),
            "datasource_override")
    require(not (env.get("SPRING_DATASOURCE_URL") and env.get("DATABASE_URL") and
                 env["SPRING_DATASOURCE_URL"] != env["DATABASE_URL"]), "datasource_override")
    url = env.get("SPRING_DATASOURCE_URL") or env.get("DATABASE_URL", "")
    require(url.startswith("jdbc:postgresql://"), "datasource_not_local_jdbc")
    parsed = urllib.parse.urlsplit(url[5:])
    db = urllib.parse.unquote(parsed.path.lstrip("/"))
    role = env.get("SPRING_DATASOURCE_USERNAME") or env.get("DATABASE_USERNAME", "")
    require(parsed.hostname in ("127.0.0.1", "localhost", "::1") and
            parsed.port in (None, 5432) and not parsed.username and not parsed.password and
            not parsed.query and not parsed.fragment and
            PG_IDENT.fullmatch(db) and db not in ("postgres", "template0", "template1") and
            PG_IDENT.fullmatch(role) and role != "postgres", "database_identity_unverified")
    cgroup = (proc / "cgroup").read_text()
    managed = "/system.slice/bevans-backend.service" in cgroup
    flags = {}
    for key in ("APP_UPDATES_DISTRIBUTION_ENABLED", "APP_UPDATE_MAINTENANCE_ENABLED",
                "HIBERNATE_DDL_AUTO"):
        value = env.get(key)
        flags[key] = value if value in ("true", "false", "validate", "none") else None
    return {"pid": pid, "runtime": pwd.getpwuid(uid).pw_name, "db": db, "role": role,
            "managed": managed, "flags": flags}

def database_identity():
    current = backend_identity()
    policy = read_json(POLICY)
    keys(policy, ["database", "app_role", "runtime", "migration039_authorized"])
    require(current["db"] == policy["database"] and current["role"] == policy["app_role"]
            and current["runtime"] == policy["runtime"], "database_policy_mismatch")
    require(type(policy["migration039_authorized"]) is bool, "invalid_policy")
    return current, policy

def psql(identity, sql, *, timeout=20):
    return run(["/usr/sbin/runuser", "-u", "postgres", "--",
                "/usr/lib/postgresql/14/bin/psql", "-X", "-qAt", "-w",
                "-h", "/var/run/postgresql", "-p", "5432", "-U", "postgres",
                "-d", identity["db"], "-v", "ON_ERROR_STOP=1",
                "-v", "app_role=" + identity["role"]],
                input_text=sql, timeout=timeout).stdout.strip()

def migration_state(identity):
    raw = psql(identity, """SELECT
        (to_regclass('public.reservas_atualizacao') IS NOT NULL)::int::text ||
        (to_regclass('public.escritas_atualizacao') IS NOT NULL)::int::text;""")
    require(raw in ("00", "01", "10", "11"), "migration_state_unverified")
    return {"00":"absent", "11":"present", "01":"partial", "10":"partial"}[raw]

def config_status():
    result = {"publisher": None}
    path = Path("/etc/bevans/update-publish.json")
    if path.exists() or path.is_symlink():
        data = read_json(path)
        result["publisherSha256"] = digest(path)
        result["publisher"] = {k: data.get(k) for k in
             ("enabled", "retentionEnabled", "baselineVersionCode", "quotaBytes", "reserveBytes")
             if type(data.get(k)) in (bool, int, type(None))}
    try:
        identity = backend_identity()
        result["backend"] = {"managed": identity["managed"], "runtime": identity["runtime"],
                             "pid": identity["pid"], "flags_from_environment": identity["flags"]}
    except Refused as e:
        result["backend"] = {"unverified": str(e)}
    return result

def tls_status():
    ctx = ssl.create_default_context()
    with socket.create_connection(("127.0.0.1", 443), timeout=5) as raw:
        with ctx.wrap_socket(raw, server_hostname="bevans-api.duckdns.org") as s:
            cert = s.getpeercert()
            der = s.getpeercert(binary_form=True)
    return {"hostname": "bevans-api.duckdns.org", "verified": True,
            "not_after": cert["notAfter"],
            "sha256": hashlib.sha256(der).hexdigest()}

def plan_read():
    p = ROOT / "staging" / "deployment-plan.json"
    if not p.exists() and not p.is_symlink():
        return {"sha256": None, "value": None}
    return {"sha256": digest(p), "value": read_json(p)}

def validate_plan(data):
    keys(data, PLAN_FIELDS)
    for key in ("frontendSha", "backendSha"):
        require(type(data[key]) is str and HEX40.fullmatch(data[key]), "invalid_commit")
    require(type(data["jarSha256"]) is str and HEX64.fullmatch(data["jarSha256"]), "invalid_hash")
    require(type(data["versionCode"]) is int and 1 <= data["versionCode"] <= 2147483647,
            "invalid_version")
    require(data["channel"] in ("experimental", "stable"), "invalid_channel")

def plan_write(expected, data):
    require(expected is None or (type(expected) is str and HEX64.fullmatch(expected)),
            "invalid_expected_hash")
    validate_plan(data)
    with (ROOT / "staging.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        require(plan_read()["sha256"] == expected, "stale_plan")
        return {"sha256": atomic_json(ROOT / "staging" / "deployment-plan.json", data),
                "staged_only": True}

def available_memory():
    raw = Path("/proc/meminfo").read_text()
    return int(re.search(r"^MemAvailable:\s+(\d+)", raw, re.M).group(1)) * 1024

def job_path(jid):
    require(type(jid) is str and JOB_ID.fullmatch(jid), "invalid_job_id")
    return ROOT / "jobs" / (jid + ".json")

def job_status(jid):
    p = job_path(jid)
    require(p.exists(), "job_not_found")
    result = read_json(p)
    # Job metadata contains only fixed operation names, IDs, statuses and timings.
    return {k: result[k] for k in ("id", "operation", "status", "created", "finished",
                                  "backup_id", "error", "evidence") if k in result}

def submit_job(operation, backup_id=None, restore_job_id=None, critical=None):
    require(operation in ("backup", "restore_check", "migration039", *CRITICAL), "job_not_allowed")
    require((operation in CRITICAL and type(critical) is dict) or
            (operation not in CRITICAL and critical is None), "critical_authorization_required")
    if operation in ("restore_check", "migration039"):
        require(type(backup_id) is str and JOB_ID.fullmatch(backup_id), "invalid_backup_id")
        require(job_status(backup_id)["operation"] == "backup" and
                job_status(backup_id)["status"] == "success", "backup_not_complete")
    else:
        require(backup_id is None, "unexpected_backup_id")
    if operation == "migration039":
        identity, policy = database_identity()
        require(policy["migration039_authorized"] is True, "migration_not_authorized")
        require(type(restore_job_id) is str and JOB_ID.fullmatch(restore_job_id),
                "invalid_restore_job_id")
        proof = job_status(restore_job_id)
        require(proof["operation"] == "restore_check" and proof["status"] == "success"
                and proof["backup_id"] == backup_id
                and proof.get("evidence", {}).get("restored") is True, "restore_not_proven")
        require(time.time() - job_status(backup_id)["created"] <= 3600, "backup_too_old")
        require(migration_state(identity) == "absent", "migration_not_absent")
    else:
        require(restore_job_id is None, "unexpected_restore_job_id")
    with (ROOT / "submit.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        for p in (ROOT / "jobs").glob("*.json"):
            old = read_json(p)
            require(not old.get("recovery"), "previous_recovery_required")
            if old["status"] in ("queued", "running", "waiting_confirmation"):
                state = run(["/usr/bin/systemctl", "is-active",
                    "bevans-infra-job-" + old["id"] + ".service"], check=False)
                if state.stdout.strip() in ("active", "activating", "reloading") or time.time()-old["created"] < 45:
                    raise Refused("job_already_running")
                old.update(status="interrupted", finished=int(time.time()))
                atomic_json(p, old)
        require(len(list((ROOT / "jobs").glob("*.json"))) < 256, "job_ledger_full")
        if operation == "backup":
            require(len(list((ROOT / "backups").iterdir())) < MAX_BACKUPS, "backup_retention_required")
            database_identity()
        jid = uuid.uuid4().hex
        record = {"id": jid, "operation": operation, "status": "queued",
                  "created": int(time.time()), "backup_id": backup_id,
                  "restore_job_id": restore_job_id, "critical": critical}
        atomic_json(job_path(jid), record)
        try:
            props=["--property=RuntimeMaxSec=900","--property=MemoryMax=320M",
                   "--property=TasksMax=64","--property=UMask=0077",
                   "--property=NoNewPrivileges=true","--property=ProtectHome=true",
                   "--property=ProtectSystem=strict","--property=PrivateTmp=true",
                   "--property=RestrictAddressFamilies=AF_UNIX AF_INET AF_INET6 AF_NETLINK"]
            writable="/var/lib/bevans-infra-admin"
            if operation in ("backend_restart","backend_deploy","backend_rollback"):
                writable+=" /opt/bevans"
            if operation=="mcp_update":
                writable+=" /opt/bevans-infra-mcp"
            if operation=="publisher_disable":
                writable+=" /etc/bevans"
            if operation in ("nginx_reload","tls_renew"):
                writable+=" -/var/log/nginx -/var/lib/nginx"
            if operation=="tls_renew":
                writable+=" /etc/letsencrypt /var/lib/letsencrypt /var/log/letsencrypt"
            props.append("--property=ReadWritePaths="+writable)
            if operation in ("backend_restart","backend_deploy","backend_rollback","mcp_update"):
                props.append("--property=ExecStopPost=/usr/bin/python3 -I "+
                             str(INSTALL/"admin_broker.py")+" --recover-job "+jid)
            if operation not in ("tls_renew","backend_deploy"):
                props+=["--property=IPAddressDeny=any","--property=IPAddressAllow=localhost"]
            run(["/usr/bin/systemd-run","--no-block","--quiet",
                 "--unit=bevans-infra-job-"+jid,*props,
                 "/usr/bin/python3","-I",str(INSTALL/"admin_broker.py"),"--job",jid])
        except Exception:
            record.update(status="failed", error="job_start_failed", finished=int(time.time()))
            atomic_json(job_path(jid), record)
            raise
        return job_status(jid)

def transfer_tree(src, dst, user):
    # Flat, exact manifest set. Open every entry with O_NOFOLLOW, then inspect
    # the same descriptor, not a path checked before a copy.
    source_fd = os.open(src, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW)
    try:
        require(set(os.listdir(source_fd)) == set(BACKUP_FILES), "backup_file_set")
        dst.mkdir(mode=0o700)
        uid = pwd.getpwnam(user).pw_uid
        gid = pwd.getpwnam(user).pw_gid
        for name in BACKUP_FILES:
            fd = os.open(name, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK, dir_fd=source_fd)
            with os.fdopen(fd, "rb") as inp:
                st = os.fstat(inp.fileno())
                require(stat.S_ISREG(st.st_mode) and st.st_nlink == 1, "unsafe_backup_entry")
                require(shutil.disk_usage(ROOT).free >= st.st_size + 5 * 1024**3, "disk_reserve")
                out = dst / name
                with out.open("xb") as target:
                    shutil.copyfileobj(inp, target, 1024 * 1024)
                    target.flush()
                    os.fsync(target.fileno())
                os.chown(out, uid, gid)
                os.chmod(out, 0o600)
        os.chown(dst, uid, gid)
    finally:
        os.close(source_fd)

def apply_migration039(record):
    identity, policy = database_identity()
    require(policy["migration039_authorized"] is True, "migration_not_authorized")
    backup = job_status(record["backup_id"])
    proof = job_status(record["restore_job_id"])
    require(backup["operation"] == "backup" and backup["status"] == "success"
            and proof["operation"] == "restore_check" and proof["status"] == "success"
            and proof["backup_id"] == backup["id"] and proof.get("evidence", {}).get("restored") is True
            and time.time() - backup["created"] <= 3600, "backup_or_restore_not_valid")
    run(["/usr/bin/python3","-I","-c",
         "import sys;sys.path.insert(0,'/opt/bevans-infra-admin');from pg14_backup import verify_bundle;verify_bundle(sys.argv[1])",
         str(ROOT/"backups"/backup["id"])],timeout=90)
    metadata = read_json(ROOT / "backups" / backup["id"] / "metadata.json")
    require(metadata.get("database") == identity["db"], "backup_database_mismatch")
    require(migration_state(identity) == "absent", "migration_not_absent")
    # Only this pinned additive migration; never caller-supplied SQL. Apply the
    # grants inside the same transaction, with a short lock/statement timeout.
    migration = safe_file(INSTALL / "039-reserva-atualizacao.sql").read_text()
    require(migration.count("BEGIN;") == 1 and migration.count("COMMIT;") == 1
            and migration.rstrip().endswith("COMMIT;"), "migration_file_invalid")
    migration = migration.replace("BEGIN;", """BEGIN;
SET LOCAL search_path TO public;
SET LOCAL lock_timeout='3s';
SET LOCAL statement_timeout='20s';
-- Lock only the referenced parent; no active trip may exist at execution.
LOCK TABLE public.viagem, public.execucoes_excursao IN SHARE MODE;
DO $guard$
BEGIN
 IF EXISTS (SELECT 1 FROM public.viagem WHERE status NOT IN ('FINALIZADA','CANCELADA','CONCLUIDA'))
 OR EXISTS (SELECT 1 FROM public.execucoes_excursao WHERE estado NOT IN ('FINALIZADA','CANCELADA'))
 THEN RAISE EXCEPTION 'operacao_ativa_ou_estado_desconhecido'; END IF;
END $guard$;""", 1)
    migration = migration.replace("COMMIT;", """GRANT SELECT, INSERT, UPDATE, DELETE ON
    public.reservas_atualizacao, public.escritas_atualizacao TO :"app_role";
COMMIT;""", 1)
    psql(identity, migration, timeout=30)
    require(migration_state(identity) == "present", "migration_not_verified")
    return {"migration":"039","tables_present":True,"distribution_unchanged":True}

def run_job(jid):
    p = job_path(jid)
    record = read_json(p)
    require(record["status"] == "queued", "job_not_queued")
    record["status"] = "running"
    atomic_json(p, record)
    work = ROOT / "work" / jid
    try:
        require(shutil.disk_usage(ROOT).free >= 7 * 1024**3, "disk_reserve")
        op = record["operation"]
        if op in CRITICAL:
            record["evidence"] = controlled().execute(broker_module(),record)
            record["status"] = "success"
            return
        require(available_memory() >= (384 if op == "restore_check" else 256) * 1024**2,
                "memory_reserve")
        user = "postgres" if op in ("backup", "migration039") else "bevans-infra-restore"
        pw = pwd.getpwnam(user)
        work.mkdir(mode=0o700)
        os.chown(work, pw.pw_uid, pw.pw_gid)
        helper = str(INSTALL / "pg14_backup.py")
        common = ["/usr/sbin/runuser", "-u", user, "--", "/usr/bin/python3", "-I", helper]
        if op == "backup":
            ident, _ = database_identity()
            run(common + ["backup", "--socket", "/var/run/postgresql", "--port", "5432",
                "--user", "postgres", "--database", ident["db"], "--out", str(work / "bundle")],
                timeout=780)
            dst = ROOT / "backups" / jid
            transfer_tree(work / "bundle", dst, "root")
            # The existing helper's manifest verification is reused without exposing backup contents.
            run(["/usr/bin/python3", "-I", "-c",
                 "import sys;sys.path.insert(0,'/opt/bevans-infra-admin');"
                 "from pg14_backup import verify_bundle;verify_bundle(sys.argv[1])", str(dst)])
            record["evidence"] = {"manifest_verified": True, "restore_proven": False}
        elif op == "migration039":
            record["evidence"] = apply_migration039(record)
        elif op == "restore_check":
            src = ROOT / "backups" / record["backup_id"]
            transfer_tree(src, work / "bundle", user)
            result = run(common + ["restore", "--bundle", str(work / "bundle"),
                         "--scratch", str(work)], timeout=780)
            proof = json.loads(result.stdout.strip().splitlines()[-1])
            require(proof.get("status") == "restored" and proof.get("schema_equal") is True and
                    proof.get("invalid_indexes") == 0, "restore_not_proven")
            record["evidence"] = {"restored": True, "schema_equal": True, "invalid_indexes": 0}
        else:
            raise Refused("job_not_allowed")
        record["status"] = "success"
    except Refused as e:
        record.update(status="failed", error=str(e))
    except Exception:
        record.update(status="failed", error="job_failed")
    finally:
        # Only delete our generated work directory; never a production database or completed backup.
        if work.exists():
            shutil.rmtree(work)
        record["finished"] = int(time.time())
        atomic_json(p, record)
        print(json.dumps({"event":"infra_job_finished","id":jid,"status":record["status"]}),
              file=sys.stderr, flush=True)

def dispatch(op, args):
    require(type(op) is str and type(args) is dict, "invalid_request")
    if op == "service_status":
        if not args:
            return {name:service_status(name) for name in UNITS}
        keys(args, ["service"])
        return service_status(args["service"])
    if op == "infra_logs":
        keys(args, ["service", "limit"])
        return logs(args["service"], args["limit"])
    if op == "infra_config_status":
        keys(args, [])
        return config_status()
    if op == "infra_tls_status":
        keys(args, [])
        return tls_status()
    if op == "infra_nginx_test":
        keys(args, [])
        return controlled().nginx_status(broker_module())
    if op == "infra_plan_read":
        keys(args, [])
        return plan_read()
    if op == "infra_plan_write":
        keys(args, ["expected_sha256", "value"])
        return plan_write(args["expected_sha256"], args["value"])
    if op == "infra_backup_create":
        keys(args, [])
        return submit_job("backup")
    if op == "infra_backup_restore_check":
        keys(args, ["backup_id"])
        return submit_job("restore_check", args["backup_id"])
    if op == "infra_migration_status":
        keys(args, [])
        identity, policy = database_identity()
        return {"migration":"039","state":migration_state(identity),
                "authorized":policy["migration039_authorized"]}
    if op == "infra_migration_039":
        keys(args, ["backup_id", "restore_job_id"])
        return submit_job("migration039", args["backup_id"], args["restore_job_id"])
    if op == "infra_backend_deploy_status":
        keys(args, [])
        return controlled().backend_status(broker_module())
    if op == "infra_mcp_update_status":
        keys(args, [])
        return controlled().mcp_status(broker_module())
    if op == "infra_mcp_update_confirm":
        keys(args, ["job_id","candidate_sha256"])
        return controlled().confirm_mcp(broker_module(),args["job_id"],args["candidate_sha256"])
    if op.startswith("infra_") and op[6:] in CRITICAL:
        action=op[6:]
        keys(args,["ticket","signature","source_base64"] if action=="mcp_update" else ["ticket","signature"])
        authorization=controlled().validate_ticket(broker_module(),action,args["ticket"],args["signature"],args.get("source_base64"))
        return submit_job(action,critical=authorization)
    if op == "infra_job_status":
        keys(args, ["job_id"])
        return job_status(args["job_id"])
    raise Refused("operation_not_allowed")

def peer_allowed():
    # The socket group is not sufficient by itself: require the peer to belong
    # to the existing MCP's exact systemd cgroup, not an arbitrary local process.
    with socket.fromfd(0, socket.AF_UNIX, socket.SOCK_STREAM) as peer:
        pid, uid, _ = struct.unpack("3i", peer.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))
    require(uid != 0 and pid > 1, "invalid_peer")
    groups = (Path("/proc") / str(pid) / "cgroup").read_text().splitlines()
    require(any(line.split(":", 2)[-1] == "/system.slice/bevans-infra-mcp.service"
                for line in groups), "peer_not_mcp_service")

def main():
    os.umask(0o077)
    require(os.geteuid() == 0, "root_broker_required")
    if sys.argv[1:] in (["--initialize-policy"],["--initialize-policy","--authorize-039"]):
        identity = backend_identity()
        # Local root installer only. No request can create or change policy.
        value = {"database":identity["db"],"app_role":identity["role"],
                 "runtime":identity["runtime"],"migration039_authorized":"--authorize-039" in sys.argv[1:]}
        if POLICY.exists():
            prior = read_json(POLICY)
            require(all(prior.get(k)==v for k,v in value.items() if k!="migration039_authorized"), "policy_identity_changed")
            if value["migration039_authorized"] and not prior.get("migration039_authorized"):
                atomic_json(POLICY,value)
        else:
            atomic_json(POLICY,value)
        print("DATABASE_POLICY_READY")
        return
    if len(sys.argv) == 3 and sys.argv[1] == "--recover-job":
        record = read_json(job_path(sys.argv[2]))
        if record.get("recovery"):
            try:
                controlled().recover(broker_module(),record)
                record.update(status="failed",error="interrupted_rolled_back",finished=int(time.time()))
            except Exception:
                record.update(status="failed",error="recovery_required",finished=int(time.time()))
            atomic_json(job_path(sys.argv[2]),record)
        return
    if len(sys.argv) == 3 and sys.argv[1] == "--job":
        run_job(sys.argv[2])
        return
    require(len(sys.argv) == 1, "invalid_invocation")
    request_id = uuid.uuid4().hex
    op = "invalid"
    try:
        peer_allowed()
        raw = sys.stdin.buffer.readline(MAX_REQUEST + 1)
        require(0 < len(raw) <= MAX_REQUEST and raw.endswith(b"\n"), "request_too_large")
        request = json.loads(raw)
        keys(request, ["operation", "arguments"])
        op = request["operation"]
        require(type(op) is str and re.fullmatch(r"[a-z_]{1,64}", op), "invalid_operation")
        data = dispatch(op, request["arguments"])
        answer = {"ok": True, "request_id": request_id, "result": data}
    except Refused as e:
        answer = {"ok": False, "request_id": request_id, "error": str(e)}
    except Exception:
        answer = {"ok": False, "request_id": request_id, "error": "operation_failed"}
    print(json.dumps({"event":"infra_call","id":request_id,"operation":op,
                      "ok":answer["ok"]}), file=sys.stderr, flush=True)
    encoded = json.dumps(answer, separators=(",", ":")).encode() + b"\n"
    if len(encoded) > MAX_RESPONSE:
        encoded = b'{"ok":false,"error":"response_too_large"}\n'
    sys.stdout.buffer.write(encoded)
    sys.stdout.buffer.flush()

if __name__ == "__main__":
    main()
