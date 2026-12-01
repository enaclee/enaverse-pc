"""ENACORE v2 stdio adapter. Install only a trusted archive."""
import hashlib,json,os,queue,re,shutil,stat,subprocess,sys,tempfile,threading,uuid,zipfile
from pathlib import Path
class Core:
    def __init__(self,home):
        self.home=Path(home); self.root=self.home/"cores-v2"; self.data=self.home/"analytics_v6"
        self.root.mkdir(parents=True,exist_ok=True); self.data.mkdir(parents=True,exist_ok=True)
        self.pointer=self.root/"active.json"; self.lock=threading.RLock(); self.proc=None; self.replies=None
    def active(self):
        return json.loads(self.pointer.read_text("utf-8")) if self.pointer.exists() else None
    def write(self,obj):
        p=self.root/(".pointer-"+uuid.uuid4().hex); p.write_text(json.dumps(obj),encoding="utf-8"); os.replace(p,self.pointer)
    def check(self,d):
        m=json.loads((d/"manifest.json").read_text("utf-8"))
        if m.get("core_id")!="ENACORE" or m.get("protocol_version")!=2 or m.get("mode")!="MANUAL_ANALYTICS" or not re.fullmatch(r"6\.\d+\.\d+",m.get("version","")): raise ValueError("Требуется ENACORE 6.x, протокол v2")
        if m.get("markets")!={"cfd":["XAUUSD"],"crypto":["BTCUSDT","ETHUSDT","SOLUSDT","XRPUSDT","DOGEUSDT","HYPEUSDT"]} or m.get("capabilities",{}).get("order_execution") is not False: raise ValueError("Несовместимые инструменты или режим")
        files=m["files"]
        if not isinstance(files,dict) or not {"scripts/enacore_desktop.py","docs/API_CONTRACT.json","tests/test_analytics.py"}<=set(files): raise ValueError("Неверный manifest")
        for name,digest in files.items():
            parts=name.split("/")
            if any(not p or p in (".","..") or ":" in p or "\\" in p for p in parts): raise ValueError("Неверный путь manifest")
            p=d.joinpath(*parts)
            if not p.is_file() or p.is_symlink() or not p.resolve().is_relative_to(d.resolve()) or hashlib.sha256(p.read_bytes()).hexdigest()!=digest: raise ValueError("SHA-256 файла: "+name)
        actual={p.relative_to(d).as_posix() for p in d.rglob("*") if p.is_file() and "__pycache__" not in p.parts}
        if actual!=set(files)|{"manifest.json"}: raise ValueError("Неучтённые файлы ядра")
        return m
    def env(self): return {**os.environ,"PYTHONUTF8":"1","PYTHONDONTWRITEBYTECODE":"1","ENACORE_DATA_DIR":str(self.data)}
    def directory(self,a):
        name=a["directory"]
        if not re.fullmatch(r"ENACORE-\d+\.\d+\.\d+-[0-9a-f]{12}",name): raise ValueError("Неверный указатель ядра")
        return self.root/name
    def install(self,blob,digest):
        with self.lock:
            if not re.fullmatch("[a-fA-F0-9]{64}",digest or "") or hashlib.sha256(blob).hexdigest()!=digest.lower(): raise ValueError("SHA-256 не совпадает")
            if len(blob)>128*2**20: raise ValueError("Архив слишком большой")
            from io import BytesIO
            with tempfile.TemporaryDirectory(dir=self.root) as td:
                stage=Path(td)/"stage"; stage.mkdir()
                with zipfile.ZipFile(BytesIO(blob)) as z:
                    seen=set(); members=z.infolist()
                    if len(members)>2000 or sum(x.file_size for x in members)>256*2**20: raise ValueError("Превышен лимит ZIP")
                    for x in members:
                        parts=x.filename.rstrip("/").split("/"); key="/".join(parts).casefold()
                        if key in seen or any(not p or p in (".","..") or ":" in p or "\\" in p or p.endswith((" ",".")) or re.fullmatch(r"(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\..*)?",p) for p in parts) or stat.S_ISLNK(x.external_attr>>16): raise ValueError("Небезопасный путь ZIP")
                        seen.add(key); dest=stage.joinpath(*parts)
                        if x.is_dir(): dest.mkdir(parents=True,exist_ok=True)
                        else:
                            dest.parent.mkdir(parents=True,exist_ok=True)
                            with z.open(x) as a,dest.open("xb") as b: shutil.copyfileobj(a,b)
                m=self.check(stage); old=self.active()
                if old and tuple(map(int,m["version"].split(".")))<tuple(map(int,old["version"].split("."))): raise ValueError("Для понижения используйте откат")
                with tempfile.TemporaryDirectory() as probe:
                    env={**self.env(),"ENACORE_DATA_DIR":probe}
                    p=subprocess.run([sys.executable,"-B",str(stage/"scripts/enacore_desktop.py"),"--health","--data-dir",probe],env=env,capture_output=True,encoding="utf-8",errors="replace",timeout=90)
                    if p.returncode or not json.loads(p.stdout).get("ok"): raise RuntimeError("Health check failed")
                    p=subprocess.run([sys.executable,"-B","-m","unittest","discover","-s","tests","-q"],cwd=stage,env=env,capture_output=True,encoding="utf-8",errors="replace",timeout=180)
                    if p.returncode: raise RuntimeError("Самотест ядра не пройден: "+(p.stderr or p.stdout)[-700:])
                dest=self.root/("ENACORE-"+m["version"]+"-"+digest.lower()[:12])
                if dest.exists(): raise ValueError("Версия уже установлена")
                self.stop(); backup=self.root/("backup-"+uuid.uuid4().hex); shutil.copytree(self.data,backup,ignore=shutil.ignore_patterns("desktop.lock","analytics.lock"))
                os.replace(stage,dest); new={"version":m["version"],"directory":dest.name,"sha256":digest.lower(),"previous":old,"backup":backup.name}; self.write(new); return new
    def rollback(self):
        with self.lock:
            old=(self.active() or {}).get("previous")
            if not old: raise ValueError("Нет предыдущей версии")
            self.check(self.directory(old)); self.stop(); self.write(old); return old
    def mt5_args(self):
        p=self.home/"mt5-config.json"
        if not p.exists(): return []
        c=json.loads(p.read_text("utf-8"))
        return ["--mt5-path",c["path"],"--mt5-company",c["company"],"--mt5-server",c["server"],"--mt5-map",str(self.home/"mt5-map.json")]
    def configure_mt5(self,c):
        with self.lock:
            if self.proc and self.proc.poll() is None: raise ValueError("Сначала остановите ядро")
            if not c.get("path"):
                (self.home/"mt5-config.json").unlink(missing_ok=True)
                return {"configured":False}
            path=Path(c["path"])
            if os.name!="nt" or path.name.lower()!="terminal64.exe" or not path.is_file(): raise ValueError("Укажите существующий terminal64.exe на Windows")
            company=str(c.get("company","")).strip();server=str(c.get("server","")).strip();symbol=str(c.get("symbol","XAUUSD")).strip()
            if not company or not server or len(company)>150 or len(server)>150 or not re.fullmatch(r"[A-Za-z0-9_.#-]{1,40}",symbol): raise ValueError("Укажите точные company, server, symbol из терминала")
            (self.home/"mt5-map.json").write_text(json.dumps({"XAUUSD":symbol}),encoding="utf-8")
            (self.home/"mt5-config.json").write_text(json.dumps({"path":str(path),"company":company,"server":server}),encoding="utf-8")
            return {"configured":True}
    def auto_mt5(self):
        """Discover the already running, authenticated Bybit terminal; never guess server."""
        with self.lock:
            if self.proc and self.proc.poll() is None: raise ValueError("Сначала остановите ядро в настройках")
            if os.name!="nt": raise ValueError("Автоподключение MT5 доступно на Windows")
            import psutil, MetaTrader5 as mt
            paths=set()
            for p in psutil.process_iter(["name","exe"]):
                try:
                    if (p.info.get("name") or "").lower()=="terminal64.exe" and p.info.get("exe"): paths.add(p.info["exe"])
                except (psutil.NoSuchProcess,psutil.AccessDenied): pass
            if len(paths)!=1: raise ValueError("Откройте один терминал Bybit MT5 и войдите в счёт; затем повторите поиск")
            path=paths.pop()
            if not mt.initialize(path,timeout=5000): raise ValueError("Не удалось подключиться к терминалу MT5")
            try:
                t=mt.terminal_info(); a=mt.account_info()
                if not t or not t.connected or not a: raise ValueError("MT5 не авторизован или нет связи")
                if "bybit" not in a.server.lower() or int(a.trade_mode)!=mt.ACCOUNT_TRADE_MODE_REAL:
                    raise ValueError("Нужен реальный счёт Bybit MT5; демо и другие брокеры не используются")
                symbols=mt.symbols_get()
                if symbols is None: raise ValueError("Не удалось получить инструменты MT5")
                names=[x.name for x in symbols if re.fullmatch(r"(?i)XAUUSD(?:[._#-][A-Za-z0-9]+)?",x.name)]
                if len(names)!=1: raise ValueError("Не удалось однозначно определить XAUUSD; откройте расширенные настройки и укажите точный символ")
                symbol=names[0]
                if not mt.symbol_select(symbol,True): raise ValueError("Не удалось выбрать золото в Обзоре рынка")
                cfg={"path":path,"company":t.company,"server":a.server,"symbol":symbol}
            finally: mt.shutdown()
            self.configure_mt5(cfg)
            return {"configured":True,"company":cfg["company"],"server":cfg["server"],"symbol":symbol}
    def start(self):
        with self.lock:
            if self.proc and self.proc.poll() is None: return
            a=self.active()
            if not a: raise ValueError("Сначала установите ядро")
            d=self.directory(a); self.check(d); q=queue.Queue(); self.replies=q
            with (self.home/"core.log").open("a",encoding="utf-8") as log:
                self.proc=subprocess.Popen([sys.executable,str(d/"scripts/enacore_desktop.py"),"--stdio","--websocket","--quote-seconds","5","--data-dir",str(self.data),*self.mt5_args()],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=log,text=True,encoding="utf-8",bufsize=1,env=self.env())
            p=self.proc
            def read():
                try:
                    for line in p.stdout: q.put(json.loads(line))
                except Exception as e: q.put(e)
                finally: q.put(EOFError("Ядро завершилось"))
            threading.Thread(target=read,daemon=True).start()
    def rpc(self,method,args=None,timeout=45):
        allowed={"capabilities","contract","status","instruments","start","stop","snapshot","market_snapshot","cross","sources","historical_snapshot","historical","validation","risk","research","note","notes","shutdown"}
        if method not in allowed: raise ValueError("Метод не разрешён")
        with self.lock:
            self.start(); id=uuid.uuid4().hex
            try:
                self.proc.stdin.write(json.dumps({"id":id,"method":method,"args":args or []})+"\n"); self.proc.stdin.flush(); r=self.replies.get(timeout=timeout)
                if isinstance(r,Exception): raise r
                if r.get("id")!=id: raise RuntimeError("Неверный ID ответа")
                if not isinstance(r.get("ok"),bool): raise RuntimeError("Неверный envelope")
            except Exception: self.stop(False); raise RuntimeError("Нет корректного ответа ENACORE; процесс остановлен")
            if not r["ok"]: raise ValueError(str(r.get("error","Ошибка ENACORE"))[:500])
            return r["result"]
    def stop(self,graceful=True):
        with self.lock:
            p=self.proc; self.proc=None
            if p:
                if p.poll() is None:
                    if graceful:
                        try: p.stdin.close(); p.wait(timeout=12)
                        except Exception: pass
                    if p.poll() is None:
                        p.terminate()
                        try: p.wait(timeout=5)
                        except subprocess.TimeoutExpired: p.kill(); p.wait()
                for f in (p.stdin,p.stdout):
                    try: f.close()
                    except Exception: pass
    def status(self): return {"installed":self.active(),"connected":bool(self.proc and self.proc.poll() is None)}
