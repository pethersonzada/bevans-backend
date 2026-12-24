import gzip
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import recovery_diagnostics as d

class DiagnosticsTest(unittest.TestCase):
    def test_hash_and_gzip(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)/"backup.gz"
            p.write_bytes(gzip.compress(b"synthetic SQL fixture"))
            result = d.stable_file(p, gzip_check=True)
            self.assertEqual(result["sha256"], hashlib.sha256(p.read_bytes()).hexdigest())
            self.assertTrue(result["gzip_integrity"])
            self.assertFalse(result["restore_proven"])
            self.assertEqual(result["expanded_bytes"], 21)
            p.write_bytes(p.read_bytes()[:-3])
            with self.assertRaises((EOFError, OSError)):
                d.stable_file(p, gzip_check=True)
    def test_reject_symlink_and_expanded_limit(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)/"backup.gz"
            p.write_bytes(gzip.compress(b"a"*100))
            link = Path(tmp)/"link"
            link.symlink_to(p)
            with self.assertRaises(OSError):
                d.stable_file(link)
            with self.assertRaisesRegex(ValueError, "expanded_size_limit"):
                d.stable_file(p, gzip_check=True, max_expanded=10)
    def test_only_fixed_database_and_service(self):
        with self.assertRaises(ValueError):
            d.pg_args("postgres")
        with patch.object(d,"run") as run:
            with self.assertRaises(ValueError):
                d.journal_summary("other")
            run.assert_not_called()
    def test_journal_no_messages(self):
        with patch.object(d,"run",return_value='{"PRIORITY":"3","MESSAGE":"PRIVATE"}\n{"PRIORITY":"6"}'):
            result = d.journal_summary("backend")
        self.assertEqual(result["priority_counts"], {"3":1,"6":1})
        self.assertNotIn("PRIVATE",json.dumps(result))
    def test_comparison_minimized(self):
        a = {"schema":"PRIVATE", "tables":[["public","private_table",3]], "constraints":[],
             "indexes":[["public","table","index",True,True,"PRIVATE"]], "sequences":[],
             "sequence_state":[["public","seq",3,True]]}
        b = dict(a, tables=[["public","private_table",2]])
        result = d.summarize(a,b)
        self.assertFalse(result["tables"]["equal"])
        self.assertEqual(result["tables"]["source_rows"],3)
        self.assertTrue(result["schema_equal"])
        self.assertFalse(result["point_in_time_proof"])
        self.assertNotIn("PRIVATE",json.dumps(result))
        self.assertNotIn("private_table",json.dumps(result))
    def test_schema_normalization_preserves_sql(self):
        self.assertEqual(d.normalize_schema("\\restrict x\nCREATE TABLE x();\n\\unrestrict x"),"CREATE TABLE x();")
        self.assertNotEqual(d.normalize_schema("CREATE TABLE x();"),d.normalize_schema("CREATE TABLE y();"))

