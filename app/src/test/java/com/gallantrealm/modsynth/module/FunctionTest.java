package com.gallantrealm.modsynth.module;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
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
		assertEquals(1.0, fn.parse("sin(0.25)").evaluate(), DELTA);
		assertEquals(0.0, fn.parse("sin(0.5)").evaluate(), DELTA);
		assertEquals(-1.0, fn.parse("sin(0.75)").evaluate(), DELTA);
		assertEquals(-1.0, fn.parse("cos(0.5)").evaluate(), DELTA);
		assertEquals(1.0, fn.parse("cos(1)").evaluate(), DELTA);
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
	public void testMigrateSinCosExpressionStrings() {
		assertEquals("sin(0.5 * x)", Function.migrateSinCosToNormalizedPhase("sin(x)"));
		assertEquals("cos(0.5 * 2 * t)", Function.migrateSinCosToNormalizedPhase("cos(2 * t)"));
		assertEquals("sin(0.5 * (x + 1))", Function.migrateSinCosToNormalizedPhase("sin(x + 1)"));
		assertEquals("cos(0.5 * (x - y))", Function.migrateSinCosToNormalizedPhase("cos(x - y)"));
		assertEquals("sin(0.5 * (x + 1))", Function.migrateSinCosToNormalizedPhase("sin((x + 1))"));
		assertEquals("sin(0.5 * ((x + 1) + (y + 2)))", Function.migrateSinCosToNormalizedPhase("sin((x + 1) + (y + 2))"));
		assertEquals("sin(0.5 * cos(0.5 * x))", Function.migrateSinCosToNormalizedPhase("sin(cos(x))"));
		assertEquals("sin(0.5 * (x + cos(0.5 * (y + 1))))", Function.migrateSinCosToNormalizedPhase("sin(x + cos(y + 1))"));
		assertEquals("SIN(0.5 * x) + Cos(0.5 * y)", Function.migrateSinCosToNormalizedPhase("SIN(x) + Cos(y)"));
		assertEquals("min(sin(0.5 * x), cos(0.5 * y))", Function.migrateSinCosToNormalizedPhase("min(sin(x), cos(y))"));
		assertEquals("sin(0.5 * (x % 2))", Function.migrateSinCosToNormalizedPhase("sin(x % 2)"));
		assertEquals("sin(0.5 * -x)", Function.migrateSinCosToNormalizedPhase("sin(-x)"));
		assertEquals("x + y * 2", Function.migrateSinCosToNormalizedPhase("x + y * 2"));
		assertEquals("asin(x)", Function.migrateSinCosToNormalizedPhase("asin(x)"));
		assertEquals("sin(x", Function.migrateSinCosToNormalizedPhase("sin(x"));
	}

	@Test
	public void testInitializeMigrationAndIdempotence() {
		// New Function defaults to normalizedPhase = true and is not migrated
		Function newFn = new Function();
		assertTrue(newFn.normalizedPhase);
		newFn.expressionString = "sin(x)";
		newFn.initialize(1, 44100);
		assertEquals("sin(x)", newFn.expressionString);
		newFn.x = 0.25;
		assertEquals(1.0, newFn.expression.evaluate(), DELTA);

		// Legacy deserialized Function (normalizedPhase = false) is migrated once on initialize
		Function legacyFn = new Function();
		legacyFn.normalizedPhase = false;
		legacyFn.expressionString = "sin(x + 1) + cos(y)";
		legacyFn.initialize(1, 44100);
		assertTrue(legacyFn.normalizedPhase);
		assertEquals("sin(0.5 * (x + 1)) + cos(0.5 * y)", legacyFn.expressionString);

		// Verify migrated formula matches old Math.PI-scaled semantics
		legacyFn.x = 0.3;
		legacyFn.y = 0.7;
		double expectedLegacyValue = Math.sin((0.3 + 1.0) * Math.PI) + Math.cos(0.7 * Math.PI);
		assertEquals(expectedLegacyValue, legacyFn.expression.evaluate(), DELTA);

		// Re-initializing does not migrate a second time
		legacyFn.initialize(1, 44100);
		assertEquals("sin(0.5 * (x + 1)) + cos(0.5 * y)", legacyFn.expressionString);

		// Null expressionString on legacy module does not throw and still marks migrated
		Function emptyLegacy = new Function();
		emptyLegacy.normalizedPhase = false;
		emptyLegacy.expressionString = null;
		emptyLegacy.initialize(1, 44100);
		assertTrue(emptyLegacy.normalizedPhase);
		assertNull(emptyLegacy.expressionString);
	}

	@Test
	public void testTrigFunctionsNormalizedPhase() throws Exception {
		Function fn = new Function();
		fn.x = 1.0;
		fn.y = 1.0;

		assertEquals(0.0, fn.parse("tan(0)").evaluate(), DELTA);
		assertEquals(1.0, fn.parse("tan(0.125)").evaluate(), DELTA);
		assertEquals(-1.0, fn.parse("tan(-0.125)").evaluate(), DELTA);

		assertEquals(0.0, fn.parse("asin(0)").evaluate(), DELTA);
		assertEquals(0.25, fn.parse("asin(1)").evaluate(), DELTA);
		assertEquals(-0.25, fn.parse("asin(-1)").evaluate(), DELTA);
		assertEquals(0.15, fn.parse("asin(sin(0.15))").evaluate(), DELTA);

		assertEquals(0.0, fn.parse("acos(1)").evaluate(), DELTA);
		assertEquals(0.25, fn.parse("acos(0)").evaluate(), DELTA);
		assertEquals(0.5, fn.parse("acos(-1)").evaluate(), DELTA);
		assertEquals(0.35, fn.parse("acos(cos(0.35))").evaluate(), DELTA);

		assertEquals(0.0, fn.parse("atan(0)").evaluate(), DELTA);
		assertEquals(0.125, fn.parse("atan(1)").evaluate(), DELTA);
		assertEquals(-0.125, fn.parse("atan(-1)").evaluate(), DELTA);
		assertEquals(0.1, fn.parse("atan(tan(0.1))").evaluate(), DELTA);

		assertEquals(0.0, fn.parse("atan2(0, 1)").evaluate(), DELTA);
		assertEquals(0.25, fn.parse("atan2(1, 0)").evaluate(), DELTA);
		assertEquals(0.5, fn.parse("atan2(0, -1)").evaluate(), DELTA);
		assertEquals(-0.25, fn.parse("atan2(-1, 0)").evaluate(), DELTA);
		assertEquals(0.125, fn.parse("ATAN2(y, x)").evaluate(), DELTA);
	}

	@Test
	public void testHyperbolicFunctions() throws Exception {
		Function fn = new Function();
		fn.x = 0.5;
		fn.a = 3.0;

		assertEquals(0.0, fn.parse("sinh(0)").evaluate(), DELTA);
		assertEquals(Math.sinh(1.5), fn.parse("sinh(1.5)").evaluate(), DELTA);
		assertEquals(Math.sinh(-2.0), fn.parse("SINH(-2)").evaluate(), DELTA);

		assertEquals(1.0, fn.parse("cosh(0)").evaluate(), DELTA);
		assertEquals(Math.cosh(1.5), fn.parse("cosh(1.5)").evaluate(), DELTA);
		assertEquals(Math.cosh(-2.0), fn.parse("COSH(-2)").evaluate(), DELTA);

		assertEquals(0.0, fn.parse("tanh(0)").evaluate(), DELTA);
		assertEquals(Math.tanh(1.0), fn.parse("tanh(1)").evaluate(), DELTA);
		assertEquals(Math.tanh(-1.0), fn.parse("tanh(-1)").evaluate(), DELTA);
		assertEquals(Math.tanh(1.5), fn.parse("TANH(x * a)").evaluate(), DELTA);

		assertEquals(0.0, fn.parse("asinh(0)").evaluate(), DELTA);
		assertEquals(2.5, fn.parse("asinh(sinh(2.5))").evaluate(), DELTA);
		assertEquals(-2.5, fn.parse("asinh(sinh(-2.5))").evaluate(), DELTA);

		assertEquals(0.0, fn.parse("acosh(1)").evaluate(), DELTA);
		assertEquals(2.5, fn.parse("acosh(cosh(2.5))").evaluate(), DELTA);

		assertEquals(0.0, fn.parse("atanh(0)").evaluate(), DELTA);
		assertEquals(0.75, fn.parse("atanh(tanh(0.75))").evaluate(), DELTA);
		assertEquals(-0.75, fn.parse("atanh(tanh(-0.75))").evaluate(), DELTA);
	}

	@Test
	public void testFloorAndCeil() throws Exception {
		Function fn = new Function();
		fn.x = 2.7;
		fn.y = -2.3;

		assertEquals(2.0, fn.parse("floor(2.7)").evaluate(), DELTA);
		assertEquals(-3.0, fn.parse("floor(-2.3)").evaluate(), DELTA);
		assertEquals(2.0, fn.parse("FLOOR(x)").evaluate(), DELTA);
		assertEquals(0.7, fn.parse("x - floor(x)").evaluate(), DELTA);

		assertEquals(3.0, fn.parse("ceil(2.1)").evaluate(), DELTA);
		assertEquals(-2.0, fn.parse("ceil(-2.3)").evaluate(), DELTA);
		assertEquals(-2.0, fn.parse("CEIL(y)").evaluate(), DELTA);
		assertEquals(3.0, fn.parse("ceil(3.0)").evaluate(), DELTA);
	}

	@Test
	public void testModAndFract() throws Exception {
		Function fn = new Function();
		fn.x = 2.75;
		fn.y = -0.25;

		assertEquals(0.75, fn.parse("fract(2.75)").evaluate(), DELTA);
		assertEquals(0.0, fn.parse("fract(3.0)").evaluate(), DELTA);
		assertEquals(0.75, fn.parse("fract(-0.25)").evaluate(), DELTA);
		assertEquals(0.75, fn.parse("FRACT(x)").evaluate(), DELTA);
		assertEquals(0.75, fn.parse("fract(y)").evaluate(), DELTA);

		assertEquals(2.0, fn.parse("mod(5, 3)").evaluate(), DELTA);
		assertEquals(2.0, fn.parse("mod(-1, 3)").evaluate(), DELTA);
		assertEquals(0.0, fn.parse("mod(6, 3)").evaluate(), DELTA);
		assertEquals(0.75, fn.parse("mod(y, 1)").evaluate(), DELTA);
		assertEquals(-1.0, fn.parse("mod(5, -3)").evaluate(), DELTA);
		assertEquals(-2.0, fn.parse("MOD(-5, -3)").evaluate(), DELTA);
	}

	@Test
	public void testEmptyAndNullExpressions() throws Exception {
		Function fn = new Function();
		assertNull(fn.parse(null));
		assertNull(fn.parse(""));
		assertNull(fn.parse("   "));

		// Default newly-created Function initializes cleanly with empty expressionString
		fn.initialize(1, 44100);
		assertNull(fn.expression);
	}

	@Test
	public void testDoSynthesisPreservesPreviousOutputOnNaNAndInfinity() {
		Function fn = new Function();
		fn.input1 = new Module.Link(fn, 0);
		fn.input1.value = new float[2];

		// NaN from sqrt(negative) preserves previous value while finite voice updates
		fn.expressionString = "sqrt(x)";
		fn.initialize(2, 44100);
		fn.output1.value[0] = 0.25f;
		fn.output1.value[1] = 0.75f;
		fn.input1.value[0] = 4.0f;
		fn.input1.value[1] = -1.0f;
		fn.doSynthesis(0, 1);
		assertEquals(2.0f, fn.output1.value[0], (float) DELTA);
		assertEquals(0.75f, fn.output1.value[1], (float) DELTA);

		// +Infinity from 1 / 0 preserves previous value
		fn.expressionString = "1 / x";
		fn.initialize(1, 44100);
		fn.output1.value[0] = 0.42f;
		fn.input1.value[0] = 0.0f;
		fn.doSynthesis(0, 0);
		assertEquals(0.42f, fn.output1.value[0], (float) DELTA);

		// -Infinity from log(0) preserves previous value
		fn.expressionString = "log(x)";
		fn.initialize(1, 44100);
		fn.output1.value[0] = -0.33f;
		fn.input1.value[0] = 0.0f;
		fn.doSynthesis(0, 0);
		assertEquals(-0.33f, fn.output1.value[0], (float) DELTA);

		// Float overflow from exp(200) (finite double, Infinite float) preserves previous value
		fn.expressionString = "exp(x)";
		fn.initialize(1, 44100);
		fn.output1.value[0] = 0.55f;
		fn.input1.value[0] = 200.0f;
		fn.doSynthesis(0, 0);
		assertEquals(0.55f, fn.output1.value[0], (float) DELTA);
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
			"mod()",
			"mod(1)",
			"mod(1, 2, 3)",
			"exp()",
			"exp(1, 2)",
			"log()",
			"log(1, 2)",
			"log10()",
			"log10(1, 2)",
			"floor()",
			"floor(1, 2)",
			"ceil()",
			"ceil(1, 2)",
			"fract()",
			"fract(1, 2)",
			"tan()",
			"tan(1, 2)",
			"asin()",
			"asin(1, 2)",
			"acos()",
			"acos(1, 2)",
			"atan()",
			"atan(1, 2)",
			"sinh()",
			"sinh(1, 2)",
			"cosh()",
			"cosh(1, 2)",
			"tanh()",
			"tanh(1, 2)",
			"asinh()",
			"asinh(1, 2)",
			"acosh()",
			"acosh(1, 2)",
			"atanh()",
			"atanh(1, 2)",
			"atan2()",
			"atan2(1)",
			"atan2(1, 2, 3)",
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
