'use strict';
const {chromium}=require('playwright');
const {spawn}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const root=__dirname,report=process.env.UC_REPORT||path.join(root,'ui-proof');
const child=spawn(process.env.UC_PYTHON||'python',[path.join(root,'serve_ui.py')],{windowsHide:true,stdio:['ignore','pipe','pipe']});
const checks=[];const pass=s=>{checks.push(s);console.log('PASS '+s);};
async function ready(){return new Promise((resolve,reject)=>{let b='';const timer=setTimeout(()=>reject(Error('Servidor de teste não iniciou')),25000);
child.stdout.on('data',d=>{b+=d.toString();if(b.includes('\n')){clearTimeout(timer);try{resolve(JSON.parse(b.split('\n')[0]).url)}catch(e){reject(e)}}});child.on('error',reject);child.on('exit',c=>reject(Error('Servidor finalizado: '+c)));child.stderr.on('data',d=>process.stderr.write(d));});}
(async()=>{let browser;
try{
 fs.mkdirSync(report,{recursive:true});
 const url=await ready();
 const candidates=[{channel:'msedge'},{channel:'chrome'},{}];
 for(const opt of candidates){try{browser=await chromium.launch({...opt,headless:true});break;}catch(e){console.log('Canal de navegador indisponível: '+(opt.channel||'chromium'));}}
 assert(browser,'Navegador Chromium/Edge indisponível');const page=await browser.newPage({viewport:{width:1440,height:900}});const errors=[];page.on('pageerror',e=>errors.push(e.message));let hlsRequest=false;page.on('request',r=>{if(r.url().endsWith('/sample.m3u8'))hlsRequest=true;});
 const wait=fn=>page.waitForFunction(fn,{},{timeout:15000});const click=id=>page.locator('#'+id).click();
 await page.goto(url);await wait(()=>document.querySelectorAll('.poster-card').length===3);assert(!await page.locator('#playerDialog').evaluate(d=>d.open));pass('Sessão privada e catálogo, player fechado na inicial');
 await page.locator('#search').fill('Aurora');await wait(()=>document.querySelectorAll('.poster-card').length===1&&document.querySelector('#count').textContent.includes('1 título'));pass('Busca funcional');
 await page.locator('.poster-card').first().click();await page.locator('#detailDialog').waitFor({state:'visible'});assert((await page.locator('#detailName').textContent()).includes('Aurora'));await click('favorite');await wait(()=>document.querySelector('#favorite').textContent.includes('♥'));await page.locator('[data-close=detailDialog]').click();await click('favorites');await wait(()=>document.querySelector('#sectionTitle').textContent==='Favoritos'&&document.querySelectorAll('.poster-card').length===1);pass('Detalhes e favoritos');
 await click('settings');await page.locator('#autoNext').check();await wait(()=>document.querySelector('#autoNext').checked);await page.waitForTimeout(600);await page.locator('[data-close=settingsDialog]').click();
 await click('home');await wait(()=>document.querySelectorAll('.poster-card').length===3);await page.locator('#search').fill('Horizonte');await wait(()=>document.querySelectorAll('.poster-card').length===1&&document.querySelector('#count').textContent.includes('1 título'));await page.locator('.poster-card').first().click();await page.locator('#detailDialog').waitFor({state:'visible'});await click('play');await page.locator('#playerDialog').waitFor({state:'visible'});await wait(()=>document.querySelector('#video').currentTime>.4);pass('Reprodução MP4 de fonte sintética');
 assert.equal(await page.locator('#alternate option').count(),2);await page.locator('#alternate').selectOption('3');await wait(()=>document.querySelector('#alternate').value==='3'&&document.querySelector('#video').currentTime>.6);assert(hlsRequest,'HLS não solicitado');pass('Troca de fonte e reprodução HLS');
 await click('nextEpisode');await wait(()=>document.querySelector('#playingTitle').textContent.includes('T1 E2')&&document.querySelector('#video').currentTime>.3);assert(await page.locator('#nextEpisode').isHidden());pass('Próximo episódio distinto, ignorando fonte duplicada');
 await page.locator('#video').evaluate(v=>{v.pause();});await page.locator('[data-close=playerDialog]').click();await page.locator('[data-close=detailDialog]').click();await click('home');await page.locator('#search').fill('Horizonte');await wait(()=>document.querySelectorAll('.poster-card').length===1);await page.locator('.poster-card').first().click();await page.locator('#detailDialog').waitFor({state:'visible'});await click('play');await wait(()=>document.querySelector('#video').currentTime>.5);await page.locator('#video').evaluate(v=>v.currentTime=v.duration-.15);await wait(()=>document.querySelector('#playingTitle').textContent.includes('T1 E2')&&document.querySelector('#video').currentTime>.3);pass('Avanço automático após fim do episódio');
 await page.locator('[data-close=playerDialog]').click();await page.locator('[data-close=detailDialog]').click();
 await page.locator('#fileInput').setInputFiles(path.join(root,'fixtures','sample.mp4'));await page.locator('#playerDialog').waitFor({state:'visible'});await wait(()=>document.querySelector('#video').currentTime>.3);pass('Vídeo local efetivamente reproduzido');
 await page.locator('#speed').selectOption('1.5');assert.equal(await page.locator('#video').evaluate(v=>v.playbackRate),1.5);
 await page.locator('#subtitleInput').setInputFiles(path.join(root,'fixtures','sample.vtt'));await wait(()=>document.querySelector('#video').textTracks.length===1&&document.querySelector('#video').textTracks[0].mode==='showing');pass('Velocidade e legenda WebVTT local');
 await page.waitForTimeout(600);await page.locator('[data-close=playerDialog]').click();await wait(()=>!document.querySelector('#playerDialog').open);await page.reload();await wait(()=>document.querySelectorAll('.poster-card').length===3);assert.equal(await page.locator('#speed').inputValue(),'1.5');await click('settings');assert(await page.locator('#autoNext').isChecked());await page.locator('[data-close=settingsDialog]').click();pass('Preferências persistem após recarregar');
 await page.screenshot({path:path.join(report,'desktop.png'),fullPage:true});for(const width of [390,320]){await page.setViewportSize({width,height:844});assert(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth),'Overflow móvel '+width);if(width===390)await page.screenshot({path:path.join(report,'mobile.png'),fullPage:true});}pass('Layout responsivo 1440, 390 e 320 px');
 assert.deepEqual(errors,[]);pass('Sem erros JavaScript não tratados');
 fs.writeFileSync(path.join(report,'browser-tests.json'),JSON.stringify({success:true,passed:checks.length,checks,browser:browser.version()},null,2));
 console.log('BROWSER PASS '+checks.length);
}catch(err){console.error(err);fs.writeFileSync(path.join(report,'browser-tests.json'),JSON.stringify({success:false,passed:checks.length,checks,error:String(err)},null,2));process.exitCode=1;}
finally{if(browser)await browser.close();child.kill();}
})().catch(e=>{console.error(e);child.kill();process.exitCode=1;});
