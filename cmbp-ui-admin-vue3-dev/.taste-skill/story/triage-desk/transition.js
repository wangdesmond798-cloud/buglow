// The host owns the copy, the art and every state change.
(() => {
'use strict';
function slide(t,x,y) {
    return {top:'translateX('+((x>50?1:-1)*t*102)+'%)'};
  }
function position(scene,pose,progress,x,y) {
  const t=Math.max(0,Math.min(1,progress));
  const eased=t*t*(3-2*t);
  for(const [key,value] of Object.entries(pose(eased,x,y)))
    scene.style.setProperty('--shift-'+key,value);
}
function animateState(root,render,gsap) {
  const state={progress:root.dataset.state==='before'?0:1};
  let frame,tween;
  const stop=()=>{cancelAnimationFrame(frame);tween?.kill()};
  const update=()=>{
    stop();
    const from=state.progress,to=root.dataset.state==='before'?0:1;
    const duration=.46*Math.abs(to-from);
    if(!duration)return render(to);
    if(gsap) {
      tween=gsap.to(state,{duration,progress:to,ease:'none',onUpdate:()=>render(state.progress)});
      return;
    }
    const start=performance.now();
    function step(now) {
      const t=Math.max(0,Math.min(1,(now-start)/(duration*1000)));
      state.progress=from+(to-from)*t;
      render(state.progress);
      if(t<1)frame=requestAnimationFrame(step);
    }
    frame=requestAnimationFrame(step);
  };
  const observer=new MutationObserver(update);
  observer.observe(root,{attributes:true,attributeFilter:['data-state']});
  render(state.progress);
  return ()=>{stop();observer.disconnect()};
}
function mount(root,pose,x,y,useGSAP,driver) {
  const scene=root.querySelector('.ts-scene');
  if(!scene||root.hasAttribute('data-mounted'))return ()=>{};
  root.setAttribute('data-mounted','');
  const reduced=matchMedia('(prefers-reduced-motion: reduce)');
  const narrow=matchMedia('(max-height: 390px)');
  const state=!!driver.state;
  const gsap=useGSAP&&window.gsap;
  const trigger=useGSAP&&window.ScrollTrigger;
  const render=t=>position(scene,pose,t,x,y);
  let stop=()=>{};
  function reset(){
    stop();
    stop=()=>{};
    root.removeAttribute('data-running');
    for(const key of ['origin','base','top','mask','shade','shadow','offset'])
      scene.style.removeProperty('--shift-'+key);
  }
  function start(){
    reset();
    if(!state&&(reduced.matches||narrow.matches))return;
    root.setAttribute('data-running','');
    if(state&&reduced.matches){
      const sync=()=>render(root.dataset.state==='before'?0:1);
      const observer=new MutationObserver(sync);
      observer.observe(root,{attributes:true,attributeFilter:['data-state']});
      sync();
      stop=()=>observer.disconnect();
    }else if(state){
      stop=driver.state(root,render,gsap);
    }else if(gsap&&trigger&&driver.scroll){
      stop=driver.scroll(root,render,gsap,trigger);
    }else{
      stop=driver.native(root,render);
    }
  }
  start();
  reduced.addEventListener('change',start);
  narrow.addEventListener('change',start);
  return ()=>{
    reduced.removeEventListener('change',start);
    narrow.removeEventListener('change',start);
    reset();
    root.removeAttribute('data-mounted');
  };
}
const driver = {state:animateState};
for (const root of document.querySelectorAll('[data-taste-shift="slide"]')) {
  if (root.hasAttribute("data-mounted")) continue;
  const dispose = mount(root, slide, 63, 22, false, driver);
  root.addEventListener("taste:detach", dispose, {once:true});
}
})();
