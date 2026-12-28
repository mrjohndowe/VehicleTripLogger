import {$,boot,ui,isAdmin,esc,num,money,shortDate,day,localTimestamp,unit,vehicle,face,yn,api,save,url,localGet,localSet,themeToggle,icon,glyph,btn,link,iconButton,chip,empty,banner,heading,block,td,titleCell,field,formGrid,section,values,dialog,simpleForm,confirmation,inlineError,setupCatalog,vehicleFields,toast} from './ui.js';
import {recordsPages,garageCards,bindFilters} from './records.js';
import {workflowPages} from './workflows.js';

const root=$('#app');
const backButton=$('#workspace-back-button').innerHTML;
const a=ui.actions;
const groups=[['Workspace',[["dashboard","grid","Dashboard"],["vehicles","car","Vehicles"],["trips","route","Trip log"],["live","pin","Live view"],["expenses","wallet","Fuel & expenses"]]],['Management',[["mechanics","tool","Mechanics"],["drivers","users","Drivers"],["inspections","clipboard","Weekly inspections"],["sales","document","Bills of sale"]]],['Preferences',[["settings","settings","Settings"],["accounts","users","User accounts"]]]];
const navItems=groups.flatMap(g=>g[1]);
const pages={dashboard,...recordsPages,...workflowPages,settings,live,accounts};
const userPages=['trips','live','inspections','settings'];
const canOpen=page=>Object.hasOwn(pages,page)&&(isAdmin()||userPages.includes(page));
const home=()=>isAdmin()?'dashboard':'trips';
let offline='',mobileOpen=false,tokens=null,tokensLoading=false,updatesStarted=false;
const brand=()=>`<div class="brand"><img src="assets/logo.svg" alt=""><span><span class="wordmark">Motorlog<span style="color:var(--primary)">.</span></span><small>VEHICLE WORKSPACE</small></span></div>`;
function updateWorkspaceClock(){
 const clock=$('[data-workspace-clock]',root);
 if(clock){const now=new Date();clock.dateTime=now.toISOString();clock.textContent=localTimestamp(now);}
}
const statusTone={clear:'good',findings:'warn',draft:'purple',not_started:'neutral'};
const highlight=(text,type='highlight')=>`<span class="${type}">${esc(text)}</span>`;
const pageName=()=>navItems.find(x=>x[0]===ui.page)?.[2]||'Dashboard';
const mode=()=>document.documentElement.dataset.theme||'light';
function readHash(){const parsed=location.hash.substring(1).split('?')[0];return canOpen(parsed)?parsed:home();}
function visit(page){
 if(!canOpen(page))return;
 if(ui.page!==page)history.pushState({motorlogBack:true},'',`#${page}`);
 showPage(page);
}
function showPage(page){
 const changed=ui.page!==page;
 ui.page=page;mobileOpen=false;render();
 if(changed)window.scrollTo(0,0);
}
a.back=()=>{
 if(history.state?.motorlogBack){history.back();return;}
 history.replaceState(history.state,'',`#${home()}`);
 showPage(home());
};
function shell(){
 const actor=ui.data?.actor||boot.actor||{};const name=actor.display_name||'Administrator';
 const outstanding=ui.data?.vehicles.some(v=>v.inspection.overdue||v.inspection.unresolved);
 return `<div class="shell"><aside id="sidebar" class="sidebar${mobileOpen?' open':''}" aria-label="Main navigation">${brand()}${groups.map(([group,items])=>[group,items.filter(([id])=>canOpen(id))]).filter(([,items])=>items.length).map(([group,items])=>`<div class="side-group"><div class="side-label">${esc(group)}</div><nav aria-label="${esc(group)}">${items.map(([id,ic,label])=>`<a href="#${id}" data-action="nav" data-id="${id}" class="nav-item${ui.page===id?' active':''}" ${ui.page===id?'aria-current="page"':''}>${icon(ic,18)}<span>${esc(label)}</span></a>`).join('')}</nav></div>`).join('')}
 <div class="sidebar-foot"><a class="desktop-link" href="${esc(url('install-app'))}"><span class="dl-icon">${icon('download',17)}</span><span><strong>Install mobile app</strong><small>Android and iOS</small></span></a><a class="desktop-link" href="${esc(url('download'))}" download><span class="dl-icon">${icon('download',17)}</span><span><strong>Download Python app</strong><small>Windows desktop</small></span><span class="trail">${icon('upRight',13)}</span></a><button type="button" class="profile" data-action="profile"><span class="avatar">${esc(face(name))}</span><span><strong>${esc(name)}</strong><small>${isAdmin()?'Administrator':'User'}</small></span><span class="muted">${icon('dropdown',14)}</span></button></div></aside>
 <button type="button" class="mobile-backdrop${mobileOpen?' open':''}" data-action="mobile" aria-label="Close navigation"></button><div class="workspace"><header class="topbar"><div class="crumbs"><button type="button" class="icon-btn mobile-menu" data-action="mobile" aria-controls="sidebar" aria-expanded="${mobileOpen}" aria-label="Open navigation">${icon('menu',20)}</button>${ui.page!==home()||history.state?.motorlogBack?backButton:''}<span class="crumb-root">${icon('home',16)}</span><span class="crumb-root">Workspace</span><span class="crumb-root crumb-sep">${icon('right',12)}</span><span class="crumb-now">${esc(pageName())}</span></div><div class="top-tools">${browserShare?btn('Stop GPS sharing','liveStop',{small:true}):''}<button type="button" class="search-bar" data-action="search" aria-label="Search workspace">${icon('search',15)}<span>Search workspace...</span><kbd>Ctrl K</kbd></button><div class="top-rule"></div><button type="button" class="icon-btn" data-action="theme" aria-label="${mode()==='dark'?'Switch to light mode':'Switch to dark mode'}" title="Toggle theme">${icon(mode()==='dark'?'sun':'moon',18)}</button><button type="button" class="icon-btn" data-action="notifications" aria-label="Inspection notifications" title="Inspection notifications">${icon('bell',18)}${outstanding?'<i class="notification-dot"></i>':''}</button></div></header>
 <main id="main" class="content">${offline?`<div style="margin-bottom:12px">${banner(offline,'warn')}${btn('Retry connection','refresh',{iconName:'refresh',small:true})}</div>`:''}${ui.data?pages[ui.page]():offline?block('Workspace unavailable','',empty('refresh','Could not reach Motorlog','Try again when the website is back online.',btn('Retry','refresh',{iconName:'refresh',style:'primary'}))):`<div class="loading-block"><i class="spinner"></i> Loading workspace…</div>`}${ui.data?`<footer class="workspace-foot"><span>${esc(ui.data.settings.site_name)} · Vehicle workspace</span><span>${ui.data.demo?'Demo workspace · ':''}v${esc(ui.data.version)}</span></footer>`:''}</main></div></div>`;
}
function render(){root.innerHTML=shell();updateWorkspaceClock();root.setAttribute('aria-busy',String(!ui.data&&!offline));bindFilters(root);if(ui.page==='settings'&&ui.data)void loadTokens();if(ui.page==='live')void loadLive();if(ui.page==='accounts')void loadAccounts();}
ui.render=render;
ui.refresh=async (manual=false)=>{
 try{const response=await api('state');ui.data=response;if(browserShare&&!vehicle(browserShare.id))void stopBrowserShare(false);if(!canOpen(ui.page))ui.page=home();offline='';render();resumeBrowserShare();if(manual)toast('Workspace refreshed.');if(!updatesStarted){updatesStarted=true;void checkUpdates(false);}}
 catch(e){offline=e.message;render();if(manual)toast(e.message,'bad');}
};
function jump(label,page){return `<button type="button" class="link-button" data-action="nav" data-id="${page}">${esc(label)} ${icon('arrow',15)}</button>`;}
function metric(name,value,sub,ic,tone,page){return `<button class="metric" type="button" data-action="nav" data-id="${page}"><div class="metric-head"><span class="caption">${esc(name)}</span>${glyph(ic,tone,19)}</div><strong class="metric-value">${value}</strong><div class="metric-foot">${sub}</div></button>`;}
function dashboard(){
 const d=ui.data,t=d.totals,vs=d.vehicles,n=vs.length;const complete=vs.filter(v=>['clear','findings'].includes(v.inspection.state)).length;
 const open=vs.reduce((s,v)=>s+Number(v.inspection.unresolved),0),overdue=vs.filter(v=>v.inspection.overdue).length;
 const recent=d.trips.slice(0,3);
 const recentRows=recent.map(r=>{const v=vehicle(r.vehicle_id);return td(`<div class="dash-table-vehicle">${glyph(v?.kind==='motorcycle'?'bike':'car',v?.kind==='motorcycle'?'amber':'purple',16)}<div>${titleCell(v?`${v.make} ${v.model}`:r.vehicle_name,v?.plate)}</div></div>`,titleCell(r.purpose,r.driver_name||'Unassigned'),`<span class="muted nowrap">${esc(shortDate(r.trip_date).replace(', '+d.today.slice(0,4),''))}</span>`,`<span class="dash-distance">${num(r.distance)} ${unit()}</span>`);}).join('');
 const recentTable=recent.length?`<div class="table-wrap dashboard-table"><table><thead><tr><th scope="col">Vehicle</th><th scope="col">Trip</th><th scope="col">Date</th><th scope="col">Distance</th></tr></thead><tbody>${recentRows}</tbody></table></div>`:empty('route','No trips yet','Log a trip to see it in your recent activity.',btn('Log trip','tripAdd',{iconName:'plus',small:true}));
 const weekly=vs.length?`<div class="weekly-list">${vs.slice(0,4).map((v,i)=>{const s=v.inspection;const label={clear:'Completed',findings:'Has findings',draft:'Draft',not_started:s.overdue?'Overdue':'Not started'}[s.state];const tone=s.state==='not_started'&&s.overdue?'bad':statusTone[s.state];const sub=s.state==='clear'?'No findings recorded':s.state==='findings'?`${s.unresolved} unresolved ${Number(s.unresolved)===1?'finding':'findings'}`:s.state==='draft'?'Inspection in progress':s.overdue?'Weekly sheet is missing':'Ready to start';
 return `<button class="weekly-row" type="button" data-action="${s.id?'inspectionOpen':'inspectionNew'}" data-id="${esc(s.id||v.id)}">${glyph(v.kind==='motorcycle'?'bike':'car',['purple','blue','amber'][i%3],17)}<span class="row-text">${titleCell(`${v.make} ${v.model}`,sub)}</span>${chip(label,tone)}${icon('right',12)}</button>`;}).join('')}</div><div class="panel-foot"><span>${icon('calendar',13)} Week of ${esc(shortDate(d.week_start))}</span><span>${overdue?`${overdue} overdue`:'No overdue sheets'}</span></div>`:empty('clipboard','No inspections yet','Add a vehicle to see weekly inspection status.');
 const fuel=d.expenses.filter(e=>e.category==='Fuel'&&e.mpg!==null);
 return heading('Fleet overview','A quick look at your vehicles, trips, and maintenance.',btn('Log trip','tripAdd',{iconName:'route'})+btn('Add vehicle','vehicleAdd',{style:'primary',iconName:'plus'}),`${icon('calendar',14)} <time data-workspace-clock></time>`)+
 `<section class="hero" aria-label="Your garage"><div class="hero-inner"><div class="hero-label">${icon('spark',12)} Your garage, connected</div><h2>Know every mile.</h2><p>All your vehicles, trips, and maintenance.<br>One place to keep it all on track.</p>${btn('View garage','nav',{iconName:'arrow',style:'hero-btn',data:'vehicles'})}</div><span class="hero-index"><i></i> MOTORLOG GARAGE</span></section>`+
 `<section class="metrics" aria-label="Fleet metrics">${metric('Total vehicles',num(n),`${highlight(num(vs.filter(v=>v.kind==='car').length)+' cars')} <span>·</span> ${num(vs.filter(v=>v.kind==='motorcycle').length)} ${vs.filter(v=>v.kind==='motorcycle').length===1?'motorcycle':'motorcycles'}`,'car','purple','vehicles')}${metric('Distance logged',`${num(t.distance)}<small>${unit()}</small>`,`Across ${num(t.trip_count)} ${t.trip_count===1?'trip':'trips'}`,'route','blue','trips')}${metric('Total expenses',money(t.expenses),'Fuel, service &amp; repairs','wallet','green','expenses')}${metric('Weekly inspections',`${complete}<small>/ ${n} complete</small>`,overdue?`${icon('clock',13)} ${highlight(overdue+' overdue','pending')}`:open?`${icon('alert',13)} ${highlight(open+' open findings','pending')}`:'Current week · no overdue sheets','clipboard','amber','inspections')}</section>`+
 `<div class="panel-grid">${block('Recent trips','Latest activity across your vehicles',recentTable,jump('View all trips','trips'))}${block('Weekly inspections','This week’s checklist status',weekly,jump('View all','inspections'))}</div>`+
 `<div class="panel-grid">${block('Fleet snapshot','Maintenance and operating cost indicators',`<div class="summary-strip"><div class="subsummary"><span class="muted tiny">Mechanic balance</span><strong>${money(t.debt)}</strong></div><div class="subsummary"><span class="muted tiny">Latest fuel interval</span><strong>${fuel.length?num(fuel[0].mpg,2)+' US MPG':'—'}</strong></div><div class="subsummary"><span class="muted tiny">Active drivers</span><strong>${num(t.active_drivers)}</strong></div></div>`,jump('Open mechanics','mechanics'))}
 ${block('Drivers at a glance','Distance by assigned driver',d.drivers.length?`<div class="summary-strip">${d.drivers.slice(0,3).map(person=>`<div class="subsummary"><span class="muted tiny">${esc(person.name)}</span><strong>${num(person.distance)} ${unit()}</strong></div>`).join('')}</div>`:empty('users','No drivers yet','Add a driver to see attributed mileage.'),jump('View drivers','drivers'))}</div><div class="action-row"><h3>Your vehicles</h3>${jump('Manage vehicles','vehicles')}</div>${garageCards(vs.slice(0,3))}`;
}
a.nav=(id,e)=>{e?.preventDefault();e?.target.closest('dialog')?.close();visit(id);};
a.mobile=()=>{mobileOpen=!mobileOpen;render();}; a.refresh=()=>ui.refresh(true); a.theme=()=>themeToggle();
a.search=()=>{
 const d=dialog('Search workspace','Jump to a section or open a saved record.',`<div class="modal-body"><input class="search-input" type="search" placeholder="Search vehicles, drivers, sections..." aria-label="Search records" autofocus><div class="search-results" data-search-results></div></div>`);
 const input=$('input',d),results=$('[data-search-results]',d);const refresh=()=>{const q=input.value.trim().toLowerCase();const base=navItems.filter(([id])=>canOpen(id)).map(([id,i,l])=>({text:l,sub:'Workspace section',i,a:'nav',id}));
 const data=ui.data;const hits=data&&isAdmin()?[...data.vehicles.map(v=>({text:v.name,sub:`Vehicle · ${v.plate||'Open profile'}`,i:'car',a:'vehicleView',id:v.id})),...data.drivers.map(d=>({text:d.name,sub:'Driver',i:'users',a:'driverView',id:d.id})),...data.inspections.map(d=>({text:d.reference,sub:`Inspection · ${d.vehicle_name}`,i:'clipboard',a:'inspectionOpen',id:d.id})),...data.sales.map(d=>({text:d.reference,sub:`Agreement · ${d.vehicle_name}`,i:'document',a:'saleOpen',id:d.id}))]:[];
 const found=(q?[...base,...hits].filter(h=>`${h.text} ${h.sub}`.toLowerCase().includes(q)):base).slice(0,12);results.innerHTML=found.length?found.map(h=>`<button type="button" class="search-hit" data-hit="${esc(h.a)}" data-hit-id="${esc(h.id)}">${glyph(h.i,'purple',16)}<span>${titleCell(h.text,h.sub)}</span></button>`).join(''):'<div class="muted" style="padding:10px">No matching results.</div>';};
 input.addEventListener('input',refresh);input.addEventListener('keydown',e=>{if(e.key==='Enter')$('button',results)?.click();});results.addEventListener('click',async e=>{const hit=e.target.closest('[data-hit]');if(hit){d.close();try{await a[hit.dataset.hit](hit.dataset.hitId);}catch(err){toast(err.message,'bad');}}});refresh();input.focus();
};
a.notifications=()=>{const list=(ui.data?.vehicles||[]).filter(v=>v.inspection.unresolved||v.inspection.overdue);dialog('Inspection notifications','Overdue weekly sheets and unresolved findings.',`<div class="modal-body">${list.length?list.map(v=>`<div class="issue-box"><strong>${esc(v.name)}</strong><p class="tiny muted">${[v.inspection.overdue?'This week’s inspection is missing':'',v.inspection.unresolved?`${v.inspection.unresolved} unresolved finding(s)`:''].filter(Boolean).join(' · ')}</p></div>`).join('')+'<div class="buttons" style="margin-top:10px">'+btn('Open inspections','nav',{data:'inspections',iconName:'arrow',style:'primary'})+'</div>':empty('checkCircle','All clear here','There are no outstanding notifications.')}</div>`);};
a.profile=()=>{const name=ui.data?.actor.display_name||boot.actor?.display_name||'';dialog(name,isAdmin()?'Workspace administrator':'Workspace user',`<div class="modal-body"><div class="buttons">${btn('Settings','nav',{data:'settings',iconName:'settings'})}${btn('Sign out','logout',{iconName:'logout'})}</div></div>`);};
a.logout=async()=>{
 shareSigningOut=true;
 try{await stopBrowserShare(false);await api('logout',{}, {data:{}});window.location.replace(location.pathname);}
 catch(e){shareSigningOut=false;throw e;}
};

