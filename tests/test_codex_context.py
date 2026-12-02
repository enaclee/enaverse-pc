import json,tempfile,unittest
from pathlib import Path
from unittest.mock import patch
from types import SimpleNamespace
from codex_bridge import Reviewer
from codex_context import build_context,load_history,save_history,MAX_CONTEXT
class DirectContextTests(unittest.TestCase):
    def test_inline_review_and_history(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);(root/"analytics_app.py").write_text("UNIQUE_SOURCE_MARKER",encoding="utf-8")
            r=Reviewer(root,root/"auth");r.auth_status="CHATGPT"
            raw=json.dumps({"type":"item.completed","item":{"type":"agent_message","text":"first answer"}})+"\n"+json.dumps({"type":"turn.completed"})
            with patch("codex_bridge.executable",return_value=["mock"]),patch("codex_bridge.subprocess.run",return_value=SimpleNamespace(returncode=0,stdout=raw,stderr="")) as run:
                result=r.review("first prompt",None,{"errors":{"rpc":"DIAGNOSTIC_MARKER"},"password":"do_not_send"})
                request=run.call_args.kwargs["input"]
                self.assertIn("UNIQUE_SOURCE_MARKER",request)
                self.assertIn("DIAGNOSTIC_MARKER",request)
                self.assertNotIn("do_not_send",request)
                self.assertEqual(result["context"]["files"],1)
                r.review("second prompt",None,{})
                self.assertIn("first prompt",run.call_args.kwargs["input"])
                self.assertIn("first answer",run.call_args.kwargs["input"])
            self.assertEqual(len(Reviewer(root,root/"auth").history()["messages"]),4)
            r.clear_history();self.assertEqual(r.history()["messages"],[])
    def test_bounded_context(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d); names=[]
            for i in range(12):
                n=f"file{i}.py";names.append(n);(root/n).write_text("a"*40000,encoding="utf-8")
            payload,report=build_context(root,names,None,{"rows":[],"errors":{}}, "file11.py",[])
            self.assertLessEqual(len(payload),MAX_CONTEXT)
            data=json.loads(payload)
            self.assertEqual(data["files"][0]["path"],"file11.py")
            self.assertFalse(data["files"][0]["complete"])
            self.assertGreater(report["omitted"],0)
