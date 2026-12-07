package com.krishagni.catissueplus.core.common.service.impl;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import com.krishagni.catissueplus.core.biospecimen.repository.DaoFactory;
import com.krishagni.catissueplus.core.common.service.MpiGenerator;

@Configurable
public class DefaultMpiGenerator implements MpiGenerator {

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

}
