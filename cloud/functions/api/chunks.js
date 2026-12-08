import crypto from 'node:crypto';
import {studyIdentity,tokenFrom,ApiError} from '../../lib/study-auth.js';
const headers = {'Content-Type':'application/json', 'Cache-Control':'no-store'};
const reply=(value,status=200)=>new Response(JSON.stringify(value),{status,headers});
function timingSafeMatch(actual,expected){
 if(typeof actual!=='string'||typeof expected!=='string'||!actual||!expected)return false;
 const a=Buffer.from(actual,'utf8'),b=Buffer.from(expected,'utf8');
 return a.length===b.length&&crypto.timingSafeEqual(a,b);
}
export function validateChunks(body){
 if(!body||!Array.isArray(body.chunks)||body.chunks.length>500)throw Error('Invalid data');
 const keys=new Set();
 for(const c of body.chunks){
  if(typeof c.course!=='string'||!/^[\w-]{3,32}$/.test(c.course))throw Error('Invalid course');
  if(!Number.isSafeInteger(c.sentence)||c.sentence<0||c.sentence>=1000)throw Error('Invalid sentence');
  if(!Number.isSafeInteger(c.savedAt)||c.savedAt<0||!Number.isSafeInteger(c.deletedAt)||c.deletedAt<0)throw Error('Invalid timestamp');
  const key=c.course+'|'+c.sentence;if(keys.has(key))throw Error('Duplicate chunk');keys.add(key);
 }
 return body;
}
export async function onRequest({request,env}){
 const token=tokenFrom(request);
 const rawBearer=request.headers.get('Authorization')?.match(/^Bearer (.+)$/)?.[1]??null;
 const single=env.SINGLE_USER_STUDY==='true';
 if(single&&env.STUDY_API_TOKEN&&!timingSafeMatch(rawBearer,env.STUDY_API_TOKEN))return reply({error:'Unauthorized'},401);
 if(!single&&!token)return reply({error:'Unauthorized'},401);
 try{
  const account=single?(await env.STUDY_DB.prepare('SELECT account FROM single_study_profile WHERE id=1').first())?.account:await studyIdentity(env.STUDY_DB,token);
  if(!account)return reply({error:'Study profile unavailable'},503);
  if(request.method==='PUT'){
   if(Number(request.headers.get('Content-Length')||0)>65536)return reply({error:'Too large'},413);
   const raw=await request.text();if(raw.length>65536)return reply({error:'Too large'},413);
   let body;try{body=validateChunks(JSON.parse(raw))}catch{return reply({error:'Invalid data'},400)}
   const sql='INSERT INTO saved_chunks(account,course,sentence,saved_at,deleted_at) VALUES(?,?,?,?,?) ON CONFLICT(account,course,sentence) DO UPDATE SET saved_at=MAX(saved_at,excluded.saved_at),deleted_at=MAX(deleted_at,excluded.deleted_at)';
   await env.STUDY_DB.batch([
    env.STUDY_DB.prepare('INSERT OR IGNORE INTO accounts(id,created) VALUES(?,?)').bind(account,Date.now()),
    ...body.chunks.map(c=>env.STUDY_DB.prepare(sql).bind(account,c.course,c.sentence,c.savedAt,c.deletedAt))
   ]);
   return reply({ok:true});
  }
  if(request.method!=='GET')return reply({error:'Method not allowed'},405);
  const result=await env.STUDY_DB.prepare('SELECT course,sentence,saved_at AS savedAt,deleted_at AS deletedAt FROM saved_chunks WHERE account=? ORDER BY saved_at DESC LIMIT 1000').bind(account).all();
  return reply({chunks:result.results});
 }catch(error){return reply({error:error instanceof ApiError?error.message:'Sync unavailable'},error instanceof ApiError?error.status:503)}
}
