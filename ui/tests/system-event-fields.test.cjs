const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const babel = require('@babel/core');
const {parse, compileTemplate} = require('@vue/compiler-sfc');
const clone = x => JSON.parse(JSON.stringify(x));
const plain = x => JSON.parse(JSON.stringify(x));
function moduleAt(file, deps = {}) {
  const filename = path.join(__dirname, '../src/', file);
  let source = fs.readFileSync(filename, 'utf8');
  if (file.endsWith('.vue')) {
    const {descriptor} = parse(source);
    assert.deepEqual(compileTemplate({source:descriptor.template.content, filename, id:'system-events'}).errors, []);
    source = descriptor.script.content;
  }
  const {code} = babel.transformSync(source, {filename, configFile:false, babelrc:false, plugins:[require('@babel/plugin-transform-modules-commonjs')]});
  const module = {exports:{}};
  vm.runInNewContext(code, {module, exports:module.exports, require:name => deps[name] || {}});
  return module.exports.default;
}
function panel(deps) {
  const component = moduleAt('biospecimen/components/SystemEventFields.vue', {
    '@/common/services/HttpClient.js':deps.http,
    '@/forms/services/Form.js':{getDefinition:async () => ({})},
    '@/common/services/FormUtil.js':{fromDeToStdSchema:() => ({schema:{rows:[]}, defaultValues:{defaultField:'default'}})},
    '@/common/services/Util.js':{clone}
  });
  const view = {...component.data(), cpId:1, specimenId:12, event:'SpecimenReceivedEvent', eventId:0,
    modelValue:[], $nextTick:async () => {}, $refs:{}, emitted:[], $emit(name, value) {this.emitted.push([name,value]);}};
  Object.entries(component.methods).forEach(([key,method]) => view[key] = method.bind(view));
  return view;
}
test('loading restores receipt fields under the exact specimen and event context', async () => {
  const calls=[];
  const view=panel({http:{get:async (...args) => {calls.push(args);return [{formId:42,formCtxtId:5,caption:'Reception',data:{temperature:4}}];}}});
  view.ready=view.load(); assert.equal(await view.validate(),true);
  assert.deepEqual(plain(calls[0][1]),{cpId:1,event:'SpecimenReceivedEvent',specimenId:12,eventId:0});
  assert.deepEqual(plain(view.emitted.findLast(row=>row[0]=='update:modelValue')[1]),[
    {formId:42,formCtxtId:5,data:{defaultField:'default',temperature:4}}
  ]);
});
test('load failures prevent saving instead of dropping additional fields', async () => {
  const view=panel({http:{get:async () => {throw Error('Failed');}}});
  view.ready=view.load(); assert.equal(await view.validate(),false);
  assert.equal(view.emitted.length,0);
});
test('changing specimen or event does not reuse another record\'s unsaved answers', async () => {
  const view=panel({http:{get:async (_path, params) => [{formId:42,formCtxtId:5,data:{notes:'Saved for '+params.specimenId+':'+params.eventId}}]}});
  view.modelValue=[{formId:42,formCtxtId:5,data:{notes:'Local edit'}}];
  await view.load(); assert.equal(view.forms[0].data.notes,'Local edit');
  view.specimenId=13; await view.load(); assert.equal(view.forms[0].data.notes,'Saved for 13:0');
  view.eventId=99; await view.load(); assert.equal(view.forms[0].data.notes,'Saved for 13:99');
});
test('validation awaits field loading and checks required fields', async () => {
  let finish;
  const view=panel({http:{get:() => new Promise(resolve => {finish=resolve;})}});
  view.ready=view.load(); let validated=false;
  const validation=view.validate().then(result=>{validated=true;return result;});
  await Promise.resolve(); assert.equal(validated,false);
  view.$refs['form-5']=[{validate:()=>false}];
  finish([{formId:42,formCtxtId:5}]); assert.equal(await validation,false);
});
test('common receipt answers merge with saved fields when an individual row is first opened', async () => {
  const view=panel({http:{get:async () => [{formId:42,formCtxtId:5,data:{notes:'Saved',temperature:4}}]}});
  view.modelValue=[{formId:42,formCtxtId:5,data:{notes:'Applied to all'}}];
  view.ready=view.load();
  const records=await view.getValues();
  assert.equal(records[0].data.notes,'Applied to all');
  assert.equal(records[0].data.temperature,4);
  view.updateValues([{formId:42,formCtxtId:5,data:{notes:'Applied while expanded',temperature:0}}]);
  assert.equal(view.forms[0].data.notes,'Applied while expanded');
  assert.equal(view.forms[0].data.temperature,0);
  assert.equal(view.modelValue[0].data.notes,'Applied to all');
});
test('matrix and receipt payload builders retain event form data', () => {
  const data=[{formId:42,formCtxtId:5,data:{temperature:4}}];
  const collection = moduleAt('biospecimen/services/SpecimenCollection.js', {'@/common/services/Util.js':{clone}, '@/biospecimen/services/SpecimenProcessing.js':{}});
  const row={uid:'1',editable:true,cp:{},specimen:{id:12,lineage:'Derived',status:'Collected',processingAdditionalForms:data}};
  assert.deepEqual(plain(collection.buildSpecimens([row])[0].processingAdditionalForms),data);
  const receipt=moduleAt('biospecimen/services/SpecimenReceipt.js');
  assert.deepEqual(plain(receipt.payload([{specimen:{id:12,receivedEvent:{receivedQuality:'Acceptable',additionalForms:data}}}])[0].receivedEvent.additionalForms),data);
});
test('association level and event are encoded without changing the existing levels', () => {
  const component=moduleAt('administrative/forms/Associations.vue', {'@/forms/services/Form.js':{isInstituteBasedAssociationType:()=>false}});
  const input={formId:42,level:{entityType:'SpecimenSystemEventExtension',cpBased:true},systemEvent:'SpecimenReceivedEvent',collectionProtocol:{id:1}};
  const payload=component.methods._getAssociationModel.call({},input);
  assert.equal(payload.level,'SpecimenEvent-SpecimenReceivedEvent'); assert.equal(payload.collectionProtocol.id,1);
  input.level.entityType='SpecimenExtension'; assert.equal(component.methods._getAssociationModel.call({},input).level,'SpecimenExtension');
});
