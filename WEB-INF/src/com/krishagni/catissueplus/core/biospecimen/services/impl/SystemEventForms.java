package com.krishagni.catissueplus.core.biospecimen.services.impl;

import java.util.List;
import com.krishagni.catissueplus.core.common.errors.CommonErrorCode;
import com.krishagni.catissueplus.core.common.errors.OpenSpecimenException;

/** Stable names identify event destinations, independently of deployment-specific form IDs. */
public final class SystemEventForms {
	public static final String PREFIX = "SpecimenEvent-";
	public static final String COLLECTION = "SpecimenCollectionEvent", RECEIPT = "SpecimenReceivedEvent", PROCESSING = "SpecimenChildrenEvent";
	public static final List<String> EVENTS = List.of(COLLECTION, RECEIPT, PROCESSING, "SpecimenDisposalEvent",
		"SpecimenTransferEvent", "SpecimenShipmentShippedEvent", "SpecimenShipmentReceivedEvent", "SpecimenDistributedEvent",
		"SpecimenPooledEvent", "SpecimenReturnEvent", "SpecimenReservedEvent", "SpecimenReservationCancelledEvent",
		"ContainerTransferEvent", "SpecimenDeleteEvent", "SpecimenUndeleteEvent");
	private SystemEventForms() { }
	public static String type(String event) { validate(event); return PREFIX + event; }
	public static boolean isExtension(String type) { return type != null && type.startsWith(PREFIX); }
	public static String event(String type) { String event = type.substring(PREFIX.length()); validate(event); return event; }
	public static void validate(String event) {
		if (event == null || !EVENTS.contains(event)) throw OpenSpecimenException.userError(CommonErrorCode.INVALID_INPUT, "system event");
	}
}
