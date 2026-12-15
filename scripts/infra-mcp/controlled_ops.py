"""Explicit signed critical operations. The trust key is installed by local root,
never generated or changed by the MCP. The broker itself is not remotely updatable.
"""
import base64
import contextlib
import hashlib
import json
import os
from pathlib import Path
import re
import select
import shutil
import ssl
import subprocess
import tempfile
import time
import urllib.request
import zipfile

ACTIONS = {
    "nginx_reload": {"configSha256"},
    "tls_renew": {"certificateSha256"},
    "publisher_disable": {"configSha256"},
    "backend_restart": {"unitConfigSha256", "currentJarSha256"},
    "backend_deploy": {"unitConfigSha256", "currentJarSha256", "candidateJarSha256",
                       "commitSha", "ciRunId"},
    "backend_rollback": {"unitConfigSha256", "currentJarSha256", "candidateJarSha256"},
    "mcp_update": {"unitConfigSha256", "currentServerSha256", "candidateServerSha256"},
}
JAR = Path("/opt/bevans/bevans.jar")
CANDIDATE = Path("/opt/bevans/deployment-prep/bevans-candidate.jar")
SERVER = Path("/opt/bevans-infra-mcp/server.py")
PUBLISHER = Path("/etc/bevans/update-publish.json")
CERT_NAME = "bevans-api.duckdns.org"

def canonical(ticket):
    return json.dumps(ticket, sort_keys=True, separators=(",", ":"), ensure_ascii=True)

def validate_ticket(b, action, ticket, signature, source=None):
    b.keys(ticket, ["schemaVersion", "action", "parameters", "expiresAt", "nonce"])
    b.require(action in ACTIONS and ticket["action"] == action and
              type(ticket["schemaVersion"]) is int and ticket["schemaVersion"] == 1,
              "invalid_ticket_action")
    params = ticket["parameters"]
    b.keys(params, ACTIONS[action])
    for k, v in params.items():
        pattern = b.HEX40 if k == "commitSha" else (
            re.compile(r"[1-9][0-9]{0,15}") if k == "ciRunId" else b.HEX64)
        b.require(type(v) is str and pattern.fullmatch(v), "invalid_ticket_parameter")
    now = int(time.time())
    b.require(type(ticket["expiresAt"]) is int and now <= ticket["expiresAt"] <= now + 900,
              "ticket_expired_or_too_long")
    b.require(type(ticket["nonce"]) is str and b.JOB_ID.fullmatch(ticket["nonce"]),
              "invalid_ticket_nonce")
    b.require(type(signature) is str and len(signature) <= 2048, "invalid_signature")
    try:
        sig = base64.b64decode(signature, validate=True)
    except ValueError:
        raise b.Refused("invalid_signature")
    b.require(256 <= len(sig) <= 1024, "invalid_signature")
    trust = b.POLICY.parent / "approval-public.pem"
    b.require(trust.exists() and not trust.is_symlink(), "approval_key_missing")
    b.safe_file(trust)
    # Only a root-pinned RSA public key (>= 2048 bits); do not accept a supplied key.
    info = b.run(["/usr/bin/openssl", "rsa", "-pubin", "-in", str(trust),
                  "-text", "-noout"]).stdout
    bits = re.search(r"Public-Key: \((\d+) bit\)", info)
    b.require(bits and int(bits.group(1)) >= 2048, "invalid_approval_key")
    with tempfile.NamedTemporaryFile(dir=b.ROOT / "staging") as f:
        f.write(sig)
        f.flush()
        checked = b.run(["/usr/bin/openssl", "dgst", "-sha256", "-verify", str(trust),
                         "-signature", f.name], input_text=canonical(ticket), check=False)
        b.require(checked.returncode == 0, "signature_not_verified")
    if action == "mcp_update":
        b.require(type(source) is str and len(source) <= 48000, "invalid_source")
        try:
            data = base64.b64decode(source, validate=True)
            compile(data, "server.py", "exec")
        except (ValueError, SyntaxError, UnicodeError):
            raise b.Refused("candidate_syntax_invalid")
        b.require(hashlib.sha256(data).hexdigest() == params["candidateServerSha256"],
                  "candidate_hash_mismatch")
    else:
        b.require(source is None, "unexpected_source")
        data = None
    nonce = b.ROOT / "approvals" / (ticket["nonce"] + ".json")
    try:
        fd = os.open(nonce, os.O_CREAT | os.O_EXCL | os.O_WRONLY | os.O_NOFOLLOW, 0o600)
    except FileExistsError:
        raise b.Refused("ticket_already_used")
    with os.fdopen(fd, "w") as f:
        json.dump({"action":action,"usedAt":now,
                   "ticketSha256":hashlib.sha256(canonical(ticket).encode()).hexdigest()}, f)
        f.flush()
        os.fsync(f.fileno())
    if data is not None:
        path = b.ROOT / "candidates" / (params["candidateServerSha256"] + ".py")
        if path.exists() or path.is_symlink():
            b.require(b.digest(path) == params["candidateServerSha256"], "candidate_conflict")
        else:
            fd = os.open(path, os.O_CREAT | os.O_EXCL | os.O_WRONLY | os.O_NOFOLLOW, 0o600)
            with os.fdopen(fd, "wb") as f:
                f.write(data); f.flush(); os.fsync(f.fileno())
    return {"parameters":params,"expiresAt":ticket["expiresAt"],"nonce":ticket["nonce"]}

