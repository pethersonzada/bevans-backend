import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import admin_broker as b
import admin_adapter as a

class BrokerTests(unittest.TestCase):
    def test_reject_unknown_operation(self):
        for op in ("shell", "exec", "sql", "restart", "update", "publish", "../bin/sh"):
            with self.assertRaises(b.Refused):
                b.dispatch(op, {})
    def test_reject_injection(self):
        for unit in ("nginx.service", "nginx; id", "../../etc/passwd", "--help", "", None):
            with self.assertRaises(b.Refused):
                b.dispatch("service_status", {"service":unit})
        for limit in (0, 51, True, "1"):
            with self.assertRaises(b.Refused):
                b.dispatch("infra_logs", {"service":"nginx","limit":limit})
        with self.assertRaises(b.Refused):
            b.dispatch("infra_config_status", {"path":"/etc/shadow"})
    def test_status_respects_systemd_states(self):
        from subprocess import CompletedProcess
        with patch.object(b, "run", return_value=CompletedProcess([],0,
            "LoadState=loaded\nActiveState=inactive\nSubState=dead\nMainPID=0\nResult=success\n")):
            self.assertEqual(b.service_status("nginx")["active"], "inactive")
        with patch.object(b, "run", return_value=CompletedProcess([],1,"")):
            with self.assertRaises(b.Refused):
                b.service_status("nginx")
    def test_log_never_returns_message(self):
        from subprocess import CompletedProcess
        secret="Bearer highly-secret-token"
        line=json.dumps({"MESSAGE":"Exception "+secret,"PRIORITY":"3",
                         "__REALTIME_TIMESTAMP":"123"})
        with patch.object(b,"run",return_value=CompletedProcess([],0,line)):
            result=b.logs("mcp",1)
        self.assertEqual(result["events"][0]["category"],"exception")
        self.assertNotIn(secret,json.dumps(result))
    def test_plan_validation(self):
        plan={"frontendSha":"a"*40,"backendSha":"b"*40,"jarSha256":"c"*64,
              "versionCode":2,"channel":"experimental"}
        b.validate_plan(plan)
        for bad in ({**plan,"versionCode":True},{**plan,"frontendSha":"main"},
                    {**plan,"command":"id"},{**plan,"channel":"public"}):
            with self.assertRaises(b.Refused): b.validate_plan(bad)
    def test_compare_and_swap_and_symlink(self):
        with tempfile.TemporaryDirectory() as td:
            root=Path(td); (root/"staging").mkdir()
            plan={"frontendSha":"a"*40,"backendSha":"b"*40,"jarSha256":"c"*64,
                  "versionCode":2,"channel":"experimental"}
            # CI runs unprivileged. Keep real symlink/type/mode validation via a
            # test-only substitute for root ownership.
            original=b.safe_file
            def test_safe(p):
                if p.is_symlink() or not p.is_file(): raise b.Refused("unsafe_file")
                return p
            with patch.object(b,"ROOT",root),patch.object(b,"safe_file",test_safe):
                first=b.plan_write(None,plan)
                self.assertEqual(b.plan_read()["sha256"],first["sha256"])
                with self.assertRaises(b.Refused): b.plan_write(None,plan)
                b.plan_write(first["sha256"],{**plan,"versionCode":3})
                p=root/"staging"/"deployment-plan.json"
                p.unlink(); p.symlink_to("/etc/passwd")
                with self.assertRaises(b.Refused): b.plan_read()
    def test_job_id_and_arguments(self):
        for x in ("../../etc/passwd","--unit=evil","a"*31,1):
            with self.assertRaises(b.Refused): b.job_path(x)
        with self.assertRaises(b.Refused): b.dispatch("infra_backup_create",{"database":"other"})
        with self.assertRaises(b.Refused): b.dispatch("infra_backup_restore_check",{"backup_id":"../x"})
    def test_migration_requires_verified_policy(self):
        with patch.object(b,"job_status",return_value={"operation":"backup","status":"success"}), \
             patch.object(b,"database_identity",return_value=({},{"migration039_authorized":False})):
            with self.assertRaisesRegex(b.Refused,"migration_not_authorized"):
                b.submit_job("migration039","a"*32,"b"*32)
    def test_database_policy_mismatch(self):
        with patch.object(b,"backend_identity",return_value={"db":"another","role":"app","runtime":"ubuntu"}), \
             patch.object(b,"read_json",return_value={"database":"bevans","app_role":"app",
                  "runtime":"ubuntu","migration039_authorized":False}):
            with self.assertRaisesRegex(b.Refused,"database_policy_mismatch"):
                b.database_identity()
    def test_adapter_requires_owner(self):
        with patch.object(a.socket,"socket") as fake:
            self.assertEqual(a.invoke("infra_backup_create",{})["error"],
                             "owner_authorization_required")
            fake.assert_not_called()
    def test_tool_schemas_match_operations(self):
        definitions=a.tool_definitions()
        self.assertEqual(len(definitions),12)
        self.assertEqual(len({x["name"] for x in definitions}),12)
        for d in definitions:
            self.assertFalse(d["inputSchema"]["additionalProperties"])
            with self.assertRaises(b.Refused):
                b.dispatch(d["name"],{"unrecognized":True})
    def test_peer_rejects_non_mcp(self):
        from unittest.mock import MagicMock
        sock=MagicMock()
        sock.__enter__.return_value=sock
        import struct
        sock.getsockopt.return_value=struct.pack("3i",123,1000,1000)
        with patch.object(b.socket,"fromfd",return_value=sock), \
             patch.object(Path,"read_text",return_value="0::/system.slice/other.service\n"):
            with self.assertRaises(b.Refused): b.peer_allowed()

if __name__ == "__main__":
    unittest.main()
