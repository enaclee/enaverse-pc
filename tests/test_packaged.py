"""Offline smoke test. Exercises the actual HTTP handler, not a live exchange."""
import json,re,tempfile,threading,unittest,urllib.request,urllib.error
from http.server import ThreadingHTTPServer
from analytics_app import AnalyticsApp
from app import handler,TOKEN
class PackagedTest(unittest.TestCase):
    def test_ui_and_api(self):
        with tempfile.TemporaryDirectory() as d:
            a=AnalyticsApp(d)
            server=ThreadingHTTPServer(("127.0.0.1",0),handler(a))
            thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
            base="http://127.0.0.1:"+str(server.server_port)
            def request(path,data=None,auth=True):
                headers={"Content-Type":"application/json"}
                if auth:headers["X-Enaverse-Token"]=TOKEN
                req=urllib.request.Request(base+path,data=json.dumps(data).encode() if data is not None else None,headers=headers)
                with urllib.request.urlopen(req,timeout=5) as response:return response.read()
            try:
                page=request("/",auth=False).decode()
                self.assertIn("enaverse",page);self.assertNotIn("__TOKEN__",page)
                self.assertIn(TOKEN,page)
                for name in ("/app.js","/style.css"):self.assertGreater(len(request(name,auth=False)),100)
                with self.assertRaises(urllib.error.HTTPError) as e:request("/api/state",auth=False)
                self.assertEqual(e.exception.code,403)
                state=json.loads(request("/api/state"))
                self.assertEqual(sum(map(len,state["markets"].values())),7)
                self.assertEqual(state["rows"],[])
                self.assertFalse(state["core"]["connected"])
                for data in ({"action":"order"},{"action":"codex_review","prompt":"test"},{"action":"core_connect"}):
                    with self.assertRaises(urllib.error.HTTPError) as e:request("/api/action",data)
                    self.assertEqual(e.exception.code,400)
                self.assertFalse(json.loads(request("/api/state"))["core"]["connected"])
            finally:
                server.shutdown();server.server_close();thread.join();a.core.stop()
