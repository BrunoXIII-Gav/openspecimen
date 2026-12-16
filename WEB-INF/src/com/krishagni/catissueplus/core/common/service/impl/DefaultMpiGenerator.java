package com.krishagni.catissueplus.core.common.service.impl;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import com.krishagni.catissueplus.core.biospecimen.repository.DaoFactory;
import com.krishagni.catissueplus.core.common.service.MpiGenerator;

@Configurable
public class DefaultMpiGenerator implements MpiGenerator {
	private static final int MAX_PREVIEW_LOOKUPS = 1000;

	@Autowired
	private DaoFactory daoFactory;
	
	private String mpiFormat;

	private long mpiStartNumber;
	
	public DefaultMpiGenerator(String mpiFormat) {
		this(mpiFormat, 1);
	}

	public DefaultMpiGenerator(String mpiFormat, long mpiStartNumber) {
		this.mpiFormat = mpiFormat;
		this.mpiStartNumber = Math.max(1, mpiStartNumber);
	}
	
	@Override
	public String generateMpi() {
		String previousMpi = null;
		while (true) {
			Long uniqueId = daoFactory.getUniqueIdGenerator().getUniqueId("MPI", "MPI", mpiStartNumber - 1);
			String mpi = String.format(mpiFormat, uniqueId);
			if (mpi.equals(previousMpi)) {
				throw new IllegalArgumentException("The configured MPI format must include the sequence number");
			}

			if (daoFactory.getParticipantDao().getByEmpi(mpi) == null) {
				return mpi;
			}

			previousMpi = mpi;
		}
	}

	@Override
	public String previewMpi() {
		long candidate = daoFactory.getUniqueIdGenerator().getNextUniqueId("MPI", "MPI", mpiStartNumber);
		// A preview never creates, locks or advances the sequence. Limit lookups when
		// an administrator has moved the cursor far into an occupied range.
		for (int attempt = 0; attempt < MAX_PREVIEW_LOOKUPS && candidate > 0; ++attempt) {
			String mpi = String.format(mpiFormat, candidate);
			if (mpi.equals(String.format(mpiFormat, candidate - 1))) {
				throw new IllegalArgumentException("The configured MPI format must include the sequence number");
			}
			if (daoFactory.getParticipantDao().getByEmpi(mpi) == null) {
				return mpi;
			}
			if (candidate == Long.MAX_VALUE) {
				return null;
			}
			++candidate;
		}
		return null;
	}

}
