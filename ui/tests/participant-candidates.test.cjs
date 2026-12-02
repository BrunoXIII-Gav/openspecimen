const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const babel = require('@babel/core');
const {parse, compileTemplate} = require('@vue/compiler-sfc');
const helpers = import('../src/biospecimen/services/participant-candidates.mjs');
const clone = value => JSON.parse(JSON.stringify(value));

async function component(service = {}) {
  const filename = path.join(__dirname, '../src/biospecimen/participants/AddEdit.vue');
  const {descriptor} = parse(fs.readFileSync(filename, 'utf8'));
  assert.deepEqual(compileTemplate({source:descriptor.template.content, filename, id:'candidate-test'}).errors, []);
  const {code} = babel.transformSync(descriptor.script.content, {filename, configFile:false, babelrc:false,
    plugins:[require('@babel/plugin-transform-modules-commonjs')]});
  const dependencies = {
    '@/biospecimen/services/participant-candidates.mjs':{__esModule:true,...await helpers},
    '@/biospecimen/services/Cpr.js':service,
    '@/common/services/Util.js':{clone}
  };
  const module = {exports:{}};
  vm.runInNewContext(code, {module, exports:module.exports, require:name=>dependencies[name] || {}});
  return module.exports.default;
}

test('protocol fields use explicit choices, including none, and keep omitted fields hidden', async () => {
  const {configuredCandidateFields} = await helpers;
  const fields = [{name:'cpr.participant.lastName'}, {name:'cpr.participant.birthDate'}];
  assert.deepEqual(configuredCandidateFields({fields}), fields.map(f=>f.name));
  assert.deepEqual(configuredCandidateFields({fields,candidateLookupFields:[]}), []);
  assert.deepEqual(configuredCandidateFields({fields,candidateLookupFields:['cpr.participant.empi','cpr.participant.birthDate']}), ['cpr.participant.birthDate']);
  assert.deepEqual(configuredCandidateFields({fields:[{...fields[0],participantLookup:true}, fields[1]]}), ['cpr.participant.lastName']);
});

test('independent optional criteria preserve dates and combine only entered fields', async () => {
  const {candidateLookupSchema,candidateFilters} = await helpers;
  const names = ['cpr.participant.lastName','cpr.participant.birthDate','cpr.registrationDate'];
  const fields = names.map(name=>({name,type:name.endsWith('Date')?'datePicker':'text',validations:{required:true},showWhen:'a',disableWhen:'b'}));
  const search = candidateLookupSchema(fields,names).rows.flatMap(row=>row.fields);
  assert.deepEqual(search[0].validations,{});
  assert.equal(search[0].showWhen,undefined);
  assert.equal(fields[0].validations.required,true);
  const data = {cpr:{registrationDate:null,participant:{lastName:' Palacios ',birthDate:null}}};
  assert.deepEqual(candidateFilters(search,data), {'cpr.participant.lastName':'Palacios'});
  data.cpr.participant.birthDate = new Date(1994,2,3);
  assert.deepEqual(candidateFilters(search,data), {'cpr.participant.lastName':'Palacios','cpr.participant.birthDate':'1994-03-03'});
  data.cpr.participant.lastName='';
  assert.deepEqual(candidateFilters(search,data), {'cpr.participant.birthDate':'1994-03-03'});
});

test('one person registered in multiple protocols occupies one result, preferring the current protocol', async () => {
  const {candidateRows,CANDIDATE_PAGE_SIZE} = await helpers;
  assert.equal(CANDIDATE_PAGE_SIZE,15);
  const candidates = [{participant:{id:8,registeredCps:[{cpId:2,cprId:9},{cpId:1,cprId:12}]}}];
  assert.equal(candidateRows(candidates,1).length,1);
  assert.equal(candidateRows(candidates,1)[0].id,12);
  assert.equal(candidateRows(candidates,3)[0].id,9);
});

test('page requests use server offsets, reset selection and never automatically select a sole result', async () => {
  const calls=[];
  const view=await component({searchCandidates:async (...args)=>{
    calls.push(args);
    return {startAt:args[2],haveMore:false,candidates:[{participant:{id:4,registeredCps:[{cpId:1,cprId:7}]}}]};
  }});
  const instance={ctx:{candidateRequest:0,candidateLoading:false,candidateFilters:{'cpr.participant.lastName':'Palacios'},history:[],selectedMatch:{id:99}},
    dataCtx:{cp:{id:1},cpr:{participant:{}}},_loadSelectMatchTabSchema(){}};
  await view.methods.searchCandidatePage.call(instance,15);
  assert.equal(calls[0][2],15);
  assert.equal(instance.ctx.candidateStartAt,15);
  assert.equal(instance.ctx.matches.length,1);
  assert.equal(instance.ctx.selectedMatch,null);
  assert.equal(instance.ctx.expandedMatches.length,0);
  instance.ctx.history.push({step:'choose_match',data:view.methods._matchHistory.call(instance)});
  instance.dataCtx.cpr={id:100};
  instance.ctx.step='register';
  view.methods.back.call(instance);
  assert.equal(instance.ctx.step,'choose_match');
  assert.equal(instance.dataCtx.cpr.id,undefined);
  assert.equal(instance.ctx.candidateResults,true);
  assert.equal(instance.ctx.candidateStartAt,15);
});

test('a pending search cannot navigate after Back invalidates it', async () => {
  let complete;
  const view=await component({searchCandidates:()=>new Promise(resolve=>complete=resolve)});
  const instance={ctx:{candidateRequest:0,candidateLoading:false,candidateFilters:{},history:[{step:'lookup',data:{participant:{}}}],step:'choose_match'},dataCtx:{cp:{id:1},cpr:{}}};
  const pending=view.methods.searchCandidatePage.call(instance,15);
  view.methods.back.call(instance);
  complete({startAt:15,haveMore:false,candidates:[]});
  await pending;
  assert.equal(instance.ctx.step,'lookup');
  assert.equal(instance.ctx.candidateLoading,false);
});
