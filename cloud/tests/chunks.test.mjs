import test from 'node:test';
import assert from 'node:assert/strict';
import {database} from './fixture-db.mjs';
import {onRequest,validateChunks} from '../functions/api/chunks.js';

async function fixture(){
 const db=database(),account='a'.repeat(64);
 await db.prepare('INSERT INTO accounts VALUES(?,?)').bind(account,Date.now()).run();
 await db.prepare('INSERT INTO single_study_profile VALUES(1,?)').bind(account).run();
 const env={STUDY_DB:db,SINGLE_USER_STUDY:'true'};
 const get=async(headers={})=>onRequest({env,request:new Request('https://example.com/api/chunks',{headers})});
 const put=async(chunks,headers={})=>onRequest({env,request:new Request('https://example.com/api/chunks',{method:'PUT',headers,body:JSON.stringify({chunks})})});
 return {db,env,get,put};
}

test('saved chunks validation rejects bad course IDs, bounds, and duplicates',()=>{
 const valid={chunks:[{course:'HIMYM010102',sentence:4,savedAt:1000,deletedAt:0}]};
 assert.equal(validateChunks(valid),valid);
 for(const bad of [{course:'../x'},{course:'ab'},{sentence:-1},{sentence:1000},{savedAt:-1},{deletedAt:1.5}]){
  assert.throws(()=>validateChunks({chunks:[{...valid.chunks[0],...bad}]}));
 }
 assert.throws(()=>validateChunks({chunks:[valid.chunks[0],valid.chunks[0]]}));
});

test('saved chunks sync uses monotonic LWW tombstones across devices',async()=>{
 const f=await fixture();try{
  assert.equal((await f.put([{course:'HIMYM010102',sentence:4,savedAt:1000,deletedAt:0}])).status,200);
  // Device B deletes at t=2000; stale device A re-uploading savedAt=1000 must not resurrect it.
  assert.equal((await f.put([{course:'HIMYM010102',sentence:4,savedAt:0,deletedAt:2000}])).status,200);
  assert.equal((await f.put([{course:'HIMYM010102',sentence:4,savedAt:1000,deletedAt:0}])).status,200);
  let rows=(await (await f.get()).json()).chunks;
  assert.equal(rows.length,1);
  assert.equal(rows[0].savedAt,1000);
  assert.equal(rows[0].deletedAt,2000);
  // Re-saving at t=3000 activates it again.
  assert.equal((await f.put([{course:'HIMYM010102',sentence:4,savedAt:3000,deletedAt:0}])).status,200);
  rows=(await (await f.get()).json()).chunks;
  assert.equal(rows[0].savedAt,3000);
  assert.equal(rows[0].deletedAt,2000);
 }finally{f.db.sql.close();}
});

test('optional STUDY_API_TOKEN protects /api/chunks endpoints',async()=>{
 const f=await fixture();try{
  f.env.STUDY_API_TOKEN='chunks-secret-456';
  assert.equal((await f.get()).status,401);
  assert.equal((await f.put([{course:'epfQlb_Tgco',sentence:0,savedAt:100,deletedAt:0}])).status,401);
  const auth={Authorization:'Bearer chunks-secret-456'};
  assert.equal((await f.put([{course:'epfQlb_Tgco',sentence:0,savedAt:100,deletedAt:0}],auth)).status,200);
  const res=await f.get(auth);
  assert.equal(res.status,200);
  assert.equal((await res.json()).chunks.length,1);
 }finally{f.db.sql.close();}
});
