package com.krishagni.catissueplus.core.common.service.impl;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

import com.krishagni.catissueplus.core.biospecimen.domain.Participant;
import com.krishagni.catissueplus.core.biospecimen.repository.DaoFactory;
import com.krishagni.catissueplus.core.biospecimen.repository.ParticipantDao;
import com.krishagni.catissueplus.core.common.repository.UniqueIdGenerator;

public class DefaultMpiGeneratorTest {
	@Test
	public void usesConfiguredStartNumberOnlyWhenCreatingMpiSequence() throws Exception {
		UniqueIdGenerator ids = proxy(UniqueIdGenerator.class, (method, args) -> {
			assertEquals("getUniqueId", method);
			assertArrayEquals(new Object[] {"MPI", "MPI", 499L}, args);
			return 500L;
		});
		DaoFactory daos = daos(ids);

		DefaultMpiGenerator generator = new DefaultMpiGenerator("MPI-%04d", 500);
		Field daoFactory = DefaultMpiGenerator.class.getDeclaredField("daoFactory");
		daoFactory.setAccessible(true);
		daoFactory.set(generator, daos);

		assertEquals("MPI-0500", generator.generateMpi());
	}

	@Test
	public void usesOneWhenConfiguredStartNumberIsNotPositive() throws Exception {
		UniqueIdGenerator ids = proxy(UniqueIdGenerator.class, (method, args) -> {
			assertEquals("getUniqueId", method);
			assertArrayEquals(new Object[] {"MPI", "MPI", 0L}, args);
			return 1L;
		});
		DaoFactory daos = daos(ids);

		DefaultMpiGenerator generator = new DefaultMpiGenerator("MPI-%d", 0);
		Field daoFactory = DefaultMpiGenerator.class.getDeclaredField("daoFactory");
		daoFactory.setAccessible(true);
		daoFactory.set(generator, daos);

		assertEquals("MPI-1", generator.generateMpi());
	}

	@Test
	public void skipsOccupiedRangeAfterStartingAtLowerNumber() throws Exception {
		AtomicLong sequence = new AtomicLong(4090);
		UniqueIdGenerator ids = proxy(UniqueIdGenerator.class, (method, args) -> sequence.incrementAndGet());
		Set<String> occupied = new HashSet<>();
		for (int number = 4093; number <= 4259; ++number) {
			occupied.add(String.valueOf(number));
		}

		List<String> checked = new ArrayList<>();
		ParticipantDao participants = proxy(ParticipantDao.class, (method, args) -> {
			assertEquals("getByEmpi", method);
			checked.add((String)args[0]);
			return occupied.contains(args[0]) ? new Participant() : null;
		});
		DefaultMpiGenerator generator = generator("%d", ids, participants);

		assertEquals("4091", generator.generateMpi());
		assertEquals("4092", generator.generateMpi());
		assertEquals("4260", generator.generateMpi());
		assertEquals("4261", generator.generateMpi());
		assertEquals(171, checked.size());
		assertEquals(167, occupied.size());
	}

	@Test
	public void usesFirstAvailableGapAndChecksFormattedMpi() throws Exception {
		AtomicLong sequence = new AtomicLong(499);
		UniqueIdGenerator ids = proxy(UniqueIdGenerator.class, (method, args) -> sequence.incrementAndGet());
		List<String> checked = new ArrayList<>();
		ParticipantDao participants = proxy(ParticipantDao.class, (method, args) -> {
			checked.add((String)args[0]);
			return Arrays.asList("MPI-0500", "MPI-0502").contains(args[0]) ? new Participant() : null;
		});
		DefaultMpiGenerator generator = generator("MPI-%04d", ids, participants);

		assertEquals("MPI-0501", generator.generateMpi());
		assertEquals("MPI-0503", generator.generateMpi());
		assertEquals(Arrays.asList("MPI-0500", "MPI-0501", "MPI-0502", "MPI-0503"), checked);
	}

	@Test
	public void preservesSequenceNumbersAboveIntegerRange() throws Exception {
		UniqueIdGenerator ids = proxy(UniqueIdGenerator.class, (method, args) -> 2147483648L);
		assertEquals("MPI-2147483648", generator("MPI-%d", ids,
			proxy(ParticipantDao.class, (method, args) -> null)).generateMpi());
	}

	@Test(expected = IllegalArgumentException.class, timeout = 1000)
	public void rejectsConstantFormatWhenMpiIsOccupied() throws Exception {
		AtomicLong sequence = new AtomicLong(0);
		UniqueIdGenerator ids = proxy(UniqueIdGenerator.class, (method, args) -> sequence.incrementAndGet());
		generator("MPI", ids, proxy(ParticipantDao.class, (method, args) -> new Participant())).generateMpi();
	}

	private DefaultMpiGenerator generator(String format, UniqueIdGenerator ids, ParticipantDao participants) throws Exception {
		DefaultMpiGenerator generator = new DefaultMpiGenerator(format);
		Field daoFactory = DefaultMpiGenerator.class.getDeclaredField("daoFactory");
		daoFactory.setAccessible(true);
		daoFactory.set(generator, proxy(DaoFactory.class, (method, args) -> {
			if (method.equals("getUniqueIdGenerator")) {
				return ids;
			}

			assertEquals("getParticipantDao", method);
			return participants;
		}));
		return generator;
	}

	private DaoFactory daos(UniqueIdGenerator ids) {
		ParticipantDao participants = proxy(ParticipantDao.class, (method, args) -> null);
		return proxy(DaoFactory.class, (method, args) -> method.equals("getUniqueIdGenerator") ? ids : participants);
	}

	@SuppressWarnings("unchecked")
	private <T> T proxy(Class<T> type, Invocation invocation) {
		return (T)Proxy.newProxyInstance(type.getClassLoader(), new Class[] {type},
			(obj, method, args) -> invocation.invoke(method.getName(), args));
	}

	private interface Invocation {
		Object invoke(String method, Object[] args);
	}
}