def unit_hash(b, unit):
    data = b.run(["/usr/bin/systemctl", "cat", "--no-pager", "--", unit]).stdout
    return hashlib.sha256(data.encode()).hexdigest()

def nginx_status(b):
    result = b.run(["/usr/sbin/nginx", "-T", "-q"], check=False, timeout=15)
    if result.returncode:
        return {"valid":False}
    return {"valid":True,"configSha256":hashlib.sha256(result.stdout.encode()).hexdigest()}

def unit_fields(b, unit, fields):
    raw = b.run(["/usr/bin/systemctl","show","--no-pager",
                 "--property=" + ",".join(fields),"--",unit]).stdout
    return dict(line.split("=",1) for line in raw.splitlines() if "=" in line)

def backend_status(b):
    identity, _ = b.database_identity()
    b.require(identity["managed"], "backend_not_managed")
    fields = unit_fields(b,"bevans-backend.service",["User","MainPID","NoNewPrivileges"])
    b.require(fields.get("User") == identity["runtime"] and fields.get("User") != "root"
              and fields.get("MainPID") == str(identity["pid"])
              and fields.get("NoNewPrivileges") == "yes", "backend_unit_unverified")
    args = [x.decode(errors="replace") for x in
            (Path("/proc")/str(identity["pid"])/"cmdline").read_bytes().split(b"\0") if x]
    b.require("-jar" in args and args.index("-jar")+1 < len(args) and
              args[args.index("-jar")+1] == str(JAR), "backend_jar_path_unverified")
    b.require(JAR.resolve() == JAR, "backend_jar_path_unsafe")
    return {"unitConfigSha256":unit_hash(b,"bevans-backend.service"),
            "currentJarSha256":b.digest(JAR),"managed":True}

def mcp_status(b):
    fields=unit_fields(b,"bevans-infra-mcp.service",["DynamicUser","NoNewPrivileges","MainPID"])
    b.require(fields.get("DynamicUser")=="yes" and fields.get("NoNewPrivileges")=="yes"
              and int(fields.get("MainPID","0"))>1, "mcp_unit_unverified")
    b.require(SERVER.resolve()==SERVER, "mcp_source_path_unsafe")
    return {"unitConfigSha256":unit_hash(b,"bevans-infra-mcp.service"),
            "currentServerSha256":b.digest(SERVER)}

def verify_state(b, current, params, names):
    b.require(all(current.get(k)==params.get(k) for k in names), "approved_state_changed")

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):
        return None

def approved_ci(b, params):
    # Public repository, no token and no caller-controlled host or path.
    root="https://api.github.com/repos/pethersonzada/bevans-backend/actions/runs/"
    opener=urllib.request.build_opener(NoRedirect())
    def get(url):
        req=urllib.request.Request(url,headers={"Accept":"application/vnd.github+json",
                                                 "User-Agent":"BeVans-infra"})
        with opener.open(req,timeout=10) as response:
            data=response.read(1024*1024+1)
            b.require(len(data)<=1024*1024,"ci_response_too_large")
            return json.loads(data)
    run=get(root+params["ciRunId"])
    b.require(run.get("head_sha")==params["commitSha"] and run.get("head_branch")=="main"
              and run.get("event")=="push" and run.get("name")=="Backend Tests"
              and run.get("status")=="completed" and run.get("conclusion")=="success"
              and str(run.get("id"))==params["ciRunId"],"ci_not_approved")
    jobs=get(root+params["ciRunId"]+"/jobs?per_page=100")
    b.require(jobs.get("total_count",101)<=100,"ci_jobs_unverified")
    for name in ("tests","OSV dependências Maven (candidato)"):
        b.require(any(j.get("name")==name and j.get("conclusion")=="success"
                      and j.get("status")=="completed" for j in jobs.get("jobs",[])),
                  "mandatory_ci_not_approved")

