package com.gallantrealm.modsynth.module;

import java.io.StreamTokenizer;
import java.io.StringBufferInputStream;
import java.util.Locale;

public class Function extends Module {
	private static final long serialVersionUID = 1L;

	public String expressionString = "";
	public double a, b, c;
	transient double m, n, x, y, z, u, v;
	public CC aCC, bCC, cCC;
	transient double t;
	public boolean normalizedPhase = true;

	public transient Node expression;

	public interface Node {
		public double evaluate();
	}

	public class IfNode implements Node {
		Node condition;
		Node ifexp;
		Node elseexp;
		public double evaluate() {
			double c = condition.evaluate();
			if (c > 0.0) {
				return ifexp.evaluate();
			} else {
				if (elseexp == null) {
					return 0.0;
				}
				return elseexp.evaluate();
			}
		}
	}

	public enum Op {
		ADD, SUBTRACT, MULTIPLY, DIVIDE, MODULO, NEGATE, POSATE, AND, OR, NOT, INVERT, EQUALS, NOT_EQUAL, GREATER, LESS, GREATER_EQUAL, LESS_EQUAL
	}

	public abstract class OpNode implements Node {
		Node left;
		Node right;
	}

	public class EqualNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l == r ? 1.0 : 0.0;
		}
	}

	public class NotEqualNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l != r ? 1.0 : 0.0;
		}
	}

	public class GreaterNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l > r ? 1.0 : 0.0;
		}
	}

	public class GreaterOrEqualNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l >= r ? 1.0 : 0.0;
		}
	}

	public class LessNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l < r ? 1.0 : 0.0;
		}
	}

	public class LessOrEqualNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l <= r ? 1.0 : 0.0;
		}
	}

	public class AndNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l > 0 ? (r > 0 ? 1.0 : 0.0) : 0.0;
		}
	}

	public class OrNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l > 0 ? 1.0 : (r > 0 ? 1.0 : 0.0);
		}
	}

	public class AddNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l + r;
		}
	}

	public class SubtractNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l - r;
		}
	}

	public class MultiplyNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l * r;
		}
	}

	public class DivideNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l / r;
		}
	}

	public class ModuloNode extends OpNode {
		public double evaluate() {
			double l = left.evaluate();
			double r = right.evaluate();
			return l % r;
		}
	}

	public class NotNode extends OpNode {
		public double evaluate() {
			double r = right.evaluate();
			return r > 0.0 ? 0.0 : 1.0;
		}
	}

	public class InvertNode extends OpNode {
		public double evaluate() {
			double r = right.evaluate();
			return 1 / r;
		}
	}

	public class NegateNode extends OpNode {
		public double evaluate() {
			double r = right.evaluate();
			return -r;
		}
	}

	public class VarNode implements Node {
		char var;
		public double evaluate() {
			if (var == 'a') {
				return a;
			} else if (var == 'b') {
				return b;
			} else if (var == 'c') {
				return c;
			} else if (var == 'm') {
				return m;
			} else if (var == 'n') {
				return n;
			} else if (var == 't') {
				return t;
			} else if (var == 'u') {
				return u;
			} else if (var == 'v') {
				return v;
			} else if (var == 'x') {
				return x;
			} else if (var == 'y') {
				return y;
			} else if (var == 'z') {
				return z;
			}
			return 0.0;
		}
	}

	public class ValueNode implements Node {
		double value;
		public double evaluate() {
			return value;
		}
	}

	private static final double TWO_PI = 2.0 * Math.PI;
	private static final double INV_TWO_PI = 1.0 / TWO_PI;

	public enum Func {
		sin(1), cos(1), tan(1), asin(1), acos(1), atan(1), sinh(1), cosh(1), tanh(1), asinh(1), acosh(1), atanh(1), sqrt(1), abs(1), round(1), floor(1), ceil(1), fract(1), signum(1), exp(1), log(1), log10(1), min(2), max(2), pow(2), mod(2), atan2(2);

		public final int argCount;

		Func(int argCount) {
			this.argCount = argCount;
		}
	}

	public class FuncNode implements Node {
		Func func;
		Node[] args;
		public double evaluate() {
			if (func == Func.sin) {
				return Math.sin(args[0].evaluate() * TWO_PI);
			} else if (func == Func.cos) {
				return Math.cos(args[0].evaluate() * TWO_PI);
			} else if (func == Func.tan) {
				return Math.tan(args[0].evaluate() * TWO_PI);
			} else if (func == Func.asin) {
				return Math.asin(args[0].evaluate()) * INV_TWO_PI;
			} else if (func == Func.acos) {
				return Math.acos(args[0].evaluate()) * INV_TWO_PI;
			} else if (func == Func.atan) {
				return Math.atan(args[0].evaluate()) * INV_TWO_PI;
			} else if (func == Func.sinh) {
				return Math.sinh(args[0].evaluate());
			} else if (func == Func.cosh) {
				return Math.cosh(args[0].evaluate());
			} else if (func == Func.tanh) {
				return Math.tanh(args[0].evaluate());
			} else if (func == Func.asinh) {
				double v = args[0].evaluate();
				return Math.copySign(Math.log(Math.abs(v) + Math.sqrt(v * v + 1.0)), v);
			} else if (func == Func.acosh) {
				double v = args[0].evaluate();
				return Math.log(v + Math.sqrt(v * v - 1.0));
			} else if (func == Func.atanh) {
				double v = args[0].evaluate();
				return 0.5 * Math.log((1.0 + v) / (1.0 - v));
			} else if (func == Func.sqrt) {
				return Math.sqrt(args[0].evaluate());
			} else if (func == Func.abs) {
				return Math.abs(args[0].evaluate());
			} else if (func == Func.round) {
				return Math.round(args[0].evaluate());
			} else if (func == Func.floor) {
				return Math.floor(args[0].evaluate());
			} else if (func == Func.ceil) {
				return Math.ceil(args[0].evaluate());
			} else if (func == Func.fract) {
				double v = args[0].evaluate();
				return v - Math.floor(v);
			} else if (func == Func.signum) {
				return Math.signum(args[0].evaluate());
			} else if (func == Func.exp) {
				return Math.exp(args[0].evaluate());
			} else if (func == Func.log) {
				return Math.log(args[0].evaluate());
			} else if (func == Func.log10) {
				return Math.log10(args[0].evaluate());
			} else if (func == Func.min) {
				return Math.min(args[0].evaluate(), args[1].evaluate());
			} else if (func == Func.max) {
				return Math.max(args[0].evaluate(), args[1].evaluate());
			} else if (func == Func.pow) {
				return Math.pow(args[0].evaluate(), args[1].evaluate());
			} else if (func == Func.mod) {
				double l = args[0].evaluate();
				double r = args[1].evaluate();
				return ((l % r) + r) % r;
			} else if (func == Func.atan2) {
				return Math.atan2(args[0].evaluate(), args[1].evaluate()) * INV_TWO_PI;
			}
			return 0.0;
		}
	}

	/**
	 * Parse the expression. This is a C/Java style expression with ?: conditionals
	 */
	public Node parse(String string) throws Exception {
		if (string == null || string.trim().isEmpty()) {
			return null;
		}
		System.out.println("Parse: " + string);
		StreamTokenizer tokenizer = new StreamTokenizer(new StringBufferInputStream(string));
		tokenizer.lowerCaseMode(true);
		tokenizer.ordinaryChar('/');
		tokenizer.nextToken();
		Node node = parseExpression(tokenizer);
		if (tokenizer.ttype != StreamTokenizer.TT_EOF) {
			throw new Exception("Excess text after end of formula");
		}
		return node;
	}

	private Node parseExpression(StreamTokenizer tokenizer) throws Exception {
		return parseCompoundCondition(tokenizer);
	}

	private Node parseCompoundCondition(StreamTokenizer tokenizer) throws Exception {
		Node node = parseCondition(tokenizer);
		boolean conditions = true;
		while (conditions) {
			if (tokenizer.ttype == '&') {
				OpNode nnode = new AndNode();
				nnode.left = node;
				tokenizer.nextToken();
				nnode.right = parseCondition(tokenizer);
				node = nnode;
			} else if (tokenizer.ttype == '|') {
				OpNode nnode = new OrNode();
				nnode.left = node;
				tokenizer.nextToken();
				nnode.right = parseCondition(tokenizer);
				node = nnode;
			} else {
				conditions = false;
			}
		}
		return node;
	}

	private Node parseCondition(StreamTokenizer tokenizer) throws Exception {
		Node node = parseComparison(tokenizer);
		if (tokenizer.ttype == '?') {
			IfNode nnode = new IfNode();
			nnode.condition = node;
			tokenizer.nextToken();
			nnode.ifexp = parsePolynomial(tokenizer);
			if (tokenizer.ttype == ':') {
				tokenizer.nextToken();
				nnode.elseexp = parsePolynomial(tokenizer);
			}
			node = nnode;
		}
		return node;
	}

	private Node parseComparison(StreamTokenizer tokenizer) throws Exception {
		Node node = parsePolynomial(tokenizer);
		if (tokenizer.ttype == '=') {
			tokenizer.nextToken();
			if (tokenizer.ttype == '=') {
				tokenizer.nextToken();
			}
			OpNode nnode = new EqualNode();
			nnode.left = node;
			nnode.right = parsePolynomial(tokenizer);
			node = nnode;
		} else if (tokenizer.ttype == '!') {
			tokenizer.nextToken();
			if (tokenizer.ttype == '=') {
				tokenizer.nextToken();
			}
			OpNode nnode = new NotEqualNode();
			nnode.left = node;
			nnode.right = parsePolynomial(tokenizer);
			node = nnode;
		} else if (tokenizer.ttype == '<') {
			tokenizer.nextToken();
			if (tokenizer.ttype == '=') {
				tokenizer.nextToken();
				OpNode nnode = new LessOrEqualNode();
				nnode.left = node;
				nnode.right = parsePolynomial(tokenizer);
				node = nnode;
			} else {
				OpNode nnode = new LessNode();
				nnode.left = node;
				nnode.right = parsePolynomial(tokenizer);
				node = nnode;
			}
		} else if (tokenizer.ttype == '>') {
			tokenizer.nextToken();
			if (tokenizer.ttype == '=') {
				tokenizer.nextToken();
				OpNode nnode = new GreaterOrEqualNode();
				nnode.left = node;
				nnode.right = parsePolynomial(tokenizer);
				node = nnode;
			} else {
				OpNode nnode = new GreaterNode();
				nnode.left = node;
				nnode.right = parsePolynomial(tokenizer);
				node = nnode;
			}
		}
		return node;
	}

	private Node parsePolynomial(StreamTokenizer tokenizer) throws Exception {
		Node node = parseTerm(tokenizer);
		boolean terms = true;
		while (terms) {
			if (tokenizer.ttype == '+') {
				OpNode nnode = new AddNode();
				nnode.left = node;
				tokenizer.nextToken();
				nnode.right = parseTerm(tokenizer);
				node = nnode;
			} else if (tokenizer.ttype == '-') {
				OpNode nnode = new SubtractNode();
				nnode.left = node;
				tokenizer.nextToken();
				nnode.right = parseTerm(tokenizer);
				node = nnode;
			} else {
				terms = false;
			}
		}
		return node;
	}

	private Node parseTerm(StreamTokenizer tokenizer) throws Exception {
		Node node = parseFactor(tokenizer);
		boolean factors = true;
		while (factors) {
			if (tokenizer.ttype == '*') {
				OpNode nnode = new MultiplyNode();
				nnode.left = node;
				tokenizer.nextToken();
				nnode.right = parseFactor(tokenizer);
				node = nnode;
			} else if (tokenizer.ttype == '/') {
				OpNode nnode = new DivideNode();
				nnode.left = node;
				tokenizer.nextToken();
				nnode.right = parseFactor(tokenizer);
				node = nnode;
			} else if (tokenizer.ttype == '%') {
				OpNode nnode = new ModuloNode();
				nnode.left = node;
				tokenizer.nextToken();
				nnode.right = parseFactor(tokenizer);
				node = nnode;
			} else {
				factors = false;
			}
		}
		return node;
	}

	private Node parseFactor(StreamTokenizer tokenizer) throws Exception {
		if (tokenizer.ttype == '!') {
			OpNode node = new NotNode();
			tokenizer.nextToken();
			node.right = parseFactor(tokenizer);
			return node;
		} else if (tokenizer.ttype == '~') {
			OpNode node = new InvertNode();
			tokenizer.nextToken();
			node.right = parseFactor(tokenizer);
			return node;
		} else if (tokenizer.ttype == '+') {
			tokenizer.nextToken();
			return parseFactor(tokenizer);
		} else if (tokenizer.ttype == '-') {
			OpNode node = new NegateNode();
			tokenizer.nextToken();
			node.right = parseFactor(tokenizer);
			return node;
		} else if (tokenizer.ttype == '(') {
			tokenizer.nextToken();
			Node node = parseExpression(tokenizer);
			if (tokenizer.ttype != ')') {
				throw new Exception("Expected ')'");
			}
			tokenizer.nextToken();
			return node;
		} else if (tokenizer.ttype == StreamTokenizer.TT_NUMBER) {
			ValueNode node = new ValueNode();
			node.value = tokenizer.nval;
			tokenizer.nextToken();
			return node;
		} else if (tokenizer.ttype == StreamTokenizer.TT_WORD) {
			if (tokenizer.sval.length() == 1) {
				char v = tokenizer.sval.charAt(0);
				VarNode node = new VarNode();
				node.var = v;
				tokenizer.nextToken();
				return node;
			} else {
				Func func = Func.valueOf(tokenizer.sval);
				if (func == null) {
					throw new Exception("Unrecognized: " + tokenizer.sval);
				}
				FuncNode node = new FuncNode();
				node.func = func;
				tokenizer.nextToken();
				node.args = parseArgs(tokenizer, func.argCount);
				return node;
			}
		} else {
			throw new Exception("Unrecognized: " + tokenizer.sval);
		}
	}

	private Node[] parseArgs(StreamTokenizer tokenizer, int expectedArgs) throws Exception {
		if (tokenizer.ttype != '(') {
			throw new Exception("Expected (");
		}
		tokenizer.nextToken();
		Node[] args = new Node[expectedArgs];
		for (int i = 0; i < expectedArgs; i++) {
			if (i > 0) {
				if (tokenizer.ttype != ',') {
					throw new Exception("Expected ,");
				}
				tokenizer.nextToken();
			}
			args[i] = parseExpression(tokenizer);
		}
		if (tokenizer.ttype != ')') {
			throw new Exception("Expected )");
		}
		tokenizer.nextToken();
		return args;
	}

	@Override
	public int getInputCount() {
		return 3;
	}

	@Override
	public int getModCount() {
		return 2;
	}

	@Override
	public int getOutputCount() {
		return 1;
	}

	@Override
	public String getInputName(int n) {
		if (n == 0) {
			return "x";
		} else if (n == 1) {
			return "y";
		} else {
			return "z";
		}
	}

	@Override
	public String getModName(int n) {
		if (n == 0) {
			return "m";
		} else {
			return "n";
		}
	}

	@Override
	public String getOutputName(int n) {
		return "f()";
	}

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		timeIncrement = (sampleRate > 0) ? (1.0 / (double) sampleRate) : 0.0;
		lastm = new double[voices];
		lastn = new double[voices];
		lastu = new double[voices];
		lastv = new double[voices];
		if (!normalizedPhase) {
			if (expressionString != null) {
				expressionString = migrateSinCosToNormalizedPhase(expressionString);
			}
			normalizedPhase = true;
		}
		expression = null;
		if (expressionString != null && !expressionString.trim().isEmpty()) {
			try {
				expression = parse(expressionString);
			} catch (Exception e) {
				e.printStackTrace();
			}
		}
		if (aCC == null) {
			aCC = new CC();
		}
		if (bCC == null) {
			bCC = new CC();
		}
		if (cCC == null) {
			cCC = new CC();
		}
	}

	static String migrateSinCosToNormalizedPhase(String expr) {
		StringBuilder sb = new StringBuilder(expr.length() + 16);
		int i = 0;
		int len = expr.length();
		while (i < len) {
			char c = expr.charAt(i);
			if (Character.isLetter(c)) {
				int wordEnd = i + 1;
				while (wordEnd < len && Character.isLetterOrDigit(expr.charAt(wordEnd))) {
					wordEnd++;
				}
				String word = expr.substring(i, wordEnd);
				String lower = word.toLowerCase(Locale.ROOT);
				if (lower.equals("sin") || lower.equals("cos")) {
					int openParen = wordEnd;
					while (openParen < len && Character.isWhitespace(expr.charAt(openParen))) {
						openParen++;
					}
					if (openParen < len && expr.charAt(openParen) == '(') {
						int depth = 1;
						int closeParen = openParen + 1;
						while (closeParen < len && depth > 0) {
							char ch = expr.charAt(closeParen);
							if (ch == '(') {
								depth++;
							} else if (ch == ')') {
								depth--;
							}
							if (depth > 0) {
								closeParen++;
							}
						}
						if (depth == 0) {
							String inner = expr.substring(openParen + 1, closeParen);
							String migratedInner = migrateSinCosToNormalizedPhase(inner);
							String trimmed = migratedInner.trim();
							sb.append(expr, i, openParen + 1);
							if (!trimmed.isEmpty()) {
								sb.append("0.5 * ");
								if (needsParensForMultiply(trimmed)) {
									sb.append('(').append(trimmed).append(')');
								} else {
									sb.append(trimmed);
								}
							}
							sb.append(')');
							i = closeParen + 1;
							continue;
						}
					}
				}
				sb.append(word);
				i = wordEnd;
			} else {
				sb.append(c);
				i++;
			}
		}
		return sb.toString();
	}

	private static boolean needsParensForMultiply(String expr) {
		int depth = 0;
		boolean expectingFactor = true;
		for (int i = 0; i < expr.length(); i++) {
			char ch = expr.charAt(i);
			if (ch == '(') {
				depth++;
				expectingFactor = false;
			} else if (ch == ')') {
				depth--;
				expectingFactor = false;
			} else if (depth == 0 && !Character.isWhitespace(ch)) {
				if (ch == '*' || ch == '/') {
					expectingFactor = true;
				} else if (ch == '+' || ch == '-' || ch == '!' || ch == '~') {
					if (!expectingFactor) {
						return true;
					}
				} else if (ch == '%' || ch == '?' || ch == ':' || ch == '<' || ch == '>' || ch == '=' || ch == '&' || ch == '|') {
					return true;
				} else {
					expectingFactor = false;
				}
			}
		}
		return false;
	}
	
	private transient double timeIncrement;
	private transient double[] lastm, lastn, lastu, lastv;

	@Override
	public boolean doesEnvelope() {
		return false;
	}

	@Override
	public void doEnvelope(int voice) {
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		m = 0.0;
		n = 0.0;
		x = 0.0;
		y = 0.0;
		z = 0.0;
		for (int voice = startVoice; voice <= endVoice; voice++) {
			if (mod1 != null) {
				m = mod1.value[voice];
				u = lastu[voice];
				if (lastm[voice] <= 0.0 && m > 0.0) {
					lastu[voice] = 0.0;
				} else {
					lastu[voice] += timeIncrement;
				}
				lastm[voice] = m;
			}
			if (mod2 != null) {
				n = mod2.value[voice];
				v = lastv[voice];
				if (lastn[voice] <= 0.0 && n > 0.0) {
					lastv[voice] = 0.0;
				} else {
					lastv[voice] += timeIncrement;
				}
				lastn[voice] = n;
			}
			if (input1 != null) {
				x = input1.value[voice];
			}
			if (input2 != null) {
				y = input2.value[voice];
			}
			if (input3 != null) {
				z = input3.value[voice];
			}
			float value = 0.0f;
			try {
				if (expression != null) {
					value = (float)expression.evaluate();
				}
				if (!Float.isNaN(value) && !Float.isInfinite(value)) {
					output1.value[voice] = value;
				}
			} catch (ArithmeticException e) {
				// protect from arithmetic exceptions that can happen
			}
		}
		t += timeIncrement;
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		Node expr = expression;
		Link m1 = mod1;
		Link m2 = mod2;
		Link in1 = input1;
		Link in2 = input2;
		Link in3 = input3;
		Link out1 = output1;
		double dt = timeIncrement;
		double startT = t;
		double endT = startT;

		for (int voice = startVoice; voice <= endVoice; voice++) {
			float[] m1Buf = (m1 != null) ? m1.block[voice] : null;
			float[] m2Buf = (m2 != null) ? m2.block[voice] : null;
			float[] in1Buf = (in1 != null) ? in1.block[voice] : null;
			float[] in2Buf = (in2 != null) ? in2.block[voice] : null;
			float[] in3Buf = (in3 != null) ? in3.block[voice] : null;
			float[] out = out1.block[voice];

			double lm = lastm[voice];
			double lu = lastu[voice];
			double ln = lastn[voice];
			double lv = lastv[voice];
			float prevOut = out1.value[voice];

			m = 0.0;
			n = 0.0;
			x = 0.0;
			y = 0.0;
			z = 0.0;
			t = startT;

			for (int s = 0; s < blockSize; s++) {
				if (m1Buf != null) {
					double mv = m1Buf[s];
					m = mv;
					u = lu;
					if (lm <= 0.0 && mv > 0.0) {
						lu = 0.0;
					} else {
						lu += dt;
					}
					lm = mv;
				}
				if (m2Buf != null) {
					double nv = m2Buf[s];
					n = nv;
					v = lv;
					if (ln <= 0.0 && nv > 0.0) {
						lv = 0.0;
					} else {
						lv += dt;
					}
					ln = nv;
				}
				if (in1Buf != null) {
					x = in1Buf[s];
				}
				if (in2Buf != null) {
					y = in2Buf[s];
				}
				if (in3Buf != null) {
					z = in3Buf[s];
				}
				if (expr != null) {
					try {
						float value = (float) expr.evaluate();
						if (!Float.isNaN(value) && !Float.isInfinite(value)) {
							prevOut = value;
						}
					} catch (ArithmeticException e) {
						// protect from arithmetic exceptions that can happen
					}
				} else {
					prevOut = 0.0f;
				}
				out[s] = prevOut;
				t += dt;
			}
			endT = t;
			lastm[voice] = lm;
			lastu[voice] = lu;
			lastn[voice] = ln;
			lastv[voice] = lv;
			out1.value[voice] = prevOut;
			out1.voiceSilent[voice] = false;
		}
		t = (startVoice <= endVoice) ? endT : (startT + dt * blockSize);
	}

	@Override
	public void updateCC(int cc, double value) {
		if (aCC.cc == cc) {
			a = aCC.range(value);
		}
		if (bCC.cc == cc) {
			b = bCC.range(value);
		}
		if (cCC.cc == cc) {
			c = cCC.range(value);
		}
	}

}
