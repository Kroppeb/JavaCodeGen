package org.vineflower.javacodegen.creating;

import org.vineflower.javacodegen.config.Frame;
import org.vineflower.javacodegen.Context;
import org.vineflower.javacodegen.Creator;
import org.vineflower.javacodegen.statement.Statement;
import org.vineflower.javacodegen.vars.VarsEntry;

import java.util.random.RandomGenerator;

public class CreateUtils {
	public static Statement createMaybeScopeRestoring(
		Creator creator,
		RandomGenerator rng,
		Context context,
		Creator.Params params,
		VarsEntry inVars,
		Frame frame) {
		return createMaybeScopeRestoring(creator, rng, context, params, inVars, rng.nextInt(5) == 0, frame);
	}

	public static Statement createMaybeScopeRestoring(
		Creator creator,
		RandomGenerator rng,
		Context context,
		Creator.Params params,
		VarsEntry inVars,
		boolean completes,
		Frame frame) {
		long cache = context.cache();
		// doesn't matter if the body completes or not
		Statement body;
		try (var ignored = context.selector.enter(frame)) {
			boolean loop = switch (frame) {
				case WHILE, DO_WHILE, FOR, FOREACH -> true;
				default -> false;
			};
			body = creator.createMaybeScope(completes, false, context, params, loop ? inVars.withoutUnassigned() : inVars);
		}
		context.restore(cache); // needed for split breakouts
		return body;
	}
}
