package com.krishagni.catissueplus.core.common.repository;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.LockMode;
import org.hibernate.Session;
import org.junit.Test;

import com.krishagni.catissueplus.core.common.domain.KeySequence;
import com.krishagni.catissueplus.core.common.repository.impl.UniqueIdGeneratorImpl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UniqueIdGeneratorTest {

	@Test
	public void previewDoesNotCreateASequenceOrConsumeItsFirstNumber() {
		Fixture fixture = new Fixture();
		assertEquals(Long.valueOf(4260), fixture.ids.getNextUniqueId("MPI", "MPI", 4260L));
		assertEquals(Long.valueOf(4260), fixture.ids.getNextUniqueId("MPI", "MPI", 4260L));
		assertTrue(fixture.sequences.isEmpty());
		assertFalse(fixture.locked);
		assertEquals(Long.valueOf(4260), fixture.ids.getUniqueId("MPI", "MPI", 4259L));
		assertEquals(Long.valueOf(4261), fixture.ids.getNextUniqueId("MPI", "MPI", 4260L));
		assertEquals(Long.valueOf(4261), fixture.ids.getUniqueId("MPI", "MPI", 4259L));
	}

	@Test
	public void canLowerMpiSequenceAndContinueFromRequestedNumber() {
		Fixture fixture = new Fixture();
		assertTrue(fixture.ids.setNextUniqueId("MPI", "MPI", 4260L));
		assertTrue(fixture.ids.setNextUniqueId("MPI", "MPI", 4091L, true));
		assertEquals(Long.valueOf(4091), fixture.ids.getNextUniqueId("MPI", "MPI", 1L));
		assertEquals(Long.valueOf(4091), fixture.ids.getUniqueId("MPI", "MPI", 0L));
		assertEquals(Long.valueOf(4092), fixture.ids.getUniqueId("MPI", "MPI", 0L));
	}

	@Test
	public void preservesMonotonicBehaviorUnlessDecreaseIsExplicitlyAllowed() {
		Fixture fixture = new Fixture();
		assertTrue(fixture.ids.setNextUniqueId("MPI", "MPI", 4260L));
		assertFalse(fixture.ids.setNextUniqueId("MPI", "MPI", 4091L));
		assertEquals(Long.valueOf(4260), fixture.ids.getNextUniqueId("MPI", "MPI", 1L));
		assertTrue(fixture.ids.setNextUniqueId("MPI", "MPI", 5000L, true));
		assertEquals(Long.valueOf(5000), fixture.ids.getUniqueId("MPI", "MPI", 0L));
	}

	@Test
	public void canCreateOrResetSequenceAtOne() {
		Fixture fixture = new Fixture();
		assertTrue(fixture.ids.setNextUniqueId("MPI", "MPI", 1L, true));
		assertEquals(Long.valueOf(1), fixture.ids.getUniqueId("MPI", "MPI", 499L));
		assertTrue(fixture.ids.setNextUniqueId("MPI", "MPI", 1L, true));
		assertEquals(Long.valueOf(1), fixture.ids.getUniqueId("MPI", "MPI", 499L));
	}

	@Test
	public void rejectsInvalidResetsWithoutChangingSequence() {
		Fixture fixture = new Fixture();
		assertTrue(fixture.ids.setNextUniqueId("MPI", "MPI", 4260L));
		assertFalse(fixture.ids.setNextUniqueId("MPI", "MPI", null, true));
		assertFalse(fixture.ids.setNextUniqueId("MPI", "MPI", 0L, true));
		assertFalse(fixture.ids.setNextUniqueId("MPI", "MPI", -1L, true));
		assertEquals(Long.valueOf(4260), fixture.ids.getNextUniqueId("MPI", "MPI", 1L));
	}

	private static class Fixture {
		private final List<KeySequence> sequences = new ArrayList<>();

		private boolean locked;

		private final org.hibernate.query.Query<KeySequence> query = proxy(org.hibernate.query.Query.class, (obj, method, args) -> {
			switch (method) {
				case "setParameter":
					assertEquals("MPI", args[1]);
					return obj;
				case "setLockMode":
					assertEquals("ks", args[0]);
					assertEquals(LockMode.PESSIMISTIC_WRITE, args[1]);
					locked = true;
					return obj;
				case "list":
					return sequences;
				default:
					throw new AssertionError("Unexpected query method: " + method);
			}
		});

		private final Session session = proxy(Session.class, (obj, method, args) -> {
			switch (method) {
				case "createNamedQuery":
					locked = false;
					return query;
				case "persist":
					assertTrue("Sequence writes must hold the database lock", locked);
					KeySequence sequence = (KeySequence)args[0];
					sequence.setId(1L);
					sequences.add(sequence);
					return null;
				case "merge":
					assertTrue("Sequence writes must hold the database lock", locked);
					return args[0];
				default:
					throw new AssertionError("Unexpected session method: " + method);
			}
		});

		private final UniqueIdGenerator ids = new UniqueIdGeneratorImpl() {
			@Override
			protected Session getCurrentSession() {
				return session;
			}
		};
	}

	@SuppressWarnings("unchecked")
	private static <T> T proxy(Class<T> type, Invocation invocation) {
		return (T)Proxy.newProxyInstance(type.getClassLoader(), new Class[] {type},
			(obj, method, args) -> invocation.invoke(obj, method.getName(), args));
	}

	private interface Invocation {
		Object invoke(Object obj, String method, Object[] args);
	}
}
