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
	public void testFreshVoiceWithPortamentoStartsAtTargetPitch() {
		Keyboard keyboard = new Keyboard();
		keyboard.voices = 5;
		keyboard.portamento = 0.8;
		keyboard.initialize(5, 44100);

		keyboard.notePress(48, 1.0f);
		keyboard.doEnvelope(0);
		float firstTickPitch = keyboard.output1.value[0];

		assertEquals(48.0f / Module.NOTES_PER_VOLT, firstTickPitch, DELTA);
	}

	@Test
	public void testReusedVoiceWithPortamentoGlidesFromPreviousNote() {
		Keyboard keyboard = new Keyboard();
		keyboard.voices = 2;
		keyboard.portamento = 0.8;
		keyboard.initialize(2, 44100);

		// Press and release on voice 0
		keyboard.notePress(36, 1.0f);
		keyboard.doEnvelope(0);
		float note36Pitch = 36.0f / Module.NOTES_PER_VOLT;
		assertEquals(note36Pitch, keyboard.output1.value[0], DELTA);
		keyboard.noteRelease(36);
		keyboard.doEnvelope(0);

		// Fill voice 1 so voice 0 is the oldest released voice, then press note 48 on voice 0
		keyboard.notePress(60, 1.0f);
		keyboard.doEnvelope(1);
		keyboard.noteRelease(60);
		keyboard.doEnvelope(1);

		keyboard.notePress(48, 1.0f);
		keyboard.doEnvelope(0);
		float targetPitch = 48.0f / Module.NOTES_PER_VOLT;
		assertTrue("Expected reused voice pitch to start between 36 and 48",
				keyboard.output1.value[0] > note36Pitch && keyboard.output1.value[0] < targetPitch);
	}

	@Test
	public void testPortamentoThresholdMatchesSliderProgress() {
		assertEquals(0, Keyboard.portamentoToProgress(0.0));
		assertEquals(0, Keyboard.portamentoToProgress(0.29));
		assertEquals(0, Keyboard.portamentoToProgress(Math.nextDown(Keyboard.MIN_PORTAMENTO)));
		assertEquals(1, Keyboard.portamentoToProgress(Keyboard.MIN_PORTAMENTO));
		assertEquals(99, Keyboard.portamentoToProgress(Math.pow(0.99, 0.1)));
		assertEquals(99, Keyboard.portamentoToProgress(1.0));

		Keyboard keyboard = new Keyboard();
		keyboard.voices = 2;
		keyboard.portamento = 0.29;
		keyboard.initialize(2, 44100);

		keyboard.notePress(36, 1.0f);
		keyboard.doEnvelope(0);
		keyboard.noteRelease(36);
		keyboard.doEnvelope(0);
		keyboard.notePress(60, 1.0f);
		keyboard.doEnvelope(1);
		keyboard.noteRelease(60);
		keyboard.doEnvelope(1);

		keyboard.notePress(48, 1.0f);
		keyboard.doEnvelope(0);
		// Below MIN_PORTAMENTO (displays as 0): jumps directly to note 48 without gliding
		assertEquals(48.0f / Module.NOTES_PER_VOLT, keyboard.output1.value[0], DELTA);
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
	public void testPitchBendCC() {
		Keyboard keyboard = new Keyboard();
		keyboard.pitchBendRange = 12;
		keyboard.initialize(1, 44100);
		keyboard.pitchBendCC.cc = 20;

		keyboard.notePress(12, 1.0f);
		keyboard.doEnvelope(0);
		float basePitch = keyboard.output1.value[0];

		keyboard.updateCC(20, 0.0);
		assertEquals(-1.0f, keyboard.getPitchBend(), DELTA);
		keyboard.doEnvelope(0);
		assertEquals(basePitch - 12.0f / Module.NOTES_PER_VOLT, keyboard.output1.value[0], DELTA);

		keyboard.updateCC(20, 0.5);
		assertEquals(0.0f, keyboard.getPitchBend(), DELTA);
		keyboard.doEnvelope(0);
		assertEquals(basePitch, keyboard.output1.value[0], DELTA);

		keyboard.updateCC(20, 1.0);
		assertEquals(1.0f, keyboard.getPitchBend(), DELTA);
		keyboard.doEnvelope(0);
		assertEquals(basePitch + 12.0f / Module.NOTES_PER_VOLT, keyboard.output1.value[0], DELTA);
	}

	@Test
	public void testPitchBendCCInvertAndRange() {
		Keyboard keyboard = new Keyboard();
		keyboard.initialize(1, 44100);
		keyboard.pitchBendCC.cc = 21;
		keyboard.pitchBendCC.invert = true;

		keyboard.updateCC(21, 0.0);
		assertEquals(1.0f, keyboard.getPitchBend(), DELTA);

		keyboard.updateCC(21, 1.0);
		assertEquals(-1.0f, keyboard.getPitchBend(), DELTA);

		keyboard.pitchBendCC.invert = false;
		keyboard.pitchBendCC.minRange = 50;
		keyboard.pitchBendCC.maxRange = 100;

		keyboard.updateCC(21, 0.0);
		assertEquals(0.0f, keyboard.getPitchBend(), DELTA);

		keyboard.updateCC(21, 1.0);
		assertEquals(1.0f, keyboard.getPitchBend(), DELTA);
	}

	@Test
	public void testSerializationPreservesPitchBendCC() throws Exception {
		Keyboard keyboard = new Keyboard();
		keyboard.initialize(1, 44100);
		keyboard.pitchBendRange = 12;
		keyboard.pitchBendCC.cc = 7;
		keyboard.pitchBendCC.minRange = 25;
		keyboard.pitchBendCC.maxRange = 75;
		keyboard.pitchBendCC.invert = true;

		Keyboard restored = roundTripSerialize(keyboard);
		restored.initialize(1, 44100);

		assertEquals(12, restored.pitchBendRange);
		assertNotNull(restored.pitchBendCC);
		assertEquals(7, restored.pitchBendCC.cc);
		assertEquals(25, restored.pitchBendCC.minRange);
		assertEquals(75, restored.pitchBendCC.maxRange);
		assertTrue(restored.pitchBendCC.invert);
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
