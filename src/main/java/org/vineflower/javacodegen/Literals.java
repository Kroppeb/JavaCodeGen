package org.vineflower.javacodegen;

import org.vineflower.javacodegen.config.Feature;
import org.vineflower.javacodegen.expression.Expression;
import org.vineflower.javacodegen.expression.LiteralExpression;
import org.vineflower.javacodegen.expression.TextBlockExpression;
import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.PrimitiveTypes;

import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Random literals of primitive types and strings.
 */
final class Literals {
	// \1 and \2 mark the arguments and constants in the recipe that javac makes of a concatenation
	private static final List<Character> CHARS = List.of(
		'\0', '\1', '\2', '\7', '\b', '\t', '\n', '\f', '\r', '\33', ' ', '"', '\'', '\\', '{', '%', '$', '0', '\177', '\u0085', '\u00e9', '\u200b', '\u2028', '\ud83d', '\uffff');
	// Aa and BB have the same hash code, which a switch over strings compares first
	private static final List<String> STRINGS = List.of("Aa", "BB", "AaAa", "BBBB", "AaBB", "\"\"\"", "\\u0041", "//", "/*", "*/", "\r\n", "  ", "\ud83d\ude00", "%s", "null");
	private static final List<Integer> INTS = List.of(Integer.MIN_VALUE, Integer.MIN_VALUE + 1, Integer.MAX_VALUE, Short.MIN_VALUE - 1, (int) Short.MIN_VALUE, (int) Short.MAX_VALUE, Short.MAX_VALUE + 1,
		(int) Byte.MIN_VALUE, (int) Byte.MAX_VALUE, 0xFF, 0xFFFF, 0x10000, -1, 0);
	private static final List<Long> LONGS = List.of(Long.MIN_VALUE, Long.MAX_VALUE, Integer.MIN_VALUE - 1L, (long) Integer.MIN_VALUE, (long) Integer.MAX_VALUE, Integer.MAX_VALUE + 1L, 0xFFFFFFFFL, -1L, 0L, 1L);
	private static final List<Float> FLOATS = List.of(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MIN_VALUE, Float.MIN_NORMAL, Float.MAX_VALUE, -Float.MAX_VALUE,
		(float) Math.PI, (float) Math.E, 1 / 3F, 0.1F, 1e10F, 16777216F, 0F, -0F, 1F, 2F);
	private static final List<Double> DOUBLES = List.of(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MIN_VALUE, Double.MIN_NORMAL, Double.MAX_VALUE, -Double.MAX_VALUE,
		Math.PI, 2 * Math.PI, Math.PI / 180, Math.E, (double) Float.MAX_VALUE, (double) 0.1F, 1 / 3.0, 1e-5, 1e10, 0.0, -0.0, 1.0, 2.0);

	private final Random random;
	private final FeatureSelector selector;

	Literals(Random random, FeatureSelector selector) {
		this.random = random;
		this.selector = selector;
	}

	LiteralExpression create(PrimitiveTypes type) {
		boolean special = type != PrimitiveTypes.BOOLEAN && this.selector.maybe(Feature.LITERAL_SPECIAL);
		return new LiteralExpression(type, switch (type) {
			case BOOLEAN -> this.random.nextBoolean();
			case BYTE -> special ? this.pick(List.of((int) Byte.MIN_VALUE, (int) Byte.MAX_VALUE, -1, 0)) : (Integer) this.random.nextInt(Byte.MIN_VALUE, Byte.MAX_VALUE + 1);
			case CHAR -> special ? this.pick(CHARS) : (Character) (char) (this.random.nextInt(26) + 'a');
			case SHORT -> special ? this.pick(List.of((int) Short.MIN_VALUE, (int) Short.MAX_VALUE, (int) Byte.MIN_VALUE - 1, 0xFF, -1, 0))
				: (Integer) this.random.nextInt(Short.MIN_VALUE, Short.MAX_VALUE + 1);
			case INT -> special ? this.pick(INTS) : (Integer) (this.random.nextInt(5) == 0 ? this.random.nextInt() : this.random.nextInt(-150, 501));
			case LONG -> special ? this.pick(LONGS) : (Long) (this.random.nextInt(5) == 0 ? this.random.nextLong() : this.random.nextLong(-1000, 1001));
			case FLOAT -> special ? this.pick(FLOATS) : (Float) (Math.round(20000 * this.random.nextFloat() - 5000) / 100f);
			case DOUBLE -> special ? this.pick(DOUBLES) : (Double) (Math.round(20000 * this.random.nextDouble() - 5000) / 100d);
		});
	}

	LiteralExpression createString(int size) {
		return new LiteralExpression(BasicType.STRING, this.createText(size));
	}

	/**
	 * Also as a text block.
	 */
	Expression createStringExpression(int size) {
		String text = this.createText(size);
		if (!this.selector.maybe(Feature.TEXT_BLOCK)) {
			return new LiteralExpression(BasicType.STRING, text);
		}
		StringBuilder lines = new StringBuilder(text);
		for (int i = this.random.nextInt(4); i > 0; i--) {
			lines.insert(this.random.nextInt(lines.length() + 1), this.random.nextInt(3) == 0 ? "  " : "\n");
		}
		return new TextBlockExpression(lines.toString(), "\t".repeat(this.random.nextInt(3)), this.random.nextInt(3) == 0);
	}

	private String createText(int size) {
		boolean special = this.selector.maybe(Feature.LITERAL_SPECIAL);
		if (special && this.random.nextInt(8) == 0) {
			return "";
		} else if (special && this.random.nextInt(4) == 0) {
			return this.pick(STRINGS);
		}
		int length = 1 + Creator.poisson(size, this.random);
		StringBuilder out = new StringBuilder();
		for (int i = length; i > 0; i--) {
			String letter = String.valueOf((char) ('A' + this.random.nextInt(26)));
			out.append(this.random.nextBoolean() ? letter.toLowerCase(Locale.ROOT) : letter);
			if (special && this.random.nextInt(3) == 0) {
				out.append(this.random.nextInt(4) == 0 ? this.pick(STRINGS) : this.pick(CHARS));
			}
		}
		return out.toString();
	}

	private <T> T pick(List<T> list) {
		return list.get(this.random.nextInt(list.size()));
	}
}
