export const CANDIDATE_PAGE_SIZE = 15;
export const CANDIDATE_FIELDS = new Set([
  'cpr.participant.empi', 'cpr.participant.uid', 'cpr.participant.pmis',
  'cpr.participant.firstName', 'cpr.participant.middleName', 'cpr.participant.lastName',
  'cpr.participant.birthDate', 'cpr.registrationDate', 'cpr.participant.emailAddress',
  'cpr.participant.phoneNumber', 'cpr.participant.gender'
]);
const DEFAULTS = ['cpr.participant.empi', 'cpr.participant.uid', 'cpr.participant.pmis',
  'cpr.participant.lastName', 'cpr.participant.birthDate'];

export function normalizeNrcSearch(value) {
  if (typeof value !== 'string') return value;
  const code = value.trim();
  return /^[0-9]+$/.test(code) ? 'NRC-' + code : code;
}

export function configuredCandidateFields(dictionary = {}) {
  const fields = dictionary.fields || [];
  const marked = fields.filter(field => field.lookupParticipant === true || field.participantLookup === true).map(field => field.name);
  const selected = Array.isArray(dictionary.candidateLookupFields) ? dictionary.candidateLookupFields : marked.length ? marked : DEFAULTS;
  const authoritative = fields.some(field => field.name?.startsWith('cpr.'));
  return [...new Set(selected)].filter(name => CANDIDATE_FIELDS.has(name) && (!authoritative || fields.some(field => field.name === name)));
}

export function candidateLookupSchema(fields, names) {
  return {rows: names.map(name => fields.find(field => field.name === name)).filter(Boolean).map(field => {
    const copy = {...field, validations:{}};
    // Search criteria are optional and independent of registration-only conditions.
    delete copy.showWhen;
    delete copy.disableWhen;
    delete copy.defaultValue;
    return {fields:[copy]};
  })};
}

export function candidateFilters(fields, data) {
  const filters = {};
  for (const field of fields) {
    if (!CANDIDATE_FIELDS.has(field.name)) continue;
    let value = field.name.split('.').reduce((object, part) => object?.[part], data);
    if (value == null || value === '') continue;
    if (field.name.endsWith('.pmis')) {
      value = value.map(pmi => ({siteName:pmi.siteName, mrn:pmi.mrn})).filter(pmi => pmi.siteName || pmi.mrn);
      if (!value.length) continue;
    } else if (field.type === 'datePicker' && value instanceof Date) {
      value = [value.getFullYear(), String(value.getMonth() + 1).padStart(2, '0'), String(value.getDate()).padStart(2, '0')].join('-');
    } else if (typeof value === 'string') {
      value = value.trim();
      if (!value) continue;
    }
    if (field.name === 'cpr.participant.empi') value = normalizeNrcSearch(value);
    filters[field.name] = value;
  }
  return filters;
}

export function candidateRows(candidates, cpId) {
  return candidates.flatMap(match => {
    const registrations = [...(match.participant.registeredCps || [])].sort((a,b) => a.cprId - b.cprId);
    const registration = registrations.find(cp => cp.cpId === cpId) || registrations[0];
    return registration ? [{...match, cpId:registration.cpId, cpShortTitle:registration.cpShortTitle, id:registration.cprId}] : [];
  });
}
