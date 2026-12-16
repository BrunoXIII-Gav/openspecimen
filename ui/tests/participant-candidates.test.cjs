const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const babel = require('@babel/core');
const {parse, compileTemplate} = require('@vue/compiler-sfc');
const helpers = import('../src/biospecimen/services/participant-candidates.mjs');
const clone = value => JSON.parse(JSON.stringify(value));

async function component(service = {}, overrides = {}) {
  const filename = path.join(__dirname, '../src/biospecimen/participants/AddEdit.vue');
  const {descriptor} = parse(fs.readFileSync(filename, 'utf8'));
  assert.deepEqual(compileTemplate({source:descriptor.template.content, filename, id:'candidate-test'}).errors, []);
  const {code} = babel.transformSync(descriptor.script.content, {filename, configFile:false, babelrc:false,
    plugins:[require('@babel/plugin-transform-modules-commonjs')]});
  const dependencies = {
    '@/biospecimen/services/participant-candidates.mjs':{__esModule:true,...await helpers},
    '@/biospecimen/services/Cpr.js':service,
    '@/common/services/FormUtil.js': {createCustomFieldsMap() {}},
    '@/common/services/Router.js': {getUrl: () => '/participants'},
    '@/common/services/Util.js':{clone},
    ...overrides
  };
  const module = {exports:{}};
  vm.runInNewContext(code, {module, exports:module.exports, require:name=>dependencies[name] || {}, setTimeout:callback=>callback()});
  return module.exports.default;
}

