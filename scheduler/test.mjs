import assert from 'node:assert/strict';
import worker,{cron,dispatch} from './worker.mjs';
assert.equal(cron,'1 */2 * * *');
const calls=[];
globalThis.fetch=async(url,req)=>{
  assert.ok(url.endsWith('/nova-proxy/actions/workflows/update-nodes.yml/dispatches'));
  calls.push(JSON.parse(req.body).inputs);
  return {ok:true,status:204};
};
for(let hour=0;hour<24;hour+=2){
  const scheduledTime=Date.UTC(2027,0,2,hour,1);
  Date.now=()=>scheduledTime+1000;
  await worker.scheduled({scheduledTime,cron},{NOVA_ACTIONS_TOKEN:'test'});
  assert.equal(calls.at(-1).slot,String((scheduledTime-60000)/1000));
}
assert.equal(calls.length,12);
await assert.rejects(dispatch('test','dry-run',async()=>({ok:false,status:403})),/403/);
