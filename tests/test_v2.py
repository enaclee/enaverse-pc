import hashlib,json,os,tempfile,unittest
from pathlib import Path
from unittest.mock import patch
from core_host import Core
from analytics_app import AnalyticsApp
from codex_bridge import parse_events, Reviewer
from types import SimpleNamespace
class V2Test(unittest.TestCase):
    def test_codex_events(self):
        raw='\n'.join(json.dumps(x) for x in [{"type":"item.completed","item":{"type":"agent_message","text":"ok"}},{"type":"turn.completed"}])
        self.assertEqual(parse_events(raw),"ok")
        with self.assertRaises(RuntimeError):parse_events(raw.splitlines()[0])
    def test_empty(self):
        with tempfile.TemporaryDirectory() as d:
            a=AnalyticsApp(d);s=a.snapshot();self.assertFalse(s["core"]["connected"]);self.assertEqual(s["rows"],[])
            with self.assertRaises(ValueError):a.action({"action":"order"})
            with self.assertRaises(ValueError):a.action({"action":"codex_review","prompt":"test"})
            with self.assertRaises(ValueError):a.details("BTCUSDT")
    def test_login_status(self):
        with tempfile.TemporaryDirectory() as d:
            reviewer=Reviewer(d,Path(d)/"auth")
            with patch("codex_bridge.executable",return_value=["fake"]),patch("codex_bridge.subprocess.run",return_value=SimpleNamespace(returncode=0,stdout="Logged in using ChatGPT",stderr="")):
                self.assertEqual(reviewer.check_login()["auth_status"],"CHATGPT")
            with patch("codex_bridge.executable",return_value=["fake"]),patch("codex_bridge.subprocess.run",return_value=SimpleNamespace(returncode=0,stdout="Logged in using API key",stderr="")):
                self.assertEqual(reviewer.check_login()["auth_status"],"NOT_CONNECTED")
    def test_auto_digest(self):
        import base64
        with tempfile.TemporaryDirectory() as d:
            a=AnalyticsApp(d)
            with patch.object(a.core,"install",return_value={"ok":True}) as install:
                a.action({"action":"core_install","archive":base64.b64encode(b"sample").decode()})
                install.assert_called_once_with(b"sample",hashlib.sha256(b"sample").hexdigest())
    def test_v1_reject(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d);(p/"manifest.json").write_text('{"core_id":"ENACORE","protocol_version":1}',encoding="utf-8")
            with self.assertRaises(ValueError):Core(p/"home").check(p)
    @unittest.skipUnless(os.environ.get("ENACORE_TEST_ZIP"),"requires original core ZIP")
    def test_real_core(self):
        blob=Path(os.environ["ENACORE_TEST_ZIP"]).read_bytes()
        with tempfile.TemporaryDirectory() as d:
            a=AnalyticsApp(d);c=a.core
            try:
                c.install(blob,hashlib.sha256(blob).hexdigest())
                self.assertEqual(a.action({"action":"core_connect"})["protocol_version"],2)
                self.assertEqual(len(a.snapshot()["rows"]),7)
                with self.assertRaises(ValueError):c.rpc("start",["cfd"])
                self.assertTrue(c.status()["connected"])
                self.assertEqual(len(c.rpc("market_snapshot",["crypto"])),6)
                self.assertFalse(any(x["quote_valid"] for x in a.snapshot()["rows"]))
            finally:c.stop()
