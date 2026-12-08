const {chromium}=require('playwright');
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const assets=path.resolve(__dirname,'../app/src/main/assets');
const out=path.resolve(__dirname,'../artifacts/qa');
fs.mkdirSync(out,{recursive:true});
const executable=process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE||['chromium-1254','chromium-1248'].map(v=>path.join(process.env.LOCALAPPDATA||'','ms-playwright',v,'chrome-win64/chrome.exe')).find(p=>fs.existsSync(p));
const seed={version:1,shipments:[{id:'test-live',carrier:'kolay',number:'TEST000001',name:'Test gönderisi',note:'',created:1795294800000,status:'saved',archived:false}],custom:[],favorites:['kolay']};
(async()=>{
 const browser=await chromium.launch({headless:true,...(executable?{executablePath:executable}:{})});
 const context=await browser.newContext({viewport:{width:390,height:844},colorScheme:'light'});
 await context.addInitScript(seed=>{
  if(!localStorage.getItem('store'))localStorage.setItem('store',JSON.stringify(seed));
  window.calls=[];window.testCache={};window.testClipboard='Aras Kargo gönderiniz yola çıktı. Takip no: 987654321098';
  window.testConnection={provider:'17track',configured:false,configured17Track:false,configuredShip24:false,notificationsEnabled:false,permissionGranted:false,backgroundScheduled:false,intervalHours:6,quietHours:false,importantOnly:false};
  window.Native={
   read:()=>localStorage.getItem('store'),save:value=>{localStorage.setItem('store',value);return true;},
   open:url=>calls.push(['open',url]),openTracking:url=>calls.push(['openTracking',url]),copy:text=>calls.push(['copy',text]),share:text=>calls.push(['share',text]),
   readClipboard:()=>window.testClipboard,
   exportBackup:json=>calls.push(['backup',json]),importBackup:()=>{},
   theme:dark=>calls.push(['theme',dark]),trackingSnapshot:()=>JSON.stringify(testCache),trackingConnection:()=>JSON.stringify(testConnection),
   setTrackingProvider:p=>{testConnection.provider=p;testConnection.configured=p==='ship24'?testConnection.configuredShip24:testConnection.configured17Track;calls.push(['provider',p]);return true;},
   setTrackingKey:key=>{if(testConnection.provider==='ship24')testConnection.configuredShip24=!!key;else testConnection.configured17Track=!!key;testConnection.configured=!!key;calls.push(['keySaved',testConnection.provider,!!key]);return true;},
   setNotifications:on=>{testConnection.notificationsEnabled=on;testConnection.backgroundScheduled=on&&testConnection.permissionGranted&&testConnection.configured;calls.push(['notifications',on]);},
   setNotificationOptions:(h,q,imp)=>{testConnection.intervalHours=h;testConnection.quietHours=q;testConnection.importantOnly=imp;calls.push(['notifOpts',h,q,imp]);},
   testNotification:()=>calls.push(['testNotification']),notificationSettings:()=>calls.push(['notificationSettings']),
   checkUpdate:()=>{calls.push(['checkUpdate']);setTimeout(()=>window.receiveUpdateCheck({ok:true,current:'1.2.0',latest:'1.3.0',hasUpdate:true,url:'https://github.com/Skymaster-00/KargoPilot-Android/releases/tag/v1.3.0'}),50);},
   refreshTracking:id=>{
    calls.push(['refresh',id]);
    setTimeout(()=>{
     testCache[id]={
      identity:'kolay|TEST000001||',source:'17TRACK',status:'OutForDelivery',syncedAt:Date.now(),
      events:[
       {time:'2026-11-21T10:00:00Z',description:'Dağıtıma çıktı · TEST VERİSİ',location:'İstanbul · TEST VERİSİ',lat:41.01,lon:28.97},
       {time:'2026-11-20T14:00:00Z',description:'Transfer merkezinde · TEST VERİSİ',location:'Ankara · TEST VERİSİ',lat:39.93,lon:32.85}
      ]
     };
     window.finishTracking(id,testCache,testConnection,false);
    },120);
    return true;
   }
  };
 },seed);
 const page=await context.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));let tiles=0;
 await page.route('**/*',async route=>{const u=new URL(route.request().url());if(u.hostname==='tile.openstreetmap.org'){tiles++;return route.fulfill({contentType:'image/png',body:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Wl6uHAAAAAASUVORK5CYII=','base64')});}assert.equal(u.hostname,'kargopilot.local');let file=path.join(assets,u.pathname.slice(1)||'index.html');if(!file.startsWith(assets+path.sep))return route.abort();let ext=path.extname(file);await route.fulfill({path:file,contentType:({'.js':'application/javascript','.css':'text/css','.png':'image/png','.ttf':'font/ttf','.json':'application/json'})[ext]||'text/html'});});
 await page.goto('https://kargopilot.local/index.html');

 // Public tracking links (without API key)
 await page.getByRole('button',{name:/Test gönderisi/}).click();
 await page.getByRole('button',{name:'Resmî sitede sorgula'}).click();
 await page.waitForFunction(()=>calls.some(([action,url])=>action==='openTracking'&&url==='https://kolaygelsin.com/tracking'));
 assert(await page.evaluate(()=>calls.some(([action,value])=>action==='copy'&&value==='TEST000001')));
 await page.getByRole('button',{name:'17TRACK’te numarayla sorgula'}).click();
 assert.deepEqual(await page.evaluate(()=>calls.at(-1)),['openTracking','https://t.17track.net/tr?nums=TEST000001']);
 assert.equal(await page.locator('#api-key').count(),0);
 await page.getByRole('button',{name:'Kapat',exact:true}).click();

 // Smart carrier auto-detection + clipboard paste + direction toggle
 await page.getByRole('button',{name:'Yeni gönderi ekle'}).click();
 await page.locator('#field-number').fill('1Z999AA10123456784');
 await page.getByRole('button',{name:/Önerilen firma: UPS/}).click();
 assert.match(await page.locator('[data-action="picker"]').innerText(),/UPS/);
 await page.getByRole('button',{name:'Panodan yapıştır',exact:true}).click();
 assert.equal(await page.locator('#field-number').inputValue(),'987654321098');
 assert.match(await page.locator('[data-action="picker"]').innerText(),/Aras Kargo/);
 await page.getByRole('button',{name:'Giden kargo',exact:true}).click();
 // No-op receiveTracking while form is open must NOT clobber the form!
 await page.evaluate(()=>window.receiveTracking(testCache,testConnection));
 assert.equal(await page.locator('#field-number').inputValue(),'987654321098');
 await page.getByRole('button',{name:'Kapat',exact:true}).click();

 // Shared SMS text (ACTION_SEND) pre-fills add shipment sheet
 await page.evaluate(()=>window.receiveSharedText('PTT kargonuz yola çıktı RR123456789TR'));
 assert.equal(await page.locator('#field-number').inputValue(),'RR123456789TR');
 assert.match(await page.locator('[data-action="picker"]').innerText(),/PTT Kargo/);
 await page.getByRole('button',{name:'Kapat',exact:true}).click();

 // Custom carrier add, edit, and delete
 await page.getByRole('button',{name:'Firmalar',exact:true}).click();
 await page.getByRole('button',{name:'Firma / takip bağlantısı ekle'}).click();
 await page.locator('#custom-name').fill('Deneme Kargo');
 await page.locator('#custom-url').fill('https://example.com/t/{num}');
 await page.getByRole('button',{name:'Firmayı ekle',exact:true}).click();
 await page.getByRole('button',{name:'Kapat',exact:true}).click();
 await page.getByRole('button',{name:'Deneme Kargo düzenle',exact:true}).click();
 await page.locator('#custom-name').fill('Deneme Kargo Pro');
 await page.getByRole('button',{name:'Değişiklikleri kaydet',exact:true}).click();
 await page.getByRole('button',{name:'Deneme Kargo Pro sil',exact:true}).click();
 await page.getByRole('button',{name:'Firmayı sil',exact:true}).click();
 assert.equal(await page.getByText('Deneme Kargo Pro').count(),0);

 // Theme persistence, notification options, auto-archive, update check
 await page.getByRole('button',{name:'Ayarlar',exact:true}).click();
 await page.getByRole('button',{name:'Koyu',exact:true}).click();
 assert.equal(await page.locator('html').getAttribute('data-theme'),'dark');
 await page.reload();assert.equal(await page.locator('html').getAttribute('data-theme'),'dark');
 await page.screenshot({path:path.join(out,'09-dark-home.png')});
 await page.getByRole('button',{name:'Ayarlar',exact:true}).click();
 await page.getByRole('button',{name:'2 saat',exact:true}).click();
 await page.getByRole('button',{name:'Sessiz saatler (23:00–08:00)',exact:true}).click();
 await page.getByRole('button',{name:'Yalnızca önemli durumlar',exact:true}).click();
 assert.deepEqual(await page.evaluate(()=>calls.filter(c=>c[0]==='notifOpts').at(-1)),['notifOpts',2,true,true]);
 await page.getByRole('button',{name:'14 gün',exact:true}).click();
 await page.getByRole('button',{name:'Güncellemeleri kontrol et',exact:true}).click();
 await page.getByText('Yeni sürüm hazır: v1.3.0').waitFor();
 await page.getByRole('button',{name:'Sürümü GitHub’da aç'}).click();
 assert.deepEqual(await page.evaluate(()=>calls.at(-1)),['open','https://github.com/Skymaster-00/KargoPilot-Android/releases/tag/v1.3.0']);
 await page.screenshot({path:path.join(out,'05-dark-settings.png')});
 await page.getByRole('button',{name:'Dışa aktar',exact:true}).click();
 let backup=await page.evaluate(()=>calls.find(c=>c[0]==='backup')[1]);
 assert.equal(JSON.parse(backup).preferences.theme,'dark');
 assert.equal(JSON.parse(backup).preferences.autoArchiveDays,14);

 // API setup (17TRACK + Ship24 provider toggle) & notification permissions
 await page.getByRole('button',{name:'Ship24 (Gmail)',exact:true}).click();
 assert.deepEqual(await page.evaluate(()=>calls.filter(c=>c[0]==='provider').at(-1)),['provider','ship24']);
 await page.getByRole('button',{name:'API anahtarını bağla',exact:true}).click();
 await page.getByText('Kişisel Ship24 API Key',{exact:true}).waitFor();
 await page.getByRole('button',{name:'Ship24 panelini aç'}).click();
 assert.deepEqual(await page.evaluate(()=>calls.at(-1)),['open','https://dashboard.ship24.com/']);
 await page.locator('#api-key').fill('apik_test_ship24_key_123');
 await page.getByRole('button',{name:'Bağlantıyı kaydet'}).click();
 await page.getByText('Ship24 anahtarı bağlı',{exact:true}).waitFor();
 assert(!await page.evaluate(()=>localStorage.getItem('store').includes('apik_test_ship24_key_123')));
 await page.getByRole('button',{name:'17TRACK',exact:true}).click();
 await page.getByRole('button',{name:'API anahtarını bağla',exact:true}).click();
 await page.locator('#api-key').fill('test-personal-api-key');await page.getByRole('button',{name:'Bağlantıyı kaydet'}).click();
 assert(!await page.evaluate(()=>localStorage.getItem('store').includes('test-personal-api-key')));
 await page.getByRole('button',{name:'Bildirimleri aç',exact:true}).click();
 await page.getByText('Bildirim tercihi açık, sistem izni kapalı.',{exact:false}).waitFor();
 await page.getByRole('button',{name:'Android bildirim iznini aç'}).click();
 assert(await page.evaluate(()=>calls.some(c=>c[0]==='notificationSettings')));
 await page.evaluate(()=>{testConnection.permissionGranted=true;testConnection.backgroundScheduled=true;window.receiveTracking(testCache,testConnection);});
 await page.getByRole('button',{name:'Test bildirimi',exact:true}).click();assert(await page.evaluate(()=>calls.some(c=>c[0]==='testNotification')));

 // Empty map state
 await page.getByRole('button',{name:'Harita',exact:true}).click();
 await page.getByText('Henüz harita noktası yok',{exact:true}).waitFor();assert.equal(await page.locator('.leaflet-marker-icon').count(),0);

 // Batch refresh ("Hepsini yenile") + live detail stepper + route polyline
 await page.getByRole('button',{name:'Gönderiler',exact:true}).click();
 await page.getByRole('button',{name:'Hepsini yenile',exact:true}).click();
 await page.waitForFunction(()=>!!window.liveCache['test-live']);
 await page.getByRole('button',{name:/Test gönderisi/}).click();
 await page.getByText('Dağıtıma çıktı · 17TRACK',{exact:true}).waitFor();
 assert.equal(await page.locator('.progress-stepper .step').count(),4);
 assert.equal(await page.locator('.movement-list .timeline-event').count(),2);
 await page.waitForFunction(()=>!document.querySelector('#toast').classList.contains('show'));
 await page.screenshot({path:path.join(out,'06-live-fixture.png')});

 // Cooldown toast feedback check
 await page.evaluate(()=>window.finishTracking('test-live',testCache,testConnection,true));
 assert.match(await page.locator('#toast').innerText(),/Az önce sorgulandı/);

 // Multi-stop map with route polyline
 await page.getByRole('button',{name:'Harita',exact:true}).last().click();
 await page.locator('#shipment-map .leaflet-marker-icon').first().waitFor();
 assert.equal(await page.locator('.map-pin').count(),2);
 assert(await page.locator('#shipment-map svg path.leaflet-interactive').count()>=1,'Route polyline must be drawn');
 await page.screenshot({path:path.join(out,'07-map-fixture.png')});assert(tiles>0);
 await page.getByRole('button',{name:'Kapat',exact:true}).click();

 // A network failure preserves the last known event and exposes its timestamp/error.
 await page.evaluate(()=>{testCache['test-live'].error='Ağ bağlantısı yok · TEST';window.receiveTracking(testCache,testConnection);});
 await page.getByRole('button',{name:/Test gönderisi/}).click();
 assert.match(await page.locator('.tracking-error').innerText(),/Ağ bağlantısı yok/);
 assert.match(await page.locator('.movement-list').innerText(),/TEST VERİSİ/);

 // Unknown coordinates do not cause a pin to be fabricated; location-search is explicit.
 await page.evaluate(()=>{testCache['test-live'].events.forEach(ev=>{delete ev.lat;delete ev.lon;});window.receiveTracking(testCache,testConnection);});
 await page.getByRole('button',{name:'Harita',exact:true}).last().click();
 await page.getByText('Yer adı var, koordinat paylaşılmadı',{exact:true}).waitFor();assert.equal(await page.locator('.map-pin').count(),0);
 await page.getByRole('button',{name:'Yer adını haritada ara'}).click();assert.match(await page.evaluate(()=>calls.at(-1)[1]),/^https:\/\/www.openstreetmap.org\/search/);
 await page.getByRole('button',{name:'Kapat',exact:true}).click();

 // Responsive layout & touch target checks across themes and widths
 for(const theme of ['Açık','Koyu'])for(const width of [320,390,412,768]){
  await page.setViewportSize({width,height:844});await page.getByRole('button',{name:'Ayarlar',exact:true}).click();await page.getByRole('button',{name:theme,exact:true}).click();
  for(const name of ['Gönderiler','Harita','Firmalar','Ayarlar']){await page.getByRole('button',{name,exact:true}).click();assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),`Overflow ${theme} ${width} ${name}`);}
 }
 const logos=await page.evaluate(()=>window.BRAND_ASSETS);for(const data of Object.values(logos))assert(fs.existsSync(path.join(assets,data.file)));
 await page.setViewportSize({width:320,height:844});
 await page.getByRole('button',{name:'Firmalar',exact:true}).click();
 await page.locator('[data-brand="yurtici"].logo-loaded img').waitFor();
 await page.locator('[data-brand="trendyol"].logo-loaded img').waitFor();
 const allContained=await page.locator('.logo-loaded img').evaluateAll(images=>images.every(image=>{
  const tile=image.parentElement.getBoundingClientRect(), picture=image.getBoundingClientRect();
  return image.naturalWidth>0&&picture.width<=48&&picture.height<=30&&picture.right<=tile.right&&picture.bottom<=tile.bottom;
 }));
 assert(allContained,'Carrier images must stay inside the tile');
 await page.screenshot({path:path.join(out,'08-dark-carriers.png')});
 await page.route('**/logos/kolay.png',route=>route.abort());
 await page.reload();
 await page.getByRole('button',{name:'Firmalar',exact:true}).click();
 const missingLogo=page.locator('[data-brand="kolay"]');
 await missingLogo.locator('.carrier-initials').waitFor();
 assert.equal(await missingLogo.locator('img').isVisible(),false);
 assert.deepEqual(errors,[],'Runtime JS errors: '+errors.join('; '));
 await browser.close();
 console.log('PASS: dark/light persistence, smart carrier detection, clipboard & shared SMS parsing, custom carrier edit/delete, notification options, auto-archive, update check, batch refresh, progress stepper, cooldown toast, route polyline, map coordinates/absence, retained data after errors, 8 theme/viewport combinations and local PNG logos.');
})().catch(e=>{console.error(e);process.exit(1);});
