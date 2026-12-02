<template>
  <div class="system-event-fields" :class="{embedded}" v-if="forms.length || error">
    <os-message type="error" v-if="error">{{ $t('forms.event_fields_load_failed') }}</os-message>
    <os-form v-for="form in forms" :key="form.formCtxtId"
      :ref="'form-' + form.formCtxtId" :schema="form.schema" :data="form.data" />
  </div>
</template>
<script>
import http from '@/common/services/HttpClient.js';
import formSvc from '@/forms/services/Form.js';
import formUtil from '@/common/services/FormUtil.js';
import util from '@/common/services/Util.js';

export default {
  props: {
    cpId: [Number, String], specimenId: [Number, String], event: String,
    eventId: [Number, String], modelValue: Array, embedded: Boolean
  },
  emits: ['update:modelValue', 'loaded'],
  data: () => ({forms: [], error: false, ready: null, loading: false}),
  created() { this.ready = this.load(); },
  watch: {
    cpId() { this.ready = this.load(); },
    event() { this.ready = this.load(); },
    specimenId() { this.ready = this.load(); },
    eventId() { this.ready = this.load(); },
    forms: {deep: true, handler() { if (!this.loading && !this.error) this.publish(); }}
  },
  methods: {
    async load() {
      const generation = this.generation = (this.generation || 0) + 1;
      const context = [this.cpId, this.event, +this.specimenId || 0, +this.eventId || 0].join(':');
      const useLocalValues = !this.loadedContext || this.loadedContext === context;
      this.loadedContext = context;
      this.loading = true; this.error = false;
      try {
        const rows = await http.get('specimens/system-event-forms', {
          cpId: this.cpId, event: this.event, specimenId: +this.specimenId > 0 ? +this.specimenId : undefined,
          eventId: +this.eventId || 0
        });
        const forms = await Promise.all(rows.map(async row => {
          const definition = await formSvc.getDefinition(row.formId);
          const {schema, defaultValues} = formUtil.fromDeToStdSchema(definition);
          const previous = useLocalValues && (this.modelValue || []).find(item => item.formCtxtId == row.formCtxtId);
          return {...row, schema, data: {...util.clone(defaultValues), ...util.clone(row.data || {}), ...util.clone(previous?.data || {})}};
        }));
        if (this.generation !== generation) return;
        this.forms = forms; this.loading = false; this.publish(); this.$emit('loaded', forms.length);
      } catch (e) { if (this.generation === generation) { this.error = true; this.loading = false; } }
    },
    publish() {
      this.$emit('update:modelValue', this.forms.map(({formId, formCtxtId, data}) => ({formId, formCtxtId, data: util.clone(data)})));
    },
    updateValues(value) {
      if (this.loading || this.error) return;
      for (const form of this.forms) {
        const incoming = (value || []).find(item => item.formCtxtId == form.formCtxtId);
        if (!incoming) continue;
        const data = {...form.data, ...util.clone(incoming.data || {})};
        if (JSON.stringify(data) !== JSON.stringify(form.data)) form.data = data;
      }
    },
    async getValues() {
      await this.ready;
      await this.$nextTick();
      if (this.error || this.loading) return null;
      return this.forms.map(({formId, formCtxtId, data}) => ({formId, formCtxtId, data: util.clone(data)}));
    },
    async validate() {
      await this.ready; await this.$nextTick();
      if (this.error || this.loading) return false;
      let valid = true;
      for (const form of this.forms) {
        const refs = this.$refs['form-' + form.formCtxtId];
        for (const ref of Array.isArray(refs) ? refs : refs ? [refs] : []) valid = ref.validate() && valid;
      }
      this.publish(); return valid;
    }
  }
};
</script>
<style scoped>
.system-event-fields.embedded > :deep(form) { width: 100%; margin: 0; }
</style>
