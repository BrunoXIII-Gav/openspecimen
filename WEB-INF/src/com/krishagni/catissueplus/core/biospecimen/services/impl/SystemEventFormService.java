package com.krishagni.catissueplus.core.biospecimen.services.impl;

import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import com.krishagni.catissueplus.core.biospecimen.domain.Specimen;
import com.krishagni.catissueplus.core.biospecimen.events.SpecimenFormRecordDetail;
import com.krishagni.catissueplus.core.biospecimen.repository.DaoFactory;
import com.krishagni.catissueplus.core.common.PlusTransactional;
import com.krishagni.catissueplus.core.common.access.AccessCtrlMgr;
import com.krishagni.catissueplus.core.common.access.ProtocolContentAccess;
import com.krishagni.catissueplus.core.common.errors.CommonErrorCode;
import com.krishagni.catissueplus.core.common.errors.OpenSpecimenException;
import com.krishagni.catissueplus.core.common.events.RequestEvent;
import com.krishagni.catissueplus.core.de.events.*;
import com.krishagni.catissueplus.core.de.repository.FormDao;
import com.krishagni.catissueplus.core.de.services.FormService;
import com.krishagni.rbac.common.errors.RbacErrorCode;
import edu.common.dynamicextensions.domain.nui.Container;
import edu.common.dynamicextensions.napi.FormData;
import krishagni.catissueplus.beans.FormContextBean;
import krishagni.catissueplus.beans.FormRecordEntryBean;

@Service
public class SystemEventFormService {
	@Autowired private FormDao formDao;
	@Autowired private DaoFactory daoFactory;
	@Autowired @Lazy private FormService formSvc;

	@PlusTransactional
	public List<Map<String, String>> events() {
		AccessCtrlMgr.getInstance().ensureFormUpdateRights();
		return formDao.getFormContexts(-1L, "SpecimenEvent").stream().filter(FormCtxtSummary::isSysForm)
			.map(form -> formDao.getFormById(form.getFormId())).filter(form -> form != null && SystemEventForms.EVENTS.contains(form.getName()))
			.map(form -> Map.of("name", form.getName(), "caption", form.getCaption())).toList();
	}

	@PlusTransactional
	public List<String> applicableEvents(Long cpId) {
		if (cpId == null || cpId <= 0) invalid();
		var sites = AccessCtrlMgr.getInstance().getReadAccessSpecimenSiteCps(cpId);
		if (sites != null && sites.isEmpty()) denied();
		return SystemEventForms.EVENTS.stream().filter(event -> !forms(cpId, event).isEmpty()).toList();
	}

