// Offline browser smoke test. Run with playwright-core on NODE_PATH and Chrome installed.
const { chromium } = require('playwright-core');
const fs = require('node:fs');
const assert = require('node:assert/strict');
const path = require('node:path');
const root = path.join(__dirname, '../app/src/main/assets/openlife');
const html = fs.readFileSync(path.join(root,'index.html'),'utf8')
  .replaceAll('__NONCE__','offline123').replace('__SEASON__','html:root{--blue:#ad3e64}');
const post = {id:1,title:'离线排版',kind:'个人自述',name:'测试',lead:'',ps:'',
  body:['## 章节','**重点** $x^2$','|甲|乙|\n|---|---|\n|1|2|','- [x] 任务','~~~js\nconst a = 1;\n~~~','<script>alert(1)</script>'].join('\n\n')};
(async()=>{
 const browser=await chromium.launch({channel:'chrome'});
 try {
  const page=await browser.newPage({viewport:{width:390,height:844}});
  const errors=[];
  page.on('pageerror',e=>errors.push(String(e)));
  page.on('console',msg=>{if(msg.type()==='error') console.error(msg.text().slice(0,200))});
  await page.route('**/*',route=>{
    const req=route.request(),url=new URL(req.url()),p=url.pathname;
    if(url.origin==='http://127.0.0.1:17771'){
      if(p==='/'||p==='/article/6')return route.fulfill({contentType:'text/html',body:html,headers:{
       'Content-Security-Policy':"default-src 'self'; script-src 'nonce-offline123'; img-src 'self' data:; font-src 'self' data:; style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'none'; frame-src 'none'"}});
      if(/^\/_reader\/[a-z]+\.(js|css)$/.test(p))return route.fulfill({path:path.join(root,path.basename(p))});
      if(p==='/api/article'){assert.equal(req.postDataJSON().id,1);return route.fulfill({json:{post,active:[],counts:{}}})}
      if(p==='/api/index')return route.fulfill({json:{posts:[],ids:[]}});
      if(p==='/api/event')return route.fulfill({json:{}});
    }
    errors.push(p);return route.abort();
  });
  page.setDefaultTimeout(3500);
  await page.goto('http://127.0.0.1:17771/article/6');
  await page.waitForSelector('.prose .katex');
  for(const s of ['strong','table','input[type=checkbox]','pre code span'])assert.ok(await page.locator('.prose '+s).count(),s);
  assert.equal(await page.locator('.prose script').count(),0);
  assert.equal(await page.evaluate(()=>getComputedStyle(document.documentElement).getPropertyValue('--blue').trim()),'#ad3e64');
  await page.click('#back');
  await page.waitForSelector('#catalog');
  await page.goBack();
  await page.waitForSelector('.prose .katex');
  assert.deepEqual(errors,[]);
  console.log('OpenLife offline reader passed');
 }finally{await browser.close()}
})()
