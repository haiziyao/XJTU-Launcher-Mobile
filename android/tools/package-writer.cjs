// Compile the original OpenLife editor with device-scoped storage and file export.
const path = require('node:path'), fs = require('node:fs');
const dir = path.resolve(process.argv[2], 'markdown');
const esbuild = require(path.join(dir, 'node_modules/esbuild'));
let source = fs.readFileSync(path.join(dir,'writer.js'),'utf8');
function replace(from, to) {
  if (!source.includes(from)) throw Error('OpenLife changed: ' + from);
  source = source.replace(from, to);
}
replace('return JSON.parse(localStorage.getItem(k));', `if (k === key) return JSON.parse(prompt("ol.read","") || "null");
      return JSON.parse(localStorage.getItem(k));`);
replace('localStorage.setItem(key, JSON.stringify({ raw, extras, kind }));',
  'if (prompt("ol.save", JSON.stringify({ raw, extras, kind })) !== "ok") throw Error("save");');
replace('localStorage.removeItem(key);','prompt("ol.clear","");');
const start = source.indexOf('    const a = document.createElement("a");',source.indexOf('$("#exporter").onclick'));
const end = source.indexOf('  };',start);
if(start < 0 || end < start) throw Error('Missing export');
source = source.slice(0,start) + '    prompt("ol.export",body());\n' + source.slice(end);
const result=esbuild.buildSync({stdin:{contents:source,resolveDir:dir},bundle:true,write:false,
  minify:true,legalComments:'inline',metafile:true});
process.stdout.write(result.outputFiles[0].contents);
const packages=new Set();
for(const name of Object.keys(result.metafile.inputs)) {
  const mod=name.split('node_modules/').pop();
  if(mod===name) continue;
  packages.add(mod.split('/').slice(0,mod.startsWith('@')?2:1).join('/'));
}
fs.writeFileSync(process.argv[3],JSON.stringify([...packages].sort()));
