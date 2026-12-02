
<template>
  <os-panel :class="hidePanel && 'hide-panel'">
    <template #header>
      <span>{{ctx.formDef && ctx.formDef.caption}}</span>
    </template>

    <os-form ref="deForm" :schema="ctx.formSchema" :data="ctx.record"
      :reference-prefix="'form-edit-' + formId + '-' + entity.id" @input="handleChange($event)">
      <template #static-fields>
        <os-field-references v-if="fieldReferenceContext" v-bind="fieldReferenceContext" :target-form-id="formId"
          :target-prefix="'form-edit-' + formId + '-' + entity.id" />
        <SystemEventFields embedded v-if="systemEvent" ref="eventFields" :cp-id="entity.cpId" :specimen-id="entity.id"
          :event="systemEvent" :event-id="recordId" v-model="ctx.additionalForms" />
      </template>
      <os-button primary :label="$t('common.buttons.save')"   @click="saveRecord(false)" />
      <os-button primary :label="$t('common.buttons.save_draft')" @click="saveRecord(false, true)" v-if="showDraft" />
      <os-button primary :label="$t('common.buttons.save_n_next')"  @click="saveRecord(true)" v-if="showNext" />
      <os-button text    :label="$t('common.buttons.cancel')" @click="cancel" />
    </os-form>
  </os-panel>
</template>

<script>

import {systemEventNames} from '@/biospecimen/services/system-event-names.mjs';
import SystemEventFields from '@/biospecimen/components/SystemEventFields.vue';
import http from '@/common/services/HttpClient.js';
import formUtil  from '@/common/services/FormUtil.js';
import formSvc   from '@/forms/services/Form.js';
import FieldReferences from '@/biospecimen/components/FieldReferences.vue';

export default {
  components: {'os-field-references': FieldReferences, SystemEventFields},
  props: [
    'entity',
    'formId',
    'formCtxtId',
    'formDef',
    'recordId',
    'hidePanel',
    'showNext',
    'showDraft',
    'fieldReferenceContext'
  ],

  emits: ['saved', 'cancelled'],

  data() {
    return {
      ctx: {
        formSchema: { rows: [] },

        record: { },
      }
    };
  },

  created() {
    this._loadForm();
    this._loadRecord();
  },

  watch: {
    formId: function(newVal, oldVal) {
      if (newVal != oldVal) {
        this._loadForm();
      }
    },

    recordId: function(newVal, oldVal) {
      if (newVal != oldVal) {
        this._loadRecord();
      }
    },

    formDef: function(newVal, oldVal) {
      if (newVal != oldVal) {
        this._loadForm();
      }
    }
  }, 

  computed: {
    immutableSystemEvent() {
      return this.systemEvent && this.recordId && !['SpecimenDisposalEvent', 'SpecimenTransferEvent'].includes(this.systemEvent);
    },
    systemEvent() {
      const name = this.ctx.formDef?.name;
      return this.entity?.cpId && this.entity?.id && systemEventNames.includes(name) ? name : null;
    }
  },
  methods: {
    _loadForm: async function() {
      let formDef = this.formDef;
      if (!formDef) {
        formDef = await formSvc.getDefinition(this.formId);
      }

      const { schema, defaultValues } = formUtil.fromDeToStdSchema(formDef);
      if (this.recordId && systemEventNames.includes(formDef.name) && !['SpecimenDisposalEvent', 'SpecimenTransferEvent'].includes(formDef.name)) {
        schema.rows.forEach(row => row.fields.forEach(field => {field.readOnly = true;}));
      }
      this.ctx.formSchema = schema;
      this.defaultValues  = defaultValues;
      this.ctx.formDef    = formDef;
      if (!this.recordId) {
        this.ctx.record = defaultValues;
      }
    },

    _loadRecord: async function() {
      if (this.recordId) {
        this.ctx.record = await formSvc.getRecord({formId: this.formId, recordId: this.recordId});
      } else {
        this.ctx.record = this.defaultValues;
      }
    },
      
    handleChange: function(/* event */) {
      // console.log(event);
    },

    saveRecord: async function(next, saveAsDraft) {
      if (!saveAsDraft && !this.immutableSystemEvent && !this.$refs.deForm.validate()) {
        return;
      }

      if (this.$refs.eventFields && !await this.$refs.eventFields.validate()) return;
      // Built-in immutable events keep their original data; only their attached fields are edited.
      if (this.immutableSystemEvent) {
        await http.put('specimens/' + this.entity.id + '/system-event-forms', this.ctx.additionalForms || [],
          {cpId: this.entity.cpId, event: this.systemEvent, eventId: this.recordId});
        this.$emit('saved', {nextForm: next}); return;
      }
      let formStatus = saveAsDraft ? 'DRAFT' : 'COMPLETE';
      let formData = this.ctx.record;
      formData.appData = {objectId: +this.entity.id, formCtxtId: +this.formCtxtId, formId: +this.formId, formStatus};
      if (this.systemEvent) formData.appData.additionalForms = this.ctx.additionalForms || [];
      formSvc.saveOrUpdateRecord(formData).then(
        (savedData) => {
          savedData.nextForm = next;
          this.$emit('saved', savedData);
        }
      );
    },

    cancel: function() {
      this.$emit('cancelled');
    }
  }
}
</script>

<style scoped>
.hide-panel :deep(.p-panel-header) {
  display: none;
}

.hide-panel :deep(.p-panel-content) {
  border: 0;
}
</style>
