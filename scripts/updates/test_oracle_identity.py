import json
import tempfile
import unittest
import zipfile
from pathlib import Path
from publish import verify_oracle_identity

class OracleIdentityTest(unittest.TestCase):
    def test_local_origin_and_real_abis(self):
        m={"channel":"experimental","commitSha":"a"*40,"runtimeId":"b"*64}
        key="c"*64
        identity={"buildOrigin":"oracle-vm",**m,"publicKeySha256":key}
        with tempfile.TemporaryDirectory() as temp:
            p=Path(temp)/"fixture.apk"
            def make(data, libs):
                with zipfile.ZipFile(p,"w") as z:
                    z.writestr("assets/bevans-release.json",json.dumps(data))
                    for abi in libs: z.writestr("lib/"+abi+"/libmapbox.so",b"fixture")
            make(identity,["arm64-v8a"])
            self.assertEqual(verify_oracle_identity(p,m,key,["arm64-v8a"]),{"libmapbox.so"})
            for bad in ({**identity,"buildRunId":"1"},{**identity,"channel":"stable"},{**identity,"publicKeySha256":"d"*64}):
                make(bad,["arm64-v8a"])
                with self.assertRaises(ValueError): verify_oracle_identity(p,m,key,["arm64-v8a"])
            make(identity,["arm64-v8a","x86"])
            with self.assertRaises(ValueError): verify_oracle_identity(p,m,key,["arm64-v8a"])
