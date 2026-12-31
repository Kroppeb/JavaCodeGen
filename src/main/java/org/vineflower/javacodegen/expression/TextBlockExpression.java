package org.vineflower.javacodegen.expression;

import org.vineflower.javacodegen.types.BasicType;
import org.vineflower.javacodegen.types.Type;

/**
 * @param indentation in front of every line, which isn't part of the text
 * @param continued   whether a line of the text can be spread over two lines
 */
public record TextBlockExpression(String text, String indentation, boolean continued) implements Expression {
	@Override
	public Type type() {
		return BasicType.STRING;
	}

	@Override
	public boolean isConstant() {
		return true;
	}

	@Override
	public boolean isAtomic() {
		return true;
	}

	@Override
	public void javaLike(StringBuilder builder) {
		builder.append("\"\"\"\n");
		String[] lines = this.text.split("\n", -1);
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			if (i > 0) {
				builder.append('\n');
			}
			builder.append(this.indentation);
			for (int j = 0; j < line.length(); j++) {
				char c = line.charAt(j);
				boolean last = j == line.length() - 1;
				if (this.continued && j > 0 && j == line.length() / 2) {
					builder.append("\\\n").append(this.indentation);
				}
				boolean leading = j == 0 || this.continued && j == line.length() / 2;
				if (c == ' ' && (last || leading)) {
					// white space that would be removed
					builder.append("\\s");
				} else if (c == '"' && !last && line.charAt(j + 1) != '"' && (j == 0 || line.charAt(j - 1) != '"')) {
					builder.append('"');
				} else {
					builder.append(LiteralExpression.escape(c));
				}
			}
		}
		builder.append("\"\"\"");
	}
}
