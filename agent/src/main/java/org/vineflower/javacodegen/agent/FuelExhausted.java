package org.vineflower.javacodegen.agent;

/**
 * An Error, so the {@code catch (Exception e)} blocks of generated code don't catch it.
 */
public final class FuelExhausted extends Error {
	public FuelExhausted() {
		super("fuel exhausted", null, false, false);
	}
}
