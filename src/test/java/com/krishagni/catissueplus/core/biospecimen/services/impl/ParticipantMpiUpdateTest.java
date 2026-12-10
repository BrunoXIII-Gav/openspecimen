package com.krishagni.catissueplus.core.biospecimen.services.impl;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;
import org.hibernate.envers.RevisionType;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.krishagni.catissueplus.core.administrative.domain.Site;
import com.krishagni.catissueplus.core.administrative.domain.User;
import com.krishagni.catissueplus.core.audit.domain.Revision;
import com.krishagni.catissueplus.core.audit.services.impl.EntityRevisionListenerImpl;
import com.krishagni.catissueplus.core.biospecimen.ConfigParams;
import com.krishagni.catissueplus.core.biospecimen.domain.CollectionProtocol;
import com.krishagni.catissueplus.core.biospecimen.domain.CollectionProtocolRegistration;
import com.krishagni.catissueplus.core.biospecimen.domain.CollectionProtocolSite;
import com.krishagni.catissueplus.core.biospecimen.domain.Participant;
import com.krishagni.catissueplus.core.biospecimen.domain.Specimen;
import com.krishagni.catissueplus.core.biospecimen.domain.Visit;
import com.krishagni.catissueplus.core.biospecimen.domain.factory.ParticipantErrorCode;
import com.krishagni.catissueplus.core.biospecimen.print.SpecimenMpiPrintToken;
import com.krishagni.catissueplus.core.biospecimen.repository.DaoFactory;
import com.krishagni.catissueplus.core.biospecimen.repository.ParticipantDao;
import com.krishagni.catissueplus.core.common.access.AccessCtrlMgr;
import com.krishagni.catissueplus.core.common.errors.OpenSpecimenException;
import com.krishagni.catissueplus.core.common.repository.UniqueIdGenerator;
import com.krishagni.catissueplus.core.common.service.ConfigurationService;
import com.krishagni.catissueplus.core.common.service.impl.DefaultMpiGenerator;
import com.krishagni.catissueplus.core.common.util.AuthUtil;
import com.krishagni.catissueplus.core.common.util.ConfigUtil;
import com.krishagni.rbac.common.errors.RbacErrorCode;
import com.krishagni.rbac.domain.SubjectAccess;
import com.krishagni.rbac.repository.SubjectDao;

import static org.junit.Assert.*;

public class ParticipantMpiUpdateTest {

	private final ParticipantServiceImpl service = new ParticipantServiceImpl();
	private final List<Participant> participants = new ArrayList<>();
	private final List<Participant> saved = new ArrayList<>();
	private final List<String> checkedOperations = new ArrayList<>();
	private final AtomicLong sequence = new AtomicLong(0);
	private final CollectionProtocolRegistration registration = new CollectionProtocolRegistration();
	private final Participant existing = participant(45L, "NRC-0010");
	private String grantedOperation = "Update";
	private boolean automatic = true;
	private DaoFactory daos;
	private AccessCtrlMgr access;
	private Object previousAccess, previousRbac, previousBiospecimen, previousConfig;

