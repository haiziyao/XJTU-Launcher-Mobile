// Compile OpenLife with mobile storage, export and sharing.
const path = require('node:path'), fs = require('node:fs');
const dir = path.resolve(process.argv[2], 'markdown');
const esbuild = require(path.join(dir, 'node_modules/esbuild'));
const reader = process.argv[3] === '--update-reader';
let source = fs.readFileSync(path.join(dir,reader?'reader.js':'writer.js'),'utf8');
function replace(from, to) {
  if (!source.includes(from)) throw Error('OpenLife changed: ' + from);
  source = source.replace(from, to);
}
function compile() {
  return esbuild.buildSync({stdin:{contents:source,resolveDir:dir},bundle:true,write:false,
    minify:true,legalComments:'inline',metafile:true});
}
// node package-writer.cjs <Olympus/openlife> --update-reader
// Only refresh the reader module. The surrounding mobile catalog is maintained here.
if (reader) {
  replace('const reportCopy = trackReading(id, reader, signal);', `const reportCopy = trackReading(id, reader, signal);
  const copy = mobileArticleCopy(id, initial.post);`);
  replace('["copy", "复制链接"]', '["copy", copy.label]');
  replace('await navigator.clipboard.writeText(location.href);', `if (signal.aborted) return;
            if (!copy.value) return notify("没有可复制的文章标题");
            await navigator.clipboard.writeText(copy.value);`);
  replace('notify("已复制文章链接");', 'notify(copy.notice);');
  replace('notify("请从地址栏复制链接");', 'notify("无法访问剪贴板");');
  const file = path.join(__dirname, '../app/src/main/assets/openlife/browse.js');
  const mobile = fs.readFileSync(file, 'utf8');
  const begin = '// BEGIN OpenLife reader\n', end = '// END OpenLife reader';
  const start = mobile.indexOf(begin), finish = mobile.indexOf(end);
  if (start < 0 || finish < start) throw Error('Missing reader module markers');
  fs.writeFileSync(file, mobile.slice(0, start + begin.length) +
    compile().outputFiles[0].text + mobile.slice(finish));
  return;
}
replace('return JSON.parse(localStorage.getItem(k));', `if (k === key) return JSON.parse(prompt("ol.read","") || "null");
      return JSON.parse(localStorage.getItem(k));`);
replace('localStorage.setItem(key, JSON.stringify({ raw, extras, kind }));',
  'if (prompt("ol.save", JSON.stringify({ raw, extras, kind })) !== "ok") throw Error("save");');
replace('localStorage.removeItem(key);','prompt("ol.clear","");');
// Android publishes here. A successful HTTP response alone does not authorize
// deleting the draft. OpenLife reserves the first five reader URLs.
replace('const res = await api("posts", data);', `const res = await api("posts", data);
      if (!Number.isSafeInteger(res?.id) || res.id <= 0 || !Number.isSafeInteger(res.id + 5))
        throw Error("Invalid post receipt");`);
replace('notify("发布失败，草稿已保留");',
  'notify("未确认发布结果，请先核对文章列表，避免重复发布。");');
const start = source.indexOf('    const a = document.createElement("a");',source.indexOf('$("#exporter").onclick'));
const end = source.indexOf('  };',start);
if(start < 0 || end < start) throw Error('Missing export');
source = source.slice(0,start) + '    prompt("ol.export",body());\n' + source.slice(end);
const result=compile();
process.stdout.write(result.outputFiles[0].contents);
const packages=new Set();
for(const name of Object.keys(result.metafile.inputs)) {
  const mod=name.split('node_modules/').pop();
  if(mod===name) continue;
  packages.add(mod.split('/').slice(0,mod.startsWith('@')?2:1).join('/'));
}
fs.writeFileSync(process.argv[3],JSON.stringify([...packages].sort()));