def copy_atomic(b, src, dst, expected, mode=0o644):
    b.require(b.digest(src)==expected,"artifact_hash_mismatch")
    if dst.exists() or dst.is_symlink():
        b.safe_file(dst)
    fd,name=tempfile.mkstemp(prefix=".bevans-",dir=dst.parent)
    try:
        with os.fdopen(fd,"wb") as out, src.open("rb") as inp:
            shutil.copyfileobj(inp,out,1024*1024)
            out.flush();os.fsync(out.fileno())
        os.chmod(name,mode)
        b.require(b.digest(Path(name))==expected,"copy_hash_mismatch")
        os.replace(name,dst)
        dfd=os.open(dst.parent,os.O_DIRECTORY)
        try: os.fsync(dfd)
        finally: os.close(dfd)
    finally:
        if os.path.exists(name): os.unlink(name)

def verify_jar(b, path, sha):
    b.require(b.digest(path)==sha and 1024<path.stat().st_size<=256*1024**2,
              "jar_unverified")
    with zipfile.ZipFile(path) as archive:
        names=set(archive.namelist())
        b.require("META-INF/MANIFEST.MF" in names and
                  any(n.endswith("/HealthController.class") for n in names)
                  and any(n.endswith("/DistribuicaoAtualizacaoController.class") for n in names)
                  and any(n.endswith("/ReservaAtualizacaoController.class") for n in names),
                  "jar_contract_missing")

@contextlib.contextmanager
def maintenance_lock(b):
    identity,_=b.database_identity()
    proc=subprocess.Popen(["/usr/sbin/runuser","-u","postgres","--",
        "/usr/lib/postgresql/14/bin/psql","-X","-qAt","-w","-v","ON_ERROR_STOP=1",
        "-h","/var/run/postgresql","-p","5432","-U","postgres","-d",identity["db"]],
        stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,
        text=True,env=b.SAFE_ENV,cwd="/")
    try:
        proc.stdin.write("""BEGIN;
SET LOCAL lock_timeout='3s';
SET LOCAL statement_timeout='20s';
LOCK TABLE public.viagem, public.execucoes_excursao IN SHARE MODE;
SELECT CASE WHEN
EXISTS (SELECT 1 FROM public.viagem WHERE status NOT IN ('FINALIZADA','CANCELADA','CONCLUIDA'))
OR EXISTS (SELECT 1 FROM public.execucoes_excursao WHERE estado NOT IN ('FINALIZADA','CANCELADA'))
THEN 'BUSY' ELSE 'READY' END;
""")
        proc.stdin.flush()
        ready,_,_=select.select([proc.stdout],[],[],12)
        b.require(ready and proc.stdout.readline().strip()=="READY","active_operation_or_lock")
        yield
    finally:
        try:
            proc.stdin.write("ROLLBACK;\n\\q\n");proc.stdin.flush()
        except (BrokenPipeError,OSError):
            pass
        try: proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.terminate()
            try: proc.wait(timeout=5)
            except subprocess.TimeoutExpired: proc.kill();proc.wait()
        proc.stdin.close();proc.stdout.close()

def backend_health(b):
    opener=urllib.request.build_opener(NoRedirect())
    until=time.monotonic()+45
    while time.monotonic()<until:
        try:
            with opener.open("http://127.0.0.1:8080/health",timeout=3) as response:
                if response.status==200 and response.read(16).strip()==b"OK":
                    identity,_=b.database_identity()
                    b.require(identity["managed"],"backend_identity_changed")
                    return
        except Exception:
            pass
        time.sleep(2)
    raise b.Refused("backend_health_failed")