	@Before
	public void setup() throws Exception {
		previousAccess = field(AccessCtrlMgr.class, "instance").get(null);
		previousConfig = field(ConfigUtil.class, "instance").get(null);
		Site site = new Site();
		site.setId(2L);
		CollectionProtocol cp = new CollectionProtocol();
		cp.setId(1L);
		CollectionProtocolSite cpSite = new CollectionProtocolSite();
		cpSite.setSite(site);
		cp.getSites().add(cpSite);
		registration.setId(45L);
		registration.setCollectionProtocol(cp);
		registration.setParticipant(existing);
		existing.getCprs().add(registration);
		participants.add(existing);

		ParticipantDao participantDao = proxy(ParticipantDao.class, (method, args) -> {
			switch (method) {
				case "getByEmpi":
					return participants.stream().filter(p -> args[0].equals(p.getEmpi())).findFirst().orElse(null);
				case "getParticipantIdsByPmis":
					return List.of();
				case "saveOrUpdate":
					saved.add((Participant)args[0]);
					return null;
				default:
					throw new AssertionError("Unexpected participant DAO method: " + method);
			}
		});
		UniqueIdGenerator ids = proxy(UniqueIdGenerator.class, (method, args) -> {
			assertEquals("getUniqueId", method);
			return sequence.incrementAndGet();
		});
		daos = proxy(DaoFactory.class, (method, args) -> {
			if (method.equals("getParticipantDao")) return participantDao;
			assertEquals("getUniqueIdGenerator", method);
			return ids;
		});
		service.setDaoFactory(daos);

		SubjectDao subjects = proxy(SubjectDao.class, (method, args) -> {
			assertEquals("getAccessList", method);
			assertEquals(Long.valueOf(1), args[1]);
			String operation = ((String[])args[3])[0];
			checkedOperations.add(operation);
			if (!operation.equals(grantedOperation)) return new ArrayList<>();
			SubjectAccess grant = new SubjectAccess();
			grant.setSite(site);
			grant.setCollectionProtocol(cp);
			return new ArrayList<>(List.of(grant));
		});
		access = AccessCtrlMgr.getInstance();
		previousRbac = field(AccessCtrlMgr.class, "daoFactory").get(access);
		previousBiospecimen = field(AccessCtrlMgr.class, "bsDaoFactory").get(access);
		field(AccessCtrlMgr.class, "daoFactory").set(access,
			proxy(com.krishagni.rbac.repository.DaoFactory.class, (method, args) -> subjects));
		field(AccessCtrlMgr.class, "bsDaoFactory").set(access, daos);

		ConfigUtil config = new ConfigUtil();
		field(ConfigUtil.class, "cfgSvc").set(config, proxy(ConfigurationService.class, (method, args) -> {
			if (method.equals("getBoolSetting")) return false;
			if (method.equals("getIntSetting")) return 1;
			assertEquals("getStrSetting", method);
			return automatic && ConfigParams.MPI_FORMAT.equals(args[1]) ? "NRC-%04d" : null;
		}));
		field(ConfigUtil.class, "instance").set(null, config);
		User user = new User();
		user.setId(7L);
		user.setType(User.Type.NONE);
		AuthUtil.setCurrentUser(user);
	}

	@After
	public void cleanup() throws Exception {
		AuthUtil.clearCurrentUser();
		if (access != null) {
			field(AccessCtrlMgr.class, "daoFactory").set(access, previousRbac);
			field(AccessCtrlMgr.class, "bsDaoFactory").set(access, previousBiospecimen);
		}
		field(AccessCtrlMgr.class, "instance").set(null, previousAccess);
		field(ConfigUtil.class, "instance").set(null, previousConfig);
	}

	@Test
	public void userWithUpdatePermissionCanCorrectMpiAndLinkedPrintingUsesNewValue() {
		Visit visit = new Visit();
		visit.setRegistration(registration);
		Specimen specimen = new Specimen();
		specimen.setVisit(visit);
		assertEquals("NRC-0010", new SpecimenMpiPrintToken().getReplacement(specimen));
		service.updateParticipant(existing, participant(45L, "NRC-4091"));
		assertFalse(AuthUtil.isAdmin());
		assertEquals(List.of("Update"), checkedOperations);
		assertEquals("NRC-4091", existing.getEmpi());
		assertSame(existing, registration.getParticipant());
		assertEquals(Long.valueOf(45), existing.getId());
		assertSame(existing, saved.get(0));
		assertEquals("NRC-4091", new SpecimenMpiPrintToken().getReplacement(specimen));
		assertEquals(0, sequence.get());
	}

	@Test
	public void readOrCreatePermissionDoesNotAllowCorrectingMpi() {
		for (String operation : List.of("Read", "Create")) {
			grantedOperation = operation;
			OpenSpecimenException error = assertThrows(OpenSpecimenException.class,
				() -> service.updateParticipant(existing, participant(45L, "NRC-4091")));
			assertTrue(error.containsError(RbacErrorCode.ACCESS_DENIED));
			assertEquals("NRC-0010", existing.getEmpi());
			assertTrue(saved.isEmpty());
		}
	}

