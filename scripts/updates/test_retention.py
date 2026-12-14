import fcntl
import os
import pathlib
import subprocess
import sys
import tempfile
import time
import unittest
from bevans_retention import FILES, Policy, prune, totals

class Retention(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.root=pathlib.Path(self.tmp.name)
        (self.root/"read.lock").touch()
        for c in ("stable","experimental"):(self.root/c).mkdir()
        self.now=time.time()
    def tearDown(self):self.tmp.cleanup()
    def release(self,c,v,days=40):
        p=self.root/c/str(v);p.mkdir()
        for name in FILES:(p/name).write_bytes(b"x"*100)
        t=self.now-days*86400;os.utime(p,(t,t))
        return p
    def point(self,c,current,previous=None):
        (self.root/c/"current").write_text(str(current))
        if previous is not None:(self.root/c/"previous").write_text(str(previous))
    def test_dry_run_current_previous_both_channels_and_idempotence(self):
        for c,base in (("stable",10),("experimental",20)):
            for v in range(base,base+4):self.release(c,v)
            self.point(c,base+3,base+2)
        before=totals(self.root)
        self.assertTrue(prune(self.root,1000000,0,Policy(),dry_run=True,now=self.now))
        self.assertEqual(before,totals(self.root))
        self.assertTrue(prune(self.root,1000000,0,Policy(),now=self.now))
        for c,base in (("stable",10),("experimental",20)):
            self.assertFalse((self.root/c/str(base)).exists())
            self.assertTrue((self.root/c/str(base+2)).exists())
            self.assertTrue((self.root/c/str(base+3)).exists())
        after=totals(self.root)
        self.assertTrue(prune(self.root,1000000,0,Policy(),now=self.now))
        self.assertEqual(after,totals(self.root))
    def test_quota_pressure_protects_rollback_and_resume_grace(self):
        old=self.release("stable",10,days=3)
        fresh=self.release("stable",11,days=0)
        previous=self.release("stable",12,days=1)
        current=self.release("stable",13,days=0)
        self.point("stable",13,12)
        quota=totals(self.root)[0]-500
        self.assertTrue(prune(self.root,quota,0,Policy(keep_previous=5),now=self.now))
        self.assertFalse(old.exists())
        self.assertTrue(fresh.exists() and previous.exists() and current.exists())
        with self.assertRaises(ValueError):prune(self.root,1,0,Policy(),now=self.now)
        self.assertTrue(previous.exists() and current.exists())
    def test_abandoned_upload_trash_and_bad_pointer(self):
        self.release("stable",10);self.point("stable",10)
        stale=self.root/".incoming-abcdef12";stale.mkdir()
        (stale/"bevans-arm64.apk").write_bytes(b"partial")
        t=self.now-48*3600;os.utime(stale,(t,t))
        fresh=self.root/".incoming-abcdef34";fresh.mkdir()
        trash=self.root/(".trash-"+"a"*32);trash.mkdir()
        (trash/"release-notes.md").write_bytes(b"remaining")
        self.assertTrue(prune(self.root,1000000,0,Policy(),now=self.now))
        self.assertFalse(stale.exists() or trash.exists())
        self.assertTrue(fresh.exists())
        (self.root/"stable/previous").write_text("999")
        with self.assertRaises(ValueError):prune(self.root,1000000,0,Policy(),now=self.now)
    def test_symlink_hardlink_and_unknown_entry_fail_closed(self):
        old=self.release("stable",10)
        self.release("stable",11);self.release("stable",12)
        self.point("stable",12,11)
        link=self.root/"stable/9"
        link.symlink_to(old,target_is_directory=True)
        with self.assertRaises(ValueError):prune(self.root,1000000,0,Policy(),now=self.now)
        link.unlink()
        outside=self.root/"unknown";os.link(old/"bevans-arm64.apk",outside)
        with self.assertRaises(ValueError):prune(self.root,1000000,0,Policy(),now=self.now)
        outside.unlink()
        (old/"unknown").write_text("unexpected")
        with self.assertRaises(ValueError):prune(self.root,1000000,0,Policy(),now=self.now)
        self.assertTrue(old.exists())
    def test_interprocess_reader_and_publisher_contention(self):
        old=self.release("stable",10);self.release("stable",11);self.release("stable",12)
        self.point("stable",12,11)
        for name,method in (("read.lock","lockf"),(".publish.lock","flock")):
            script="import fcntl,sys; f=open(sys.argv[1],'a+'); getattr(fcntl,sys.argv[2])(f,fcntl.LOCK_SH if sys.argv[2]=='lockf' else fcntl.LOCK_EX); print('ready',flush=True); sys.stdin.readline()"
            with subprocess.Popen([sys.executable,"-c",script,str(self.root/name),method],
                                  stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True) as child:
                try:
                    self.assertEqual("ready",child.stdout.readline().strip())
                    with self.assertRaises(ValueError):prune(self.root,1000000,0,Policy(),now=self.now)
                    self.assertTrue(old.exists())
                finally:
                    child.stdin.write("\n");child.stdin.flush();child.wait(timeout=5)
        self.assertTrue(prune(self.root,1000000,0,Policy(),now=self.now))
        self.assertFalse(old.exists())
    def test_newer_orphan_and_unavailable_reserve_are_not_deleted(self):
        self.release("stable",10);self.release("stable",11)
        orphan=self.release("stable",12);self.point("stable",11,10)
        with self.assertRaises(ValueError):prune(self.root,1000000,2**60,Policy(),now=self.now)
        self.assertTrue(orphan.exists())
        self.assertTrue(prune(self.root,1000000,0,Policy(),now=self.now))
        self.assertTrue(orphan.exists())

if __name__=="__main__":unittest.main()