	@PlusTransactional
	public List<Map<String, Object>> load(Long cpId, String event, Long specimenId, Long eventId) {
		SystemEventForms.validate(event);
		Specimen specimen = null;
		if (specimenId != null && specimenId > 0) {
			specimen = daoFactory.getSpecimenDao().getById(specimenId);
			if (specimen == null || !Objects.equals(cpId, specimen.getCollectionProtocol().getId())) denied();
			AccessCtrlMgr.getInstance().ensureReadSpecimenRights(specimen);
			if (eventId != null && eventId > 0) checkEvent(specimen, event, eventId);
		} else {
			if (cpId == null || cpId <= 0) invalid();
			var sites = AccessCtrlMgr.getInstance().getReadAccessSpecimenSiteCps(cpId);
			if (sites != null && sites.isEmpty()) denied();
		}
		List<Map<String, Object>> result = new ArrayList<>();
		for (var form : forms(cpId, event)) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("formId", form.getFormId()); row.put("formCtxtId", form.getFormCtxtId()); row.put("caption", form.getFormCaption());
			if (specimen != null) {
				var entry = entry(form.getFormCtxtId(), specimen.getId(), eventId == null ? 0L : eventId);
				if (entry != null) {
					FormRecordCriteria criteria = new FormRecordCriteria(); criteria.setFormId(form.getFormId()); criteria.setRecordId(entry.getRecordId());
					var response = formSvc.getFormData(RequestEvent.wrap(criteria)); response.throwErrorIfUnsuccessful();
					row.put("data", response.getPayload().getFormData().getFieldNameValueMap(false));
				}
			}
			result.add(row);
		}
		return result;
	}

	public List<FormCtxtSummary> forms(Long cpId, String event) {
		String type = SystemEventForms.type(event);

		Map<Long, FormCtxtSummary> forms = new LinkedHashMap<>();
		for (long scope : new long[] {-1L, cpId}) {
			for (var form : formDao.getFormContexts(scope, type)) {
				var definition = formDao.getFormById(form.getFormId());
				if (definition == null || definition.getDeletedOn() != null) continue;
				form.setFormName(definition.getName()); form.setFormCaption(definition.getCaption());
				if (ProtocolContentAccess.getInstance().isAllowed(cpId, ProtocolContentAccess.formKey(form.getFormId(), definition.getName()), "SpecimenEvent")) forms.put(form.getFormId(), form);
			}
		}
		if (forms.isEmpty()) return List.of();
		var systemForm = formDao.getFormByName(event);
		if (systemForm == null) invalid();
		if (!ProtocolContentAccess.getInstance().isAllowed(cpId, ProtocolContentAccess.formKey(systemForm.getId(), event), "SpecimenEvent")) return List.of();
		return new ArrayList<>(forms.values());
	}

	/** Runs inside the operation's transaction; omitted or hidden fields never erase saved records. */
	public void save(Specimen specimen, String event, Long eventId, List<SpecimenFormRecordDetail> inputs) {
		List<FormCtxtSummary> forms = forms(specimen.getCollectionProtocol().getId(), event);
		if (forms.isEmpty() && (inputs == null || inputs.isEmpty())) return;
		AccessCtrlMgr.getInstance().ensureCreateOrUpdateSpecimenRights(specimen);
		daoFactory.getSpecimenDao().lockForQuantityUpdate(specimen);
		checkEvent(specimen, event, eventId);
		Map<Long, SpecimenFormRecordDetail> supplied = new HashMap<>();
		for (var input : inputs == null ? List.<SpecimenFormRecordDetail>of() : inputs) {
			if (input == null || input.getFormCtxtId() == null || supplied.put(input.getFormCtxtId(), input) != null) invalid();
			if (forms.stream().noneMatch(form -> form.getFormCtxtId().equals(input.getFormCtxtId()) && form.getFormId().equals(input.getFormId()))) denied();
		}
		for (var form : forms) {
			var existing = entry(form.getFormCtxtId(), specimen.getId(), eventId);
			var input = supplied.get(form.getFormCtxtId());
			if (input == null && existing != null) continue;
			Map<String, Object> data = new HashMap<>(input == null || input.getData() == null ? Map.of() : input.getData());
			data.remove("id"); data.remove("recordId"); data.remove("appData");
			Map<String, Object> app = new HashMap<>();
			app.put("objectId", specimen.getId()); app.put("formCtxtId", form.getFormCtxtId()); app.put("formStatus", "COMPLETE"); app.put("systemEventId", eventId);
			data.put("appData", app);
			FormData record = FormData.getFormData(getForm(form.getFormId()), data);
			if (existing != null) record.setRecordId(existing.getRecordId());
			formSvc.saveBulkFormData(RequestEvent.wrap(List.of(record))).throwErrorIfUnsuccessful();
		}
	}

	/** Also protects direct dynamic-form API calls, not only the specimen screens. */
	public void validateWrite(FormContextBean context, Long specimenId, Long eventId, Long recordId) {
		String event = SystemEventForms.event(context.getEntityType());
		Specimen specimen = daoFactory.getSpecimenDao().getById(specimenId);
		if (specimen == null || context.isSysForm() || context.getEntityId() != null || context.getDeletedOn() != null || eventId == null ||
			(!Objects.equals(context.getCpId(), -1L) && !Objects.equals(context.getCpId(), specimen.getCollectionProtocol().getId()))) denied();
		AccessCtrlMgr.getInstance().ensureCreateOrUpdateSpecimenRights(specimen);
		daoFactory.getSpecimenDao().lockForQuantityUpdate(specimen);
		if (forms(specimen.getCollectionProtocol().getId(), event).stream().noneMatch(form -> Objects.equals(form.getFormCtxtId(), context.getId()))) denied();
		if (formDao.isSystemForm(context.getContainerId())) denied();
		checkEvent(specimen, event, eventId);
		var existing = entry(context.getId(), specimenId, eventId);
		if ((existing == null && recordId != null) || (existing != null && !Objects.equals(existing.getRecordId(), recordId))) denied();
	}

	public List<SpecimenFormRecordDetail> inputs(Object value) {
		if (value == null) return List.of();
		return new com.fasterxml.jackson.databind.ObjectMapper().convertValue(value,
			new com.fasterxml.jackson.core.type.TypeReference<List<SpecimenFormRecordDetail>>() {});
	}

	@PlusTransactional
	public boolean update(Long cpId, String event, Long specimenId, Long eventId, List<SpecimenFormRecordDetail> input) {
		Specimen specimen = daoFactory.getSpecimenDao().getById(specimenId);
		if (specimen == null || !Objects.equals(cpId, specimen.getCollectionProtocol().getId())) denied();
		save(specimen, event, eventId, input);
		return true;
	}

	private void checkEvent(Specimen specimen, String event, Long eventId) {
		SystemEventForms.validate(event);
		if (eventId == null || eventId < 0) invalid();
		if (eventId == 0) {
			if (SystemEventForms.COLLECTION.equals(event) && specimen.isPrimary() && specimen.isCollected()) return;
			if (SystemEventForms.RECEIPT.equals(event) && specimen.isPrimary() && specimen.isReceived()) return;
			if (SystemEventForms.PROCESSING.equals(event) && !specimen.isPrimary() && specimen.isCollected() && specimen.getParentEvent() != null) return;
			invalid();
		}
		var form = formDao.getFormByName(event);
		if (form == null) invalid();
		Long context = formDao.getFormCtxtId(form.getId(), "SpecimenEvent", -1L);
		if (context == null || formDao.getRecordEntry(context, specimen.getId(), eventId) == null) denied();
	}
	private FormRecordEntryBean entry(Long context, Long specimen, Long event) {
		return formDao.getSystemEventRecords(context, specimen, event).stream()
			.filter(record -> record.getActivityStatus() == FormRecordEntryBean.Status.ACTIVE).findFirst().orElse(null);
	}
	protected Container getForm(Long id) { return Container.getContainer(id); }
	private static void invalid() { throw OpenSpecimenException.userError(CommonErrorCode.INVALID_INPUT, "system event forms"); }
	private static void denied() { throw OpenSpecimenException.userError(RbacErrorCode.ACCESS_DENIED); }
}
