import io, json, pathlib, subprocess, tarfile, tempfile, unittest, hashlib, base64
from publish import publish, rollback, CERT
from bevans_retention import Policy, prune, totals, MARGIN
import os, time
from unittest.mock import patch
class Publication(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.root=pathlib.Path(self.tmp.name)
        for c in ("stable","experimental"):(self.root/c).mkdir()
        (self.root/"read.lock").touch()
        self.key=self.root/"key.pem"
        subprocess.run(["openssl","genpkey","-algorithm","RSA","-pkeyopt","rsa_keygen_bits:2048","-out",str(self.key)],check=True,stderr=subprocess.DEVNULL)
        subprocess.run(["openssl","pkey","-in",str(self.key),"-pubout","-out",str(self.root/"manifest-public.pem")],check=True)
    def tearDown(self):self.tmp.cleanup()
    def bundle(self,v,channel="stable",missing=False,tamper=False,traversal=False):
        files={};arts=[]
        for variant,abis in [("arm64",["arm64-v8a"]),("universal",["arm64-v8a","armeabi-v7a","x86","x86_64"])]:
            name="bevans-"+variant+".apk";data=b"synthetic-"+variant.encode();files[name]=data
            arts.append(dict(variant=variant,abis=abis,url=f"/atualizacoes/distribuicao/{channel}/{v}/{variant}/apk",bytes=len(data),sha256=hashlib.sha256(data).hexdigest()))
        raw=json.dumps(dict(schema=2,channel=channel,versionCode=v,packageName="com.bevans.app",certificateSha256=CERT,artifacts=arts,versionName="1.0.0",commitSha="a"*40,runtimeId="b"*64,releasedAt="2026-12-14T00:00:00Z",minAndroidSdk=28,minInstalledVersionCode=1,notes="synthetic")).encode()
        files["update-manifest.json"]=raw
        files["update-manifest.json.sig"]=base64.b64encode(subprocess.check_output(["openssl","dgst","-sha256","-sign",str(self.key)],input=raw))
        files["checksums.sha256"]="".join(f"{a['sha256']}  bevans-{a['variant']}.apk\n" for a in arts).encode()
        files["release-notes.md"]=b"synthetic"
        if missing:del files["bevans-arm64.apk"]
        if tamper:files["bevans-arm64.apk"]=b"corrupt"
        if traversal:files["../evil"]=b"bad"
        out=io.BytesIO()
        with tarfile.open(fileobj=out,mode="w") as tar:
            for name,data in files.items():
                member=tarfile.TarInfo(name);member.size=len(data);tar.addfile(member,io.BytesIO(data))
        out.seek(0);return out
    def test_monotonic_atomic_and_rollback(self):
        self.assertEqual(("stable",11),publish(self.bundle(11),self.root,1000000,0,10))
        for b in [self.bundle(12,missing=True),self.bundle(12,tamper=True),self.bundle(12,traversal=True),self.bundle(11,"experimental")]:
            with self.assertRaises(ValueError):publish(b,self.root,1000000,0,10)
            self.assertEqual("11",(self.root/"stable/current").read_text().strip())
        self.assertEqual(("stable",12),publish(self.bundle(12),self.root,1000000,0,10))
        self.assertEqual(("stable",11),rollback(self.root,"stable"))
        self.assertEqual("12",(self.root/"highwater").read_text().strip())
        with self.assertRaises(ValueError):publish(self.bundle(12,"experimental"),self.root,1000000,0,10)
    def test_publicacao_invalida_nao_remove_release_elegivel(self):
        for version in (11,12,13,14):
            publish(self.bundle(version),self.root,1000000,0,10)
        old=self.root/"stable/11"
        t=time.time()-40*86400;os.utime(old,(t,t))
        with self.assertRaises(ValueError):publish(self.bundle(15,tamper=True),self.root,1000000,0,10)
        self.assertTrue(old.exists())
        self.assertEqual("14",(self.root/"stable/current").read_text().strip())
        self.assertTrue(prune(self.root,1000000,0,Policy(),dry_run=True))
        self.assertTrue(old.exists())
        publish(self.bundle(15),self.root,1000000,0,10)
        self.assertFalse(old.exists())
        self.assertTrue((self.root/"stable/14").is_dir())
        self.assertTrue((self.root/"stable/15").is_dir())
    def test_rollback_recusa_manifesto_linkado(self):
        publish(self.bundle(11),self.root,1000000,0,10)
        publish(self.bundle(12),self.root,1000000,0,10)
        p=self.root/"stable/11/update-manifest.json"
        saved=self.root/"saved-manifest";p.rename(saved);p.symlink_to(saved)
        with self.assertRaises(ValueError):rollback(self.root,"stable")
        self.assertEqual("12",(self.root/"stable/current").read_text().strip())
    def test_staging_agregado_e_falha_de_alocacao_preservam_ativo(self):
        publish(self.bundle(11),self.root,1000000,0,10)
        stale=self.root/".incoming-abcdef12";stale.mkdir()
        (stale/"bevans-arm64.apk").write_bytes(b"x"*100000)
        with self.assertRaises(ValueError):
            publish(self.bundle(12),self.root,150000,0,10)
        self.assertEqual("11",(self.root/"stable/current").read_text().strip())
        self.assertFalse((self.root/"stable/12").exists())
        self.assertTrue(stale.exists())
        with patch("publish.os.posix_fallocate",side_effect=OSError("sem espaco")):
            with self.assertRaises(OSError):publish(self.bundle(12),self.root,1000000,0,10)
        self.assertEqual("11",(self.root/"stable/current").read_text().strip())
        self.assertEqual([stale],list(self.root.glob(".incoming-*")))
    def test_quota(self):
        with self.assertRaises(ValueError):publish(self.bundle(11),self.root,1,0,10)
        self.assertFalse((self.root/"stable/current").exists())
if __name__=="__main__":unittest.main()
