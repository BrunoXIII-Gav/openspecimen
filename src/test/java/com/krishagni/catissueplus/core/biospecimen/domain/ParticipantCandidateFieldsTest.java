package com.krishagni.catissueplus.core.biospecimen.domain;

import java.util.List;
import java.util.Map;
import org.junit.Test;
import com.krishagni.catissueplus.core.biospecimen.matching.ParticipantCandidateFields;
import com.krishagni.catissueplus.core.biospecimen.domain.factory.ParticipantErrorCode;
import com.krishagni.catissueplus.core.common.errors.OpenSpecimenException;
import static org.junit.Assert.*;

public class ParticipantCandidateFieldsTest {
  private static final String LAST = "cpr.participant.lastName", DOB = "cpr.participant.birthDate";

  @Test public void explicitChoicesRespectVisibleFieldsAndEmptyConfiguration() {
    var fields = List.of(Map.of("name", LAST), Map.of("name", DOB));
    assertEquals(List.of(LAST, DOB), ParticipantCandidateFields.resolve(Map.of("fields", fields)));
    assertEquals(List.of(), ParticipantCandidateFields.resolve(Map.of("fields", fields, "candidateLookupFields", List.of())));
    assertEquals(List.of(DOB), ParticipantCandidateFields.resolve(Map.of("fields", fields, "candidateLookupFields", List.of("cpr.participant.empi", DOB))));
    assertEquals(List.of(LAST), ParticipantCandidateFields.resolve(Map.of("fields", List.of(Map.of("name",LAST,"participantLookup",true),Map.of("name",DOB)))));
  }

  @Test public void lastNameAndBirthDateCanEachBeUsedAloneOrTogether() {
    var allowed = List.of(LAST,DOB);
    assertEquals(Map.of(LAST,"Palacios"), ParticipantCandidateFields.validate(Map.of(LAST," Palacios ",DOB," "),allowed));
    assertEquals(Map.of(DOB,"1994-03-03"),ParticipantCandidateFields.validate(Map.of(DOB,"1994-03-03"),allowed));
    assertEquals(2,ParticipantCandidateFields.validate(Map.of(LAST,"Palacios",DOB,"1994-03-03"),allowed).size());
  }

  @Test public void unknownUnconfiguredEmptyOrMalformedFiltersCannotRunABroadQuery() {
    for (var input : List.<Map<String,Object>>of(Map.of(),Map.of(LAST," "),Map.of("cpr.participant.empi","NRC-1"),
      Map.of("sql","1=1"),Map.of(DOB,"1994-02-30"),Map.of(DOB,"1994-03-03T00:00:00Z"),Map.of(LAST,42))) {
      var error=assertThrows(OpenSpecimenException.class,()->ParticipantCandidateFields.validate(input,List.of(LAST,DOB)));
      assertTrue(error.containsError(ParticipantErrorCode.INVALID_CANDIDATE_SEARCH));
    }
    assertThrows(OpenSpecimenException.class,()->ParticipantCandidateFields.validate(Map.of("cpr.participant.pmis",List.of(Map.of("mrn","123"))),List.of("cpr.participant.pmis")));
  }
}
