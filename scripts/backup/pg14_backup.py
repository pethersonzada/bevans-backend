#!/usr/bin/env python3
"""Backup lógico PostgreSQL 14 e prova de restauração em cluster Unix isolado.
Não invocar restore na VM de produção. Somente backups de origem confiável.
"""
import argparse
import contextlib
import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import tempfile
import uuid

FILES = ("database.dump", "schema.sql", "counts.json", "roles.sql",
         "tablespaces.json", "databases.json", "metadata.json", "toc.txt")
GIB = 1024**3
COUNT_SQL = r"""
SELECT format('SELECT json_build_array(%L,count(*)) FROM ONLY %I.%I',
              quote_ident(n.nspname)||'.'||quote_ident(c.relname),
              n.nspname,c.relname)
FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
WHERE c.relkind IN ('r','p') AND n.nspname NOT LIKE 'pg\_%'
AND n.nspname <> 'information_schema'
ORDER BY n.nspname,c.relname
\gexec
"""
META_SQL = """SELECT json_build_object(
'server_version',current_setting('server_version'),
'version_num',current_setting('server_version_num')::int,
'database',datname,'owner',pg_get_userbyid(datdba),
'encoding',pg_encoding_to_char(encoding),'collate',datcollate,'ctype',datctype,
'bytes',pg_database_size(datname))
FROM pg_database WHERE datname=current_database();"""


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def write_json(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, sort_keys=True, indent=2)+"\n",
                    encoding="utf-8")


def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024*1024), b""):
            h.update(chunk)
    return h.hexdigest()


def normalize_schema(data):
    # Recent minor releases add a random psql restrict key; ignore only that
    # and version comments. Never ignore SQL statements or privilege changes.
    return "\n".join(l for l in data.splitlines()
                     if not re.match(r"^\\(?:un)?restrict\s", l)
                     and not l.startswith(("-- Dumped from database version ",
                                           "-- Dumped by pg_dump version ")))


class Tools:
    def __init__(self, bin_dir):
        self.bin = Path(bin_dir).resolve(strict=True)
        self.env = {k:v for k,v in os.environ.items() if not k.startswith("PG")}
        self.env.update({"PGCLIENTENCODING":"UTF8", "PGPASSFILE":"/dev/null",
                         "LC_ALL":"C", "PGCONNECT_TIMEOUT":"5"})
        for tool in ("pg_dump", "pg_dumpall", "pg_restore", "psql", "initdb", "pg_ctl", "createdb"):
            version = self.run(tool, "--version")
            require(re.search(r"\b14(?:\.\d+)?\b", version), "Ferramenta nao e PostgreSQL 14: "+tool)

    def cmd(self, tool, *args):
        return [str(self.bin/tool), *map(str,args)]

    def run(self, tool, *args, sql=None, out=None):
        result = subprocess.run(self.cmd(tool,*args), input=sql, text=True,
                                encoding="utf-8", stdout=out or subprocess.PIPE,
                                env=self.env, check=True)
        return result.stdout or ""

    def psql(self, conn, sql):
        return self.run("psql", "-X", "-qAt", "-v", "ON_ERROR_STOP=1", *conn, sql=sql)