def backend_change(b, record, action, params):
    current=backend_status(b)
    verify_state(b,current,params,["unitConfigSha256","currentJarSha256"])
    old=params["currentJarSha256"]
    backup=b.ROOT/"rollback"/(old+".jar")
    if backup.exists() or backup.is_symlink():
        b.require(b.digest(backup)==old,"rollback_artifact_conflict")
    else:
        b.require(shutil.disk_usage(b.ROOT).free>=JAR.stat().st_size+5*1024**3,"disk_reserve")
        copy_atomic(b,JAR,backup,old,0o600)
    candidate=None
    if action=="backend_deploy":
        approved_ci(b,params)
        candidate=CANDIDATE
        verify_jar(b,candidate,params["candidateJarSha256"])
        identity,_=b.database_identity()
        b.require(b.migration_state(identity)=="present","migration039_required")
    elif action=="backend_rollback":
        candidate=b.ROOT/"rollback"/(params["candidateJarSha256"]+".jar")
        b.require(b.digest(candidate)==params["candidateJarSha256"],"rollback_hash_mismatch")
    # Persist a recovery marker only AFTER taking the operational lock.
    # An interrupted worker is recoverable by the fixed systemd ExecStopPost.
    try:
        with maintenance_lock(b):
            record["recovery"]={"kind":"backend","previousSha256":old}
            b.atomic_json(b.job_path(record["id"]),record)
            b.run(["/usr/bin/systemctl","stop","bevans-backend.service"],timeout=60)
            b.require(b.service_status("backend")["active"]=="inactive","backend_stop_unverified")
        if candidate is not None:
            copy_atomic(b,candidate,JAR,params["candidateJarSha256"])
        b.run(["/usr/bin/systemctl","start","bevans-backend.service"],timeout=60)
        backend_health(b)
        expected=params.get("candidateJarSha256",old)
        b.require(b.digest(JAR)==expected,"deployed_jar_hash_mismatch")
        record.pop("recovery",None)
        return {"health":"OK","jarSha256":expected,"schema_rollback":False}
    except Exception:
        if "recovery" in record:
            try:
                recover(b,record)
            except Exception:
                raise b.Refused("backend_rollback_failed")
            raise b.Refused("backend_change_failed_rolled_back")
        raise

def anonymous_denied(b):
    # Exercise the same public TLS route via loopback without bearer token.
    raw=b.run(["/usr/bin/curl","--silent","--show-error","--max-time","8",
               "--resolve",CERT_NAME+":443:127.0.0.1","--output","/dev/null",
               "--write-out","%{http_code}","-H","Content-Type: application/json",
               "--data",'{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"ping","arguments":{}}}',
               "https://"+CERT_NAME+"/infra/mcp"]).stdout
    b.require(raw in ("401","403"),"anonymous_auth_check_failed")

def mcp_change(b, record, params):
    current=mcp_status(b)
    verify_state(b,current,params,["unitConfigSha256","currentServerSha256"])
    anonymous_denied(b)
    old=params["currentServerSha256"]; new=params["candidateServerSha256"]
    src=b.ROOT/"candidates"/(new+".py")
    b.require(b.digest(src)==new,"candidate_hash_mismatch")
    compile(src.read_bytes(),"server.py","exec")
    backup=b.ROOT/"rollback"/(old+".py")
    if backup.exists() or backup.is_symlink():
        b.require(b.digest(backup)==old,"mcp_backup_conflict")
    else:
        copy_atomic(b,SERVER,backup,old,0o600)
    record["recovery"]={"kind":"mcp","previousSha256":old}
    b.atomic_json(b.job_path(record["id"]),record)
    try:
        copy_atomic(b,src,SERVER,new)
        b.run(["/usr/bin/systemctl","restart","bevans-infra-mcp.service"],timeout=40)
        b.require(b.service_status("mcp")["active"]=="active","mcp_not_active")
        anonymous_denied(b)
        # Positive confirmation is a separate owner-authenticated tool call.
        record["status"]="waiting_confirmation"
        b.atomic_json(b.job_path(record["id"]),record)
        marker=b.ROOT/"approvals"/("confirm-"+record["id"]+".json")
        deadline=time.monotonic()+90
        while time.monotonic()<deadline:
            if marker.exists():
                b.require(b.read_json(marker)=={"candidateServerSha256":new},"confirmation_invalid")
                b.require(b.digest(SERVER)==new,"mcp_source_changed")
                anonymous_denied(b)
                record.pop("recovery",None)
                return {"serverSha256":new,"anonymous_denied":True,"owner_confirmed":True}
            time.sleep(2)
        raise b.Refused("mcp_confirmation_timeout")
    except Exception:
        try:
            recover(b,record)
        except Exception:
            raise b.Refused("mcp_rollback_failed")
        raise b.Refused("mcp_update_failed_rolled_back")

