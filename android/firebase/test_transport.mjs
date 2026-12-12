import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
const projectId='demo-enaverse-cfd', path='cfd_live/v1/latest', retired='cfd_test/v1/latest';
const rules=readFileSync(new URL('./database.rules.json',import.meta.url),'utf8');
const env=await initializeTestEnvironment({projectId,database:{host:'127.0.0.1',port:9000,rules}});
const timer=setTimeout(()=>{console.error('Timeout in isolated RTDB test');process.exit(1);},45000);
// Isolated emulator fixtures only; never included in the APK or uploaded to production.
const fixture=i=>({schema:1,symbol:'XAUUSD.s',source:'bybit-cfd',seq:i,eventMs:Date.now(),publishedMs:{'.sv':'timestamp'},bid:100+i,ask:100.2+i});
const publish=i=>env.withSecurityRulesDisabled(ctx=>ctx.database().ref(path).set(fixture(i)));
try{
  await env.clearDatabase();
  const reader=env.authenticatedContext('reader').database(), writer=env.authenticatedContext('writer').database(), other=env.unauthenticatedContext().database();
  await env.withSecurityRulesDisabled(async ctx=>{await ctx.database().ref('cfd_readers/reader').set(true);await ctx.database().ref('cfd_test_writers/writer').set(true);});
  await publish(1);
  await assertFails(other.ref(path).once('value'));
  await assertFails(writer.ref(path).once('value'));
  await assertFails(reader.ref(path).set(fixture(99)));
  await assertFails(writer.ref(path).set(fixture(99)));
  await assertFails(writer.ref(retired).set({...fixture(99),source:'synthetic'}));
  await assertFails(reader.ref(retired).once('value'));
  await assertFails(reader.ref('cfd_readers').once('value'));
  const ref=reader.ref(path),seen=[];let notify=()=>{},rejectListener;
  const fail=new Promise((_,reject)=>{rejectListener=reject;});fail.catch(()=>{});
  const listener=s=>{seen.push(s.val());notify();};
  ref.on('value',listener,rejectListener);
  const waitFor=seq=>Promise.race([fail,new Promise(resolve=>{const check=()=>{if(seen.some(v=>v?.seq===seq))resolve();};notify=check;check();})]);
  try{await waitFor(1);for(let i=2;i<=11;i++){await publish(i);await waitFor(i);}assert.deepEqual(seen.map(v=>v.seq),Array.from({length:11},(_,i)=>i+1));}finally{ref.off('value',listener);}
  console.log('PASS: authorized read-only channel and SDK delivery; retired test path and all client writes blocked. Emulator fixtures only.');
}finally{clearTimeout(timer);await env.cleanup();}
