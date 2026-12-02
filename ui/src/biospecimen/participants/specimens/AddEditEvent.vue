<template>
  <os-page>
    <os-page-head>
      <template #breadcrumb>
        <os-breadcrumb :items="bcrumb" />
      </template>

      <span>
        <h3>
          <span v-show="!recordId" v-t="'specimens.add_event'">Add Event</span>
          <span v-show="!!recordId" v-t="'specimens.update_event'">Update Event</span>
          <span>: </span>
          <span v-show="recordId == 'SpecimenCollectionEvent'" v-t="'specimens.collection_event'" />
          <span v-show="recordId == 'SpecimenReceivedEvent'" v-t="'specimens.received_event'" />
          <span v-show="+formId > 0">{{ctx.formDef.caption}}</span>
        </h3>
      </span>
    </os-page-head>

    <os-page-body>
      <os-message type="error" v-if="ctx.accessChecked && !ctx.eventAllowed">{{ $t('roles.content.denied') }}</os-message>
      <template v-if="ctx.eventAllowed">
      <os-form ref="eventForm" :schema="eventSchema" :data="eventCtx"
        v-if="recordId == 'SpecimenCollectionEvent' || recordId == 'SpecimenReceivedEvent'">
        <template #static-fields>
          <SystemEventFields embedded ref="eventFields" :cp-id="ctx.cp.id" :specimen-id="specimen.id" :event="recordId"
            v-model="eventCtx.additionalForms" />
        </template>
        <div>
          <os-button primary :label="$t('common.buttons.update')" @click="updateSpecimen" />
          <os-button text :label="$t('common.buttons.cancel')" @click="eventCancelled" />
        </div>
      </os-form>

      <os-addedit-form-record :entity="specimen" :form-def="ctx.formDef" :form-id="formId"
        :form-ctxt-id="formCtxtId" :record-id="recordId" :hide-panel="true"
        @saved="eventSaved" @cancelled="eventCancelled" v-else />
      </template>
    </os-page-body>
  </os-page>
</template>

<script>

import SystemEventFields from '@/biospecimen/components/SystemEventFields.vue';
import alertsSvc  from '@/common/services/Alerts.js';
import contentSvc from '@/common/services/ProtocolContent.js';
import cpSvc      from '@/biospecimen/services/CollectionProtocol.js';
import formSvc    from '@/forms/services/Form.js';
import routerSvc  from '@/common/services/Router.js';
import settingSvc from '@/common/services/Setting.js';
import spmnSvc    from '@/biospecimen/services/Specimen.js';
import specimenDisplay from '@/biospecimen/services/SpecimenDisplay.js';
import util       from '@/common/services/Util.js';

export default {
  components: {SystemEventFields},
  props: ['cpr', 'visit', 'specimen', 'formId', 'formCtxtId', 'recordId'],

  inject: ['cpViewCtx'],

  data() {
    const cp = this.cpViewCtx.getCp();
    return {
      ctx: {
        cp,

        formDef: {},
        accessChecked: false,
        eventAllowed: false,
        receivedEventFields: null
      },

      eventCtx: { wasReceived: false, allowSpmnRelabeling: false }
    };
  },

  async created() {
    const access = await contentSvc.getAccess(this.ctx.cp.id);
    const key = this.recordId == 'SpecimenCollectionEvent' ? 'collection' :
      this.recordId == 'SpecimenReceivedEvent' ? 'receipt' : 'form:' + this.formId;
    this.ctx.eventAllowed = contentSvc.allows(access, key);
    this.ctx.accessChecked = true;
    if (!this.ctx.eventAllowed) return;
    if (+this.formId > 0) {
      this.ctx.formDef = await formSvc.getDefinition(this.formId);
    }

    const {receivedEvent: re} = this.specimen || {};
    const [settings, receivedEventFields] = await Promise.all([
      settingSvc.getSetting('administrative', 'allow_spmn_relabeling'),
      this.cpViewCtx.getSpecimenDict(true, 'New')
    ]);
    this.ctx.receivedEventFields = receivedEventFields;
    this.eventCtx = {
      wasReceived: re && re.receivedQuality && re.receivedQuality != 'To be Received',
      allowSpmnRelabeling: util.isTrue(settings[0].value),
      specimen: util.clone(this.specimen)
    };
  },

  computed: {
    bcrumb: function() {
      const cp = this.ctx.cp;
      if (!cp) {
        return [];
      }

      const {cpId, cprId, visitId, eventId, id: specimenId} = this.specimen;
      const bcrumb = [
        {
          url: routerSvc.getUrl('ParticipantsList', {cpId, cprId: -1}),
          label: cp.shortTitle
        }
      ];

      if (!cp.specimenCentric) {
        bcrumb.push(
          {
            url: routerSvc.getUrl('ParticipantsListItemDetail.Overview', {cpId, cprId}),
            label: this.cpr.ppid
          }
        );

        bcrumb.push(
          {
            url: routerSvc.getUrl('ParticipantsListItemVisitDetail.Overview', {cpId, cprId, visitId, eventId}),
            label: cpSvc.getEventDescription(this.visit)
          }
        );
      }

      bcrumb.push(
        {
          url: routerSvc.getUrl('ParticipantsListItemSpecimenDetail.Overview', {cpId, cprId, visitId, eventId, specimenId}),
          label: specimenDisplay.label(this.specimen)
        }
      );

      return bcrumb;
    },

    eventSchema: function() {
      if (this.recordId == 'SpecimenCollectionEvent') {
        return spmnSvc.getCollectionEventAddEditFs();
      } else if (this.recordId == 'SpecimenReceivedEvent') {
        if (!this.ctx.receivedEventFields) {
          return {rows: []};
        }

        return spmnSvc.getReceivedEventAddEditFs(this.ctx.receivedEventFields);
      }

      return {rows: []};
    }
  },

  methods: {
    updateSpecimen: async function() {
      if (!this.$refs.eventForm.validate() || !await this.$refs.eventFields.validate()) {
        return;
      }

      const {id, collectionEvent, receivedEvent} = util.clone(this.eventCtx.specimen);

      let msgKey = '';
      let toSave = null;
      if (this.recordId == 'SpecimenCollectionEvent') {
        msgKey = 'specimens.coll_event_saved';
        toSave = {id, collectionEvent};
      } else {
        msgKey = 'specimens.recv_event_saved';
        toSave = {id, receivedEvent};
      }

      (toSave.collectionEvent || toSave.receivedEvent).additionalForms = this.eventCtx.additionalForms;
      spmnSvc.saveOrUpdate(toSave).then(
        saved => {
          alertsSvc.success({code: msgKey});
          this._navToOverview(saved);
        }
      );
    },

    eventSaved: function() {
      alertsSvc.success({code: 'specimens.event_saved', args: {eventName: this.ctx.formDef.caption}});
      this._navToOverview(this.specimen);
    },

    eventCancelled: function() {
      this._navToOverview(this.specimen);
    },

    _navToOverview: function({cpId, cprId, visitId, id: specimenId}) {
      if (specimenId > 0) {
        routerSvc.goto('ParticipantsListItemSpecimenDetail.Overview', {cpId, cprId, visitId, specimenId});
      } else {
        routerSvc.back();
      }
    }
  }
}
</script>
