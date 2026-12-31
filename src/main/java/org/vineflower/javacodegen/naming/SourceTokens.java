package org.vineflower.javacodegen.naming;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * The tokens of a generated class, and which part of the code a variable declared at each of them can be used in.
 */
final class SourceTokens {
	private static final Set<String> TYPE_KEYWORDS = Set.of("class", "interface", "enum", "record");

	/**
	 * A part of the code, from one token to another, both inclusive.
	 */
	record Range(int first, int last) {
		boolean contains(int token) {
			return this.first <= token && token <= this.last;
		}

		boolean contains(Range other) {
			return this.first <= other.first && other.last <= this.last;
		}

		boolean overlaps(Range other) {
			return this.first <= other.last && other.first <= this.last;
		}
	}

	private final String source;
	private final List<String> tokens = new ArrayList<>();
	// the text between a token and the one before it, and at the end what follows the last one
	private final List<String> spaces = new ArrayList<>();
	// for a bracket the other one
	private final int[] partner;
	// the innermost { or ( around each token, -1 for none; a bracket isn't inside itself
	private final int[] brace;
	private final int[] parenthesis;
	private final boolean[] classBody;
	private final boolean[] enumBody;
	private final boolean[] recordBody;
	// for the tokens directly in a class body the member they're part of
	private final Range[] member;

	SourceTokens(String source) {
		this.source = source;
		this.tokenize();
		int size = this.tokens.size();
		this.partner = new int[size];
		this.brace = new int[size];
		this.parenthesis = new int[size];
		this.classBody = new boolean[size];
		this.enumBody = new boolean[size];
		this.recordBody = new boolean[size];
		this.member = new Range[size];
		this.matchBrackets();
		for (int i = 0; i < size; i++) {
			if (this.is(i, "{")) {
				this.classify(i);
			}
		}
		for (int i = 0; i < size; i++) {
			if (this.classBody[i]) {
				this.findMembers(i);
			}
		}
	}

	private void tokenize() {
		int end = 0;
		int i = 0;
		while (i < this.source.length()) {
			char c = this.source.charAt(i);
			int next;
			if (Character.isWhitespace(c)) {
				i++;
				continue;
			} else if (this.source.startsWith("//", i)) {
				i = this.source.indexOf('\n', i);
				continue;
			} else if (Character.isJavaIdentifierPart(c)) {
				next = i + 1;
				while (next < this.source.length() && Character.isJavaIdentifierPart(this.source.charAt(next))) {
					next++;
				}
			} else if (this.source.startsWith("\"\"\"", i)) {
				next = this.endOfLiteral(i + 3, "\"\"\"");
			} else if (c == '"' || c == '\'') {
				next = this.endOfLiteral(i + 1, String.valueOf(c));
			} else {
				next = this.source.startsWith("::", i) || this.source.startsWith("->", i) ? i + 2 : i + 1;
			}
			this.spaces.add(this.source.substring(end, i));
			this.tokens.add(this.source.substring(i, next));
			i = next;
			end = next;
		}
		this.spaces.add(this.source.substring(end));
	}

	private int endOfLiteral(int from, String delimiter) {
		int i = from;
		while (!this.source.startsWith(delimiter, i)) {
			i += this.source.charAt(i) == '\\' ? 2 : 1;
		}
		return i + delimiter.length();
	}

	private void matchBrackets() {
		Deque<Integer> open = new ArrayDeque<>();
		Arrays.fill(this.brace, -1);
		Arrays.fill(this.parenthesis, -1);
		for (int i = 0; i < this.tokens.size(); i++) {
			boolean closes = this.is(i, ")") || this.is(i, "}");
			if (closes) {
				int start = open.pop();
				this.partner[start] = i;
				this.partner[i] = start;
			}
			if (!open.isEmpty()) {
				int around = open.peek();
				boolean inBrace = this.is(around, "{");
				this.brace[i] = inBrace ? around : this.brace[around];
				this.parenthesis[i] = inBrace ? -1 : around;
			}
			if (this.is(i, "(") || this.is(i, "{")) {
				open.push(i);
			}
		}
	}

	private void classify(int open) {
		int before = open - 1;
		if (this.is(before, ")") && this.isCreated(this.partner[before])) {
			this.classBody[open] = true;
			return;
		}
		int around = this.brace[open];
		if (around >= 0 && this.parenthesis[open] < 0 && this.enumBody[around] && this.isConstantBody(around, open)) {
			this.classBody[open] = true;
			return;
		}
		for (int i = before; i >= 0 && !this.is(i, ";") && !this.is(i, "{") && !this.is(i, "}") && !this.is(i, "("); i--) {
			if (this.is(i, ")")) {
				i = this.partner[i];
			} else if (TYPE_KEYWORDS.contains(this.tokens.get(i)) && !this.is(i - 1, ".")) {
				this.classBody[open] = true;
				this.enumBody[open] = this.is(i, "enum");
				this.recordBody[open] = this.is(i, "record");
				return;
			}
		}
	}

