package org.vineflower.javacodegen.agent;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.HashSet;
import java.util.Set;

/**
 * Instruments classes whose name starts with the agent argument: every backward jump and every
 * method entry consumes fuel, and entries of methods written in the source are traced. This bounds the
 * run time of any class, including ones a decompiler turned into an infinite loop.
 * <p>
 * Usage: {@code -javaagent:agent.jar=FuzzedClass_}
 */
public final class FuelAgent {
	private static final String FUEL = Type.getInternalName(Fuel.class);

	private FuelAgent() {
	}

	public static void premain(String prefix, Instrumentation instrumentation) {
		if (prefix == null || prefix.isEmpty()) {
			throw new IllegalArgumentException("Pass the class name prefix to instrument: -javaagent:agent.jar=<prefix>");
		}
		String internalPrefix = prefix.replace('.', '/');
		instrumentation.addTransformer(new ClassFileTransformer() {
			@Override
			public byte[] transform(ClassLoader loader, String className, Class<?> redefined, ProtectionDomain domain, byte[] bytes) {
				if (className == null || !className.startsWith(internalPrefix)) {
					return null;
				}
				try {
					return instrument(bytes);
				} catch (RuntimeException e) {
					// the JVM ignores a failing transformer, and an uninstrumented class can loop forever,
					// e.g. when ASM doesn't know the class file version yet
					System.err.println("Can't instrument " + className + ":");
					e.printStackTrace();
					Runtime.getRuntime().halt(70);
					return null;
				}
			}
		});
	}

	public static byte[] instrument(byte[] bytes) {
		ClassReader reader = new ClassReader(bytes);
		ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
		reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
			private String owner;
			private boolean syntheticClass;
			private boolean enumClass;
			private boolean anonymousClass;
			private boolean localClass;

			@Override
			public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
				this.owner = name;
				this.syntheticClass = (access & Opcodes.ACC_SYNTHETIC) != 0;
				this.enumClass = (access & Opcodes.ACC_ENUM) != 0;
				super.visit(version, access, name, signature, superName, interfaces);
			}

			@Override
			public void visitInnerClass(String name, String outerName, String innerName, int access) {
				if (name.equals(this.owner)) {
					this.anonymousClass = innerName == null;
					this.localClass = innerName != null && outerName == null;
				}
				super.visitInnerClass(name, outerName, innerName, access);
			}

			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
				MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
				// compiler-generated code (lambda bodies, switch maps, static initializers) may legitimately differ after recompiling
				boolean traced = !this.syntheticClass
					&& (access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) == 0
					&& !name.equals("<clinit>")
					// called by the static initializer and by switch maps
					// has the captured variables as its parameters, in any order
					&& !(this.anonymousClass && name.equals("<init>"))
					&& !(this.enumClass && Set.of("values", "valueOf", "<init>").contains(name));
				// compilers number anonymous and local classes differently
				String owner = withoutNumbers(this.owner);
				// the captured variables are extra parameters of the constructor of a local class, in any order
				String parameters = this.localClass && name.equals("<init>") ? "" : withoutNumbers(descriptor);
				return new FuelMethodVisitor(next, traced ? owner + "." + name + parameters : null);
			}
		}, 0);
		return writer.toByteArray();
	}

	/**
	 * {@code X$1Local} as {@code X$Local}, and {@code X$1} as {@code X$anonymous}, also when a class is in it.
	 */
	private static String withoutNumbers(String names) {
		return names.replaceAll("(?<=\\$)\\d+(?=[A-Za-z])", "").replaceAll("(?<=\\$)\\d+", "anonymous");
	}

	private static final class FuelMethodVisitor extends MethodVisitor {
		private final String tracedName;
		private final Set<Label> seen = new HashSet<>();

		FuelMethodVisitor(MethodVisitor next, String tracedName) {
			super(Opcodes.ASM9, next);
			this.tracedName = tracedName;
		}

		@Override
		public void visitCode() {
			super.visitCode();
			if (this.tracedName != null) {
				super.visitLdcInsn(this.tracedName);
				super.visitMethodInsn(Opcodes.INVOKESTATIC, FUEL, "enter", "(Ljava/lang/String;)V", false);
			} else {
				this.tick();
			}
		}

		@Override
		public void visitLabel(Label label) {
			this.seen.add(label);
			super.visitLabel(label);
		}

		@Override
		public void visitJumpInsn(int opcode, Label label) {
			// a jump to a label that was already visited goes backwards
			if (this.seen.contains(label)) {
				this.tick();
			}
			super.visitJumpInsn(opcode, label);
		}

		@Override
		public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
			if (this.seen.contains(dflt) || anySeen(labels)) {
				this.tick();
			}
			super.visitTableSwitchInsn(min, max, dflt, labels);
		}

		@Override
		public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] labels) {
			if (this.seen.contains(dflt) || anySeen(labels)) {
				this.tick();
			}
			super.visitLookupSwitchInsn(dflt, keys, labels);
		}

		private boolean anySeen(Label[] labels) {
			for (Label label : labels) {
				if (this.seen.contains(label)) {
					return true;
				}
			}
			return false;
		}

		private void tick() {
			// takes and leaves nothing on the stack, so it can go before any jump
			super.visitMethodInsn(Opcodes.INVOKESTATIC, FUEL, "tick", "()V", false);
		}
	}
}
