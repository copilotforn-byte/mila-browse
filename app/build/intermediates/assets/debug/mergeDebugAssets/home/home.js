(function(){
  'use strict';
  const $=id=>document.getElementById(id);
  const safeUrl=value=>/^https?:\/\//i.test(value||'');
  const listRendered={bookmarks:false,recent:false,quick:false};
  let state={};
  function host(value){try{return new URL(value).hostname.replace(/^www\./,'')}catch(e){return value||''}}
  function faviconNode(url,small){
    const box=document.createElement('span');box.className=small?'link-dot':'shortcut-icon';
    const domain=host(url),initial=document.createElement('span');initial.className='favicon-initial';initial.textContent=(domain.charAt(0)||'•').toUpperCase();box.append(initial);
    if(!safeUrl(url))return box;
    try{
      const parsed=new URL(url),origin=parsed.origin,hostname=parsed.hostname.toLowerCase().replace(/^www\./,'');
      const cacheKey='mila-favicon-v6:'+hostname;let cached=null;
      try{cached=localStorage.getItem(cacheKey)}catch(e){}
      const sources=Array.from(new Set([cached,'https://www.google.com/s2/favicons?domain_url='+encodeURIComponent(origin)+'&sz=256',origin+'/apple-touch-icon.png',origin+'/apple-touch-icon.webp',origin+'/android-chrome-192x192.png',origin+'/favicon-192x192.png',origin+'/favicon.png',origin+'/favicon.webp','https://icons.duckduckgo.com/ip3/'+hostname+'.ico'].filter(Boolean)));
      const img=document.createElement('img');img.loading='lazy';img.decoding='async';img.alt='';img.referrerPolicy='strict-origin-when-cross-origin';
      let index=0,low=null,lowArea=0,usingFallback=false;
      const fallback=()=>{if(low&&!usingFallback){usingFallback=true;try{localStorage.setItem(cacheKey,low)}catch(e){}img.src=low}else if(!low)img.remove()};
      const next=()=>{if(index>=sources.length){fallback();return}img.src=sources[index++]};
      img.onerror=()=>{if(usingFallback){img.remove();return}next()};
      img.onload=()=>{if(usingFallback){initial.remove();return}if(img.naturalWidth>=48&&img.naturalHeight>=48){try{localStorage.setItem(cacheKey,img.src)}catch(e){}initial.remove();return}const area=img.naturalWidth*img.naturalHeight;if(area>lowArea){low=img.src;lowArea=area}next()};
      box.append(img);next();
    }catch(e){}
    return box;
  }
  function applyTheme(){
    const accent=state.accent||'#087f6f';
    document.documentElement.style.setProperty('--accent',accent);
    document.documentElement.style.setProperty('--accent-secondary',state.accentSecondary||accent);
    document.documentElement.style.setProperty('--accent-tertiary',state.accentTertiary||state.accentSecondary||accent);
    document.documentElement.style.setProperty('--icon-radius',state.iconShape==='circle'?'50%':(state.iconShape==='square'?'2px':'12px'));
    document.body.classList.toggle('light',state.theme==='light');
    document.body.classList.toggle('private',!!state.private);
    $('add-shortcut-button').hidden=!!state.private;
    const input=$('query');if(input)input.placeholder=state.private?'Search privately':'Search or enter address';
  }
  function drawShortcuts(items){
    const root=$('shortcuts');root.replaceChildren();
    const valid=(items||[]).filter(item=>item&&safeUrl(item.url)).slice(0,24);
    valid.forEach(item=>{
      const card=document.createElement('div');card.className='shortcut-card';
      const button=document.createElement('button');button.className='shortcut';button.type='button';button.append(faviconNode(item.url,false));
      const label=document.createElement('span');label.className='shortcut-name';label.textContent=item.title||host(item.url);button.append(label);
      button.addEventListener('click',event=>{event.preventDefault();event.stopPropagation();Mila.openUrl(item.url)});
      const more=document.createElement('button');more.type='button';more.className='shortcut-more';more.setAttribute('aria-label','Manage '+(item.title||host(item.url)));
      more.onclick=event=>{event.preventDefault();event.stopPropagation();Mila.manageShortcut(item.url)};
      card.append(button,more);root.append(card);
    });
    $('quick-empty').hidden=valid.length>0;
    $('quick-empty').replaceChildren();
  }
  function drawList(id,items){
    const root=$(id);root.replaceChildren();
    const valid=(items||[]).map(item=>typeof item==='string'?{url:item,title:host(item)}:item).filter(item=>item&&safeUrl(item.url));
    if(!valid.length){const space=document.createElement('div');space.className='empty-space';root.append(space);return}
    valid.slice(0,50).forEach(item=>{
      const button=document.createElement('button');button.className='link-item';button.type='button';button.append(faviconNode(item.url,true));
      const title=document.createElement('span');title.className='link-title';title.textContent=item.title||host(item.url);button.append(title);
      button.addEventListener('click',event=>{event.preventDefault();event.stopPropagation();Mila.openUrl(item.url)});root.append(button);
    });
  }
  window.doSearch=function(event){event.preventDefault();const q=$('query').value.trim();if(q)Mila.search(q)};
  window.addShortcut=()=>{if(!state.private)Mila.requestAddShortcut()};
  function expandPanel(id,expanded){
    const panel=$(id+'-panel');if(!panel)return;
    const card=panel.closest('.pill-card');const button=card&&card.querySelector('.pill-toggle');
    if(expanded&&!listRendered[id]){
      let items=[];
      if(id!=='quick'&&!state.private){try{items=JSON.parse(Mila.getPanelData(id)||'[]')}catch(e){items=[]}}
      if(id==='bookmarks'||id==='recent')drawList(id,items);
      if(id==='quick')drawShortcuts(state.quickLinks||[]);
      listRendered[id]=true;
    }
    panel.classList.toggle('expanded',expanded);
    if(button)button.setAttribute('aria-expanded',String(expanded));
  }
  window.togglePanel=id=>{
    const panel=$(id+'-panel');if(!panel)return;
    expandPanel(id,!panel.classList.contains('expanded'));
  };
  window.reloadShortcutFavicon=function(url){
    try{const hostname=new URL(url).hostname.toLowerCase().replace(/^www\./,'');localStorage.removeItem('mila-favicon-v6:'+hostname)}catch(e){}
    drawShortcuts(state.quickLinks||[]);
  };
  window.refreshMilaHome=function(){
    try{state=JSON.parse(Mila.getHomeData()||'{}')}catch(e){state={}}
    applyTheme();drawShortcuts(state.quickLinks||[]);
    listRendered.bookmarks=false;listRendered.recent=false;listRendered.quick=false;
    ['quick','bookmarks','recent'].forEach(id=>expandPanel(id,false));
  };
  window.refreshMilaHome();
})();