function settings(){
 if(!isAdmin())return heading('Settings','Manage your app connection and appearance.')+
  block('App connection','Generate a personal API token to connect VehicleTripLogger.',`<div class="modal-body"><div class="buttons">${btn('Generate API token','tokenAdd',{iconName:'key'})}${btn('Toggle light / dark','theme',{iconName:'moon'})}</div><div id="token-list">${tokens?renderTokens():'Loading token information…'}</div></div>`);
 const s=ui.data.settings;const templates=ui.data.templates.filter(t=>Number(t.id)>0);
 return heading('Settings','Manage workspace preferences, desktop access, and release checks.',btn('Check for updates','updates',{iconName:'refresh'})+btn('Refresh workspace','refresh',{iconName:'refresh',style:'primary'}))+
 `<div class="panel-grid">${block('Workspace details','Name, locale and appearance.',`<div class="modal-body" style="padding-top:4px">${formGrid(field('site_label','Workspace name',s.site_name,{readOnly:true})+field('locale_label','Currency and distance',`${s.currency} · ${s.unit==='km'?'Kilometers':'Miles'}`,{readOnly:true}))}<p class="tiny muted" style="margin-top:10px">Currency and odometer units are set at setup to keep existing amounts and mileage consistent.</p><div class="buttons" style="margin-top:10px">${btn('Edit workspace','workspaceEdit',{iconName:'edit'})}${btn('Toggle light / dark','theme',{iconName:'moon'})}</div></div>`)}
 ${block('Release updates','Published stable Motorlog2 website releases.',`<div class="modal-body" style="padding-top:4px">${formGrid(field('version_label','Installed version',ui.data.version,{readOnly:true})+field('repo_label','GitHub repository',s.github_repo||'Not configured',{readOnly:true}))}<div class="buttons" style="margin-top:10px">${btn('Configure repository','workspaceEdit',{iconName:'settings'})}${btn('Check for updates','updates',{iconName:'refresh'})}</div></div>`)}</div>
 ${block('Python desktop app','Use the same database and rules on a Windows desktop.',`<div class="modal-body" style="padding-top:4px"><div class="buttons">${link('Download Python app / script',url('download'),{iconName:'download',style:'primary',download:true})}${link('Download Windows bundle',url('desktop-bundle'),{iconName:'laptop',download:true})}</div><p class="tiny muted" style="margin:10px 0">Install Python 3.10+ with Tcl/Tk. In PowerShell run <strong>py -m pip install Pillow</strong>, then <strong>py motorlog.py</strong>. Enter this workspace URL and a token below.</p><div id="token-list">${tokens?renderTokens():`<span class="muted tiny">Loading token information…</span>`}</div></div>`,btn('Generate API token','tokenAdd',{iconName:'key',small:true}))}
 <div style="margin-top:17px">${block('Bill-of-sale templates','Add jurisdiction-specific choices and optional witness or notary fields. Review the applicable local requirements.',`<div class="modal-body" style="padding-top:4px"><div class="audit-row">${titleCell('General vehicle bill of sale','Built-in general template · editable terms per agreement')}</div>${templates.map(t=>`<div class="audit-row action-row"><span>${titleCell(t.name,t.jurisdiction)}</span>${btn('Edit','templateEdit',{data:t.id,small:true})}</div>`).join('')}</div>`,btn('Add template','templateAdd',{iconName:'plus',small:true}))}</div>
 <div style="margin-top:17px">${block('Installation and backups','The configuration, database, photos and lock are stored outside the public web root.',`<div class="modal-body" style="padding-top:4px">${ui.data.demo?`<div class="buttons">${link('Download XAMPP source ZIP','/downloads/motorlog-xampp.zip',{iconName:'download',download:true})}${link('Open fresh setup sandbox','/sandbox',{iconName:'database',blank:true})}</div>`:'<p class="muted tiny">See the shipped README for data-preserving backup, migration and lock-recovery instructions.</p>'}</div>`)}</div>`;
}
function live(){
 const options=[['true','True north up'],['magnetic','Magnetic north up'],['heading','Heading up'],['manual','Manual rotation']];
 const saved=localGet('live.orientation')||'true';
 const controls=`<div class="buttons">${field('live_orientation','Map orientation',saved,{choices:options,first:null})}${saved==='manual'?field('live_rotation','Rotation degrees',localGet('live.rotation')||'0',{type:'number',attrs:'min="0" max="359" step="1"'}):''}</div>`;
 const choices=ui.data.vehicles.map(v=>[v.id,v.name]);
 const sharePanel=`<div class="modal-body"><div class="buttons">${browserShare?btn('Stop sharing','liveStop'):field('share_vehicle','Vehicle',ui.filters.liveVehicle??choices[0]?.[0],{choices,first:null})+btn('Enable GPS sharing','liveShare',{style:'primary',iconName:'pin',disabled:!choices.length})}</div><p class="muted" data-share-status role="status">${esc(browserShare?.status||(choices.length?'Motorlog requests GPS automatically when it knows your vehicle. Admins and users assigned to this vehicle can see your shared location.':'Ask an administrator to assign a vehicle to your account.'))}</p></div>`;
 return heading('Live view','Location and speed from the Android app or a sharing browser.',controls)+
  block('Share from this device','',sharePanel)+
  block('Vehicle locations','',`<div class="modal-body" data-live>Loading vehicle locations…</div>`);
}
root.addEventListener('change',e=>{
 if(e.target.name==='share_vehicle')ui.filters.liveVehicle=Number(e.target.value);
 if(e.target.name==='live_orientation'){localSet('live.orientation',e.target.value);render();}
 if(e.target.name==='live_rotation'){
  const rotation=Number(e.target.value);
  if(Number.isInteger(rotation)&&rotation>=0&&rotation<360){localSet('live.rotation',rotation);render();}
 }
});
let browserShare=null;
let shareStarting=false;
let shareSigningOut=false;
let shareEnabled=false;
const browserShareKey=()=>`live.gps:${location.pathname}:${ui.data?.actor?.id}`;

