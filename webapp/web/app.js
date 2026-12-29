'use strict';
const $=id=>document.getElementById(id),els=(tag,cls,text)=>{const e=document.createElement(tag);if(cls)e.className=cls;if(text!=null)e.textContent=text;return e;};
const fmt=n=>(Number(n)||0).toLocaleString('pt-BR');
const labels={'Infantil':'Desenhos'};
const displayCat=c=>labels[c]||c;
const state={category:'Início',page:0,q:'',generation:0,status:null,hero:null,detail:null,detailGeneration:0,playing:null,hls:null,localUrl:null,lastSave:0,skipped:false};
const navItems=['Início','Filmes','Séries','Infantil','Animes','Doramas'];
let toastTimer,searchTimer;
function toast(s){$('toast').textContent=s;$('toast').hidden=false;clearTimeout(toastTimer);toastTimer=setTimeout(()=>$('toast').hidden=true,4300);}
async function api(path,data){const opts=data===undefined?{}:{method:'POST',headers:{'Content-Type':'application/json','X-UC-Action':'1'},body:JSON.stringify(data)};const r=await fetch(path,opts);let j;try{j=await r.json()}catch{throw Error('Resposta indisponível.');}if(!r.ok)throw Error(j.error||'Não foi possível concluir.');return j;}
function openDialog(id){const d=$(id);if(!d.open)d.showModal();}
function closeDialog(id){const d=$(id);if(d.open)d.close();}
for(const b of document.querySelectorAll('[data-close]'))b.addEventListener('click',()=>closeDialog(b.dataset.close));
function poster(id){return '/api/poster?id='+encodeURIComponent(id)+'&v='+Date.now();}
function applyPoster(img,id,has){if(!has){img.hidden=true;img.removeAttribute('src');return;}img.hidden=false;img.src=poster(id);img.onerror=()=>img.hidden=true;}
function makeNav(){for(const c of navItems){const b=els('button','',displayCat(c));b.dataset.category=c;b.addEventListener('click',()=>selectCategory(c));$('nav').append(b);}}
function selectCategory(c){state.category=c;state.page=0;state.q='';$('search').value='';load();}
function updateNav(){for(const b of $('nav').querySelectorAll('button')){const active=b.dataset.category===state.category;b.classList.toggle('active',active);if(active)b.setAttribute('aria-current','page');else b.removeAttribute('aria-current');}}
function status(){const s=state.status;$('connection').textContent=s?.tmdb?'TMDB configurado · capas sob demanda':'TMDB desativado · configure a conexão';$('tmdbStatus').textContent=s?.tmdb?'Credencial protegida disponível neste dispositivo.':'Sem credencial. Ative o TMDB para capas e informações.';$('catalogStatus').textContent=s?fmt(s.total)+' títulos · '+fmt(s.sources)+' fontes registradas · '+(s.desktopCatalog?'catálogo Windows ativo':'catálogo privado incluído'):'—';}
function setHero(row){state.hero=row;$('hero').hidden=!row||state.category!=='Início'||!!state.q||state.page!==0;if($('hero').hidden)return;
 const meta=row.meta||{};$('heroCategory').textContent=displayCat(row.category)+' · Em destaque';$('heroTitle').textContent=meta.name||row.name;$('heroFacts').textContent=meta.facts||[row.group,row.seasons?row.seasons+' temporadas':''].filter(Boolean).join(' • ');$('heroDescription').textContent=meta.overview||'Explore os detalhes, selecione uma fonte disponível e comece a assistir.';$('heroTotal').textContent=fmt(state.status?.total);$('heroArt').replaceChildren();
 if(meta.poster){const img=els('img');img.alt='';img.src=poster(row.id);img.onerror=()=>img.remove();$('heroArt').append(img);}
}
function renderCard(row){const b=els('button','poster-card');b.type='button';b.dataset.id=row.id;b.setAttribute('aria-label','Ver detalhes de '+row.name);
 const a=els('div','art'),f=els('span','fallback',row.meta?.name||row.name),img=els('img');img.alt='';img.loading='lazy';applyPoster(img,row.id,row.meta?.poster);a.append(f,img);
 const t=els('span','tag',displayCat(row.category));a.append(t,els('span','playmark','▶'));
 if(row.recent&&row.recent.duration>0){const progress=els('progress','progress-line');progress.max=100;progress.value=Math.max(0,Math.min(100,row.recent.position/row.recent.duration*100));progress.setAttribute('aria-label','Progresso');a.append(progress);}
 const title=els('div','poster-name',row.meta?.name||row.name),sub=els('div','poster-sub',row.seasons?row.seasons+' temporada'+(row.seasons===1?'':'s'):row.group||displayCat(row.category));b.append(a,title,sub);b.addEventListener('click',()=>showDetails(row.id));return {b,img,title};
}
async function load(){
 const generation=++state.generation;updateNav();$('sectionTitle').textContent=displayCat(state.category);$('count').textContent='Carregando...';$('cards').replaceChildren();$('hero').hidden=true;$('pager').hidden=true;
 try{const params=new URLSearchParams({category:state.category,q:state.q,page:state.page});const r=await api('/api/catalog?'+params);if(generation!==state.generation)return;
  $('count').textContent=fmt(r.total)+' título'+(r.total===1?'':'s')+(state.q?' encontrados':'');$('pager').hidden=r.total===0;$('pageText').textContent='Página '+(state.page+1)+' de '+Math.max(1,Math.ceil(r.total/24));$('prev').disabled=state.page===0;$('next').disabled=(state.page+1)*24>=r.total;
  if(!r.items.length){$('cards').append(els('div','empty','Nenhum título encontrado nesta seleção.'));return;}
  setHero(r.items.find(x=>x.meta?.poster)||r.items[0]);const cards=[];
  for(const row of r.items){const c=renderCard(row);$('cards').append(c.b);cards.push([row,c]);}
  // Demand-driven requests: only visible page, sequential, stop on navigation/backoff.
  if(state.status?.tmdb){for(const [row,c] of cards){if(generation!==state.generation)break;if(row.meta?.poster&&row.meta?.synopsis)continue;if(['unmatched','ambiguous'].includes(row.meta?.status)&&Date.now()/1000-row.meta.time<86400)continue;
    try{const m=await api('/api/metadata',{title:row.id});if(generation!==state.generation)break;row.meta=m;if(m.poster)applyPoster(c.img,row.id,true);if(m.name)c.title.textContent=m.name;if(state.hero?.id===row.id)setHero(row);if(m.status==='paused'||m.status==='unavailable')break;}catch{break;}
  }}
 }catch(e){if(generation===state.generation){$('count').textContent='Biblioteca indisponível.';$('cards').append(els('div','empty',e.message));}}
}
function updateDetails(d,m){d.meta=m||{};$('detailName').textContent=d.meta.name||d.name;$('detailFacts').textContent=[d.meta.facts,d.seasons?fmt(d.seasons)+' temporada(s) • '+fmt(d.episodes)+' episódio(s)':''].filter(Boolean).join(' • ');$('detailOverview').textContent=d.meta.overview||'Sinopse ainda indisponível.';$('detailNotice').textContent=d.meta.notice||'';applyPoster($('detailPoster'),d.id,d.meta.poster);$('detailFallback').textContent=d.name;}
async function showDetails(id,playImmediately=false){
 const version=++state.detailGeneration;try{const d=await api('/api/title?id='+id);if(version!==state.detailGeneration)return;state.detail=d;$('detailCategory').textContent=displayCat(d.category)+' · '+d.group;updateDetails(d,d.meta);$('episodes').replaceChildren();
 for(const s of d.sources){const o=els('option','', (s.season?'T'+String(s.season).padStart(2,'0')+' E'+String(s.episode).padStart(2,'0')+' · ':'')+s.name);o.value=s.id;$('episodes').append(o);}
 $('sourceLabel').textContent=d.seasons?'Temporada e episódio':'Fonte disponível';$('episodes').disabled=!d.sources.length;$('play').disabled=!d.sources.length;$('resume').hidden=!d.recent||!d.sources.some(s=>s.id===d.recent.source);$('favorite').textContent=d.favorite?'♥ Favorito':'♡ Favoritar';$('refreshMeta').disabled=!state.status?.tmdb;openDialog('detailDialog');
 if(playImmediately&&d.sources.length)await play(d,d.sources[0]);
 if(state.status?.tmdb&&(!d.meta?.poster||!d.meta?.synopsis)){const m=await api('/api/metadata',{title:id});if(version===state.detailGeneration&&$('detailDialog').open)updateDetails(d,m);}
 }catch(e){toast(e.message);}
}
async function refresh(){const d=state.detail;if(!d)return;$('refreshMeta').disabled=true;$('detailNotice').textContent='Atualizando...';try{const m=await api('/api/metadata',{title:d.id,force:true});if(state.detail?.id===d.id)updateDetails(d,m);}catch(e){toast(e.message);}finally{$('refreshMeta').disabled=false;}}
function message(msg){$('playerMessage').textContent=msg;$('playerMessage').hidden=!msg;}
const video=$('video');
function destroyMedia(){if(state.hls){state.hls.destroy();state.hls=null;}video.pause();video.removeAttribute('src');video.load();if(state.localUrl){URL.revokeObjectURL(state.localUrl);state.localUrl=null;}state.skipped=false;}
function updatePlayerTools(){const p=state.playing;const next=p?.detail?.sources?.[p.index+1];$('nextEpisode').hidden=!(next&&p.detail.seasons>0);$('introConfig').hidden=!p?.detail?.seasons;$('skip').hidden=!p?.detail?.intro;}
function attach(url){message('Carregando vídeo...');const isHls=/\.m3u8(?:[?#]|$)/i.test(url);if(isHls&&!video.canPlayType('application/vnd.apple.mpegurl')){
 if(window.Hls?.isSupported()){state.hls=new window.Hls({enableWorker:true,backBufferLength:60});state.hls.loadSource(url);state.hls.attachMedia(video);state.hls.on(window.Hls.Events.MANIFEST_PARSED,()=>video.play().catch(()=>message('Clique no botão Play para iniciar.')));state.hls.on(window.Hls.Events.ERROR,(_,d)=>{if(d.fatal)message('A fonte HLS falhou. Verifique a disponibilidade e as permissões de reprodução.');});return;}
 message('Este navegador não oferece reprodução HLS nesta edição. Use uma fonte MP4 compatível ou o player Windows.');return;
 }
 video.src=url;video.play().catch(()=>message('Clique no botão Play se a reprodução automática estiver bloqueada.'));
}
async function play(d,s,resumeTime=0){if(!s)return;await saveProgress(true);try{const r=await api('/api/play',{title:d.id,source:s.id});destroyMedia();state.playing={detail:d,source:s,index:d.sources.findIndex(x=>x.id===s.id),resumeTime};state.lastSave=0;$('playingTitle').textContent=d.meta?.name||d.name;updatePlayerTools();openDialog('playerDialog');attach(r.url);}catch(e){toast(e.message);}}
async function saveProgress(force=false){const p=state.playing;if(!p?.detail||!p.source||!Number.isFinite(video.duration)||!Number.isFinite(video.currentTime)||video.duration<=0)return;
 const now=Date.now();if(!force&&now-state.lastSave<8000)return;state.lastSave=now;try{await api('/api/progress',{title:p.detail.id,source:p.source.id,position:Math.max(0,video.currentTime),duration:video.duration});p.detail.recent={source:p.source.id,position:video.currentTime,duration:video.duration};}catch{}
}
video.addEventListener('loadedmetadata',()=>{const t=state.playing?.resumeTime;if(t>0&&t<video.duration){video.currentTime=t;state.playing.resumeTime=0;}});
video.addEventListener('playing',()=>message(''));
video.addEventListener('waiting',()=>{if(video.src||state.hls)message('Carregando vídeo...');});
video.addEventListener('error',()=>{if($('playerDialog').open&&(video.src||state.hls))message('Não foi possível reproduzir. A fonte pode estar indisponível ou usar um formato não suportado pelo navegador.');});
video.addEventListener('timeupdate',()=>{const i=state.playing?.detail?.intro;if(i?.auto&&!state.skipped&&video.currentTime>=i.start&&video.currentTime<i.end){if(Number.isFinite(video.duration)&&i.end<video.duration){state.skipped=true;video.currentTime=i.end;}}saveProgress();});
video.addEventListener('ended',()=>saveProgress(true));
$('playerDialog').addEventListener('close',()=>{saveProgress(true);destroyMedia();state.playing=null;message('');});
$('detailDialog').addEventListener('close',()=>{++state.detailGeneration;});
$('heroPlay').addEventListener('click',()=>state.hero&&showDetails(state.hero.id,true));$('heroInfo').addEventListener('click',()=>state.hero&&showDetails(state.hero.id));
$('play').addEventListener('click',()=>{const d=state.detail;if(d)play(d,d.sources.find(s=>s.id===Number($('episodes').value)));});
$('resume').addEventListener('click',()=>{const d=state.detail;if(d?.recent)play(d,d.sources.find(s=>s.id===d.recent.source),d.recent.position);});
$('favorite').addEventListener('click',async()=>{const d=state.detail;if(!d)return;try{await api('/api/favorite',{title:d.id,active:!d.favorite});d.favorite=!d.favorite;$('favorite').textContent=d.favorite?'♥ Favorito':'♡ Favoritar';toast(d.favorite?'Adicionado aos favoritos.':'Removido dos favoritos.');}catch(e){toast(e.message);}});
$('refreshMeta').addEventListener('click',refresh);
$('nextEpisode').addEventListener('click',()=>{const p=state.playing;if(p?.detail)play(p.detail,p.detail.sources[p.index+1]);});
$('skip').addEventListener('click',()=>{const i=state.playing?.detail?.intro;if(i&&i.end<video.duration){state.skipped=true;video.currentTime=i.end;}});
$('speed').addEventListener('change',()=>video.playbackRate=Number($('speed').value));
$('fullscreen').addEventListener('click',()=>{if(video.requestFullscreen)video.requestFullscreen().catch(()=>toast('Tela cheia indisponível.'));});
$('introConfig').addEventListener('click',()=>{const i=state.playing?.detail?.intro;$('introStart').value=i?.start??0;$('introEnd').value=i?.end??90;$('autoSkip').checked=!!i?.auto;$('introMessage').textContent='';openDialog('introDialog');});
$('saveIntro').addEventListener('click',async()=>{const p=state.playing;if(!p?.detail)return;const intro={start:Number($('introStart').value),end:Number($('introEnd').value),auto:$('autoSkip').checked};try{await api('/api/intro',{title:p.detail.id,...intro});p.detail.intro=intro;updatePlayerTools();closeDialog('introDialog');toast('Abertura configurada.');}catch(e){$('introMessage').textContent=e.message;}});
$('localFile').addEventListener('click',()=>$('fileInput').click());$('fileInput').addEventListener('change',()=>{const f=$('fileInput').files?.[0];if(!f)return;destroyMedia();state.playing={local:true};state.localUrl=URL.createObjectURL(f);$('playingTitle').textContent=f.name;updatePlayerTools();openDialog('playerDialog');attach(state.localUrl);$('fileInput').value='';});
$('search').addEventListener('input',()=>{clearTimeout(searchTimer);searchTimer=setTimeout(()=>{state.q=$('search').value.trim();state.page=0;load();},220);});
$('prev').addEventListener('click',()=>{if(state.page>0){--state.page;load();$('catalog').scrollIntoView({block:'start'});}});$('next').addEventListener('click',()=>{++state.page;load();$('catalog').scrollIntoView({block:'start'});});
$('home').addEventListener('click',e=>{e.preventDefault();selectCategory('Início');});
$('favorites').addEventListener('click',()=>selectCategory('Favoritos'));$('recent').addEventListener('click',()=>selectCategory('Continuar assistindo'));
$('settings').addEventListener('click',()=>{status();$('settingsMsg').textContent='';openDialog('settingsDialog');});
async function validate(candidate){$('validate').disabled=$('saveToken').disabled=true;$('settingsMsg').textContent='Validando conexão...';try{const result=await api('/api/tmdb',candidate?{token:candidate}:{});state.status.tmdb=result.configured;status();$('settingsMsg').textContent=result.valid?'Conexão TMDB validada.':'Credencial inválida ou não configurada.';if(result.valid)load();}catch(e){$('settingsMsg').textContent=e.message;}finally{$('validate').disabled=$('saveToken').disabled=false;$('tmdbToken').value='';}}
$('validate').addEventListener('click',()=>validate());$('saveToken').addEventListener('click',()=>{const t=$('tmdbToken').value.trim();if(t)validate(t);else $('settingsMsg').textContent='Informe o token de leitura.';});
$('shutdown').addEventListener('click',async()=>{if(!confirm('Encerrar o UltraCine Web neste computador?'))return;try{await api('/api/shutdown',{});closeDialog('settingsDialog');$('count').textContent='Servidor encerrado. Abra o iniciador novamente.';toast('Servidor encerrado.');}catch(e){toast(e.message);}});
async function boot(){makeNav();try{const hash=new URLSearchParams(location.hash.slice(1));if(hash.has('key')){await api('/api/session',{key:hash.get('key')});history.replaceState(null,'',location.pathname);}
 state.status=await api('/api/status');status();if(state.status.hls){const script=els('script');script.src='/assets/hls.min.js';document.head.append(script);}await load();
 }catch(e){$('count').textContent='Abra o UltraCine pelo iniciador.';$('cards').append(els('div','empty',e.message));$('connection').textContent='Sessão local indisponível.';}}
boot();