def recover(b,record):
    marker=record.get("recovery")
    if not marker:
        return
    b.keys(marker,["kind","previousSha256"])
    old=marker["previousSha256"]
    b.require(type(old) is str and b.HEX64.fullmatch(old),"recovery_hash_invalid")
    if marker["kind"]=="backend":
        b.require(record["operation"] in ("backend_restart","backend_deploy","backend_rollback")
                  and record["critical"]["parameters"]["currentJarSha256"]==old,
                  "recovery_operation_mismatch")
        source=b.ROOT/"rollback"/(old+".jar")
        b.require(b.digest(source)==old,"recovery_artifact_invalid")
        state=b.service_status("backend")["active"]
        if b.digest(JAR)!=old:
            b.run(["/usr/bin/systemctl","stop","bevans-backend.service"],timeout=60)
            copy_atomic(b,source,JAR,old)
            state="inactive"
        if state!="active":
            b.run(["/usr/bin/systemctl","start","bevans-backend.service"],timeout=60)
        backend_health(b)
    elif marker["kind"]=="mcp":
        b.require(record["operation"]=="mcp_update" and
                  record["critical"]["parameters"]["currentServerSha256"]==old,
                  "recovery_operation_mismatch")
        source=b.ROOT/"rollback"/(old+".py")
        b.require(b.digest(source)==old,"recovery_artifact_invalid")
        if b.digest(SERVER)!=old:
            copy_atomic(b,source,SERVER,old)
            b.run(["/usr/bin/systemctl","restart","bevans-infra-mcp.service"],timeout=40)
        elif b.service_status("mcp")["active"]!="active":
            b.run(["/usr/bin/systemctl","start","bevans-infra-mcp.service"],timeout=40)
        anonymous_denied(b)
        b.require(b.service_status("mcp")["active"]=="active","mcp_rollback_not_active")
    else:
        raise b.Refused("recovery_kind_invalid")
    record.pop("recovery",None)
    record["evidence"]={"rolled_back":True,"previousSha256":old}
    b.atomic_json(b.job_path(record["id"]),record)

def confirm_mcp(b,jid,sha):
    b.require(type(sha) is str and b.HEX64.fullmatch(sha),"invalid_hash")
    record=b.read_json(b.job_path(jid))
    b.require(record["operation"]=="mcp_update" and record["status"]=="waiting_confirmation"
              and record["critical"]["parameters"]["candidateServerSha256"]==sha
              and b.digest(SERVER)==sha,"mcp_confirmation_not_expected")
    b.atomic_json(b.ROOT/"approvals"/("confirm-"+jid+".json"),{"candidateServerSha256":sha})
    return {"confirmed":True}

def execute(b,record):
    action=record["operation"]
    auth=record["critical"]
    b.require(int(time.time())<=auth["expiresAt"],"ticket_expired_before_execution")
    params=auth["parameters"]
    if action=="nginx_reload":
        verify_state(b,nginx_status(b),params,["configSha256"])
        b.require(b.service_status("nginx")["active"]=="active","nginx_not_active")
        b.run(["/usr/bin/systemctl","reload","nginx.service"],timeout=30)
        return {"reloaded":True,"tls":b.tls_status()}
    if action=="tls_renew":
        cert=b.tls_status()
        b.require(cert["sha256"]==params["certificateSha256"],"certificate_changed")
        b.require(ssl.cert_time_to_seconds(cert["not_after"])-time.time()<=30*86400,
                  "certificate_not_due")
        b.safe_file(Path("/etc/letsencrypt/renewal")/(CERT_NAME+".conf"))
        b.run(["/usr/bin/certbot","renew","--cert-name",CERT_NAME,"--non-interactive"],
              timeout=300)
        new=b.tls_status()
        b.require(new["sha256"]!=cert["sha256"],"certificate_not_changed")
        return {"renewed":True,"tls":new}
    if action=="publisher_disable":
        b.require(b.digest(PUBLISHER)==params["configSha256"],"publisher_config_changed")
        data=b.read_json(PUBLISHER)
        data.update(enabled=False,retentionEnabled=False)
        return {"configSha256":b.atomic_json(PUBLISHER,data),"enabled":False,
                "retentionEnabled":False}
    if action in ("backend_restart","backend_deploy","backend_rollback"):
        return backend_change(b,record,action,params)
    if action=="mcp_update":
        return mcp_change(b,record,params)
    raise b.Refused("critical_operation_not_allowed")
