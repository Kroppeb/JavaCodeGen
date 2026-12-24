package org.vineflower.javacodegen.agent;

/**
 * Uses up as many identity hash codes as the agent argument says. With {@code -XX:hashCode=0} all
 * threads take them from one sequence, so the objects of the program itself get other ones.
 * <p>
 * Usage: {@code -XX:+UnlockExperimentalVMOptions -XX:hashCode=0 -javaagent:hash-agent.jar=1234}
 */
public final class HashAgent {
	private HashAgent() {
	}

	public static void premain(String count) {
		for (int i = Integer.parseInt(count); i > 0; i--) {
			System.identityHashCode(new Object());
		}
	}
}
