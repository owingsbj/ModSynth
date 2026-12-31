package com.gallantrealm.modsynth.module;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class FunctionTest {

	private static final double DELTA = 1e-9;

	@Test
	public void testMaxAndMinWithNumbers() throws Exception {
		Function fn = new Function();
		assertEquals(5.0, fn.parse("max(2, 5)").evaluate(), DELTA);
		assertEquals(5.0, fn.parse("max(5, 2)").evaluate(), DELTA);
		assertEquals(-1.0, fn.parse("max(-3, -1)").evaluate(), DELTA);
		assertEquals(2.0, fn.parse("min(2, 5)").evaluate(), DELTA);
		assertEquals(2.0, fn.parse("min(5, 2)").evaluate(), DELTA);
		assertEquals(-3.0, fn.parse("min(-3, -1)").evaluate(), DELTA);
	}

	@Test
	public void testMaxAndMinWithVariablesAndNoSpaces() throws Exception {
		Function fn = new Function();
		fn.x = 0.25;
		fn.y = -0.75;
		fn.a = 0.5;
		fn.b = 0.1;

		assertEquals(0.25, fn.parse("max(x, y)").evaluate(), DELTA);
		assertEquals(-0.75, fn.parse("min(x,y)").evaluate(), DELTA);
		assertEquals(0.5, fn.parse("MAX(A, B)").evaluate(), DELTA);
		assertEquals(0.1, fn.parse("MIN(a, b)").evaluate(), DELTA);
	}

	@Test
	public void testMaxAndMinWithComplexAndNestedExpressions() throws Exception {
		Function fn = new Function();
		fn.x = 1.5;
		fn.y = -2.0;
		fn.a = 0.0;
		fn.b = 1.0;

		// Clamping x into [a, b]
		assertEquals(1.0, fn.parse("max(a, min(x, b))").evaluate(), DELTA);
		fn.x = -0.5;
		assertEquals(0.0, fn.parse("max(a, min(x, b))").evaluate(), DELTA);
		fn.x = 0.4;
		assertEquals(0.4, fn.parse("max(a, min(x, b))").evaluate(), DELTA);

		// Arithmetic and unary ops inside args
		assertEquals(4.0, fn.parse("max(1 + 3, 2 * 1)").evaluate(), DELTA);
		assertEquals(-2.0, fn.parse("min(-y, y)").evaluate(), DELTA);
		assertEquals(2.0, fn.parse("max(abs(y), 1)").evaluate(), DELTA);
	}

	@Test
	public void testSingleArgFunctionsStillWork() throws Exception {
		Function fn = new Function();
		assertEquals(1.0, fn.parse("sin(0.5)").evaluate(), DELTA);
		assertEquals(-1.0, fn.parse("cos(1)").evaluate(), DELTA);
		assertEquals(3.0, fn.parse("sqrt(9)").evaluate(), DELTA);
		assertEquals(4.5, fn.parse("abs(-4.5)").evaluate(), DELTA);
		assertEquals(2.0, fn.parse("round(1.6)").evaluate(), DELTA);
		assertEquals(-1.0, fn.parse("signum(-5)").evaluate(), DELTA);
	}

	@Test
	public void testPowAndExp() throws Exception {
		Function fn = new Function();
		fn.x = 2.0;
		fn.y = -1.5;
		fn.u = 0.5;
		fn.a = 4.0;

		assertEquals(8.0, fn.parse("pow(2, 3)").evaluate(), DELTA);
		assertEquals(2.0, fn.parse("pow(4, 0.5)").evaluate(), DELTA);
		assertEquals(0.5, fn.parse("pow(2, -1)").evaluate(), DELTA);
		assertEquals(16.0, fn.parse("pow(x, a)").evaluate(), DELTA);
		assertEquals(1.0, fn.parse("exp(0)").evaluate(), DELTA);
		assertEquals(Math.E, fn.parse("exp(1)").evaluate(), DELTA);
		assertEquals(Math.exp(-2.0), fn.parse("exp(-u * a)").evaluate(), DELTA);
		assertEquals(Math.exp(-1.5), fn.parse("exp(-abs(y))").evaluate(), DELTA);
		assertEquals(4.0, fn.parse("pow(2, min(x, 3))").evaluate(), DELTA);
	}

	@Test
	public void testLogAndLog10() throws Exception {
		Function fn = new Function();
		fn.x = 100.0;
		fn.a = 3.0;

		assertEquals(0.0, fn.parse("log(1)").evaluate(), DELTA);
		assertEquals(1.0, fn.parse("log(exp(1))").evaluate(), DELTA);
		assertEquals(Math.log(100.0), fn.parse("log(x)").evaluate(), DELTA);
		assertEquals(0.0, fn.parse("log10(1)").evaluate(), DELTA);
		assertEquals(2.0, fn.parse("log10(100)").evaluate(), DELTA);
		assertEquals(2.0, fn.parse("LOG10(x)").evaluate(), DELTA);
		assertEquals(3.0, fn.parse("log10(pow(10, a))").evaluate(), DELTA);
	}

	@Test
	public void testInvalidArgumentCountsThrow() {
		Function fn = new Function();
		String[] invalidExpressions = {
			"max()",
			"max(1)",
			"max(1, 2, 3)",
			"max(1, )",
			"min(1)",
			"min(1, 2, 3)",
			"pow()",
			"pow(2)",
			"pow(2, 3, 4)",
			"exp()",
			"exp(1, 2)",
			"log()",
			"log(1, 2)",
			"log10()",
			"log10(1, 2)",
			"sin(1, 2)",
			"abs()"
		};
		for (String expr : invalidExpressions) {
			try {
				fn.parse(expr);
				fail("Expected parse failure for: " + expr);
			} catch (Exception expected) {
				// expected
			}
		}
	}
}
