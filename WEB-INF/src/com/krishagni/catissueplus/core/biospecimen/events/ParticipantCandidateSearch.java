package com.krishagni.catissueplus.core.biospecimen.events;

import java.util.LinkedHashMap;
import java.util.Map;

public class ParticipantCandidateSearch {
  public static final int PAGE_SIZE = 15;
  private Long cpId;
  private int startAt;
  private Map<String, Object> filters = new LinkedHashMap<>();

  public Long getCpId() { return cpId; }
  public void setCpId(Long cpId) { this.cpId = cpId; }
  public int getStartAt() { return startAt; }
  public void setStartAt(int startAt) { this.startAt = startAt; }
  public Map<String, Object> getFilters() { return filters; }
  public void setFilters(Map<String, Object> filters) { this.filters = filters; }
}
