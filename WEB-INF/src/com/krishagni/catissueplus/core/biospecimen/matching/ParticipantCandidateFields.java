package com.krishagni.catissueplus.core.biospecimen.matching;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import com.krishagni.catissueplus.core.biospecimen.domain.factory.ParticipantErrorCode;
import com.krishagni.catissueplus.core.common.errors.OpenSpecimenException;

public final class ParticipantCandidateFields {
  public static final Set<String> SUPPORTED = Set.of(
    "cpr.participant.empi", "cpr.participant.uid", "cpr.participant.pmis",
    "cpr.participant.firstName", "cpr.participant.middleName", "cpr.participant.lastName",
    "cpr.participant.birthDate", "cpr.registrationDate", "cpr.participant.emailAddress",
    "cpr.participant.phoneNumber", "cpr.participant.gender");
  public static final List<String> DEFAULTS = List.of("cpr.participant.empi", "cpr.participant.uid",
    "cpr.participant.pmis", "cpr.participant.lastName", "cpr.participant.birthDate");

  private ParticipantCandidateFields() { }

  public static List<String> resolve(Map<String, Object> dictionary) {
    Set<String> visible = new LinkedHashSet<>();
    Set<String> marked = new LinkedHashSet<>();
    Object fields = dictionary.get("fields");
    if (fields instanceof List<?> list) {
      for (Object item : list) {
        if (!(item instanceof Map<?, ?> field) || !(field.get("name") instanceof String name)) continue;
        if (!SUPPORTED.contains(name)) continue;
        visible.add(name);
        if (Boolean.TRUE.equals(field.get("lookupParticipant")) || Boolean.TRUE.equals(field.get("participantLookup"))) marked.add(name);
      }
    }
    List<String> selected = new ArrayList<>();
    if (dictionary.get("candidateLookupFields") instanceof List<?> configured) {
      for (Object field : configured) if (field instanceof String name && SUPPORTED.contains(name)) selected.add(name);
    } else {
      selected.addAll(marked.isEmpty() ? DEFAULTS : marked);
    }
    // A protocol dictionary with participant fields is authoritative; omitted fields stay hidden.
    boolean hasParticipantFields = fields instanceof List<?> list && list.stream().anyMatch(item ->
      item instanceof Map<?, ?> field && field.get("name") instanceof String name && name.startsWith("cpr."));
    return selected.stream().filter(name -> !hasParticipantFields || visible.contains(name)).distinct().toList();
  }

  public static Map<String, Object> validate(Map<String, Object> input, List<String> allowed) {
    if (input == null || input.size() > SUPPORTED.size()) throw invalid();
    Map<String, Object> result = new LinkedHashMap<>();
    for (var entry : input.entrySet()) {
      String field = entry.getKey();
      if (!allowed.contains(field) || !SUPPORTED.contains(field)) throw invalid();
      Object value = entry.getValue();
      if (value == null) continue;
      if (field.equals("cpr.participant.pmis")) {
        if (!(value instanceof List<?> pmis) || pmis.size() > 10) throw invalid();
        List<Map<String, String>> valid = new ArrayList<>();
        for (Object pmi : pmis) {
          if (!(pmi instanceof Map<?, ?> map)) throw invalid();
          String site = map.get("siteName") instanceof String text ? text.trim() : "";
          String mrn = map.get("mrn") instanceof String text ? text.trim() : "";
          if (site.isEmpty() && mrn.isEmpty()) continue;
          if (site.isEmpty() || mrn.isEmpty() || site.length() > 255 || mrn.length() > 255) throw invalid();
          valid.add(Map.of("siteName", site, "mrn", mrn));
        }
        if (!valid.isEmpty()) result.put(field, valid);
        continue;
      }
      if (!(value instanceof String text)) throw invalid();
      text = text.trim();
      if (StringUtils.isBlank(text)) continue;
      if (text.length() > 255) throw invalid();
      if (field.equals("cpr.participant.birthDate") || field.equals("cpr.registrationDate")) {
        try { LocalDate.parse(text); } catch (RuntimeException error) { throw invalid(); }
      }
      result.put(field, text);
    }
    if (result.isEmpty()) throw invalid();
    return result;
  }

  private static OpenSpecimenException invalid() {
    return OpenSpecimenException.userError(ParticipantErrorCode.INVALID_CANDIDATE_SEARCH);
  }
}
