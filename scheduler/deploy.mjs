import {readFile} from 'node:fs/promises';
const {CLOUDFLARE_API_TOKEN:cf,CLOUDFLARE_ACCOUNT_ID:account,NOVA_ACTIONS_TOKEN:gh}=process.env;
const missing=['CLOUDFLARE_API_TOKEN','CLOUDFLARE_ACCOUNT_ID','NOVA_ACTIONS_TOKEN'].filter(k=>!process.env[k]);
if(missing.length) throw new Error('Missing secrets: '+missing.join(', '));
if(!/^[a-f0-9]{32}$/i.test(account)) throw new Error('Invalid account ID');
import {dispatch,cron} from './worker.mjs';
await dispatch(gh,'dry-run');
const name='nova-nodes-clock-llychao';
const base='https://api.cloudflare.com/client/v4/accounts/'+account+'/workers/scripts/'+name;
const auth={Authorization:'Bearer '+cf};
async function api(path,opts={},allow404=false) {
  const r=await fetch(base+path,{redirect:'error',...opts,headers:{...auth,...opts.headers}});
  if(allow404 && r.status===404) return null;
  const data=await r.json();
  if(!r.ok||!data.success) throw new Error('Cloudflare '+path+' HTTP '+r.status+' '+JSON.stringify(data.errors?.map(e=>e.code)));
  return data.result;
}
const existing=await api('/settings',{},true);
if(existing && !existing.bindings?.some(b=>b.name==='NOVA_ACTIONS_TOKEN'&&b.type==='secret_text'))
  throw new Error('Unrecognized existing Worker; refusing to overwrite');
const form=new FormData();
form.append('metadata',JSON.stringify({main_module:'worker.mjs',compatibility_date:'2025-08-01',
  bindings:[{type:'secret_text',name:'NOVA_ACTIONS_TOKEN',text:gh}]}));
form.append('worker.mjs',new Blob([await readFile('scheduler/worker.mjs')],{type:'application/javascript+module'}),'worker.mjs');
await api('',{method:'PUT',body:form});

await api('/schedules',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify([{cron}])});
const active=await api('/schedules');
if(!(active.schedules??active).some(s=>s.cron===cron)) throw new Error('Cron not active');
console.log(name,'Cron verified');