	@Test
	public void occupiedMpiIsRejectedWithoutChangingPatient() {
		participants.add(participant(99L, "NRC-4091"));
		OpenSpecimenException error = assertThrows(OpenSpecimenException.class,
			() -> service.updateParticipant(existing, participant(45L, "NRC-4091")));
		assertTrue(error.containsError(ParticipantErrorCode.DUP_EMPI));
		assertEquals("NRC-0010", existing.getEmpi());
		assertTrue(saved.isEmpty());
	}

	@Test
	public void automaticMpiCannotBeCleared() {
		for (String blank : new String[] {null, "", " "}) {
			OpenSpecimenException error = assertThrows(OpenSpecimenException.class,
				() -> service.updateParticipant(existing, participant(45L, blank)));
			assertTrue(error.containsError(ParticipantErrorCode.EMPI_REQUIRED));
			assertEquals("NRC-0010", existing.getEmpi());
			assertTrue(saved.isEmpty());
		}
	}

	@Test
	public void unchangedMpiAllowsNormalPatientUpdateWithoutDuplicateError() {
		Participant update = participant(45L, "NRC-0010");
		update.setLastName("Corregido");
		service.updateParticipant(existing, update);
		assertEquals("NRC-0010", existing.getEmpi());
		assertEquals("Corregido", existing.getLastName());
	}

	@Test
	public void manualMpiIsStillRejectedForNewPatientsWhenAutomaticGenerationIsEnabled() {
		OpenSpecimenException error = assertThrows(OpenSpecimenException.class,
			() -> service.createParticipant(participant(null, "NRC-4091")));
		assertTrue(error.containsError(ParticipantErrorCode.MANUAL_MPI_NOT_ALLOWED));
		assertTrue(saved.isEmpty());
	}

	@Test
	public void oldMpiCanBeReusedAndAutomaticGenerationSkipsTheCorrectedMpi() throws Exception {
		service.updateParticipant(existing, participant(45L, "NRC-4091"));
		DefaultMpiGenerator generator = new DefaultMpiGenerator("NRC-%04d");
		field(DefaultMpiGenerator.class, "daoFactory").set(generator, daos);
		sequence.set(9);
		assertEquals("NRC-0010", generator.generateMpi());
		sequence.set(4090);
		assertEquals("NRC-4092", generator.generateMpi());
	}

	@Test
	public void correctionsRemainInParticipantAuditWithTheActingUserAndPatientId() throws Exception {
		assertTrue(Participant.class.isAnnotationPresent(Audited.class));
		assertNull(Participant.class.getMethod("getEmpi").getAnnotation(NotAudited.class));
		assertEquals("CATISSUE_PARTICIPANT_AUD", service.getAuditTable());
		service.updateParticipant(existing, participant(45L, "NRC-4091"));
		Revision revision = new Revision();
		EntityRevisionListenerImpl listener = new EntityRevisionListenerImpl();
		listener.newRevision(revision);
		listener.entityChanged(Participant.class, Participant.class.getName(), existing.getId(), RevisionType.MOD, revision);
		assertSame(AuthUtil.getCurrentUser(), revision.getUser());
		assertEquals(1, revision.getEntityRecords().size());
		assertEquals(existing.getId(), revision.getEntityRecords().iterator().next().getEntityId());
		assertEquals(1, revision.getEntityRecords().iterator().next().getType());
	}

	@Test
	public void optionalManualMpiCanStillBeClearedWhenAutomaticGenerationIsDisabled() {
		automatic = false;
		service.updateParticipant(existing, participant(45L, null));
		assertNull(existing.getEmpi());
	}

	private static Participant participant(Long id, String mpi) {
		Participant participant = new Participant();
		participant.setId(id);
		participant.setEmpi(mpi);
		return participant;
	}

	private static Field field(Class<?> type, String name) throws Exception {
		Field field = type.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	@SuppressWarnings("unchecked")
	private static <T> T proxy(Class<T> type, Invocation invocation) {
		return (T)Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
			(obj, method, args) -> invocation.invoke(method.getName(), args));
	}

	private interface Invocation {
		Object invoke(String method, Object[] args);
	}
}
