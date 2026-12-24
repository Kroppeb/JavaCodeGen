package org.vineflower.javacodegen.agent;

/**
 * An Error, so the {@code catch (Exception e)} blocks of generated code don't catch it.
 * A {@code catch (Throwable t)} does, but the next {@link Fuel#tick} throws it again.
 */
public final class FuelExhausted extends Error {
	public FuelExhausted() {
		super("fuel exhausted", null, false, false);
	}
}
