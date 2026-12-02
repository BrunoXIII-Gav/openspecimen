package com.krishagni.catissueplus.rest.controller;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import com.krishagni.catissueplus.core.biospecimen.events.SpecimenReceiptInput;
import com.krishagni.catissueplus.core.biospecimen.events.SpecimenMatrixInput;
import com.krishagni.catissueplus.core.biospecimen.services.impl.SpecimenWorkflowService;
import com.krishagni.catissueplus.core.common.events.ResponseEvent;

@Controller
@RequestMapping("/specimens")
public class SpecimenWorkflowController {
	@Autowired private SpecimenWorkflowService service;
	@Autowired private com.krishagni.catissueplus.core.biospecimen.services.impl.SystemEventFormService eventForms;
	@GetMapping("/system-event-form-events") @ResponseBody
	public List<String> eventFormsEvents(@RequestParam("cpId") Long cpId) { return eventForms.applicableEvents(cpId); }
	@GetMapping("/system-events") @ResponseBody
	public List<Map<String, String>> systemEvents() { return eventForms.events(); }
	@GetMapping("/system-event-forms") @ResponseBody
	public List<Map<String, Object>> eventForms(@RequestParam("cpId") Long cpId, @RequestParam("event") String event,
		@RequestParam(value="specimenId", required=false) Long specimenId, @RequestParam(value="eventId", defaultValue="0") Long eventId) {
		return eventForms.load(cpId, event, specimenId, eventId);
	}
	@PutMapping("/{id}/system-event-forms") @ResponseBody
	public boolean updateEventForms(@PathVariable("id") Long id, @RequestParam("cpId") Long cpId, @RequestParam("event") String event,
		@RequestParam("eventId") Long eventId, @RequestBody List<com.krishagni.catissueplus.core.biospecimen.events.SpecimenFormRecordDetail> data) {
		return eventForms.update(cpId, event, id, eventId, data);
	}
	@Autowired private com.krishagni.catissueplus.core.biospecimen.services.impl.SpecimenProcessingService processing;
	@GetMapping("/processing-forms") @ResponseBody
	public List<com.krishagni.catissueplus.core.de.events.FormCtxtSummary> processingForms(@RequestParam("cpId") Long cpId) {
		return processing.getForms(cpId);
	}
	@GetMapping("/{id}/authorized-context") @ResponseBody
	public Map<String, Object> context(@PathVariable("id") Long id) { return ResponseEvent.unwrap(service.getContext(id)); }
	@GetMapping("/matrix-context") @ResponseBody
	public Map<String, Object> matrixContext(@RequestParam("cpId") Long cpId, @RequestParam("visitId") Long visitId) {
		return ResponseEvent.unwrap(service.getMatrixContext(cpId, visitId));
	}
	@PostMapping("/matrix") @ResponseBody
	public Boolean saveMatrix(@RequestBody SpecimenMatrixInput input) { return ResponseEvent.unwrap(service.saveMatrix(input)); }
	@GetMapping("/pending-receipt") @ResponseBody
	public Map<String, Object> pending(@RequestParam("cpId") Long cpId,
		@RequestParam(value="visitId", required=false) Long visitId, @RequestParam(value="ids", required=false) List<Long> ids) {
		return ResponseEvent.unwrap(service.getReceiptMatrix(cpId, visitId, ids));
	}
	@PutMapping("/receive") @ResponseBody
	public List<Long> receive(@RequestBody List<SpecimenReceiptInput> specimens) { return ResponseEvent.unwrap(service.receive(specimens)); }
}