async function resumeBrowserShare(){
 if(browserShare||shareStarting||shareSigningOut||document.hidden||!ui.data||!window.isSecureContext||!navigator.geolocation)return;
 const preference=localGet(browserShareKey());
 if(preference==='off')return;
 const saved=Number(preference);
 const id=vehicle(saved)?saved:(ui.data.vehicles.length===1?Number(ui.data.vehicles[0].id):0);
 if(!id||!vehicle(id))return;
 shareStarting=true;
 try{
  const permission=await navigator.permissions?.query({name:'geolocation'});
  if(permission?.state!=='denied'&&!document.hidden&&!browserShare&&!shareSigningOut&&localGet(browserShareKey())===preference)startBrowserShare(id);
 }catch{/* The Live view control remains available when the permission API is unsupported. */}
 finally{shareStarting=false;}
}
document.addEventListener('visibilitychange',()=>{if(!document.hidden)void resumeBrowserShare();});
function shareStatus(session,message){
 if(browserShare!==session)return;
 session.status=message;
 const status=$('[data-share-status]',root);
 if(status)status.textContent=message;
}
a.liveShare=()=>{
 if(browserShare)return;
 if(!window.isSecureContext||!navigator.geolocation){
  toast('Open Motorlog over HTTPS on this phone to use its GPS.','bad');return;
 }
 const selected=$('[name="share_vehicle"]',root);
 if(!selected?.value)return;
 startBrowserShare(Number(selected.value));
};
function startBrowserShare(id){
 ui.filters.liveVehicle=id;
 const session={id,status:'Waiting for browser location permission and a GPS fix.',sample:null,timer:null,request:null};
 browserShare=session;
 render();
 function next(){
  if(browserShare===session)session.timer=window.setTimeout(poll,10000);
 }
 function poll(){
  if(browserShare!==session)return;
  if(document.hidden){shareStatus(session,'GPS sharing pauses while this tab is hidden.');next();return;}
  navigator.geolocation.getCurrentPosition(position=>{
   if(browserShare!==session)return;
   if(document.hidden){next();return;}
   const {latitude,longitude,speed,heading}=position.coords;
   const sample=Math.trunc(position.timestamp);
   const data={vehicle_id:id,sampled_ms:sample,latitude,longitude,
    speed:Number.isFinite(speed)&&speed>=0&&speed<=200?speed:null,
    bearing:Number.isFinite(heading)&&heading>=0&&heading<360?heading:null};
   session.request=api('live',{},{data,signal:AbortSignal.timeout(9000)}).then(result=>{
    if(result.published)session.sample=sample;
    if(browserShare===session){localSet(browserShareKey(),id);}
    shareStatus(session,'GPS sharing active. Keep this tab open for updates.');
    void loadLive();
   }).catch(e=>shareStatus(session,e.message)).finally(next);
  },error=>{
   if(browserShare!==session)return;
   if(error.code===1){
    browserShare=null;localSet(browserShareKey(),'off');render();toast('Location permission was denied. Allow it in your browser to share GPS.','bad');return;
   }
   shareStatus(session,'Waiting for a GPS fix. Motorlog will retry.');
   next();
  },{enableHighAccuracy:true,maximumAge:0,timeout:10000});
 }
 poll();
}
a.liveStop=()=>stopBrowserShare(true);
async function stopBrowserShare(disableAutoStart){
 if(disableAutoStart)localSet(browserShareKey(),'off');
 const session=browserShare;
 if(!session)return;
 browserShare=null;
 window.clearTimeout(session.timer);
 render();
 await session.request;
 if(session.sample!==null){
  try{await api('live-stop',{},{data:{vehicle_id:session.id,sampled_ms:session.sample}});}
  catch(e){toast('Sharing stopped on this device. The last location will expire shortly.','bad');return;}
 }
 if(ui.page==='live')void loadLive();
}
let liveRequest=false;
async function loadLive(){
 const panel=$('[data-live]',root);
 if(!panel||liveRequest)return;
 liveRequest=true;
 try{
  const response=await api('live');
  if(!panel.isConnected)return;
  const revision=JSON.stringify(response.locations);
  if(panel.dataset.revision===revision)return;
  panel.dataset.revision=revision;
  panel.innerHTML=response.locations.map(location=>{
   const v=vehicle(location.vehicle_id);
   const coords=[Number(location.latitude),Number(location.longitude)];
   const map=`https://www.openstreetmap.org/?mlat=${coords[0]}&mlon=${coords[1]}#map=16/${coords.join('/')}`;
   return `<div class="issue-box"><strong>${esc(v?.name||'Vehicle')}</strong><p>${esc(coords.map(n=>n.toFixed(5)).join(', '))}</p><p class="muted">Updated ${esc(localTimestamp(location.received_at))}</p><iframe class="live-map" loading="lazy" title="${esc(v?.name||'Vehicle')} current location" src="${esc(url('live-map',{vehicle_id:location.vehicle_id,sample:location.sampled_ms,orientation:localGet('live.orientation')||'true',rotation:localGet('live.rotation')||'0'}))}"></iframe>${link('View on map',map,{blank:true,small:true,iconName:'pin'})}</div>`;
  }).join('')||'No vehicles are sharing a recent location.';
 }catch(e){if(panel.isConnected){delete panel.dataset.revision;panel.textContent=e.message;}}
 finally{liveRequest=false;if(!panel.isConnected&&ui.page==='live')void loadLive();}
}
let accountList=[];
function accounts(){
 return heading('User accounts','Create and manage administrator and user accounts.',btn('Add user','accountAdd',{iconName:'plus',style:'primary'}))+
  block('Accounts','',`<div class="modal-body" data-accounts>Loading accounts…</div>`);
}
async function loadAccounts(){
 const panel=$('[data-accounts]',root);
 if(!panel)return;
 try{
  accountList=(await api('accounts')).accounts;
  panel.innerHTML=accountList.map(row=>`<div class="audit-row action-row">${titleCell(row.display_name,`${row.username} · ${row.role==='admin'?'Admin':'User'} · ${yn(row.enabled)?'Active':'Disabled'}`)}${btn('Edit','accountEdit',{data:row.id,small:true})}</div>`).join('');
 }catch(e){panel.textContent=e.message;}
}
function accountForm(row){
 const roles=[['user','User'],['admin','Admin']];
 const assigned=new Set((row?.vehicle_ids||[]).map(Number));
 const vehicles=ui.data.vehicles.map(v=>`<label class="check-field"><input type="checkbox" data-assigned-vehicle value="${esc(v.id)}"${assigned.has(Number(v.id))?' checked':''}> <span>${esc(v.name)}</span></label>`).join('');
 const assignments=section('Assigned vehicles','For mobile sign-in, assign exactly one vehicle and link an active driver.',vehicles||'<p>Add a vehicle before assigning it.</p>');
 const fields=(row?'':field('username','Username','',{required:true}))+
  field('display_name','Display name',row?.display_name,{required:true})+
  field('role','Role',row?.role||'user',{choices:roles,first:null})+
  field('driver_id','Mobile driver',row?.driver_id,{choices:ui.data.drivers.filter(d=>yn(d.active)).map(d=>[d.id,d.name]),first:'No driver linked'})+
  field('password',row?'New password (optional)':'Password','',{type:'password',required:!row,attrs:'autocomplete="new-password" minlength="12" maxlength="72"'})+
  (row?field('enabled','Account enabled',yn(row.enabled),{type:'check'}):'');
 return simpleForm({title:row?'Edit account':'Add user',fields:formGrid(fields)+assignments,entity:'account',action:row?'update':'create',id:row?.id,
  transform:(data,form)=>({...data,vehicle_ids:[...form.querySelectorAll('[data-assigned-vehicle]:checked')].map(input=>Number(input.value))})});
}
a.accountAdd=()=>accountForm();
a.accountEdit=id=>{const row=accountList.find(row=>String(row.id)===String(id));if(row)accountForm(row);};
function renderTokens(){return tokens.length?`<div class="table-wrap"><table><thead><tr><th>Token</th><th>Expires</th><th>Status</th><th>Action</th></tr></thead><tbody>${tokens.map(t=>td(titleCell(t.label,`Created ${shortDate(t.created_at)}`),esc(shortDate(t.expires_at)),chip(t.revoked_at?'Revoked':t.expires_at.slice(0,10)<ui.data.today?'Expired':'Active',t.revoked_at?'neutral':'good'),t.revoked_at?'—':btn('Revoke','tokenRevoke',{data:t.id,small:true}))).join('')}</tbody></table></div>`:'<p class="muted tiny">No desktop tokens. Generate a token to connect the Python app.</p>';}
async function loadTokens(force=false){if(tokensLoading||(!force&&tokens))return;tokensLoading=true;try{const t=await api('tokens');tokens=t.tokens;const el=$('#token-list');if(el)el.innerHTML=renderTokens();}catch(e){const el=$('#token-list');if(el)el.innerHTML=banner(e.message,'warn');}finally{tokensLoading=false;}}
a.workspaceEdit=()=>simpleForm({title:'Workspace settings',sub:'Choose a display name and optionally enable release checks.',entity:'settings',action:'update',fields:formGrid(field('site_name','Workspace name',ui.data.settings.site_name,{required:true,wide:true})+field('github_repo','GitHub owner/repository',ui.data.settings.github_repo,{wide:true,placeholder:'owner/repository',help:'Leave blank to disable online update checks. Private repositories require a read-only token on the server.'}))});
a.tokenAdd=()=>simpleForm({title:'Generate a desktop API token',sub:'Tokens are expiring and revocable. The plaintext is only shown once.',entity:'token',action:'create',submit:'Generate token',fields:formGrid(field('label','Token label','Windows desktop',{required:true})+field('days','Days until expiry','90',{type:'number',attrs:'min="1" max="365"',required:true})),after:async r=>{void loadTokens(true);const d=dialog('Copy your API token',`Expires ${shortDate(r.expires_at)} · Keep this token private.`,`<div class="modal-body"><p class="muted">Paste the workspace URL and this token into the Python app’s connection settings.</p><code class="private-token">${esc(r.token||'(already shown)')}</code><p class="tiny muted" style="overflow-wrap:anywhere">Workspace URL: ${esc(location.origin+location.pathname)}</p></div><div class="modal-foot"><button class="btn secondary" type="button" data-close>Done</button>${r.token?'<button class="btn primary" type="button" data-copy>Copy token</button>':''}</div>`);const copy=$('[data-copy]',d);if(copy)copy.onclick=async()=>{try{await navigator.clipboard.writeText(r.token);toast('Token copied.');}catch{toast('Select the token above and copy it manually.','bad');}};}});
a.tokenRevoke=id=>confirmation('Revoke this token?','Connected desktop clients using this token will need a new one.','Revoke token',async d=>{const r=await save('token','revoke',{id},d.dataset.scope);toast(r.message);await loadTokens(true);});
function templateEditor(t){simpleForm({title:t?'Edit jurisdiction template':'Add jurisdiction template',sub:'Add editable terms and optional signature fields, not legal advice.',entity:'template',action:t?'update':'create',id:t?.id,fields:formGrid(field('name','Template name',t?.name,{required:true})+field('jurisdiction','Jurisdiction',t?.jurisdiction,{required:true})+field('terms','Suggested terms',t?.terms,{type:'textarea',rows:5,wide:true})+field('witness','Include witness field',t?.witness,{type:'check'})+field('notary','Include notary field',t?.notary,{type:'check'}))});}
a.templateAdd=()=>templateEditor();a.templateEdit=id=>templateEditor(ui.data.templates.find(t=>String(t.id)===String(id)));
async function checkUpdates(manual){
 try{const r=await api('updates',manual?{manual:1}:{});if(!r.available){if(manual)toast(r.message,r.state==='release'?'good':'bad');return;}
 const k=`dismissed:${r.repo.toLowerCase()}`;if(!manual&&localGet(k)===r.latest.tag)return;
 const d=dialog('A newer version is available',`Installed ${r.installed} · Latest ${r.latest.version}`,`<div class="modal-body"><p class="strong">Would you like to download the latest version?</p><p class="muted tiny" style="margin-top:7px">The ${esc(r.latest.download_label.toLowerCase())} will open only if you choose Download. Back up before upgrading; Motorlog will not install it automatically.</p></div><div class="modal-foot">${link('Release notes',r.latest.notes,{style:'ghost',blank:true})}<button type="button" class="btn secondary" data-close>Later</button>${link('Download',r.latest.download,{style:'primary',iconName:'download',blank:true})}</div>`);d.addEventListener('close',()=>localSet(k,r.latest.tag));for(const l of d.querySelectorAll('.btn.primary'))l.addEventListener('click',()=>{localSet(k,r.latest.tag);d.close();});
 }catch(e){if(manual)toast(e.message,'bad');}
}
a.updates=()=>checkUpdates(true);

