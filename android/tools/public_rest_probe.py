#!/usr/bin/env python3
"""Read-only network diagnostic, deliberately no retries or access bypass."""
import datetime, json, pathlib, urllib.request, urllib.parse, urllib.error
base="https://api.bybit.com"
queries=[
    ("/v5/market/instruments-info", {"category":"linear","baseCoin":"XAUT","limit":"500"}),
    ("/v5/market/instruments-info", {"category":"linear","symbol":"BTCUSDT"}),
    ("/v5/market/kline", {"category":"linear","symbol":"BTCUSDT","interval":"1","limit":"5"}),
]
report={"utc":datetime.datetime.now(datetime.timezone.utc).isoformat(),"scope":"Independent hosted runner; not Android. No auth, alternate endpoints, or retries.","results":[]}
for path,params in queries:
    url=base+path+"?"+urllib.parse.urlencode(params)
    item={"path":path,"params":params}
    try:
        req=urllib.request.Request(url,headers={"Accept":"application/json","User-Agent":"ENAVERSE-public-rest-diagnostic/1.0"})
        with urllib.request.urlopen(req,timeout=15) as response:
            item["http"]=response.status
            body=json.loads(response.read(2*1024*1024))
            item["retCode"]=body.get("retCode")
            item["result_rows"]=len(body.get("result",{}).get("list",[]))
            item["state"]="OK" if body.get("retCode")==0 else "API_ERROR"
    except urllib.error.HTTPError as error:
        item["http"]=error.code
        item["state"]="HTTP_REJECTED"
        body=error.read(16384).decode("utf-8",errors="replace").lower()
        # Save only recognized indicators, not complete body/headers or IPs.
        item["restriction_indicators"]=[k for k in ["cloudfront","cloudflare","country","region","restricted","blocked","rate limit","forbidden"] if k in body]
    except Exception as error:
        item["state"]="NETWORK_OR_PARSE_ERROR"
        item["error_type"]=type(error).__name__
    report["results"].append(item)
    print(json.dumps(item,ensure_ascii=False),flush=True)
    if item["state"]!="OK": break
report["verdict"]="REST_RESPONDED" if len(report["results"])==len(queries) and all(x["state"]=="OK" for x in report["results"]) else "REST_NOT_CONFIRMED"
pathlib.Path("rest-probe.json").write_text(json.dumps(report,indent=2)+"\n")
print(report["verdict"],flush=True)
# This is a diagnostic job, not a gate overriding the failed app REST acceptance.
