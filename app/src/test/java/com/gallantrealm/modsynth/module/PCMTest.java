package com.gallantrealm.modsynth.module;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class PCMTest {

	private static final int SAMPLE_RATE = 44100;

	private static PCM createInitializedPCM() {
		PCM pcm = new PCM();
		pcm.initialize(1, SAMPLE_RATE);
		pcm.input1 = new Module.Link(pcm, 1);
		pcm.input1.value = new float[1];
		pcm.notes = new PCM.Note[128];
		return pcm;
	}

	private static PCM.Note createNote(int noteOffset, int sampleRate, double tune) {
		PCM.Note note = new PCM.Note();
		short[] data = new short[] { 0, 1000, -1000, 0 };
		note.sampleL = new PCM.Sample(noteOffset, data, sampleRate, 0, 0, data.length - 1, tune);
		note.sampleR = new PCM.Sample(noteOffset, data, sampleRate, 0, 0, data.length - 1, tune);
		return note;
	}

	@Test
	public void testModSynthC4SelectsMidiKey60Not48() {
		PCM pcm = createInitializedPCM();
		PCM.Note midiC3 = createNote(0, SAMPLE_RATE, 0.0);
		PCM.Note midiC4 = createNote(0, SAMPLE_RATE, 0.0);
		pcm.notes[48] = midiC3;
		pcm.notes[60] = midiC4;

		// ModSynth pitch space uses C0 = 0, so C4 = 48 / 100 = 0.48
		pcm.input1.value[0] = 48.0f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);

		assertSame(midiC4.sampleL, pcm.voiceSampleL[0]);
		assertSame(midiC4.sampleR, pcm.voiceSampleR[0]);
		assertEquals((long) PCM.K64, pcm.fp_freqL[0]);
		assertEquals((long) PCM.K64, pcm.fp_freqR[0]);
	}

	@Test
	public void testPlaybackRateMatchesExactUnityAndScalesWithOffsetAndSampleRate() {
		PCM pcm = createInitializedPCM();
		// Same pitch as WAV loader: originalKey = 60, so noteOffset = key - 60
		for (int key = 0; key < 128; key++) {
			pcm.notes[key] = createNote(key - 60, SAMPLE_RATE, 0.0);
		}

		// C4 (0.48) -> key 60, noteOffset 0 -> exact 1.0x (K64)
		pcm.input1.value[0] = 48.0f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);
		assertEquals((long) PCM.K64, pcm.fp_freqL[0]);
		assertEquals((long) PCM.K64, pcm.fp_freqR[0]);

		// C5 (0.60) -> key 72, noteOffset +12 -> exact 2.0x
		pcm.input1.value[0] = 60.0f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);
		assertEquals((long) (2.0 * PCM.K64), pcm.fp_freqL[0]);
		assertEquals((long) (2.0 * PCM.K64), pcm.fp_freqR[0]);

		// C3 (0.36) -> key 48, noteOffset -12 -> exact 0.5x
		pcm.input1.value[0] = 36.0f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);
		assertEquals((long) (0.5 * PCM.K64), pcm.fp_freqL[0]);
		assertEquals((long) (0.5 * PCM.K64), pcm.fp_freqR[0]);

		// Sample at half host sample rate should step at half speed
		pcm.notes[60] = createNote(0, SAMPLE_RATE / 2, 0.0);
		pcm.lastPitch[0] = Float.NaN;
		pcm.input1.value[0] = 48.0f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);
		assertEquals((long) PCM.K64 / 2, pcm.fp_freqL[0]);
		assertEquals((long) PCM.K64 / 2, pcm.fp_freqR[0]);
	}

	@Test
	public void testFractionalPitchSelectsNearestMidiKeyAndAppliesOffset() {
		PCM pcm = createInitializedPCM();
		PCM.Note note60 = createNote(0, SAMPLE_RATE, 0.0);
		PCM.Note note61 = createNote(1, SAMPLE_RATE, 0.0);
		pcm.notes[60] = note60;
		pcm.notes[61] = note61;

		// 48.4 semitones above C0 -> MIDI 60.4 -> rounds to key 60 with +0.4 semitone offset
		pcm.input1.value[0] = 48.4f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);
		assertSame(note60.sampleL, pcm.voiceSampleL[0]);
		long expected604 = (long) (Math.pow(2.0, 0.4 / 12.0) * PCM.K64);
		assertEquals(expected604, pcm.fp_freqL[0]);

		// 48.6 semitones above C0 -> MIDI 60.6 -> rounds to key 61 with -0.4 semitone offset (still +0.6 above 60)
		pcm.input1.value[0] = 48.6f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);
		assertSame(note61.sampleL, pcm.voiceSampleL[0]);
		long expected606 = (long) (Math.pow(2.0, (-0.4 + 1.0) / 12.0) * PCM.K64);
		assertEquals(expected606, pcm.fp_freqL[0]);
	}

	@Test
	public void testOutOfRangePitchesClampKeyAndPreserveOffset() {
		PCM pcm = createInitializedPCM();
		PCM.Note lowest = createNote(0, SAMPLE_RATE, 0.0);
		PCM.Note highest = createNote(0, SAMPLE_RATE, 0.0);
		pcm.notes[0] = lowest;
		pcm.notes[127] = highest;

		// -13 semitones relative to C0 -> MIDI -1 -> clamps to key 0 with offset -1
		pcm.input1.value[0] = -13.0f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);
		assertSame(lowest.sampleL, pcm.voiceSampleL[0]);
		assertEquals((long) (Math.pow(2.0, -1.0 / 12.0) * PCM.K64), pcm.fp_freqL[0]);

		// +127 semitones relative to C0 -> MIDI 139 -> clamps to key 127 with offset +12 (2x)
		pcm.input1.value[0] = 127.0f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);
		assertSame(highest.sampleL, pcm.voiceSampleL[0]);
		assertEquals((long) (2.0 * PCM.K64), pcm.fp_freqL[0]);
	}

	@Test
	public void testTuneIsAppliedInOctaves() {
		PCM pcm = createInitializedPCM();
		// tune = +1.0 / 12.0 (+100 cents = +1 semitone)
		pcm.notes[60] = createNote(0, SAMPLE_RATE, 1.0 / 12.0);
		pcm.input1.value[0] = 48.0f / Module.NOTES_PER_VOLT;
		pcm.doEnvelope(0);
		assertEquals((long) (Math.pow(2.0, 1.0 / 12.0) * PCM.K64), pcm.fp_freqL[0]);
	}

	@Test
	public void testSustainToLinearMatchesSF2DecibelCurve() {
		assertEquals(1.0f, PCM.sustainToLinear(-10.0f), 1e-6f);
		assertEquals(1.0f, PCM.sustainToLinear(0.0f), 1e-6f);
		assertEquals((float) Math.pow(10.0, -60.0 / 200.0), PCM.sustainToLinear(60.0f), 1e-6f);
		assertEquals(0.1f, PCM.sustainToLinear(200.0f), 1e-6f);
		// epiano region sustainVolEnv = 496 cB (49.6 dB attenuation)
		assertEquals((float) Math.pow(10.0, -496.0 / 200.0), PCM.sustainToLinear(496.0f), 1e-6f);
		assertEquals(0.0f, PCM.sustainToLinear(1000.0f), 1e-6f);
		assertEquals(0.0f, PCM.sustainToLinear(1440.0f), 1e-6f);
	}

	@Test
	public void testFilterFcToHzMatchesSF2CentsCurve() {
		// epiano global initialFilterFc = 11151 cents (~5126 Hz)
		assertEquals((float) (8.176 * Math.pow(2.0, 11151.0 / 1200.0)), PCM.filterFcToHz(11151.0f), 0.1f);
		// lowest cutoff in builtin.sf2 = 4484 cents (~109 Hz)
		assertEquals((float) (8.176 * Math.pow(2.0, 4484.0 / 1200.0)), PCM.filterFcToHz(4484.0f), 0.05f);
		// SF2 min = 1500 cents (~19.44 Hz); values below clamp to 1500
		float minHz = (float) (8.176 * Math.pow(2.0, 1500.0 / 1200.0));
		assertEquals(minHz, PCM.filterFcToHz(1500.0f), 0.01f);
		assertEquals(minHz, PCM.filterFcToHz(0.0f), 0.01f);
		// Default/above-default values bypass the filter
		assertEquals(0.0f, PCM.filterFcToHz(13500.0f), 0.0f);
		assertEquals(0.0f, PCM.filterFcToHz(14400.0f), 0.0f);
	}

	private static PCM createPlaybackPCM(short[] data, float filterFc) {
		PCM pcm = new PCM();
		pcm.initialize(1, SAMPLE_RATE);
		pcm.input1 = new Module.Link(pcm, 1);
		pcm.input1.initializeBuffers(1, 1);
		pcm.mod1 = new Module.Link(pcm, 2);
		pcm.mod1.initializeBuffers(1, 1);
		pcm.output1 = new Module.Link(pcm, 0);
		pcm.output1.initializeBuffers(1, 1);
		pcm.output2 = new Module.Link(pcm, 0);
		pcm.output2.initializeBuffers(1, 1);
		pcm.notes = new PCM.Note[128];

		PCM.Note note = new PCM.Note();
		PCM.Sample sampleL = new PCM.Sample(0, data, SAMPLE_RATE, 1, 0, data.length - 1, 0.0);
		PCM.Sample sampleR = new PCM.Sample(0, data, SAMPLE_RATE, 1, 0, data.length - 1, 0.0);
		sampleL.filterFc = filterFc;
		sampleR.filterFc = filterFc;
		note.sampleL = sampleL;
		note.sampleR = sampleR;
		pcm.notes[60] = note;

		pcm.input1.value[0] = 48.0f / Module.NOTES_PER_VOLT;
		pcm.mod1.value[0] = 1.0f;
		pcm.doEnvelope(0); // gate-on resets phase & filter, sets volume = 0
		pcm.doEnvelope(0); // attack <= 0 advances volume to 1.0
		return pcm;
	}

	private static short[] makeSine(double freqHz, int length) {
		short[] data = new short[length];
		for (int i = 0; i < length; i++) {
			data[i] = (short) Math.round(20000.0 * Math.sin(2.0 * Math.PI * freqHz * i / SAMPLE_RATE));
		}
		return data;
	}

	private static double rms(float[] samples) {
		double sumSq = 0.0;
		for (int i = 512; i < samples.length; i++) {
			sumSq += samples[i] * samples[i];
		}
		return Math.sqrt(sumSq / (samples.length - 512));
	}

	@Test
	public void testLowPassFilterAttenuatesHighFrequencyAndPassesLowFrequency() {
		int len = 1024;
		short[] lowTone = makeSine(200.0, len);
		short[] highTone = makeSine(10000.0, len);

		PCM lowUnfiltered = createPlaybackPCM(lowTone, 0.0f);
		PCM lowFiltered = createPlaybackPCM(lowTone, 1000.0f);
		PCM highUnfiltered = createPlaybackPCM(highTone, 0.0f);
		PCM highFiltered = createPlaybackPCM(highTone, 1000.0f);

		float[] lu = new float[len], lf = new float[len], hu = new float[len], hf = new float[len];
		for (int i = 0; i < len; i++) {
			lowUnfiltered.doSynthesis(0, 0);
			lowFiltered.doSynthesis(0, 0);
			highUnfiltered.doSynthesis(0, 0);
			highFiltered.doSynthesis(0, 0);
			lu[i] = lowUnfiltered.output1.value[0];
			lf[i] = lowFiltered.output1.value[0];
			hu[i] = highUnfiltered.output1.value[0];
			hf[i] = highFiltered.output1.value[0];
		}

		double lowGain = rms(lf) / rms(lu);
		double highGain = rms(hf) / rms(hu);
		org.junit.Assert.assertTrue("Expected 200 Hz to pass near unity, got " + lowGain, lowGain > 0.95 && lowGain < 1.05);
		org.junit.Assert.assertTrue("Expected 10 kHz to be strongly attenuated by 1 kHz LP, got " + highGain, highGain < 0.05);
	}

	@Test
	public void testFilteredBlockMatchesPerSampleIncludingMidBlockEnd() {
		int blockSize = 32;
		short[] shortL = makeSine(3000.0, 12);
		short[] longR = makeSine(3000.0, 64);

		PCM legacy = new PCM();
		legacy.initialize(1, SAMPLE_RATE);
		legacy.input1 = new Module.Link(legacy, 1);
		legacy.input1.initializeBuffers(1, blockSize);
		legacy.mod1 = new Module.Link(legacy, 2);
		legacy.mod1.initializeBuffers(1, blockSize);
		legacy.output1 = new Module.Link(legacy, 0);
		legacy.output1.initializeBuffers(1, blockSize);
		legacy.output2 = new Module.Link(legacy, 0);
		legacy.output2.initializeBuffers(1, blockSize);
		legacy.notes = new PCM.Note[128];

		PCM block = new PCM();
		block.initialize(1, SAMPLE_RATE);
		block.input1 = new Module.Link(block, 1);
		block.input1.initializeBuffers(1, blockSize);
		block.mod1 = new Module.Link(block, 2);
		block.mod1.initializeBuffers(1, blockSize);
		block.output1 = new Module.Link(block, 0);
		block.output1.initializeBuffers(1, blockSize);
		block.output2 = new Module.Link(block, 0);
		block.output2.initializeBuffers(1, blockSize);
		block.notes = new PCM.Note[128];

		PCM.Sample sL1 = new PCM.Sample(0, shortL, SAMPLE_RATE, 0, 0, shortL.length - 1, 0.0);
		PCM.Sample sR1 = new PCM.Sample(0, longR, SAMPLE_RATE, 0, 0, longR.length - 1, 0.0);
		sL1.filterFc = 1500.0f;
		sR1.filterFc = 2500.0f;
		legacy.notes[60] = new PCM.Note();
		legacy.notes[60].sampleL = sL1;
		legacy.notes[60].sampleR = sR1;

		PCM.Sample sL2 = new PCM.Sample(0, shortL, SAMPLE_RATE, 0, 0, shortL.length - 1, 0.0);
		PCM.Sample sR2 = new PCM.Sample(0, longR, SAMPLE_RATE, 0, 0, longR.length - 1, 0.0);
		sL2.filterFc = 1500.0f;
		sR2.filterFc = 2500.0f;
		block.notes[60] = new PCM.Note();
		block.notes[60].sampleL = sL2;
		block.notes[60].sampleR = sR2;

		legacy.input1.value[0] = 48.0f / Module.NOTES_PER_VOLT;
		legacy.mod1.value[0] = 1.0f;
		block.input1.value[0] = 48.0f / Module.NOTES_PER_VOLT;
		block.mod1.value[0] = 1.0f;

		legacy.doEnvelope(0);
		legacy.doEnvelope(0);
		block.doEnvelope(0);
		block.doEnvelope(0);
		block.doSynthesisBlock(0, 0, blockSize);

		float maxAbsL = 0.0f;
		float maxAbsR = 0.0f;
		for (int s = 0; s < blockSize; s++) {
			legacy.doSynthesis(0, 0);
			assertEquals("L mismatch at sample " + s, legacy.output1.value[0], block.output1.block[0][s], 1e-6f);
			assertEquals("R mismatch at sample " + s, legacy.output2.value[0], block.output2.block[0][s], 1e-6f);
			maxAbsL = Math.max(maxAbsL, Math.abs(legacy.output1.value[0]));
			maxAbsR = Math.max(maxAbsR, Math.abs(legacy.output2.value[0]));
		}
		org.junit.Assert.assertTrue("Expected non-silent L output", maxAbsL > 0.01f);
		org.junit.Assert.assertTrue("Expected non-silent R output", maxAbsR > 0.01f);
		assertEquals(0.0f, block.output1.block[0][11], 0.0f);
		assertEquals(legacy.playing[0], block.playing[0]);
	}

	@Test
	public void testFilterBypassedAtHighCutoff() {
		int len = 32;
		short[] data = makeSine(8000.0, len);
		PCM unfiltered = createPlaybackPCM(data, 0.0f);
		PCM aboveLimit = createPlaybackPCM(data, SAMPLE_RATE * 0.46f);

		float maxAbs = 0.0f;
		for (int i = 0; i < len; i++) {
			unfiltered.doSynthesis(0, 0);
			aboveLimit.doSynthesis(0, 0);
			assertEquals(unfiltered.output1.value[0], aboveLimit.output1.value[0], 0.0f);
			maxAbs = Math.max(maxAbs, Math.abs(unfiltered.output1.value[0]));
		}
		org.junit.Assert.assertTrue("Expected non-silent output", maxAbs > 0.01f);
	}

	@Test
	public void testGateOnResetsFilterState() {
		int len = 64;
		short[] data = makeSine(500.0, len);
		PCM pcm = createPlaybackPCM(data, 1000.0f);

		// Play first note to populate filter delay lines
		for (int i = 0; i < 32; i++) {
			pcm.doSynthesis(0, 0);
		}
		// Release and retrigger
		pcm.mod1.value[0] = 0.0f;
		pcm.doEnvelope(0);
		pcm.mod1.value[0] = 1.0f;
		pcm.doEnvelope(0); // gate-on resets filter & phase
		pcm.doEnvelope(0); // volume -> 1.0
		pcm.doSynthesis(0, 0);
		float afterRetrigger = pcm.output1.value[0];

		PCM fresh = createPlaybackPCM(data, 1000.0f);
		fresh.doSynthesis(0, 0);
		org.junit.Assert.assertTrue("Expected non-silent output after retrigger", Math.abs(afterRetrigger) > 1e-4f);
		assertEquals(fresh.output1.value[0], afterRetrigger, 1e-6f);
	}

	@Test
	public void testUnmappedKeyClearsVoiceStateAndPlaysSilence() {
		short[] data = makeSine(440.0, 64);
		PCM pcm = createPlaybackPCM(data, 0.0f);

		// Play mapped key (MIDI 60 / ModSynth 48) and verify non-silent output
		pcm.doSynthesis(0, 0);
		org.junit.Assert.assertTrue("Expected mapped key to be playing", pcm.playing[0]);
		org.junit.Assert.assertNotNull(pcm.voiceSampleL[0]);
		org.junit.Assert.assertTrue(pcm.fp_freqL[0] > 0);

		// Release and press unmapped key (MIDI 95 / ModSynth 83, like celesta above A#6)
		pcm.mod1.value[0] = 0.0f;
		pcm.doEnvelope(0);
		pcm.input1.value[0] = 83.0f / Module.NOTES_PER_VOLT;
		pcm.mod1.value[0] = 1.0f;
		pcm.doEnvelope(0);
		pcm.doEnvelope(0);
		pcm.doSynthesis(0, 0);

		org.junit.Assert.assertNull(pcm.voiceSampleL[0]);
		org.junit.Assert.assertNull(pcm.voiceSampleR[0]);
		org.junit.Assert.assertNull(pcm.voiceArrayL[0]);
		org.junit.Assert.assertNull(pcm.voiceArrayR[0]);
		assertEquals(0L, pcm.fp_freqL[0]);
		assertEquals(0L, pcm.fp_freqR[0]);
		org.junit.Assert.assertFalse(pcm.playing[0]);
		assertEquals(0.0f, pcm.volume[0], 0.0f);
		assertEquals(0.0f, pcm.output1.value[0], 0.0f);
		assertEquals(0.0f, pcm.output2.value[0], 0.0f);

		// Release and press mapped key again — should resume playing cleanly
		pcm.mod1.value[0] = 0.0f;
		pcm.doEnvelope(0);
		pcm.input1.value[0] = 48.0f / Module.NOTES_PER_VOLT;
		pcm.mod1.value[0] = 1.0f;
		pcm.doEnvelope(0);
		pcm.doEnvelope(0);
		pcm.doSynthesis(0, 0);
		pcm.doSynthesis(0, 0);
		org.junit.Assert.assertTrue(pcm.playing[0]);
		org.junit.Assert.assertTrue("Expected mapped key to play again", Math.abs(pcm.output1.value[0]) > 1e-4f);
	}
}
