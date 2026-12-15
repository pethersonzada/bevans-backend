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
    def test_critical_requires_independent_signature_and_no_raw_shell(self):
        import controlled_ops as c
        import time
        ticket={"schemaVersion":1,"action":"backend_restart","parameters":{
            "unitConfigSha256":"a"*64,"currentJarSha256":"b"*64},
            "expiresAt":int(time.time())+60,"nonce":"c"*32}
        with tempfile.TemporaryDirectory() as td, patch.object(b,"POLICY",Path(td)/"policy.json"):
            import base64
            sig=base64.b64encode(b"x"*256).decode()
            with self.assertRaisesRegex(b.Refused,"approval_key_missing"):
                c.validate_ticket(b,"backend_restart",ticket,sig)
            with self.assertRaises(b.Refused):
                c.validate_ticket(b,"backend_restart",{**ticket,"parameters":{
                    **ticket["parameters"],"command":"id"}},sig)
            with self.assertRaises(b.Refused):
                c.validate_ticket(b,"backend_restart",{**ticket,"expiresAt":0},sig)
        with self.assertRaises(b.Refused):
            b.submit_job("backend_restart")
    def test_signed_ticket_replay_and_tampering(self):
        import controlled_ops as c, base64, subprocess, time
        with tempfile.TemporaryDirectory() as td:
            root=Path(td)
            for d in ("staging","approvals","candidates"): (root/d).mkdir()
            private=root/"private.pem"; public=root/"approval-public.pem"
            subprocess.run(["openssl","genpkey","-algorithm","RSA","-pkeyopt","rsa_keygen_bits:2048",
                            "-out",str(private)],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
            subprocess.run(["openssl","pkey","-in",str(private),"-pubout","-out",str(public)],check=True)
            ticket={"schemaVersion":1,"action":"nginx_reload","parameters":{"configSha256":"a"*64},
                    "expiresAt":int(time.time())+60,"nonce":"b"*32}
            signature=base64.b64encode(subprocess.check_output(["openssl","dgst","-sha256","-sign",
                str(private)],input=c.canonical(ticket).encode())).decode()
            with patch.object(b,"ROOT",root),patch.object(b,"POLICY",root/"policy.json"), \
                 patch.object(b,"safe_file",lambda p:p):
                with self.assertRaisesRegex(b.Refused,"signature_not_verified"):
                    c.validate_ticket(b,"nginx_reload",{**ticket,"parameters":{"configSha256":"f"*64}},signature)
                self.assertEqual(c.validate_ticket(b,"nginx_reload",ticket,signature)["parameters"],ticket["parameters"])
                with self.assertRaisesRegex(b.Refused,"ticket_already_used"):
                    c.validate_ticket(b,"nginx_reload",ticket,signature)
    def test_recovery_rejects_mismatched_operation_without_effect(self):
        import controlled_ops as c
        with patch.object(b,"run") as run:
            record={"operation":"nginx_reload","recovery":{"kind":"backend",
                     "previousSha256":"a"*64},"critical":{"parameters":{}}}
            with self.assertRaises(b.Refused): c.recover(b,record)
            run.assert_not_called()
    def test_mcp_rollback_uses_only_pinned_previous_source(self):
        import controlled_ops as c
        old="a"*64; new="b"*64
        record={"id":"c"*32,"operation":"mcp_update","critical":{"parameters":{
            "currentServerSha256":old,"candidateServerSha256":new}},
            "recovery":{"kind":"mcp","previousSha256":old}}
        with patch.object(b,"digest",side_effect=[old,new]), \
             patch.object(b,"run") as run,patch.object(c,"copy_atomic") as copy, \
             patch.object(c,"anonymous_denied"),patch.object(b,"service_status",return_value={"active":"active"}), \
             patch.object(b,"atomic_json"):
            c.recover(b,record)
            self.assertNotIn("recovery",record)
            copy.assert_called_once_with(b,b.ROOT/"rollback"/(old+".py"),c.SERVER,old)
            run.assert_called_once_with(["/usr/bin/systemctl","restart","bevans-infra-mcp.service"],timeout=40)
    def test_adapter_requires_owner(self):
        with patch.object(a.socket,"socket") as fake:
            self.assertEqual(a.invoke("infra_backup_create",{})["error"],
                             "owner_authorization_required")
            fake.assert_not_called()
    def test_tool_schemas_match_operations(self):
        definitions=a.tool_definitions()
        self.assertEqual(len(definitions),22)
        self.assertEqual(len({x["name"] for x in definitions}),22)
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
