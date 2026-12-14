const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {execFileSync,spawnSync}=require('node:child_process');
const resolver=path.resolve(__dirname,'resolve-frontend.sh');
const deps={expo:'57.0.0','react-native':'0.86.3'};
function fixture(t,layouts=['']){
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'bev-layout-'));
 t.after(()=>fs.rmSync(root,{recursive:true,force:true}));
 function put(dir){
  const base=path.join(root,dir);fs.mkdirSync(base,{recursive:true});
  for(const p of ['app.config.js','scripts/ci/navigation-cross-repository.cjs','src/services/motorNavegacao.ts']){
   const f=path.join(base,p);fs.mkdirSync(path.dirname(f),{recursive:true});fs.writeFileSync(f,'// synthetic');
  }
  fs.writeFileSync(path.join(base,'package.json'),JSON.stringify({dependencies:deps}));
  fs.writeFileSync(path.join(base,'package-lock.json'),JSON.stringify({lockfileVersion:3,packages:{'':{dependencies:deps},'node_modules/expo':{version:deps.expo},'node_modules/react-native':{version:deps['react-native']}}}));
 }
 for(const dir of layouts)put(dir);
 const git=(...args)=>execFileSync('git',['-C',root,...args],{stdio:['ignore','pipe','ignore']}).toString().trim();
 git('init','-q');git('add','.');git('-c','user.name=Fixture','-c','user.email=fixture@example.invalid','commit','--allow-empty','-qm','fixture');
 const sha=git('rev-parse','HEAD');
 return {root,sha,run:(s=sha,r=root)=>spawnSync('bash',[resolver,r,s],{encoding:'utf8'})};
}
function rejects(result){assert.notEqual(result.status,0);assert.equal(result.stdout,'');}
for(const layout of ['', 'apps/mobile'])test('layout válido '+(layout||'legado'),t=>{const f=fixture(t,[layout]);const r=f.run();assert.equal(r.status,0,r.stderr);assert.equal(r.stdout.trim(),path.join(f.root,layout));});
test('SHA divergente',t=>rejects(fixture(t).run('0'.repeat(40))));
test('SHA inválido',t=>rejects(fixture(t).run('main')));
test('layout ausente',t=>rejects(fixture(t,[]).run()));
test('layout ambíguo',t=>rejects(fixture(t,['','apps/mobile']).run()));
for(const file of ['app.config.js','package-lock.json','scripts/ci/navigation-cross-repository.cjs','src/services/motorNavegacao.ts'])test('arquivo ausente '+file,t=>{const f=fixture(t);fs.unlinkSync(path.join(f.root,file));rejects(f.run());});
for(const value of ['{','{}',JSON.stringify({lockfileVersion:3,packages:{'':{dependencies:{expo:'wrong'}}}})])test('lockfile inválido '+value,t=>{const f=fixture(t);fs.writeFileSync(path.join(f.root,'package-lock.json'),value);rejects(f.run());});
test('link simbólico em arquivo',t=>{const f=fixture(t);fs.renameSync(path.join(f.root,'app.config.js'),path.join(f.root,'real.js'));fs.symlinkSync('real.js',path.join(f.root,'app.config.js'));rejects(f.run());});
test('link simbólico em diretório intermediário',t=>{const f=fixture(t);fs.renameSync(path.join(f.root,'scripts'),path.join(f.root,'real-scripts'));fs.symlinkSync('real-scripts',path.join(f.root,'scripts'));rejects(f.run());});
test('link simbólico no checkout mobile',t=>{const f=fixture(t,['apps/mobile']);fs.renameSync(path.join(f.root,'apps/mobile'),path.join(f.root,'apps/real'));fs.symlinkSync('real',path.join(f.root,'apps/mobile'));rejects(f.run());});