@unittest.skipUnless(os.getenv("BEVANS_DIAGNOSTICS_PG14_FIXTURE")=="1","requires isolated PG14")
class PostgresFixtureTest(unittest.TestCase):
    def test_catalog_comparison(self):
        bin = d.PG_BIN
        with tempfile.TemporaryDirectory(prefix="bevans-diagnostics-") as tmp:
            root=Path(tmp)
            socket=root/"socket"
            socket.mkdir(mode=0o700)
            data=root/"data"
            subprocess.run([bin/"initdb","-D",data,"-U","postgres","--auth-local=trust",
                            "--auth-host=reject","--locale=C"],check=True,stdout=subprocess.DEVNULL)
            try:
                subprocess.run([bin/"pg_ctl","-D",data,"-l",root/"log","-w","-t","30","-o",
                                f"-c listen_addresses='' -k {socket} -p 55497","start"],check=True,
                               stdout=subprocess.DEVNULL)
                def args(db):
                    return ["-h",str(socket),"-p","55497","-U","postgres","-w","-d",db]
                for db in (d.SOURCE,d.TARGET):
                    subprocess.run([bin/"createdb","-h",socket,"-p","55497","-U","postgres",db],check=True)
                    subprocess.run([bin/"psql",*args(db),"-v","ON_ERROR_STOP=1","-c",
                                    "CREATE TABLE fixture(id serial PRIMARY KEY, n int CHECK(n>0)); "
                                    "CREATE INDEX fixture_n ON fixture(n); INSERT INTO fixture(n) VALUES(1),(2);"],
                                   check=True,stdout=subprocess.DEVNULL)
                with patch.object(d,"pg_args",side_effect=args):
                    a,b=d.collect(d.SOURCE),d.collect(d.TARGET)
                    result=d.summarize(a,b)
                    self.assertTrue(result["schema_equal"])
                    for key in ("tables","constraints","indexes","sequences","sequence_state"):
                        self.assertTrue(result[key]["equal"],key)
                    self.assertEqual(result["tables"]["source_rows"],2)
                    self.assertEqual(result["indexes"]["invalid_restored"],0)
                    self.assertTrue(dict(d.rows(d.TARGET,d.ACL_SQL))["public_connect"])
                    self.assertTrue(all(not row[2] for row in d.rows(d.TARGET,d.MIGRATION_SQL)))
                    subprocess.run([bin/"psql",*args(d.TARGET),"-v","ON_ERROR_STOP=1","-c",
                                    "INSERT INTO fixture(n) VALUES(3);"],check=True,stdout=subprocess.DEVNULL)
                    changed=d.summarize(a,d.collect(d.TARGET))
                    self.assertFalse(changed["tables"]["equal"])
                    self.assertFalse(changed["sequence_state"]["equal"])
                    # Only the private Unix socket of this temporary cluster.
                    psql=[bin/"psql",*args(d.TARGET),"-X","-v","ON_ERROR_STOP=1"]
                    def execute(sql):
                        subprocess.run([*psql,"-c",sql],check=True,timeout=20,stdout=subprocess.DEVNULL)
                    execute("""CREATE TABLE usuarios(id bigint PRIMARY KEY);
                              CREATE TABLE viagem(id bigint PRIMARY KEY);
                              CREATE TABLE execucoes_excursao(id bigint PRIMARY KEY);
                              INSERT INTO usuarios VALUES(1);""")
                    migrations=Path(__file__).resolve().parents[2]/"docs/migrations"
                    for name in ("038-navigation-directions-lease.sql","039-reserva-atualizacao.sql",
                                 "040-directions-excursoes.sql"):
                        subprocess.run([*psql,"-f",migrations/name],check=True,timeout=20)
                    probes=[r for r in d.rows(d.TARGET,d.MIGRATION_SQL) if r[0] in ("038","039","040")]
                    self.assertEqual(len(probes),10)
                    self.assertTrue(all(r[2] for r in probes),probes)
                    execute("""DO $bevans$
                    DECLARE token uuid := '11111111-1111-1111-1111-111111111111';
                    BEGIN
                      INSERT INTO reservas_atualizacao VALUES(1,token,now(),'PREPARACAO');
                      BEGIN
                        INSERT INTO reservas_atualizacao VALUES(1,token,now(),'CONFIRMACAO');
                        RAISE EXCEPTION 'reserva duplicada';
                      EXCEPTION WHEN unique_violation THEN NULL; END;
                      BEGIN
                        UPDATE reservas_atualizacao SET fase='INVALIDA';
                        RAISE EXCEPTION 'fase invalida aceita';
                      EXCEPTION WHEN check_violation THEN NULL; END;
                      UPDATE reservas_atualizacao SET fase='CONFIRMACAO';
                      INSERT INTO escritas_atualizacao VALUES(1,token,now());
                      DELETE FROM usuarios WHERE id=1;
                      IF EXISTS(SELECT FROM reservas_atualizacao) OR EXISTS(SELECT FROM escritas_atualizacao)
                      THEN RAISE EXCEPTION 'registros orfaos'; END IF;
                    END $bevans$;""")
                    execute(f'REVOKE CONNECT ON DATABASE "{d.TARGET}" FROM PUBLIC')
                    self.assertFalse(dict(d.rows(d.TARGET,d.ACL_SQL))["public_connect"])
            finally:
                if (data/"postmaster.pid").exists():
                    subprocess.run([bin/"pg_ctl","-D",data,"-m","fast","-w","-t","30","stop"],check=True,
                                   stdout=subprocess.DEVNULL)

if __name__=="__main__":
    unittest.main()
