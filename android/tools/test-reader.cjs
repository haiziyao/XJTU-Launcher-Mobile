// Offline browser smoke test. Run with playwright-core on NODE_PATH and Chrome installed.
const { chromium } = require('playwright-core');
const fs = require('node:fs');
const assert = require('node:assert/strict');
const path = require('node:path');
const root = path.join(__dirname, '../app/src/main/assets/openlife');
const html = fs.readFileSync(path.join(root,'index.html'),'utf8')
  .replace('__READER__','0123456789abcdef0123456789abcdef').replaceAll('__NONCE__','offline123').replace('__SEASON__','html:root{--blue:#ad3e64}');
const editor = fs.readFileSync(path.join(root,'writer.html'),'utf8').replaceAll('__NONCE__','offline123');
const post = {id:1,title:'离线排版',kind:'个人自述',name:'测试',lead:'',ps:'',
  body:['## 章节','**重点** $x^2$','|甲|乙|\n|---|---|\n|1|2|','- [x] 任务','~~~js\nconst a = 1;\n~~~','<script>alert(1)</script>'].join('\n\n')};
(async()=>{
 const browser=await chromium.launch({channel:'chrome'});
 try {
  const page=await browser.newPage({viewport:{width:390,height:844}});
  const errors=[];
  const searches=[], submissions=[];
  let receipt, article=post;
  // Do not touch the system clipboard, even on successful copies.
  await page.addInitScript(()=>{
    window.copies=[];
    Object.defineProperty(navigator,'clipboard',{value:{
      async writeText(text){
        if(window.denyClipboard)throw Error('denied');
        window.copies.push(text);
      }
    }});
  });
  page.on('pageerror',e=>errors.push(String(e)));
  page.on('console',msg=>{if(msg.type()==='error') console.error(msg.text().slice(0,200))});
  await page.route('**/*',route=>{
    const req=route.request(),url=new URL(req.url()),p=url.pathname;
    if(url.origin==='http://127.0.0.1:17771'){
      if(p==='/'||p==='/article/6'||p==='/write')return route.fulfill({contentType:'text/html',body:p==='/write'?editor:html,headers:{
       'Content-Security-Policy':"default-src 'self'; script-src 'nonce-offline123'; img-src 'self' data:; font-src 'self' data:; style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'none'; frame-src 'none'"}});
      if(/^\/_reader\/[a-z]+\.(js|css)$/.test(p))return route.fulfill({path:path.join(root,path.basename(p))});
      if(p==='/api/article'){assert.equal(req.postDataJSON().id,1);return route.fulfill({json:{post:article,active:[],counts:{}}})}
      if(p==='/api/index'){
        const {q} = req.postDataJSON();
        if(q===undefined)return route.fulfill({json:{posts:[post],ids:[]}});
        searches.push(q);
        if(searches.length===1)return route.fulfill({contentType:'application/json',body:'{'});
        if(searches.length===2)return route.fulfill({json:{}});
        return route.fulfill({json:{ids:q==='排版'?[post.id]:[]}});
      }
      if(p==='/api/posts'){
        submissions.push(req.postDataJSON());
        return route.fulfill({status:201,json:receipt});
      }
      if(p==='/_community/back')return route.fulfill({contentType:'text/html',body:'<main>社区</main>'});
      if(p==='/api/event')return route.fulfill({json:{}});
    }
    errors.push(p);return route.abort();
  });
  page.setDefaultTimeout(3500);
  const origin='http://127.0.0.1:17771';
  const back=page.getByRole('button',{name:'返回目录'});
  await page.goto(origin+'/');
  await page.locator('[data-action="read:1"]').first().click();
  await page.waitForURL(origin+'/article/6');
  await page.waitForSelector('.prose .katex');
  for(const s of ['strong','table','input[type=checkbox]','pre code span'])assert.ok(await page.locator('.prose '+s).count(),s);
  assert.equal(await page.locator('.prose script').count(),0);
  assert.equal(await page.evaluate(()=>getComputedStyle(document.documentElement).getPropertyValue('--blue').trim()),'#ad3e64');
  await back.click();
  await page.waitForURL(origin+'/');
  await page.waitForSelector('#catalog');
  await page.goForward();
  await page.waitForSelector('.prose .katex');
  await page.goBack();
  await page.waitForSelector('#catalog');
  await page.getByRole('button',{name:'搜索文章'}).click();
  await page.fill('#query','排版');
  const retry = page.getByRole('button',{name:/搜索失败.*重试/});
  await retry.waitFor();
  await page.locator('[data-action="tab:2"]').click();
  assert.equal(await page.inputValue('#query'),'排版');
  assert.equal(await retry.isVisible(),true);
  assert.deepEqual(searches,['排版']);
  await retry.click();
  await retry.waitFor();
  await retry.click();
  await page.waitForSelector('.items [data-action="read:1"]');
  assert.deepEqual(searches,['排版','排版','排版']);
  await page.fill('#query','空结果');
  await page.getByText('没有匹配的文章').waitFor();
  await page.getByRole('button',{name:'退出搜索'}).click();
  await page.waitForSelector('.items [data-action="read:1"]');
  // A direct article entry returns to the native community, without a web catalog in history.
  await page.goto(origin+'/article/6?sample=private#section');
  await page.waitForSelector('.prose .katex');
  const copyLink=page.getByRole('button',{name:'复制链接'});
  await copyLink.click();
  assert.deepEqual(await page.evaluate(()=>window.copies),['https://openlife.hub.xjtu.cn/article/6']);
  assert.match(await page.textContent('#toast'),/已复制.*Charon/);
  await page.evaluate(()=>{window.denyClipboard=true});
  await copyLink.click();
  assert.match(await page.textContent('#toast'),/无法访问剪贴板/);
  assert.equal(await page.evaluate(()=>window.copies.length),1);
  await back.click();
  await page.waitForURL(origin+'/_community/back');
  // Never construct a link when the article response and requested ID disagree.
  article={...post,id:2};
  await page.goto(origin+'/article/6');
  await page.getByRole('button',{name:'复制标题'}).click();
  assert.deepEqual(await page.evaluate(()=>window.copies),[post.title]);
  assert.equal(await page.textContent('#toast'),'已复制文章标题');
  article=post;

  // Android uses the bundled editor's response directly. Model the local draft bridge only.
  const raw='# 离线发文\n\n保留草稿。';
  let draft={raw,extras:{},kind:1}, clears=0;
  page.on('dialog', async dialog=>{
    switch(dialog.message()){
      case 'ol.read': return dialog.accept(JSON.stringify(draft));
      case 'ol.save': draft=JSON.parse(dialog.defaultValue()); return dialog.accept('ok');
      case 'ol.clear': draft=null; clears++; return dialog.accept('ok');
      default: errors.push('Unexpected editor prompt'); return dialog.dismiss();
    }
  });
  await page.goto(origin+'/write');
  await page.waitForSelector('#source .cm-content');
  await page.click('#read');
  const submit=async result=>{
    receipt=result;
    await page.click('#publish');
    await page.click('#fields [type="submit"]');
  };
  const invalid=[{}, {id:0}, {id:-1}, {id:'4'}, {id:1.5}, {id:Number.MAX_SAFE_INTEGER}];
  for(const result of invalid){
    await submit(result);
    await page.waitForSelector('#details',{state:'hidden'});
    assert.match(await page.textContent('#toast'),/未确认发布结果/);
    assert.equal(page.url(),origin+'/write#read');
    assert.equal(clears,0);
    assert.equal(draft.raw,raw);
  }
  await submit({id:post.id});
  await page.waitForURL(origin+'/article/6');
  assert.equal(clears,1);
  assert.equal(draft,null);
  assert.equal(submissions.length,invalid.length+1);
  assert.deepEqual(errors,[]);
  console.log('OpenLife offline reader passed');
 }finally{await browser.close()}
})()