async function registration(service = {}, autoMpi = true, overrides = {}) {
  const view = await component(service, overrides);
  const instance = {
    $ui: {global: {appProps: {auto_empi_enabled: autoMpi}}},
    $refs: {lookupForm: {validate: () => true}, cprForm: {validate: () => true, scrollToTop() {}}},
    showLookupForm: true,
    dataCtx: {cp: {id: 1}, cpr: {cpId: 1, participant: {source: 'OpenSpecimen', lastName: 'Palacios'}}},
    ctx: {
      step: 'lookup', candidateMode: true, candidateRequest: 0, candidateLoading: false,
      mpiPreviewRequest: 0, mpiPreviewLoading: false, mpiPreviewFailed: false,
      addPatientOnLookupFail: true, history: [],
      lookupFields: [{name: 'cpr.participant.empi'}, {name: 'cpr.participant.lastName'}],
      candidateData: {cpr: {participant: {empi: '2345234', lastName: 'Palacios'}}}
    }
  };
  for (const [name, method] of Object.entries(view.methods)) instance[name] = method.bind(instance);
  instance._navToNextView = () => {};
  return instance;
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

test('an unmatched patient ID is used for searching but omitted from the new registration and save payload', async () => {
  let filters, saved;
  const instance = await registration({
    searchCandidates: async (cpId, criteria) => {
      filters = criteria;
      return {startAt: 0, haveMore: false, candidates: []};
    },
    saveOrUpdate: async cpr => { saved = cpr; return cpr; }
  });
  await instance.lookup();
  assert.equal(filters['cpr.participant.empi'], 'NRC-2345234');
  assert.equal(instance.ctx.step, 'register');
  assert.equal(instance.dataCtx.cpr.participant.empi, undefined);
  assert.equal(instance.dataCtx.cpr.participant.lastName, 'Palacios');
  instance._saveOrUpdate(instance.dataCtx.cpr);
  assert.equal('empi' in saved.participant, false);
  assert.equal(saved.participant.lastName, 'Palacios');

  instance.back();
  assert.equal(instance.ctx.step, 'lookup');
  assert.equal(instance.ctx.candidateData.cpr.participant.empi, '2345234');
});

test('the legacy lookup also clears the automatic patient ID when continuing without matches', async () => {
  const instance = await registration();
  instance.ctx.candidateMode = false;
  instance.dataCtx.cpr.participant.empi = '2345234';
  const action = {step: 'lookup', data: clone(instance.dataCtx.cpr)};
  instance._handleParticipantMatches([], action);
  assert.equal(instance.ctx.step, 'register');
  assert.equal(instance.dataCtx.cpr.participant.empi, undefined);
  assert.equal(instance.dataCtx.cpr.participant.lastName, 'Palacios');
  assert.equal(instance.ctx.history[0].data.participant.empi, '2345234');
});

test('ignoring candidates clears the search ID before registering a new patient', async () => {
  const instance = await registration();
  instance.ctx.step = 'choose_match';
  instance.ctx.history = [{step: 'lookup', data: clone(instance.dataCtx.cpr)}];
  instance.ctx.matches = [{participant: {id: 8, empi: 'EXISTING'}}];
  instance.dataCtx.cpr.participant.empi = '2345234';
  instance.ignoreMatches();
  assert.equal(instance.ctx.step, 'register');
  assert.equal(instance.dataCtx.cpr.participant.empi, undefined);
  assert.equal(instance.ctx.matches[0].participant.empi, 'EXISTING');
  assert.equal(instance.ctx.history[0].data.cpr.participant.empi, '2345234');
});

test('selecting an existing patient preserves their patient ID in the registration and save payload', async () => {
  let saved;
  const instance = await registration({saveOrUpdate: async cpr => { saved = cpr; return cpr; }});
  instance.dataCtx.cpr.participant.empi = '2345234';
  instance.cpViewCtx = {getLockedParticipantFields: async () => []};
  await instance._useSelectedMatch({participant: {id: 8, empi: 'EXISTING', registeredCps: []}});
  assert.equal(instance.ctx.step, 'register');
  assert.equal(instance.dataCtx.cpr.participant.empi, 'EXISTING');
  instance._saveOrUpdate(instance.dataCtx.cpr);
  assert.equal(saved.participant.id, 8);
  assert.equal(saved.participant.empi, 'EXISTING');
});

test('manual patient IDs remain available when automatic numbering is disabled', async () => {
  const instance = await registration({
    searchCandidates: async () => ({startAt: 0, haveMore: false, candidates: []})
  }, false);
  await instance.lookup();
  assert.equal(instance.ctx.step, 'register');
  assert.equal(instance.dataCtx.cpr.participant.empi, '2345234');
});

test('NRC searches accept digits or a complete code and preserve leading zeros and other criteria', async () => {
  const {normalizeNrcSearch, candidateFilters} = await helpers;
  assert.equal(normalizeNrcSearch(' 004093 '), 'NRC-004093');
  assert.equal(normalizeNrcSearch('NRC-4093'), 'NRC-4093');
  assert.equal(normalizeNrcSearch('EXT-4093'), 'EXT-4093');
  const fields = [{name: 'cpr.participant.empi'}, {name: 'cpr.participant.phoneNumber'}];
  const data = {cpr: {participant: {empi: '4093', phoneNumber: '5551234'}}};
  assert.deepEqual(candidateFilters(fields, data), {
    'cpr.participant.empi': 'NRC-4093', 'cpr.participant.phoneNumber': '5551234'
  });
  assert.equal(data.cpr.participant.empi, '4093');
});

test('legacy searches normalize only the lookup payload without changing the stored patient ID', async () => {
  let criteria;
  const instance = await registration({getMatchingParticipants: async cpr => { criteria = cpr; return []; }});
  instance.ctx.candidateMode = false;
  instance.dataCtx.cpr.participant.empi = '004093';
  instance._handleParticipantMatches = () => {};
  await instance.lookup();
  assert.equal(criteria.participant.empi, 'NRC-004093');
  assert.equal(instance.dataCtx.cpr.participant.empi, '004093');
});

test('registration entry opens the form while search entry always opens lookup, even without configured fields', async () => {
  const view = await component();
  const instance = {entryMode: 'register', cpViewCtx: {getCp: () => ({id: 1}), getRole: () => 'Coordinator'}};
  Object.assign(instance, view.data.call(instance));
  instance.ctx.lookupFields = [{name: 'cpr.participant.empi'}];
  instance.ctx.twoStep = true;
  instance.searchOnly = view.computed.searchOnly.call(instance);
  assert.equal(instance.ctx.step, 'register');
  assert.equal(view.computed.showLookupForm.call(instance), false);
  instance.entryMode = 'search';
  instance.searchOnly = view.computed.searchOnly.call(instance);
  instance.ctx.lookupFields = [];
  assert.equal(view.computed.showLookupForm.call(instance), true);
});

test('a search without results stays in search and never offers or saves a new registration', async () => {
  const errors = [];
  const instance = await registration({
    searchCandidates: async () => ({startAt: 0, haveMore: false, candidates: []}),
    saveOrUpdate: () => assert.fail('Search must not save participants')
  }, true, {'@/common/services/Alerts.js': {error: error => errors.push(error)}});
  instance.searchOnly = true;
  await instance.lookup();
  assert.equal(instance.ctx.step, 'lookup');
  assert.equal(instance.ctx.allowIgnoreMatches, false);
  assert.equal(instance.ctx.history.length, 0);
  assert.equal(errors[0].code, 'participants.no_matching_participant');
  await instance.saveOrUpdate();
  instance.ctx.candidateMode = false;
  instance._handleParticipantMatches([], {step: 'lookup', data: clone(instance.dataCtx.cpr)});
  assert.equal(instance.ctx.step, 'lookup');
  assert.equal(errors.length, 2);
});

test('opening a search result navigates to its existing registration without altering the search data', async () => {
  const routes = [];
  const instance = await registration({}, true, {'@/common/services/Router.js': {goto: (...args) => routes.push(args)}});
  instance.searchOnly = true;
  instance.ctx.step = 'choose_match';
  const before = clone(instance.dataCtx.cpr);
  instance.useSelectedMatch({id: 27, cpId: 2, participant: {id: 9, empi: 'NRC-4093'}});
  assert.deepEqual(clone(routes[0]), ['ParticipantsListItemDetail.Overview', {cpId: 2, cprId: 27}]);
  assert.deepEqual(instance.dataCtx.cpr, before);
  assert.equal(instance.ctx.history.length, 0);
});

test('direct automatic registration checks demographics and lets the server allocate the NRC', async () => {
  let checked, saved;
  const instance = await registration({
    getMatchingParticipants: async cpr => { checked = clone(cpr); return []; },
    saveOrUpdate: async cpr => { saved = cpr; return cpr; }
  });
  instance.ctx.step = 'register';
  instance.showLookupForm = false;
  instance.dataCtx.cpr.participant.empi = 'NRC-4093';
  await instance.saveOrUpdate();
  assert.equal(checked.participant.empi, undefined);
  assert.equal(saved.participant.empi, undefined);
  assert.equal(instance.dataCtx.cpr.participant.empi, 'NRC-4093');
});

test('a duplicate NRC blocks saving a new participant and shows the existing match', async () => {
  const instance = await registration({
    getMatchingParticipants: async () => [{matchedAttrs: ['empi'], participant: {
      id: 9, empi: 'NRC-4093', registeredCps: [{cpId: 1, cprId: 27}]
    }}],
    saveOrUpdate: () => assert.fail('A duplicate must be resolved before saving')
  });
  instance.ctx.step = 'register';
  instance.showLookupForm = false;
  instance._loadSelectMatchTabSchema = () => {};
  instance.viewMatchingParticipantDetails = () => {};
  await instance.saveOrUpdate();
  assert.equal(instance.ctx.step, 'choose_match');
  assert.equal(instance.ctx.allowIgnoreMatches, false);
  assert.equal(instance.ctx.matches[0].id, 27);
  assert.equal(instance.ctx.history[0].step, 'register');
});

async function previewRegistration(service = {}) {
  const instance = await registration(service);
  const view = await component(service);
  instance.ctx.step = 'register';
  instance.showLookupForm = false;
  instance.ctx.addEditFs = {rows: [{fields: [{name: 'cpr.participant.empi', type: 'text',
    labelCode: 'participants.empi', defaultValue: 'OLD', validations: {required: true}}]}]};
  Object.defineProperty(instance, 'showMpiPreview', {get: () => view.computed.showMpiPreview.call(instance)});
  Object.defineProperty(instance, 'registrationFormSchema', {get: () => view.computed.registrationFormSchema.call(instance)});
  return {instance, view};
}

test('an automatic NRC preview is read only, has no required validation, and stays outside the patient payload', async () => {
  const {instance} = await previewRegistration({getMpiPreview: async cpId => {
    assert.equal(cpId, 1);
    return {empi: 'NRC-004260'};
  }});
  await instance._loadMpiPreview();
  assert.equal(instance.dataCtx.mpiPreview, 'NRC-004260');
  assert.equal(instance.dataCtx.cpr.participant.empi, undefined);
  const field = instance.registrationFormSchema.rows[0].fields[0];
  assert.equal(field.name, 'mpiPreview');
  assert.equal(field.disableWhen, 'true');
  assert.equal(Object.keys(field.validations).length, 0);
  assert.equal(field.defaultValue, undefined);
  assert.equal(instance.ctx.addEditFs.rows[0].fields[0].name, 'cpr.participant.empi');
  assert.equal(instance.ctx.addEditFs.rows[0].fields[0].validations.required, true);
});

test('saving confirms the server NRC even when it differs from the preview and never submits the preview', async () => {
  let criteria, saved, navigated;
  const {instance} = await previewRegistration({
    getMpiPreview: async () => ({empi: 'NRC-4260'}),
    getMatchingParticipants: async cpr => { criteria = clone(cpr); return []; },
    saveOrUpdate: async cpr => {
      saved = clone(cpr);
      return {...cpr, id: 27, participant: {...cpr.participant, id: 9, empi: 'NRC-4261'}};
    }
  });
  instance._navToNextView = cpr => { navigated = cpr; };
  await instance._loadMpiPreview();
  await instance.saveOrUpdate();
  await Promise.resolve();
  assert.equal('empi' in criteria.participant, false);
  assert.equal('empi' in saved.participant, false);
  assert.equal('mpiPreview' in saved, false);
  assert.equal(navigated.participant.empi, 'NRC-4261');
  assert.equal(instance.dataCtx.mpiPreview, 'NRC-4260');
});

test('failure or an unsupported preview does not prevent automatic registration', async () => {
  for (const getMpiPreview of [async () => { throw new Error('Unavailable'); }, async () => ({empi: null})]) {
    let saved;
    const {instance} = await previewRegistration({getMpiPreview,
      saveOrUpdate: async cpr => { saved = cpr; return cpr; }});
    await instance._loadMpiPreview();
    assert.equal(instance.dataCtx.mpiPreview, '');
    assert.equal(instance.ctx.mpiPreviewLoading, false);
    await instance._saveOrUpdate(instance.dataCtx.cpr);
    assert.equal('empi' in saved.participant, false);
  }
});

test('search, edit, an existing patient, manual IDs and hidden NRC fields do not request previews', async () => {
  const scenarios = [
    instance => { instance.searchOnly = true; },
    instance => { instance.dataCtx.cpr.id = 27; },
    instance => { instance.dataCtx.cpr.participant.id = 9; },
    instance => { instance.$ui.global.appProps.auto_empi_enabled = false; },
    instance => { instance.ctx.step = 'choose_match'; },
    instance => { instance.ctx.addEditFs.rows = []; }
  ];
  for (const change of scenarios) {
    const {instance} = await previewRegistration({getMpiPreview: () => assert.fail('Preview is inapplicable')});
    instance.dataCtx.cpr.participant.empi = 'EXISTING';
    change(instance);
    assert.equal(!!instance.showMpiPreview, false);
    assert.equal(instance.registrationFormSchema, instance.ctx.addEditFs);
    await instance._loadMpiPreview();
    assert.equal(instance.dataCtx.cpr.participant.empi, 'EXISTING');
  }
});

test('late preview responses cannot replace the code after choosing an existing patient or leaving the page', async () => {
  for (const leave of [false, true]) {
    let complete;
    const {instance, view} = await previewRegistration({getMpiPreview: () => new Promise(resolve => { complete = resolve; })});
    const pending = instance._loadMpiPreview();
    if (leave) {
      view.beforeUnmount.call(instance);
    } else {
      instance.dataCtx.cpr.participant = {id: 9, empi: 'NRC-100'};
      await instance._loadMpiPreview();
    }
    complete({empi: 'NRC-4260'});
    await pending;
    assert.equal(instance.dataCtx.mpiPreview, '');
    if (!leave) assert.equal(instance.dataCtx.cpr.participant.empi, 'NRC-100');
  }
});

test('existing and manual NRCs are preserved in save payloads', async () => {
  for (const autoMpi of [true, false]) {
    let saved;
    const instance = await registration({saveOrUpdate: async cpr => { saved = cpr; return cpr; }}, autoMpi);
    instance.dataCtx.cpr.participant = {empi: 'NRC-004093'};
    if (autoMpi) instance.dataCtx.cpr.participant.id = 9;
    await instance._saveOrUpdate(instance.dataCtx.cpr);
    assert.equal(saved.participant.empi, 'NRC-004093');
  }
});
