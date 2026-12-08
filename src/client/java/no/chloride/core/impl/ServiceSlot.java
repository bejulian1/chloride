package no.chloride.core.impl;

import no.chloride.config.ChlorideConfig;
import no.chloride.core.Feature;
import no.chloride.core.ModuleId;
import org.jspecify.annotations.Nullable;

/**
 * One contract in the service registry: the active implementation, core's fallback, and who provided it. When the
 * provided implementation throws out of a core call, {@link #fail} puts the fallback back for the rest of the session and
 * vetoes the features that depended on it.
 */
public final class ServiceSlot<T> {
	private final Class<T> contract;
	private final T fallback;
	private final Feature[] features;
	private volatile T active;
	private volatile @Nullable ModuleId provider;
	private volatile boolean failed;

	public ServiceSlot(Class<T> contract, T fallback, Feature... features) {
		this.contract = contract;
		this.fallback = fallback;
		this.active = fallback;
		this.features = features;
	}

	public T get() {
		return active;
	}

	public T fallback() {
		return fallback;
	}

	public Class<T> contract() {
		return contract;
	}

	public boolean isProvided() {
		return provider != null && !failed;
	}

	public @Nullable ModuleId provider() {
		return provider;
	}

	public boolean failed() {
		return failed;
	}

	public synchronized void provide(ModuleId by, Object implementation) {
		if (provider != null) {
			throw new IllegalStateException(contract.getSimpleName() + " is already provided by " + provider.id() + "; " + by.id() + " cannot provide it too");
		}
		provider = by;
		active = contract.cast(implementation);
	}

	/** The module's init failed: back to the fallback without blaming a feature twice. */
	synchronized void revert() {
		active = fallback;
		failed = true;
	}

	/** The provided implementation threw: log once, fallback for the session, veto its features. */
	public void fail(String where, Throwable error) {
		synchronized (this) {
			if (failed) {
				return;
			}
			failed = true;
			active = fallback;
		}
		ChlorideConfig.LOG.error("Chloride: {} from {} failed in {} – vanilla takes over for this session", contract.getSimpleName(),
				provider == null ? "?" : provider.id(), where, error);
		for (Feature f : features) {
			CoreRuntime.FEATURES.veto(f, "error in " + contract.getSimpleName() + ": " + error);
		}
	}
}
