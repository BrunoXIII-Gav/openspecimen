package com.krishagni.catissueplus.core.biospecimen.events;

import java.util.List;

public record ParticipantCandidatePage(List<MatchedParticipant> candidates, int startAt, int pageSize, boolean haveMore) { }
