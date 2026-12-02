"use strict";
const $=id=>document.getElementById(id),token=document.querySelector('meta[name=enaverse-token]').content;
const markets={cfd:["XAUUSD"],crypto:["BTCUSDT","ETHUSDT","SOLUSDT","XRPUSDT","DOGEUSDT","HYPEUSDT"]};
let selected="XAUUSD",latest=null,polling=false,mutating=false,lastSnapshot=0;
const titles={FRESH_OBSERVED:"Свежие данные",QUOTE_ONLY:"Только котировка",HISTORY_ONLY:"Только история",UNAVAILABLE_OR_STALE:"Нет свежих данных",DESCRIPTIVE_ONLY:"Описательный анализ",INSUFFICIENT_HISTORY:"Недостаточно истории",STALE_OR_MISSING_HISTORY:"Нет свежих свечей"};
const fmt=(n,d=6)=>typeof n==="number"&&Number.isFinite(n)?n.toLocaleString("ru-RU",{maximumFractionDigits:d}):"—";
function el(tag,text,cls){let e=document.createElement(tag);if(text!=null)e.textContent=text;if(cls)e.className=cls;return e}
function rows(parent,data){parent.replaceChildren(...data.map(([k,v])=>{let r=el("div",null,"metric-row");r.append(el("span",k),el("strong",v??"—"));return r}))}
async function api(path,data){
 const ctl=path==="/api/state"?new AbortController():null;
 const timeout=ctl?setTimeout(()=>ctl.abort(),6000):null;
 try{let r=await fetch(path,{method:data?"POST":"GET",headers:{"X-Enaverse-Token":token,"Content-Type":"application/json"},body:data?JSON.stringify(data):undefined,cache:"no-store",signal:ctl?.signal});let x=await r.json();if(!r.ok)throw Error(x.error||"Ошибка HTTP");return x}
 finally{if(timeout!==null)clearTimeout(timeout)}
}
const act=data=>api("/api/action",data);
function notice(t){$("notice").textContent=t}
function render(s){
 latest=s;const list=new Map(s.rows.map(x=>[x.symbol,x]));
 $("connection").textContent=s.core.connected?"Ядро подключено":"Ядро остановлено";
 $("fresh").textContent=s.rows.filter(x=>x.status==="FRESH_OBSERVED").length+" / 7";
 $("installed").textContent=s.core.installed?"Версия "+s.core.installed.version:"Ядро не установлено";
 $("mt5-state").textContent=s.mt5_configured?"Параметры сохранены (связь не подтверждена)":"MT5 не настроен";
 $("codex-state").textContent=s.codex.installed?(s.codex.auth_status==="CHATGPT"?"ChatGPT подключён":s.codex.auth_status==="NOT_CONNECTED"?"Вход не подтверждён":"CLI найден · вход не проверен")+(s.codex.busy?" · выполняется запрос":""):"Codex CLI не найден";
 for(const [m,ids] of Object.entries(markets)){
  const target=$(m==="cfd"?"gold":"coins");
  // Preserve focused buttons during refresh.
  if(!target.children.length){for(const sym of ids){const b=el("button",null,"pair");b.dataset.symbol=sym;b.append(el("strong",sym),el("span","—","num"),el("small","Нет данных"));b.onclick=()=>{selected=sym;render(latest)};target.append(b)}}
  for(const b of target.children){let x=list.get(b.dataset.symbol);b.classList.toggle("active",b.dataset.symbol===selected);b.children[1].textContent=x?.quote_valid?fmt(x.quote?.bid):"—";b.children[2].textContent=x?(titles[x.status]||x.status):"Нет данных"}
  $(m+"-status").textContent=s.status?.workers?.[m] ? s.status.workers[m] : (m==="cfd"?(s.mt5_configured?"MT5 · ожидает запуска":"MT5 не настроен"):"Bybit · WS / REST");
 }
 const x=list.get(selected), q=x?.quote_valid?x.quote:null, a=x?.analysis, metrics=a?.status==="DESCRIPTIVE_ONLY"?a.metrics:null;
 $("selected").textContent=selected;
 rows($("metrics"),[["Статус",x?(titles[x.status]||x.status):"Нет данных"],["Bid",fmt(q?.bid)],["Ask",fmt(q?.ask)],["Спред",q?fmt(q.ask-q.bid):"—"],["Возраст котировки, мс",fmt(x?.quote_age_ms,0)],["Транспорт",x?.quote_transport||"—"],["Источник",x?.source||"—"],["Возраст свечей, мс",fmt(x?.bar_age_ms,0)],["Ошибка котировки",x?.quote_error||"—"],["Ошибка свечей",x?.bar_error||"—"]]);
 rows($("analysis"),[["Анализ",a?(titles[a.status]||a.status):"Нет данных"],["Режим",a?.regime?JSON.stringify(a.regime.axes||{}):"—"],["Движение 5 мин, bps",fmt(metrics?.return_5m_bps,3)],["Волатильность M1, bps",fmt(metrics?.volatility_1m_bps,3)],["Относительный объём",fmt(metrics?.relative_volume,3)],["Непрерывные свечи",fmt(a?.contiguous_bars,0)],["Прогноз","Не валидирован"]]);
 $("diagnostics").textContent=JSON.stringify({status:s.status,errors:s.errors},null,2);
}
function invalidate(reason){
 if(latest)render({...latest,rows:[],status:null,errors:{ui:reason}});
 $("connection").textContent=reason;$("fresh").textContent="— / 7";lastSnapshot=0;
}
async function refresh(){if(polling||mutating)return;polling=true;try{const s=await api("/api/state");if(!mutating){lastSnapshot=Date.now();render(s)}}catch(e){if(latest)render({...latest,core:{...latest.core,connected:false},rows:[],status:null,errors:{http:e.message}});$("connection").textContent="Нет связи";notice(e.message)}finally{polling=false}}
async function mutate(fn){if(mutating)return;mutating=true;invalidate("Обновление данных");notice("Выполняется…");try{await fn();notice("Операция выполнена")}catch(e){notice(e.message)}finally{mutating=false;refresh()}}
for(const b of document.querySelectorAll("[data-tab]"))b.onclick=()=>{for(const x of document.querySelectorAll("[data-tab]"))x.classList.toggle("active",x===b);for(const x of document.querySelectorAll(".screen"))x.hidden=x.id!==b.dataset.tab;$("heading").textContent=b.textContent};
try{document.documentElement.dataset.theme=localStorage.getItem("enaverse-theme")||"dark"}catch{}
$("theme").onclick=()=>{let t=document.documentElement.dataset.theme==="dark"?"light":"dark";document.documentElement.dataset.theme=t;try{localStorage.setItem("enaverse-theme",t)}catch{}};
$("connect").onclick=()=>mutate(()=>act({action:"core_connect"}));
$("stop-core").onclick=()=>mutate(()=>act({action:"core_stop"}));
$("rollback").onclick=()=>{if(confirm("Переключить на предыдущую версию ядра v2?"))mutate(()=>act({action:"core_rollback"}))};
for(const b of document.querySelectorAll("[data-market]"))b.onclick=()=>mutate(()=>act({action:"market",market:b.dataset.market,method:b.dataset.method}));
async function setupAction(button,output,action,format){
 const b=$(button);b.disabled=true;$(output).textContent="Проверка…";
 try{const r=await act({action});$(output).textContent=format(r)}
 catch(e){$(output).textContent=e.message}
 finally{b.disabled=false;refresh()}
}
$("codex-login").onclick=()=>setupAction("codex-login","codex-feedback","codex_login",r=>r.message);
$("codex-status").onclick=()=>setupAction("codex-status","codex-feedback","codex_status",r=>r.auth_status==="CHATGPT"?"Вход подтверждён. Можно задавать вопросы.":"Вход не подтверждён. Заверши авторизацию.");
$("mt5-auto").onclick=()=>setupAction("mt5-auto","mt5-feedback","mt5_auto",r=>"Найден: "+r.company+" · "+r.server+" · "+r.symbol+". Подключи ядро и запусти CFD.");
$("mt5").onsubmit=e=>{e.preventDefault();mutate(()=>act({action:"mt5_config",...Object.fromEntries(new FormData(e.target))}))};
$("install").onsubmit=e=>{e.preventDefault();const f=e.target.elements.archive.files[0];if(!f||f.size>128*1024*1024){notice("Архив отсутствует или превышает лимит");return}if(!confirm("Установка выполнит код доверенного архива. Продолжить?"))return;mutate(async()=>{const buffer=new Uint8Array(await f.arrayBuffer());let s="";for(let i=0;i<buffer.length;i+=32768)s+=String.fromCharCode(...buffer.subarray(i,i+32768));await act({action:"core_install",archive:btoa(s)})})};
for(const b of document.querySelectorAll("[data-prompt]"))b.onclick=()=>$("ai-form").elements.prompt.value=b.dataset.prompt;
function addMessage(role,content){$("chat").append(el(role==="assistant"?"pre":"div",content,role==="assistant"?"output":"chat-item"))}
async function loadChat(){try{const r=await act({action:"codex_history"});$("chat").replaceChildren();for(const m of r.messages)addMessage(m.role,m.content);if(!r.messages.length)$("chat").append(el("p","Задай вопрос о коде или состоянии ENACORE.","muted"))}catch(e){$("context-info").textContent=e.message}}
$("clear-history").onclick=async()=>{if(!confirm("Очистить локальную историю ENAVERSE?"))return;try{await act({action:"codex_clear_history"});await loadChat()}catch(e){$("context-info").textContent=e.message}};
loadChat();
$("ai-form").onsubmit=async e=>{e.preventDefault();let form=e.target,b=form.querySelector("button"),prompt=form.elements.prompt.value;b.disabled=true;$("chat").append(el("div",prompt,"chat-item"));let reply=el("pre","Codex изучает проект…","output");$("chat").append(reply);try{let r=await act({action:"codex_review",prompt,consent:true});reply.textContent=r.answer;const c=r.context;$("context-info").textContent="Контекст: "+c.files+" файлов, полных "+c.complete_files+", пропущено "+c.omitted+"; история: "+c.history_messages+" сообщений"+(c.diagnostics_truncated?" · диагностика сокращена":"")+(r.history_error?" · "+r.history_error:"");form.elements.prompt.value=""}catch(err){reply.textContent=err.message}finally{b.disabled=false}};
refresh();setInterval(refresh,2000);
setInterval(()=>{if(lastSnapshot&&Date.now()-lastSnapshot>5000)invalidate("Данные просрочены · обновление");},500);
document.addEventListener("visibilitychange",()=>{if(!document.hidden){if(lastSnapshot&&Date.now()-lastSnapshot>5000)invalidate("Данные просрочены · обновление");refresh()}});
