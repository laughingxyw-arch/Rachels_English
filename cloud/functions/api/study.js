import crypto from 'node:crypto';
import {studyIdentity,tokenFrom,ApiError} from '../../lib/study-auth.js';
const headers = {'Content-Type':'application/json', 'Cache-Control':'no-store'};
const reply=(value,status=200)=>new Response(JSON.stringify(value),{status,headers});
function timingSafeMatch(actual,expected){
 if(typeof actual!=='string'||typeof expected!=='string'||!actual||!expected)return false;
 const a=Buffer.from(actual,'utf8'),b=Buffer.from(expected,'utf8');
 return a.length===b.length&&crypto.timingSafeEqual(a,b);
}
export function validate(body) {
 if(!body || !/^[a-f0-9]{32}$/.test(body.device) || !Array.isArray(body.rows) || body.rows.length>100) throw Error('Invalid data');
 const keys=new Set();
 for(const r of body.rows){
  if(!/^\d{4}-\d{2}-\d{2}$/.test(r.day)||new Date(r.day+'T00:00:00Z').toISOString().slice(0,10)!==r.day || !/^[\w-]{3,32}$/.test(r.course))throw Error('Invalid row');
  for(const k of ['audioMs','shadowMs'])if(!Number.isSafeInteger(r[k])||r[k]<0||r[k]>86400000)throw Error('Invalid duration');
  const key=r.day+'|'+r.course;if(keys.has(key))throw Error('Duplicate row');keys.add(key);
 }
 return body;
}
export async function onRequest({request,env}) {
 const token=tokenFrom(request);
 const rawBearer=request.headers.get('Authorization')?.match(/^Bearer (.+)$/)?.[1]??null;
 const single=env.SINGLE_USER_STUDY==='true';
 if(single&&env.STUDY_API_TOKEN&&!timingSafeMatch(rawBearer,env.STUDY_API_TOKEN))return reply({error:'Unauthorized'},401);
 if(!single&&!token)return reply({error:'Unauthorized'},401);
 try {
  const account=single?(await env.STUDY_DB.prepare('SELECT account FROM single_study_profile WHERE id=1').first())?.account:await studyIdentity(env.STUDY_DB,token);
  if(!account)return reply({error:'Study profile unavailable'},503);
  if(request.method==='PUT'){
   if(Number(request.headers.get('Content-Length')||0)>65536)return reply({error:'Too large'},413);
   const raw=await request.text();if(raw.length>65536)return reply({error:'Too large'},413);
   let body;try{body=validate(JSON.parse(raw))}catch{return reply({error:'Invalid data'},400)}
   const sql='INSERT INTO study(account,device,day,course,audio,shadow) VALUES(?,?,?,?,?,?) ON CONFLICT(account,device,day,course) DO UPDATE SET audio=MAX(audio,excluded.audio),shadow=MAX(shadow,excluded.shadow) WHERE excluded.audio>study.audio OR excluded.shadow>study.shadow';
   await env.STUDY_DB.batch([
    env.STUDY_DB.prepare('INSERT OR IGNORE INTO accounts(id,created) VALUES(?,?)').bind(account,Date.now()),
    ...body.rows.map(r=>env.STUDY_DB.prepare(sql).bind(account,body.device,r.day,r.course,r.audioMs,r.shadowMs))
   ]);
   return reply({ok:true});
  }
  if(request.method!=='GET')return reply({error:'Method not allowed'},405);
  const exists=await env.STUDY_DB.prepare('SELECT id FROM accounts WHERE id=?').bind(account).first();
  if(!exists)return reply({error:'Not found'},404);
  // Bound each response; clients fetch older pages when records grow.
  const url=new URL(request.url);
  if(single&&url.searchParams.get('backup')==='1'){
   const result=await env.STUDY_DB.prepare('SELECT device,day,course,audio AS audioMs,shadow AS shadowMs FROM study WHERE account=? ORDER BY device,day,course').bind(account).all();
   return reply({schemaVersion:1,exportedAt:new Date().toISOString(),rows:result.results});
  }
  const offset=Number(url.searchParams.get('offset')||0);
  if(!Number.isSafeInteger(offset)||offset<0)return reply({error:'Invalid offset'},400);
  const result=await env.STUDY_DB.prepare('SELECT device,day,course,audio AS audioMs,shadow AS shadowMs FROM study WHERE account=? ORDER BY device,day,course LIMIT 1000 OFFSET ?').bind(account,offset).all();
  return reply({rows:result.results,next:result.results.length===1000?offset+1000:null});
 }catch(error){return reply({error:error instanceof ApiError?error.message:'Sync unavailable'},error instanceof ApiError?error.status:503)}
}
