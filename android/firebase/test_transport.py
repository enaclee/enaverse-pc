"""Firebase Local Emulator Suite test, no production account or market data."""
import json
import time
from pathlib import Path
import urllib.request as req
import urllib.parse as parse
import urllib.error as err

PROJECT="demo-enaverse-cfd"
DB="http://127.0.0.1:9000"
AUTH="http://127.0.0.1:9099"
PATH="cfd_test/v1/latest"
NS=PROJECT+"-default-rtdb"

def call(url, method="GET", data=None, headers=None):
    h=dict(headers or {})
    body=None if data is None else json.dumps(data).encode()
    if body is not None: h["Content-Type"]="application/json"
    with req.urlopen(req.Request(url,data=body,method=method,headers=h),timeout=10) as r:
        return json.load(r)

def url(path,token=None):
    q={"ns":NS}
    if token: q["auth"]=token
    return DB+"/"+path+".json?"+parse.urlencode(q)

def admin(path,data): return call(url(path,"owner"),"PUT",data)
def signup(email):
    return call(AUTH+"/identitytoolkit.googleapis.com/v1/accounts:signUp?key=emulator-only","POST",
                {"email":email,"password":"emulator-only-123","returnSecureToken":True})
def deny(path,token=None,method="GET",data=None):
    try: call(url(path,token),method,data)
    except err.HTTPError as ex: assert ex.code in (401,403),ex.code
    else: raise AssertionError("Unexpected permission: "+method+" "+path)

def frame(i):
    t=int(time.time()*1000)
    return {"schema":1,"symbol":"XAUUSD.s","source":"synthetic","seq":i,"eventMs":t,
            "publishedMs":{".sv":"timestamp"},"bid":2500+i/100,"ask":2500.2+i/100}

def event(stream):
    name=data=None
    while True:
        line=stream.readline()
        if not line: raise AssertionError("Stream closed")
        line=line.decode().strip()
        if line.startswith("event:"): name=line[6:].strip()
        if line.startswith("data:"): data=json.loads(line[5:].strip())
        if not line and name:
            if name in ("put","patch"): return data
            if name in ("cancel","auth_revoked"): raise AssertionError(name)
            name=data=None

def main():
    # Install and read back the exact rules in the same explicitly named emulator namespace.
    # An implicitly created namespace may start with open emulator rules.
    rules=json.loads(Path(__file__).with_name("database.rules.json").read_text())
    admin(".settings/rules",rules)
    loaded=call(url(".settings/rules","owner"))
    assert loaded==rules, "Emulator rules mismatch"
    deny(PATH)
    allowed=signup("reader@example.test")
    denied=signup("other@example.test")
    admin("cfd_readers/"+allowed["localId"],True)
    token=allowed["idToken"]
    admin(PATH,frame(1))
    deny(PATH)
    deny(PATH,denied["idToken"])
    deny(PATH,token,"PUT",frame(99))
    deny("cfd_readers",token)
    deny("cfd_readers/"+denied["localId"],denied["idToken"],"PUT",True)
    one=call(url(PATH,token))
    assert one["seq"]==1 and one["source"]=="synthetic"
    assert isinstance(one["publishedMs"],int)
    with req.urlopen(req.Request(url(PATH,token),headers={"Accept":"text/event-stream"}),timeout=10) as stream:
        assert event(stream)["data"]["seq"]==1
        for seq in range(2,12):
            admin(PATH,frame(seq))
            got=event(stream)["data"]
            assert got["seq"]==seq and got["symbol"]=="XAUUSD.s" and got["source"]=="synthetic"
    print("PASS: authenticated snapshot + 10 streamed updates; unauthenticated/other reads and client writes denied.")

if __name__=="__main__":
    main()
