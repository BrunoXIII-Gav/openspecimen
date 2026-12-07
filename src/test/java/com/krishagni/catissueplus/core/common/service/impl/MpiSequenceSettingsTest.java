package com.krishagni.catissueplus.core.common.service.impl;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.krishagni.catissueplus.core.administrative.domain.User;
import com.krishagni.catissueplus.core.biospecimen.repository.DaoFactory;
import com.krishagni.catissueplus.core.common.events.RequestEvent;
import com.krishagni.catissueplus.core.common.events.ResponseEvent;
import com.krishagni.catissueplus.core.common.repository.UniqueIdGenerator;
import com.krishagni.catissueplus.core.common.util.AuthUtil;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MpiSequenceSettingsTest {

	private final AtomicReference<Long> requestedNumber = new AtomicReference<>();

	private String format = "%d";

	private final ConfigurationServiceImpl settings = new ConfigurationServiceImpl() {
		@Override
		public String getStrSetting(String module, String name, String... defaults) {
			return format;
		}
	};

	@Before
	public void setup() {
		User admin = new User();
		admin.setType(User.Type.SUPER);
		AuthUtil.setCurrentUser(admin);
		UniqueIdGenerator ids = proxy(UniqueIdGenerator.class, (method, args) -> {
			assertEquals("setNextUniqueId", method);
			assertArrayEquals(new Object[] {"MPI", "MPI", args[2], true}, args);
			requestedNumber.set((Long)args[2]);
			return true;
		});
		settings.setDaoFactory(proxy(DaoFactory.class, (method, args) -> {
			assertEquals("getUniqueIdGenerator", method);
			return ids;
		}));
	}

	@After
	public void clearUser() {
		AuthUtil.clearCurrentUser();
	}

	@Test
	public void acceptsLowerStartingNumberWithoutRejectingOccupiedMpis() {
		ResponseEvent<Long> response = settings.setNextMpiNumber(RequestEvent.wrap(4091L));
		assertTrue(response.isSuccessful());
		assertEquals(Long.valueOf(4091), response.getPayload());
		assertEquals(Long.valueOf(4091), requestedNumber.get());
	}

	@Test
	public void rejectsNonPositiveOrMissingStartingNumber() {
		for (Long number : new Long[] {null, 0L, -1L}) {
			assertFalse(settings.setNextMpiNumber(RequestEvent.wrap(number)).isSuccessful());
		}
		assertNull(requestedNumber.get());
	}

	@Test
	public void rejectsMissingInvalidOrConstantFormatBeforeChangingSequence() {
		for (String invalidFormat : new String[] {null, "", "%q", "MPI", "MPI-%%d"}) {
			format = invalidFormat;
			assertFalse(settings.setNextMpiNumber(RequestEvent.wrap(4091L)).isSuccessful());
		}
		assertNull(requestedNumber.get());
	}

	@Test
	public void requiresAdministratorForSequenceReset() {
		User user = new User();
		user.setType(User.Type.NONE);
		AuthUtil.setCurrentUser(user);
		assertFalse(settings.setNextMpiNumber(RequestEvent.wrap(4091L)).isSuccessful());
		assertNull(requestedNumber.get());
	}

	@SuppressWarnings("unchecked")
	private static <T> T proxy(Class<T> type, Invocation invocation) {
		return (T)Proxy.newProxyInstance(type.getClassLoader(), new Class[] {type},
			(obj, method, args) -> invocation.invoke(method.getName(), args));
	}

	private interface Invocation {
		Object invoke(String method, Object[] args);
	}
}