	/**
	 * Whether these are the arguments of {@code new Type<...>(...)}.
	 */
	private boolean isCreated(int arguments) {
		int i = arguments - 1;
		if (this.is(i, ">")) {
			int depth = 0;
			do {
				depth += this.is(i, ">") ? 1 : this.is(i, "<") ? -1 : 0;
				i--;
			} while (depth > 0);
		}
		while (this.is(i - 1, ".")) {
			i -= 2;
		}
		return this.is(i - 1, "new");
	}

	private boolean isConstantBody(int enumBody, int open) {
		for (int i = enumBody + 1; i < open; i++) {
			if (this.is(i, ";")) {
				return false;
			} else if (this.is(i, "{") || this.is(i, "(")) {
				i = this.partner[i];
			}
		}
		return true;
	}

	private void findMembers(int body) {
		int start = body + 1;
		for (int i = start; i < this.partner[body]; i++) {
			boolean closed = this.is(i, "{");
			if (closed || this.is(i, "(")) {
				i = this.partner[i];
			}
			boolean ends = this.is(i, ";") || closed && !this.continuesExpression(i + 1) || i + 1 == this.partner[body];
			if (ends) {
				Range range = new Range(start, i);
				for (int j = start; j <= i; j++) {
					if (this.brace[j] == body) {
						this.member[j] = range;
					}
				}
				start = i + 1;
			}
		}
	}

	private boolean continuesExpression(int next) {
		String token = this.tokens.get(next);
		return !token.equals("{") && !token.equals("}") && !token.equals("<") && !token.equals("@") && !Character.isJavaIdentifierStart(token.charAt(0));
	}

	private boolean is(int token, String text) {
		return token >= 0 && token < this.tokens.size() && this.tokens.get(token).equals(text);
	}

	int size() {
		return this.tokens.size();
	}

	String text(int token) {
		return this.tokens.get(token);
	}

	void rename(int token, String name) {
		this.tokens.set(token, name);
	}

	/**
	 * Whether this identifier follows an instance or class, {@code this.name}.
	 */
	boolean isQualified(int token) {
		return this.is(token - 1, ".") && !this.is(token - 2, ".");
	}

	/**
	 * Whether this identifier is one of a method.
	 */
	boolean isMethod(int token) {
		return this.is(token + 1, "(") || this.is(token - 1, "::");
	}

	/**
	 * Whether the identifier declares a field, when it's the first one with its name.
	 */
	boolean isField(int declaration) {
		return this.parenthesis[declaration] < 0 && this.brace[declaration] >= 0 && this.classBody[this.brace[declaration]]
			&& (this.is(declaration + 1, "=") || this.is(declaration + 1, ";"));
	}

	/**
	 * The innermost class body that this token is in.
	 */
	int classBody(int token) {
		int i = this.brace[token];
		while (i >= 0 && !this.classBody[i]) {
			i = this.brace[i];
		}
		return i;
	}

	boolean isRecordBody(int body) {
		return this.recordBody[body];
	}

	Range body(int open) {
		return new Range(open, this.partner[open]);
	}

	/**
	 * At least all of the code where a local declared at this token is in scope. For any other token of it, a part of that.
	 */
	Range scope(int token) {
		int open = this.parenthesis[token];
		if (open >= 0) {
			int close = this.partner[open];
			int body = this.is(close + 1, "->") ? close + 2 : close + 1;
			boolean declaresForBody = body > close + 1
				|| this.is(open - 1, "catch")
				|| this.is(open - 1, "try") && this.is(token + 1, "=")
				|| this.is(open - 1, "for") && this.isLoopVariable(open, token);
			if (declaresForBody && this.is(body, "{")) {
				return new Range(open, this.partner[body]);
			}
		}
		int around = this.brace[token];
		return this.classBody[around] ? this.member[token] : this.body(around);
	}

	/**
	 * Rather than a pattern binding, which can also be in scope after the loop.
	 */
	private boolean isLoopVariable(int open, int token) {
		if (!this.is(token + 1, "=") && !this.is(token + 1, ":") && !this.is(token + 1, ";")) {
			return false;
		}
		for (int i = open + 1; i < token; i++) {
			if (this.is(i, ";") || this.is(i, ":") || this.is(i, "=") || this.is(i, "instanceof")) {
				return false;
			}
		}
		return true;
	}

	String source() {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < this.tokens.size(); i++) {
			out.append(this.spaces.get(i)).append(this.tokens.get(i));
		}
		return out.append(this.spaces.get(this.tokens.size())).toString();
	}
}