function gateHtml(inner){return `<div class="gate"><aside class="gate-art">${brand()}<div><h2>Know every mile.</h2><p>One connected workspace for trips, running costs, vehicles, and the people behind the wheel.</p></div><span class="tiny">MOTORLOG / VEHICLE WORKSPACE</span></aside><main class="gate-main"><div class="gate-card">${brand()}${inner}</div></main></div>`;}
const gateFoot=()=>`<div class="gate-foot"><a href="${esc(url('install-app'))}">${icon('download',14)} Install mobile app</a><span>·</span><a href="${esc(url('download'))}" download>${icon('download',14)} Download Python app</a><span>·</span><button class="link-button" type="button" data-action="theme">Toggle theme</button><span>·</span><span>v${esc(boot.version)}</span></div>`;
function login(){root.innerHTML=gateHtml(`<div class="eyebrow">${icon('shield',15)} Private workspace</div><h1>Welcome back</h1><p>Sign in to your ${esc(boot.site)} workspace.</p><form><div data-error class="form-error" role="alert"></div><div class="form-spaced">${field('username','Username','',{required:true,attrs:'autocomplete="username" autofocus'})}${field('password','Password','',{type:'password',required:true,attrs:'autocomplete="current-password"'})}</div><div class="gate-actions">${btn('Sign in','',{style:'primary',type:'submit',iconName:'arrow'})}</div></form>${gateFoot()}`);const form=$('form',root);form.onsubmit=async e=>{e.preventDefault();inlineError(root);const b=$('[type="submit"]',form);b.disabled=true;try{await api('login',{}, {data:values(form)});location.replace(location.pathname);}catch(err){inlineError(root,err.message);}finally{b.disabled=false;}};}
function blocked(){root.innerHTML=gateHtml(`<div class="eyebrow">${icon('shield',15)} Installation protection</div><h1>${boot.error.code==='setup_locked'?'Setup is locked':'Workspace unavailable'}</h1><p>${esc(boot.error.message||'This workspace is unavailable.')}</p><div class="buttons">${link('Open workspace',location.pathname,{style:'primary',iconName:'arrow'})}</div>${gateFoot()}`);}
function onboarding(){
 root.innerHTML=gateHtml(`<div class="eyebrow">${icon('spark',15)} First-run setup</div><h1>Set up Motorlog</h1><p>Connect storage, secure your workspace, and add your first vehicle.</p>
 <div class="gate-steps" aria-label="Setup progress">${['Database','Administrator','Vehicle'].map((step,i)=>`<div class="step" data-step-pill="${i}"><b>${i+1}</b>${step}</div>`).join('')}</div>
 <form novalidate><div data-error class="form-error" role="alert"></div>
 <section class="fieldset" data-step="0"><h2>Choose a database</h2><p>SQLite is the simplest local option. MySQL/MariaDB requires a dedicated empty database created in XAMPP.</p><div class="choices-grid"><label class="radio-card"><input type="radio" name="driver" value="sqlite" checked>${icon('database',18)}<span><strong>SQLite</strong><small>Local file · recommended</small></span></label><label class="radio-card"><input type="radio" name="driver" value="mysql">${icon('layers',18)}<span><strong>MySQL / MariaDB</strong><small>Use your XAMPP service</small></span></label></div><div data-mysql hidden>${formGrid(field('host','Database host','127.0.0.1',{required:true})+field('port','Port','3306',{type:'number',required:true})+field('database','Database name','',{required:true})+field('db_user','Database user','',{required:true})+field('db_password','Database password','',{type:'password',wide:true,attrs:'autocomplete="new-password"'}))}</div><div style="margin-top:10px"><button type="button" class="btn secondary" data-test>${icon('refresh',17)} Test connection</button><div data-tested aria-live="polite" style="margin-top:8px"></div></div></section>
 <section class="fieldset" data-step="1" hidden><h2>Workspace and administrator</h2><p>Create the first administrator. Use a strong password you don’t reuse elsewhere.</p>${formGrid(field('site_name','Site name','Motorlog',{required:true,wide:true})+field('currency','Currency','USD',{choices:Object.keys(boot.currencies),first:null})+field('unit','Distance units','mi',{choices:[['mi','Miles (mi)'],['km','Kilometers (km)']],first:null})+field('display_name','Administrator name','',{required:true,attrs:'autocomplete="name"'})+field('username','Sign-in username','',{required:true,attrs:'autocomplete="username"'})+field('password','Password','',{type:'password',required:true,wide:true,attrs:'minlength="12" maxlength="72" autocomplete="new-password"',help:'Use at least 12 characters.'}))}</section>
 <section class="fieldset" data-step="2" hidden><h2>Add the first vehicle</h2><p>Record the starting vehicle odometer and separate engine baseline.</p>${vehicleFields({},true)}</section>
 <div class="gate-actions"><button type="button" class="btn secondary" data-back>Back</button><button type="submit" class="btn primary" data-next>Continue ${icon('arrow',17)}</button></div></form>${gateFoot()}`);
 const form=$('form',root),next=$('[data-next]',form),back=$('[data-back]',form),test=$('[data-test]',form),testState=$('[data-tested]',form);
 let step=0,verified=false;
 function paint(){for(const el of form.querySelectorAll('[data-step]'))el.hidden=Number(el.dataset.step)!==step;for(const el of root.querySelectorAll('[data-step-pill]')){el.classList.toggle('active',Number(el.dataset.step)===step);if(Number(el.dataset.step)===step)el.setAttribute('aria-current','step');else el.removeAttribute('aria-current');}next.innerHTML=`${step===2?'Install workspace':'Continue'} ${icon('arrow',17)}`;back.hidden=step===0;}
 function validate(){const current=$(`[data-step="${step}"]`,form);for(const el of current.querySelectorAll('input,select'))if(!el.closest('[hidden]')&&!el.reportValidity())return false;return true;}
 function dbData(){const v=values(form);return Object.fromEntries(['driver','host','port','database','db_user','db_password'].map(k=>[k,v[k]]));}
 async function testConnection(){if(!validate())return false;test.disabled=true;next.disabled=true;inlineError(form);testState.innerHTML='<span class="muted tiny">Testing connection…</span>';try{const r=await api('install',{}, {data:{...dbData(),action:'test'}});verified=true;testState.innerHTML=banner(r.message,'success');return true;}catch(e){verified=false;testState.innerHTML='';inlineError(form,e.message);return false;}finally{test.disabled=false;next.disabled=false;}}
 form.querySelector('[data-step="0"]').addEventListener('input',()=>{verified=false;testState.innerHTML='';$('[data-mysql]',form).hidden=values(form).driver!=='mysql';});
 test.onclick=()=>testConnection();back.onclick=()=>{step--;inlineError(form);paint();};
 form.onsubmit=async e=>{e.preventDefault();inlineError(form);if(!validate())return;
  if(step===0){if(!verified&&!(await testConnection()))return;step++;paint();return;}if(step===1){step++;paint();return;}
  const v=values(form);if(!v.make||!v.model){inlineError(form,'Select or enter a make and model.');return;}
  next.disabled=true;back.disabled=true;
  try{const d={...dbData(),action:'install',site_name:v.site_name,currency:v.currency,unit:v.unit,display_name:v.display_name,username:v.username,password:v.password,
  vehicle:Object.fromEntries(['kind','model_year','make','model','vin','plate','color','notes','initial_odometer','at_odometer','at_engine','installed_date','serial_number','engine_notes'].map(k=>[k,v[k]]))};
  const r=await api('install',{}, {data:d});toast(r.message);location.replace(location.pathname);
  }catch(err){inlineError(form,err.message);$('[data-error]',form).scrollIntoView({block:'nearest'});}finally{next.disabled=false;back.disabled=false;}
 };
 setupCatalog(form);paint();
}

