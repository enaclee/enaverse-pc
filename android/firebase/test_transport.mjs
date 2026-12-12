import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
const projectId='demo-enaverse-cfd';
const path='cfd_test/v1/latest';
const rules=readFileSync(new URL('./database.rules.json',import.meta.url),'utf8');
const env=await initializeTestEnvironment({projectId,database:{host:'127.0.0.1',port:9000,rules}});
const frame=i=>({schema:1,symbol:'XAUUSD.s',source:'synthetic',seq:i,eventMs:Date.now(),publishedMs:{'.sv':'timestamp'},bid:2500+i/100,ask:2500.2+i/100});
const writer=env.authenticatedContext('writer').database();
const publish=async i=>assertSucceeds(writer.ref(path).set(frame(i)));
const timeout=setTimeout(()=>{console.error('Timeout in database transport test');process.exit(1);},45000);
try{
  await env.clearDatabase();
  const reader=env.authenticatedContext('reader').database();
  const other=env.authenticatedContext('other').database();
  const anon=env.unauthenticatedContext().database();
  await env.withSecurityRulesDisabled(async ctx=>{await ctx.database().ref('cfd_readers/reader').set(true);await ctx.database().ref('cfd_test_writers/writer').set(true);});
  const livePath='cfd_live/v1/latest';
  await env.withSecurityRulesDisabled(async ctx=>{await ctx.database().ref(livePath).set({...frame(1),source:'bybit-cfd'});});
  assert.equal((await assertSucceeds(reader.ref(livePath).once('value'))).val().source,'bybit-cfd');
  await assertFails(anon.ref(livePath).once('value'));
  await assertFails(other.ref(livePath).once('value'));
  await assertFails(writer.ref(livePath).set(frame(99)));
  await assertFails(reader.ref(livePath).set({...frame(99),source:'bybit-cfd'}));
  await publish(1);
  await assertFails(anon.ref(path).once('value'));
  await assertFails(other.ref(path).once('value'));
  await assertFails(reader.ref(path).set(frame(99)));
  await assertFails(other.ref(path).set(frame(99)));
  await assertFails(writer.ref(path).once('value'));
  await assertFails(writer.ref(path).remove());
  await assertFails(writer.ref(path).set({...frame(99),source:'bybit'}));
  await assertFails(writer.ref(path).set({...frame(99),ask:1}));
  await assertFails(writer.ref(path).set({...frame(99),unexpected:true}));
  await assertFails(writer.ref(path).set(frame(1)));
  await assertFails(writer.ref('cfd_readers/writer').set(true));
  await assertFails(reader.ref('cfd_readers').once('value'));
  await assertFails(other.ref('cfd_readers/other').set(true));
  const initial=(await assertSucceeds(reader.ref(path).once('value'))).val();
  assert.equal(initial.seq,1);assert.equal(initial.source,'synthetic');assert.equal(typeof initial.publishedMs,'number');
  const ref=reader.ref(path);
  const seen=[]; let notify=()=>{};
  const listener=s=>{seen.push(s.val());notify();};
  let rejectListener;
  const listenerError=new Promise((_,reject)=>{rejectListener=reject;});
  listenerError.catch(()=>{});
  ref.on('value',listener,rejectListener);
  const waitFor=seq=>Promise.race([listenerError,new Promise(resolve=>{const check=()=>{if(seen.some(v=>v?.seq===seq))resolve();};notify=check;check();})]);
  try{
    await waitFor(1);
    for(let i=2;i<=11;i++){await publish(i);await waitFor(i);}
    assert.deepEqual(seen.map(v=>v.seq),Array.from({length:11},(_,i)=>i+1));
    for(const v of seen){assert.equal(v.symbol,'XAUUSD.s');assert.equal(v.source,'synthetic');assert.equal(typeof v.publishedMs,'number');}
  }finally{ref.off('value',listener);}
  console.log('PASS: 11 RTDB snapshots via Firebase SDK listener; authorized test writer only; invalid, stale-sequence and unauthorized writes rejected. Authentication contexts are simulated.');
}finally{clearTimeout(timeout);await env.cleanup();}
