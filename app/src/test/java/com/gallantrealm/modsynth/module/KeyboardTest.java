package com.gallantrealm.modsynth.module;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import com.gallantrealm.modsynth.Instrument;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class KeyboardTest {

	private static final float DELTA = 1e-5f;

	@Test
	public void testDefaultPitchBendRangeIsTwoSemitones() {
		Keyboard keyboard = new Keyboard();
		assertEquals(2, keyboard.pitchBendRange);
		assertTrue(keyboard.pitchBendRangeSet);

		keyboard.initialize(1, 44100);
		keyboard.notePress(0, 1.0f);
		keyboard.doEnvelope(0);
		float basePitch = keyboard.output1.value[0];

		keyboard.pitchBend(1.0f);
		keyboard.doEnvelope(0);
		assertEquals(basePitch + 2.0f / Module.NOTES_PER_VOLT, keyboard.output1.value[0], DELTA);

		keyboard.pitchBend(-1.0f);
		keyboard.doEnvelope(0);
		assertEquals(basePitch - 2.0f / Module.NOTES_PER_VOLT, keyboard.output1.value[0], DELTA);
	}

	@Test
	public void testPitchBendRangeZeroDisablesPitchBend() {
		Keyboard keyboard = new Keyboard();
		keyboard.pitchBendRange = 0;
		keyboard.initialize(1, 44100);

		keyboard.notePress(12, 1.0f);
		keyboard.doEnvelope(0);
		float basePitch = keyboard.output1.value[0];

		keyboard.pitchBend(1.0f);
		keyboard.doEnvelope(0);
		assertEquals(basePitch, keyboard.output1.value[0], DELTA);

		keyboard.pitchBend(-1.0f);
		keyboard.doEnvelope(0);
		assertEquals(basePitch, keyboard.output1.value[0], DELTA);
	}

	@Test
	public void testPitchBendRangeUpToTenSemitones() {
		Keyboard keyboard = new Keyboard();
		keyboard.pitchBendRange = 10;
		keyboard.initialize(1, 44100);

		keyboard.notePress(12, 1.0f);
		keyboard.doEnvelope(0);
		float basePitch = keyboard.output1.value[0];

		keyboard.pitchBend(1.0f);
		keyboard.doEnvelope(0);
		assertEquals(basePitch + 10.0f / Module.NOTES_PER_VOLT, keyboard.output1.value[0], DELTA);

		keyboard.pitchBend(-0.5f);
		keyboard.doEnvelope(0);
		assertEquals(basePitch - 5.0f / Module.NOTES_PER_VOLT, keyboard.output1.value[0], DELTA);
	}

	@Test
	public void testPitchBendWithPortamentoDoesNotAccumulate() {
		Keyboard keyboard = new Keyboard();
		keyboard.pitchBendRange = 7;
		keyboard.portamento = 0.8;
		keyboard.initialize(1, 44100);

		keyboard.notePress(12, 1.0f);
		// Let portamento settle onto the note without bend
		for (int i = 0; i < 500; i++) {
			keyboard.doEnvelope(0);
		}
		float settledPitch = keyboard.output1.value[0];

		keyboard.pitchBend(1.0f);
		for (int i = 0; i < 50; i++) {
			keyboard.doEnvelope(0);
		}
		assertEquals(settledPitch + 7.0f / Module.NOTES_PER_VOLT, keyboard.output1.value[0], DELTA);
	}

	@Test
	public void testLegacyMigrationDefaultsToTwoSemitones() {
		Keyboard legacy = new Keyboard();
		legacy.pitchBendRangeSet = false;
		legacy.pitchBendRange = 0;

		legacy.initialize(1, 44100);

		assertEquals(2, legacy.pitchBendRange);
		assertTrue(legacy.pitchBendRangeSet);
	}

	@Test
	public void testSerializationPreservesZeroAndCustomPitchBendRange() throws Exception {
		Keyboard zeroRange = new Keyboard();
		zeroRange.pitchBendRange = 0;
		Keyboard restoredZero = roundTripSerialize(zeroRange);
		assertEquals(0, restoredZero.pitchBendRange);
		assertTrue(restoredZero.pitchBendRangeSet);
		restoredZero.initialize(1, 44100);
		assertEquals(0, restoredZero.pitchBendRange);

		Keyboard customRange = new Keyboard();
		customRange.pitchBendRange = 10;
		Keyboard restoredCustom = roundTripSerialize(customRange);
		assertEquals(10, restoredCustom.pitchBendRange);
		assertTrue(restoredCustom.pitchBendRangeSet);
	}

	@Test
	public void testDeserializingBundledLegacyPresetDefaultsToTwo() throws Exception {
		File preset = new File("src/main/assets/Instruments/Basic.modsynth");
		if (!preset.exists()) {
			preset = new File("app/src/main/assets/Instruments/Basic.modsynth");
		}
		assertTrue("Expected bundled preset to exist at " + preset.getAbsolutePath(), preset.exists());

		try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(preset))) {
			Instrument instrument = (Instrument) in.readObject();
			Keyboard keyboard = instrument.getKeyboardModule();
			assertNotNull(keyboard);
			assertEquals(2, keyboard.pitchBendRange);
			assertTrue(keyboard.pitchBendRangeSet);
		}
	}

	@Test
	public void testPitchBendRangeCC() {
		Keyboard keyboard = new Keyboard();
		keyboard.initialize(1, 44100);
		keyboard.pitchBendRangeCC.cc = 20;

		keyboard.updateCC(20, 0.0);
		assertEquals(0, keyboard.pitchBendRange);

		keyboard.updateCC(20, 0.5);
		assertEquals(5, keyboard.pitchBendRange);

		keyboard.updateCC(20, 1.0);
		assertEquals(10, keyboard.pitchBendRange);
	}

	private static Keyboard roundTripSerialize(Keyboard keyboard) throws Exception {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		try (ObjectOutputStream out = new ObjectOutputStream(baos)) {
			out.writeObject(keyboard);
		}
		try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
			return (Keyboard) in.readObject();
		}
	}
}
