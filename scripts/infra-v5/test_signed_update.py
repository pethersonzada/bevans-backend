import tempfile,unittest,time,secrets,os,sqlite3,fcntl
from pathlib import Path
from unittest.mock import patch
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding,PublicFormat
from signed_update import Updater,digest,payload

class Transactions(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory(dir=Path.home())
        self.addCleanup(tmp.cleanup)
        self.root=Path(tmp.name)
        (self.root/'private').mkdir(0o700)
        (self.root/'service').mkdir()
        self.server=self.root/'service/server.py'
        self.server.write_bytes(b'old')
        self.server.chmod(0o644)
        self.a,self.b,self.c=keys=[Ed25519PrivateKey.generate() for _ in range(3)]
        self.keys=[k.public_key().public_bytes(Encoding.Raw,PublicFormat.Raw) for k in keys]
        self.u=Updater(self.root,self.keys,lambda:None,'fixture-01')
        self.u.initialize_ledger()
        self.ticket=dict(instance='fixture-01',old=digest(b'old'),new=digest(b'new'),version=2,nonce=secrets.token_hex(32),expires=int(time.time())+120)

    def stage(self,owner=None):
        sig=self.a.sign(payload(b'artifact',[self.ticket['version'],digest(b'new')]))
        return self.u.stage(b'new',self.ticket,sig,(owner or self.b).sign(payload(b'approve',self.ticket)))

    def test_confirm(self):
        proof=payload(b'authenticated-probe',self.stage())
        self.assertRaises(InvalidSignature,self.u.confirm,self.b.sign(proof))
        self.u.confirm(self.c.sign(proof))
        self.assertRaises(ValueError,self.u.confirm,self.c.sign(proof))
        self.assertEqual(self.server.read_bytes(),b'new')

    def test_restart(self):
        self.stage()
        with patch('time.time',return_value=self.ticket['expires']):
            Updater(self.root,self.keys,lambda:None,'fixture-01').watchdog()
        self.assertEqual(self.server.read_bytes(),b'old')
        self.ticket['version']=3
        self.assertRaises(ValueError,self.stage)

    def test_failure(self):
        def fail():raise InterruptedError
        self.u.restart=fail
        self.assertRaises(InterruptedError,self.stage)
        Updater(self.root,self.keys,lambda:None,'fixture-01').watchdog()
        self.assertEqual(self.server.read_bytes(),b'old')
        self.assertRaises(ValueError,self.stage)

    def test_owner(self):
        self.assertRaises(InvalidSignature,self.stage,self.a)
        self.assertRaises(ValueError,Updater,self.root,[self.keys[0]]*3,None,'fixture-01')

    def test_expired(self):
        self.ticket['expires']=0
        self.assertRaises(ValueError,self.stage)


    def test_abrupt_exit_after_replace_is_recovered_immediately(self):
        pid=os.fork()
        if pid==0:
            self.u.restart=lambda:os._exit(23)
            try:
                self.stage()
            finally:
                os._exit(24)
        _,status=os.waitpid(pid,0)
        self.assertEqual(os.waitstatus_to_exitcode(status),23)
        self.assertEqual(self.server.read_bytes(),b'new')
        # No clock change: a staging interruption is recoverable before expiry.
        self.u.watchdog()
        self.assertEqual(self.server.read_bytes(),b'old')
        with self.u.locked() as db:
            self.assertEqual(db.execute("SELECT state FROM updates").fetchone()[0],'restored')
        self.assertRaises(ValueError,self.stage)

    def test_lost_ledger_fails_closed(self):
        self.stage()
        (self.root/'private/ledger.db').unlink()
        self.assertRaises((OSError,ValueError),self.u.watchdog)
        self.assertRaises(ValueError,self.u.initialize_ledger)
        self.assertFalse((self.root/'private/ledger.db').exists())

    def test_unsafe_lock_and_server(self):
        lock=self.root/'private/lock'
        lock.unlink()
        target=self.root/'unrelated'
        target.write_bytes(b'untouched')
        lock.symlink_to(target)
        self.assertRaises((OSError,ValueError),self.stage)
        self.assertEqual(target.read_bytes(),b'untouched')
        lock.unlink()
        self.server.unlink()
        self.server.symlink_to(target)
        self.assertRaises(ValueError,self.stage)
        self.assertEqual(target.read_bytes(),b'untouched')

    def test_hardlinked_backup_and_oversized_server(self):
        self.server.write_bytes(b'x'*(2**20+1))
        self.assertRaises(ValueError,self.stage)
        self.server.write_bytes(b'old')
        self.stage()
        backup=self.root/'private'/self.ticket['nonce']
        os.link(backup,self.root/'duplicate')
        with patch('time.time',return_value=self.ticket['expires']):
            self.assertRaises(ValueError,self.u.watchdog)
        self.assertEqual(self.server.read_bytes(),b'new')

    def test_instance_bound_ticket_and_verifier_proof(self):
        self.ticket['instance']='other-host'
        self.assertRaises(ValueError,self.stage)
        self.ticket['instance']='fixture-01'
        receipt=self.stage()
        wrong=receipt.copy()
        wrong[0]='other-host'
        self.assertRaises(InvalidSignature,self.u.confirm,self.c.sign(payload(b'authenticated-probe',wrong)))
        self.u.confirm(self.c.sign(payload(b'authenticated-probe',receipt)))

    def test_lock_contention_and_monotonic_version(self):
        with self.u.guard():
            self.assertRaises(BlockingIOError,self.stage)
        proof=payload(b'authenticated-probe',self.stage())
        self.u.confirm(self.c.sign(proof))
        self.ticket.update(old=digest(b'new'),nonce=secrets.token_hex(32))
        # Correctly signed downgrade is refused even with a fresh nonce.
        data=b'old'
        self.ticket['new']=digest(data)
        self.ticket['version']=1
        self.assertRaises(ValueError,self.u.stage,data,self.ticket,self.a.sign(payload(b'artifact',[1,digest(data)])),self.b.sign(payload(b'approve',self.ticket)))

    def test_durable_ledger_mandatory_and_insecure_ancestor(self):
        self.assertRaises(ValueError,self.u.initialize_ledger)
        self.root.chmod(0o777)
        try:
            self.assertRaises(ValueError,self.u.watchdog)
        finally:
            self.root.chmod(0o700)
