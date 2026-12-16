
package com.krishagni.catissueplus.core.common.service;

public interface MpiGenerator {
	public String generateMpi();

	/** Returns an advisory MPI without allocating it, or null when previews are unsupported. */
	default String previewMpi() {
		return null;
	}
}
