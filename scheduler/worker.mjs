// UTC even hours coincide with Beijing even hours.
export const cron='1 */2 * * *';
export async function dispatch(token,slot,send=fetch) {
  const url='https://api.github.com/repos/llychao/nova-proxy/actions/workflows/update-nodes.yml/dispatches';
  const res=await send(url,{method:'POST',redirect:'error',headers:{
    'User-Agent':'nova-scheduler','Authorization':'Bearer '+token,
    'Accept':'application/vnd.github+json','Content-Type':'application/json'
  },body:JSON.stringify({ref:'main',inputs:{origin:slot==='dry-run'?'部署验证':'Cloudflare',slot}})});
  if(!res.ok) throw new Error('Nova dispatch HTTP '+res.status);
  console.log('Nova dispatch',slot,res.status);
}
export default {
  async scheduled(event,env){
    if(event.cron!==cron || Math.abs(Date.now()-event.scheduledTime)>180000)return;
    await dispatch(env.NOVA_ACTIONS_TOKEN,String(Math.floor(event.scheduledTime/7200000)*7200));
  }
};