def conn(socket, port, user, database):
    path = Path(socket)
    require(path.is_absolute() and "," not in str(path), "Exigir um socket Unix local")
    require(1 <= int(port) <= 65535, "Porta invalida")
    require(re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", database), "Nome de banco simples exigido")
    require(re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", user), "Nome de usuario simples exigido")
    require(stat.S_ISSOCK((path/(".s.PGSQL."+str(port))).stat().st_mode), "Socket ausente")
    return ["-h",str(path),"-p",str(port),"-U",user,"-d",database,"-w"]


def counts(tools, c, snapshot=None):
    start = "BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;\n"
    if snapshot:
        require(re.fullmatch(r"[0-9A-Fa-f-]+",snapshot), "Snapshot invalido")
        start += "SET TRANSACTION SNAPSHOT '"+snapshot+"';\n"
    raw = tools.psql(c,start+COUNT_SQL+"\nCOMMIT;\n")
    return sorted([json.loads(l) for l in raw.splitlines() if l.strip()])


def backup(tools, c, out):
    meta = json.loads(tools.psql(c,META_SQL))
    require(140000 <= meta["version_num"] < 150000, "Servidor de origem nao e PostgreSQL 14")
    out = Path(out).absolute()
    require(out.parent.is_dir(), "Diretorio pai precisa existir")
    require(shutil.disk_usage(out.parent).free >= 2*meta["bytes"]+5*GIB,
            "Espaco insuficiente: exigir 2x tamanho do banco mais 5 GiB")
    out.mkdir(mode=0o700)  # no overwrite; incomplete bundles cannot restore
    (out/"INCOMPLETE").touch()
    meta.update({"utc":datetime.datetime.now(datetime.timezone.utc).isoformat(),
                 "pg_dump":tools.run("pg_dump","--version").strip()})
    write_json(out/"metadata.json",meta)
    # Roles/tablespaces/databases are separate cluster metadata. Freeze role/DDL
    # changes for the window; their snapshots are not atomic with the data dump.
    tools.run("pg_dumpall", "--roles-only", "--no-role-passwords",
              *c[:6], "-l", c[7], "-w", "-f", out/"roles.sql")
    write_json(out/"tablespaces.json", json.loads(tools.psql(c,
        "SELECT coalesce(json_agg(json_build_object('name',spcname,'location',pg_tablespace_location(oid)) ORDER BY spcname),'[]') FROM pg_tablespace;")))
    write_json(out/"databases.json",json.loads(tools.psql(c,
        "SELECT coalesce(json_agg(json_build_object('name',datname,'owner',pg_get_userbyid(datdba)) ORDER BY datname),'[]') FROM pg_database WHERE datallowconn;")))
    p = subprocess.Popen(tools.cmd("psql","-X","-qAt","-v","ON_ERROR_STOP=1",*c),
                         stdin=subprocess.PIPE,stdout=subprocess.PIPE,
                         text=True,encoding="utf-8",env=tools.env)
    try:
        p.stdin.write("BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;\nSELECT pg_export_snapshot();\n")
        p.stdin.flush()
        snapshot = p.stdout.readline().strip()
        require(re.fullmatch(r"[0-9A-Fa-f-]+",snapshot),"Exportacao de snapshot falhou")
        tools.run("pg_dump",*c,"--format=custom","--compress=6","--lock-wait-timeout=5s",
                  "--snapshot",snapshot,"-f",out/"database.dump")
        tools.run("pg_dump",*c,"--schema-only","--no-tablespaces","--lock-wait-timeout=5s",
                  "--snapshot",snapshot,"-f",out/"schema.sql")
        write_json(out/"counts.json",counts(tools,c,snapshot))
        p.stdin.write("ROLLBACK;\n\\q\n"); p.stdin.flush()
        require(p.wait(timeout=10)==0,"Sessao do snapshot falhou")
    finally:
        if p.poll() is None:
            p.terminate()
            p.wait(timeout=10)
        p.stdin.close()
        p.stdout.close()
    (out/"toc.txt").write_text(tools.run("pg_restore","-l",out/"database.dump"),encoding="utf-8")
    write_json(out/"sha256.json",{name:digest(out/name) for name in FILES})
    (out/"INCOMPLETE").unlink()
    print("Backup gerado; restauracao ainda nao comprovada:",out)
    return out


def verify_bundle(out):
    out = Path(out).resolve(strict=True)
    require(not (out/"INCOMPLETE").exists(),"Backup incompleto")
    require(not (out/"sha256.json").is_symlink(),"Manifesto nao pode ser symlink")
    hashes = json.loads((out/"sha256.json").read_text(encoding="utf-8"))
    require(set(hashes)==set(FILES),"Manifesto incompleto")
    for name, expected in hashes.items():
        path=out/name
        require(not path.is_symlink() and path.is_file() and digest(path)==expected,
                "Integridade invalida: "+name)
    return out


@contextlib.contextmanager
def cluster(tools, scratch, user):
    require(os.geteuid()!=0,"Cluster de ensaio deve executar sem root")
    with tempfile.TemporaryDirectory(prefix="bevans-pg14-",dir=scratch) as tmp:
        root=Path(tmp)
        # Restrict paths used by pg_ctl's shell command.
        require(re.fullmatch(r"/[A-Za-z0-9_./-]+",tmp),"Scratch deve ter caminho simples")
        data=root/"data"
        sock=root/"socket"
        sock.mkdir(mode=0o700)
        tools.run("initdb","-D",data,"-U",user,"--auth-local=trust",
                  "--auth-host=reject","--locale=C","--encoding=UTF8")
        try:
            tools.run("pg_ctl","-D",data,"-l",root/"server.log","-w","-t","30",
                      "-o",f"-c listen_addresses='' -k {sock} -p 55496","start")
            yield sock, 55496, user
        finally:
            if (data/"postmaster.pid").exists():
                tools.run("pg_ctl","-D",data,"-m","fast","-w","-t","30","stop")


def restore(tools, bundle, scratch):
    out=verify_bundle(bundle)
    meta=json.loads((out/"metadata.json").read_text(encoding="utf-8"))
    require(140000 <= meta["version_num"] < 150000,"Backup nao e PG14")
    require(shutil.disk_usage(scratch).free >= 2*meta["bytes"]+GIB,"Espaco insuficiente para ensaio")
    admin="bevans_restore_"+uuid.uuid4().hex[:16]
    db=meta["database"]
    require(db not in ("postgres","template0","template1") and re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*",db),
            "Somente banco de aplicacao; bancos de sistema exigem runbook separado")
    with cluster(tools,scratch,admin) as (sock,port,user):
        base=conn(sock,port,user,"postgres")
        tools.run("psql","-X","-v","ON_ERROR_STOP=1",*base,"-f",out/"roles.sql")
        tools.run("createdb","-h",sock,"-p",port,"-U",user,"-w","-T","template0",
                  "-O",meta["owner"],"-E",meta["encoding"],"--lc-collate",meta["collate"],
                  "--lc-ctype",meta["ctype"],db)
        target=conn(sock,port,user,db)
        tools.run("pg_restore",*target,"--exit-on-error","--single-transaction",
                  "--no-tablespaces",out/"database.dump")
        expected=json.loads((out/"counts.json").read_text(encoding="utf-8"))
        actual=counts(tools,target)
        require(expected==actual,"Contagens divergentes")
        schema=tools.run("pg_dump",*target,"--schema-only","--no-tablespaces")
        original=(out/"schema.sql").read_text(encoding="utf-8")
        require(normalize_schema(schema)==normalize_schema(original),"Schema, indices, funcoes ou grants divergentes")
        invalid=tools.psql(target,"SELECT count(*) FROM pg_index WHERE NOT indisvalid OR NOT indisready;").strip()
        require(invalid=="0","Indices invalidos")
        print(json.dumps({"status":"restored","tables":len(actual),"rows":sum(row[1] for row in actual),
                          "schema_equal":True,"invalid_indexes":0,"postgres":meta["server_version"]}))
    # Cluster only existed in private scratch and has been shut down.


def fixture(tools,scratch):
    with tempfile.TemporaryDirectory(prefix="bevans-backup-fixture-",dir=scratch) as tmp:
        with cluster(tools,scratch,"fixture_admin") as (sock,port,user):
            c=conn(sock,port,user,"postgres")
            tools.psql(c,"CREATE ROLE bevans_fixture LOGIN; CREATE DATABASE bevans_fixture OWNER bevans_fixture;")
            c=conn(sock,port,user,"bevans_fixture")
            tools.psql(c,"""
CREATE SCHEMA app AUTHORIZATION bevans_fixture;
SET ROLE bevans_fixture;
CREATE TABLE app.parent(id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY);
CREATE TABLE app.child(id bigint PRIMARY KEY, parent_id bigint REFERENCES app.parent(id), n int CHECK(n>0));
CREATE INDEX child_n ON app.child(n);
CREATE FUNCTION app.double_n(n int) RETURNS int LANGUAGE SQL IMMUTABLE AS 'SELECT n*2';
INSERT INTO app.parent DEFAULT VALUES;
INSERT INTO app.child VALUES (1,1,4),(2,1,5);
RESET ROLE;
""")
            out=backup(tools,c,Path(tmp)/"backup")
        restore(tools,out,scratch)
        with (out/"database.dump").open("ab") as f:
            f.write(b"tamper")
        try:
            verify_bundle(out)
        except RuntimeError:
            print("Teste negativo: adulteracao detectada")
        else:
            raise RuntimeError("Adulteracao aceita")


def main():
    os.umask(0o077)
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bin-dir",default="/usr/lib/postgresql/14/bin")
    sub=parser.add_subparsers(dest="mode",required=True)
    b=sub.add_parser("backup")
    for arg in ("socket","user","database","out"):
        b.add_argument("--"+arg,required=True)
    b.add_argument("--port",type=int,required=True)
    r=sub.add_parser("restore")
    r.add_argument("--bundle",required=True)
    r.add_argument("--scratch",required=True)
    f=sub.add_parser("fixture")
    f.add_argument("--scratch",required=True)
    a=parser.parse_args()
    tools=Tools(a.bin_dir)
    if a.mode=="backup":
        backup(tools,conn(a.socket,a.port,a.user,a.database),a.out)
    elif a.mode=="restore":
        restore(tools,a.bundle,a.scratch)
    else:
        fixture(tools,a.scratch)


if __name__=="__main__":
    main()
