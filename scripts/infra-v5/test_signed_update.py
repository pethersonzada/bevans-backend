import tempfile,unittest,time,secrets
from pathlib import Path
from unittest.mock import patch
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding,PublicFormat
from signed_update import Updater,digest,payload

class Transactions(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root=Path(tmp.name)
        (self.root/'private').mkdir(0o700)
        (self.root/'service').mkdir()
        self.server=self.root/'service/server.py'
        self.server.write_bytes(b'old')
        self.server.chmod(0o644)
        self.a,self.b,self.c=keys=[Ed25519PrivateKey.generate() for _ in range(3)]
        self.keys=[k.public_key().public_bytes(Encoding.Raw,PublicFormat.Raw) for k in keys]
        self.u=Updater(self.root,self.keys,lambda:None)
        self.ticket=dict(old=digest(b'old'),new=digest(b'new'),version=2,nonce=secrets.token_hex(32),expires=int(time.time())+120)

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
            Updater(self.root,self.keys,lambda:None).watchdog()
        self.assertEqual(self.server.read_bytes(),b'old')
        self.ticket['version']=3
        self.assertRaises(ValueError,self.stage)

    def test_failure(self):
        def fail():raise InterruptedError
        self.u.restart=fail
        self.assertRaises(InterruptedError,self.stage)
        Updater(self.root,self.keys,lambda:None).watchdog()
        self.assertEqual(self.server.read_bytes(),b'old')
        self.assertRaises(ValueError,self.stage)

    def test_owner(self):
        self.assertRaises(InvalidSignature,self.stage,self.a)
        self.assertRaises(ValueError,Updater,self.root,[self.keys[0]]*3,None)

    def test_expired(self):
        self.ticket['expires']=0
        self.assertRaises(ValueError,self.stage)
