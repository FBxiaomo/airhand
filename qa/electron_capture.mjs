/**
 * Actual Electron renderer capture in an authorized disposable/offline test environment.
 * Install Playwright in the project's existing dev/test toolchain and use its Electron app.
 * Example: node qa/electron_capture.mjs qa/project.json qa-out/electron
 * Config electron: {executablePath:"path/to/electron", args:["path/to/main.js"], viewport:{width:1000,height:700}, cases:[{name:"home",assert:[{selector:"#home"}]}]}
 * QA_ISOLATED_ELECTRON=1 must be set only after verifying the VM/profile/test data
 * is disposable and isolated; this script cannot block networking by the main process.
 */
import { _electron } from 'playwright';
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import crypto from 'node:crypto';
import {execFileSync} from 'node:child_process';
const [, , config='qa/project.json',dest='qa-out/electron']=process.argv;
if(process.env.QA_ISOLATED_ELECTRON!=='1') throw Error('Use disposable offline QA VM only');
const c=JSON.parse(fs.readFileSync(config,'utf8')).electron;
if(!c || !Array.isArray(c.args) || !c.cases?.length)throw Error('Adapt electron config first');
if(fs.existsSync(dest) && fs.readdirSync(dest).length)throw Error('Output must be new');
fs.mkdirSync(dest,{recursive:true});
let sha=null;try{sha=execFileSync('git',['rev-parse','HEAD'],{encoding:'utf8',stdio:['ignore','pipe','ignore']}).trim()}catch{}
const r={schema:1,kind:'electron-renderer',runtime:'Actual Electron via Playwright; renderer only; disposable test profile',sha:process.env.GITHUB_SHA||sha,run_id:process.env.GITHUB_RUN_ID||null,passed:false,screenshots:[],failures:[]};
const persist=()=>{fs.writeFileSync(path.join(dest,'verification.json'),JSON.stringify(r,null,2)+'\n')};
const profile=fs.mkdtempSync(path.join(os.tmpdir(),'agent-electron-qa-'));
let app;
persist();
try{
  app=await _electron.launch({executablePath:c.executablePath,args:[...c.args,'--user-data-dir='+profile],env:{...process.env,AGENT_QA_PROFILE:profile}});
  const page=await app.firstWindow();
  if(c.viewport)await page.setViewportSize(c.viewport);
  for(const t of c.cases){
    if(!/^[A-Za-z0-9][A-Za-z0-9_.-]{0,90}$/.test(t.name)||r.screenshots.some(x=>x.case===t.name))throw Error('Invalid case');
    for(const ac of t.actions||[]){
      if(ac.click)await page.locator(ac.click).click({timeout:10000});
      else if(ac.fill)await page.locator(ac.fill.selector).fill(ac.fill.value,{timeout:10000});
      else throw Error('Unsupported action');
    }
    const checks=[];
    for(const assertion of t.assert||[]){
      const loc=page.locator(assertion.selector);await loc.waitFor({state:'visible',timeout:15000});
      if(assertion.text!==undefined && !(await loc.innerText()).includes(assertion.text))throw Error('Text assertion failed');
      checks.push({selector:assertion.selector,visible:true,expected_text:assertion.text});
    }
    if(!checks.length)throw Error('No UI assertions');
    const bytes=await page.screenshot({animations:'disabled'});
    if(bytes.toString('hex',0,8)!=='89504e470d0a1a0a')throw Error('Missing PNG');
    const file=t.name+'.png';fs.writeFileSync(path.join(dest,file),bytes);
    r.screenshots.push({file,case:t.name,width:bytes.readUInt32BE(16),height:bytes.readUInt32BE(20),bytes:bytes.length,sha256:crypto.createHash('sha256').update(bytes).digest('hex'),checks});persist();
  }
  r.passed=true;
}catch(e){r.failures.push(e.name||'Error');throw e}
finally{if(app)await app.close();persist();/* Profile is left in disposable VM; do not delete unknown paths. */}