document.addEventListener('click',async e=>{const control=e.target.closest('[data-action]');if(!control||control.disabled)return;const fn=a[control.dataset.action];if(fn)try{await fn(control.dataset.id||'',e);}catch(err){toast(err.message||'Action failed.','bad');}});
document.addEventListener('keydown',e=>{if(boot.mode==='app'&&(e.ctrlKey||e.metaKey)&&e.key.toLowerCase()==='k'){e.preventDefault();if(!$('.modal[open]'))a.search();}if(e.key==='Escape'&&mobileOpen&&!$('.modal[open]')){mobileOpen=false;render();}});
if(boot.mode==='app'){
 ui.page=readHash();render();void ui.refresh();
 let currentDay=day();
 window.setInterval(()=>{
  updateWorkspaceClock();
  const next=day();
  if(next!==currentDay){currentDay=next;void ui.refresh();}
 },1000);
 window.setInterval(()=>{if(ui.page==='live'&&!document.hidden)void loadLive();},5000);
 window.addEventListener('hashchange',()=>{const next=readHash();if(next!==ui.page)showPage(next);});
 window.addEventListener('online',()=>{if(offline)void ui.refresh();});
}else{if(boot.mode==='login')login();else if(boot.mode==='setup')onboarding();else blocked();root.setAttribute('aria-busy','false');}
