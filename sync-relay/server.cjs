'use strict';
// Small single-process ciphertext-only relay for UltraTV QA/self-hosting. No account or media catalog.
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto'),https=require('node:https'),http=require('node:http');
const DIR=process.env.VAULT_DIR;
if(!DIR)throw Error('VAULT_DIR must point to dedicated persistent storage');
fs.mkdirSync(DIR,{recursive:true,mode:0o700});
const MAX_BODY=1402048,MAX_VAULTS=64,MAX_AGE=30*86400000,HEX=/^[a-f0-9]{64}$/,B64=/^[A-Za-z0-9_-]+$/;
const ttl=new Map();let windowAt=0,requests=0;
const hash=x=>crypto.createHash('sha256').update(x).digest('hex');
function response(res,n,body){res.writeHead(n,{'Content-Type':'application/json; charset=utf-8','Cache-Control':'no-store','X-Content-Type-Options':'nosniff'});res.end(JSON.stringify(body));}
function file(id){if(!HEX.test(id))throw Error('invalid id');return path.join(DIR,id+'.json');}
function read(id){try{const p=file(id);if(fs.statSync(p).size>MAX_BODY+1024)throw Error('invalid storage');const row=JSON.parse(fs.readFileSync(p,'utf8'));if(Date.now()-row.updated>MAX_AGE){fs.unlinkSync(p);return null;}return row;}catch(e){if(e.code==='ENOENT')return null;throw e;}}
function write(id,row){const p=file(id),temp=path.join(DIR,'.'+id+'-'+crypto.randomBytes(8).toString('hex')+'.tmp');try{fs.writeFileSync(temp,JSON.stringify(row),{mode:0o600,flag:'wx'});fs.renameSync(temp,p);}finally{try{fs.unlinkSync(temp);}catch(e){if(e.code!=='ENOENT')throw e;}}}
function equal(a,b){return typeof a==='string'&&HEX.test(a)&&crypto.timingSafeEqual(Buffer.from(a,'hex'),Buffer.from(b,'hex'));}
function isEnvelope(e){
 if(!e||Object.keys(e).sort().join(',')!=='data,iv,version'||e.version!==1||typeof e.iv!=='string'||typeof e.data!=='string'||e.iv.length!==16||e.data.length>1398123||!B64.test(e.iv)||!B64.test(e.data))return false;
 const iv=Buffer.from(e.iv,'base64url'),data=Buffer.from(e.data,'base64url');return iv.length===12&&data.length>=16&&data.length<=1048592&&iv.toString('base64url')===e.iv&&data.toString('base64url')===e.data;
}
async function body(req){
 const chunks=[];let n=0;for await(const c of req){n+=c.length;if(n>MAX_BODY)throw Object.assign(Error('body'),{http:413});chunks.push(c);}try{return JSON.parse(Buffer.concat(chunks).toString('utf8'));}catch{throw Object.assign(Error('json'),{http:400});}
}
async function handle(req,res){
 try{
  const now=Date.now();if(now-windowAt>=60000){windowAt=now;requests=0;ttl.clear();}
  if(++requests>160)return response(res,429,{error:'Limite temporário.'});const ip=req.socket.remoteAddress||'unknown',hits=(ttl.get(ip)||0)+1;ttl.set(ip,hits);if(hits>80)return response(res,429,{error:'Limite temporário.'});
  if(req.url==='/health'&&req.method==='GET')return response(res,200,{status:'ok',protocol:1});
  const m=/^\/api\/v1\/vault\/([a-f0-9]{64})$/.exec(req.url||'');if(!m)return response(res,404,{error:'Não encontrado.'});
  if(!['GET','PUT','DELETE'].includes(req.method))return response(res,405,{error:'Método inválido.'});
  const auth=/^Bearer ([a-f0-9]{64})$/.exec(req.headers.authorization||'');if(!auth)return response(res,401,{error:'Não autorizado.'});
  const id=m[1],tokenHash=hash(auth[1]);let incoming=null;
  if(req.method==='PUT'){
   if(!/^application\/json(?:\s*;.*)?$/i.test(req.headers['content-type']||''))return response(res,415,{error:'JSON obrigatório.'});
   if(Number(req.headers['content-length'])>MAX_BODY)return response(res,413,{error:'Limite excedido.'});
   incoming=await body(req);if(!isEnvelope(incoming))return response(res,400,{error:'Envelope inválido.'});
  }
  // All storage operations below are synchronous; one server process only.
  const current=read(id);if(current&&!equal(current.tokenHash,tokenHash))return response(res,401,{error:'Não autorizado.'});
  if(req.method==='GET')return current?response(res,200,{revision:current.revision,envelope:current.envelope}):response(res,404,{error:'Cofre ausente.'});
  const rev=req.headers['if-match'];if(typeof rev!=='string'||!/^(0|[1-9]\d{0,15})$/.test(rev)||!Number.isSafeInteger(Number(rev)))return response(res,428,{error:'Revisão obrigatória.'});
  const expected=Number(rev),actual=current?current.revision:0;
  if(expected!==actual)return response(res,409,{error:'Revisão mudou.'});
  if(req.method==='DELETE'){if(!current)return response(res,404,{error:'Cofre ausente.'});fs.unlinkSync(file(id));return response(res,200,{deleted:true});}
  if(!current){
   let count=0;for(const f of fs.readdirSync(DIR))if(/^[a-f0-9]{64}\.json$/.test(f)){if(read(f.slice(0,64)))count++;}
   if(count>=MAX_VAULTS)return response(res,503,{error:'Capacidade atingida.'});
  }
  if(actual>=Number.MAX_SAFE_INTEGER)return response(res,409,{error:'Limite de revisão.'});
  // Keep canonical JSON ordering for the strict native client.
  const envelope={version:1,iv:incoming.iv,data:incoming.data},revision=actual+1;
  write(id,{revision,tokenHash,envelope,updated:Date.now()});return response(res,200,{revision});
 }catch(e){if(!res.headersSent)response(res,e.http||500,{error:'Operação indisponível.'});else res.end();}
}
let server;
if(process.env.TLS_CERT&&process.env.TLS_KEY)server=https.createServer({cert:fs.readFileSync(process.env.TLS_CERT),key:fs.readFileSync(process.env.TLS_KEY),minVersion:'TLSv1.2'},handle);
else if(process.env.BEHIND_TLS_PROXY==='1')server=http.createServer(handle);
else throw Error('TLS_CERT/TLS_KEY required, or explicitly configure a trusted TLS proxy');
server.requestTimeout=30000;server.headersTimeout=10000;server.keepAliveTimeout=5000;server.maxHeadersCount=40;
server.listen(Number(process.env.PORT||8443),process.env.HOST||'127.0.0.1',()=>console.log('READY '+server.address().port));
