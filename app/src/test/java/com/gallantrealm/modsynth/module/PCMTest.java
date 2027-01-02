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
}
