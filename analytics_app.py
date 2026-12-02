"""ENAVERSE analytical demo: ENACORE v2 only, loopback, no automated orders."""
import base64,json,hashlib,threading,sys,webbrowser
from http.server import ThreadingHTTPServer
from app import ROOT,HOME,handler,acquire_instance
from core_host import Core
from codex_bridge import Reviewer
from pathlib import Path

MARKETS={"cfd":["XAUUSD"],"crypto":["BTCUSDT","ETHUSDT","SOLUSDT","XRPUSDT","DOGEUSDT","HYPEUSDT"]}
class AnalyticsApp:
    def __init__(self,home):
        self.home=Path(home);self.home.mkdir(parents=True,exist_ok=True)
        self.core=Core(self.home);self.review=Reviewer(ROOT,self.home/"codex-auth")
    def snapshot(self):
        with self.core.lock:
            state={"core":self.core.status(),"codex":self.review.status(),"markets":MARKETS,"rows":[],"errors":{},"status":None,"mt5_configured":(self.home/"mt5-config.json").exists()}
            if not state["core"]["connected"]: return state
            try:
                state["status"]=self.core.rpc("status")
                for market in MARKETS: state["rows"].extend(self.core.rpc("market_snapshot",[market]))
            except Exception as e:
                state["rows"]=[];state["errors"]["rpc"]=str(e)
            return state
    def details(self,symbol):
        with self.core.lock:
            if not self.core.status()["connected"]: raise ValueError("Ядро остановлено")
            for market,symbols in MARKETS.items():
                if symbol in symbols: return self.core.rpc("snapshot",[market,symbol])
        raise ValueError("Неизвестный инструмент")
    def action(self,d):
        a=d["action"]
        if a=="core_install":
            blob=base64.b64decode(d["archive"],validate=True)
            return self.core.install(blob,d.get("digest") or hashlib.sha256(blob).hexdigest())
        if a=="core_rollback": return self.core.rollback()
        if a=="core_stop": self.core.stop();return {"ok":True}
        if a=="mt5_config": return self.core.configure_mt5(d)
        if a=="mt5_auto": return self.core.auto_mt5()
        if a=="codex_login": return self.review.login()
        if a=="codex_status": return self.review.check_login()
        if a=="codex_history": return self.review.history()
        if a=="codex_clear_history": return self.review.clear_history()
        if a=="core_connect":
            cap=self.core.rpc("capabilities")
            if cap.get("protocol_version")!=2 or cap.get("order_execution") is not False or cap.get("markets")!=MARKETS:
                self.core.stop();raise RuntimeError("Несовместимый RPC")
            return cap
        if a=="market":
            if d["market"] not in MARKETS or d["method"] not in ("start","stop"):raise ValueError("Неверная операция")
            return self.core.rpc(d["method"],[d["market"]])
        if a=="research":
            if d["market"] not in MARKETS:raise ValueError("Неверный рынок")
            return self.core.rpc("research",[d["market"]])
        if a=="codex_review":
            if d.get("consent") is not True: raise ValueError("Необходимо явное согласие на передачу контекста")
            with self.core.lock:
                installed=self.core.active()
                directory=self.core.directory(installed) if installed else None
                if directory:self.core.check(directory)
                snapshot=self.snapshot()
            # Only source files and selected diagnostic snapshot; no credential file/database.
            safe={k:snapshot[k] for k in ("markets","rows","errors","status","mt5_configured")}
            safe["core"]={"connected":snapshot["core"]["connected"],"version":(snapshot["core"].get("installed") or {}).get("version")}
            return self.review.review(d["prompt"],directory,safe)
        raise ValueError("Неизвестная операция")
def main():
    instance=acquire_instance(HOME)
    app=AnalyticsApp(HOME)
    server=ThreadingHTTPServer(("127.0.0.1",0),handler(app));server.daemon_threads=True
    url="http://127.0.0.1:"+str(server.server_port);print("enaverse · "+url,flush=True)
    if "--no-browser" not in sys.argv:webbrowser.open(url)
    try:server.serve_forever()
    except KeyboardInterrupt:pass
    finally:app.core.stop();server.server_close();instance.close()
if __name__=="__main__":main()
