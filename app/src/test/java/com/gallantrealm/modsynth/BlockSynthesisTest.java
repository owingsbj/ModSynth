package com.gallantrealm.modsynth;

import com.gallantrealm.modsynth.module.Amp;
import com.gallantrealm.modsynth.module.Compressor;
import com.gallantrealm.modsynth.module.Crusher;
import com.gallantrealm.modsynth.module.Delay;
import com.gallantrealm.modsynth.module.Envelope;
import com.gallantrealm.modsynth.module.Filter;
import com.gallantrealm.modsynth.module.Function;
import com.gallantrealm.modsynth.module.Glide;
import com.gallantrealm.modsynth.module.Keyboard;
import com.gallantrealm.modsynth.module.LFO;
import com.gallantrealm.modsynth.module.Melody;
import com.gallantrealm.modsynth.module.Mixer;
import com.gallantrealm.modsynth.module.Module;
import com.gallantrealm.modsynth.module.MultiOsc;
import com.gallantrealm.modsynth.module.Operator;
import com.gallantrealm.modsynth.module.Oscillator;
import com.gallantrealm.modsynth.module.Output;
import com.gallantrealm.modsynth.module.PCM;
import com.gallantrealm.modsynth.module.Pan;
import com.gallantrealm.modsynth.module.Reverb;
import com.gallantrealm.modsynth.module.SampleHold;
import com.gallantrealm.modsynth.module.Sequencer;
import com.gallantrealm.modsynth.module.SpectralFilter;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class BlockSynthesisTest {

	private static final int SAMPLE_RATE = 48000;
	private static final float DELTA = 1e-4f;

	/**
	 * Runs the legacy per-sample path (blockSize == 1, calling doSynthesis per sample directly)
	 * on an Instrument and returns interleaved stereo samples [L0, R0, L1, R1, ...].
	 */
	private static float[] runLegacyPerSample(Instrument inst, int totalSamples) {
		float[] out = new float[totalSamples * 2];
		int envDiv = Math.max(1, SAMPLE_RATE / Instrument.ENVELOPE_RATE);
		int t = 0;
		inst.flushPendingEnvelopes();
		for (int i = 0; i < totalSamples; i++) {
			int voices = inst.voiceCount;
			t++;
			inst.outputModule.fleft = 0.0f;
			inst.outputModule.fright = 0.0f;
			for (int m = 0; m < inst.synthesisModuleCount; m++) {
				inst.synthesisModules[m].doSynthesis(0, voices - 1);
			}
			out[2 * i] = inst.outputModule.fleft;
			out[2 * i + 1] = inst.outputModule.fright;
			if (t >= envDiv) {
				t = 0;
				for (int m = 0; m < inst.envelopeModuleCount; m++) {
					Module module = inst.envelopeModules[m];
					for (int voice = 0; voice < voices; voice++) {
						module.doEnvelope(voice);
					}
				}
			}
		}
		return out;
	}

	/**
	 * Runs the new block-based Instrument.generate(float[]) path and returns interleaved stereo samples.
	 */
	private static float[] runBlockGenerate(Instrument inst, int totalSamples) {
		float[] out = new float[totalSamples * 2];
		float[] sample = new float[2];
		for (int i = 0; i < totalSamples; i++) {
			inst.generate(sample);
			out[2 * i] = sample[0];
			out[2 * i + 1] = sample[1];
		}
		return out;
	}

	private static Instrument cloneInstrument(Instrument original) throws Exception {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
			oos.writeObject(original);
		}
		try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
			return (Instrument) ois.readObject();
		}
	}

	private static void assertAudioMatches(String label, float[] expected, float[] actual, float tolerance) {
		assertEquals(label + " length", expected.length, actual.length);
		float maxDiff = 0.0f;
		int maxIdx = -1;
		for (int i = 0; i < expected.length; i++) {
			assertFalse(label + " NaN at " + i, Float.isNaN(actual[i]));
			assertFalse(label + " Inf at " + i, Float.isInfinite(actual[i]));
			float diff = Math.abs(expected[i] - actual[i]);
			if (diff > maxDiff) {
				maxDiff = diff;
				maxIdx = i;
			}
		}
		assertTrue(label + " maxDiff=" + maxDiff + " at idx=" + maxIdx
				+ " (expected=" + (maxIdx >= 0 ? expected[maxIdx] : 0)
				+ ", actual=" + (maxIdx >= 0 ? actual[maxIdx] : 0) + ")",
				maxDiff <= tolerance);
	}

	@Test
	public void testSubtractiveSynthChainMatchesPerSample() throws Exception {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		kb.voices = 4;
		Envelope env = new Envelope();
		env.attack = 0.01;
		env.decay = 0.1;
		env.sustain = 0.6;
		env.release = 0.05;
		Oscillator osc1 = new Oscillator();
		osc1.waveForm = Oscillator.WaveForm.SAWTOOTH_WAVE;
		Oscillator osc2 = new Oscillator();
		osc2.waveForm = Oscillator.WaveForm.PULSE_WAVE;
		osc2.duty = 0.35;
		LFO lfo = new LFO();
		lfo.waveForm = LFO.WaveForm.SINE_WAVE;
		lfo.frequency = 6.0;
		Mixer mixer = new Mixer();
		mixer.level1 = 0.6;
		mixer.level2 = 0.4;
		Filter filter = new Filter();
		filter.filterType = BiQuadraticFilter.Type.LOWPASS;
		filter.cutoff = 0.45;
		filter.resonance = 2.0;
		filter.sweep = 0.3;
		Amp amp = new Amp();
		amp.volume = 0.8;
		amp.tone = 0.25;
		Pan pan = new Pan();
		pan.balance = 0.4;
		pan.modulation = 0.2;
		Delay delay = new Delay();
		delay.delayTime = 0.02;
		delay.delayLevel = 0.35;
		delay.feedback = 0.25;
		Output output = new Output();

		env.input1 = kb.output2;
		osc1.input1 = kb.output1;
		osc2.input1 = kb.output1;
		osc2.mod1 = lfo.output1;
		mixer.input1 = osc1.output1;
		mixer.input2 = osc2.output1;
		filter.input1 = mixer.output1;
		filter.mod1 = env.output1;
		amp.input1 = filter.output1;
		amp.mod1 = env.output1;
		pan.input1 = amp.output1;
		pan.mod1 = lfo.output1;
		delay.input1 = pan.output1;
		output.input1 = delay.output1;
		output.input2 = pan.output2;

		inst.modules.addAll(Arrays.asList(output, delay, pan, amp, filter, mixer, osc2, osc1, lfo, env, kb));

		Instrument legacyInst = cloneInstrument(inst);
		Instrument blockInst = cloneInstrument(inst);

		legacyInst.initialize(SAMPLE_RATE);
		blockInst.initialize(SAMPLE_RATE);
		assertEquals(48, blockInst.getBlockSize());

		legacyInst.notePress(36, 0.9f);
		legacyInst.notePress(43, 0.7f);
		blockInst.notePress(36, 0.9f);
		blockInst.notePress(43, 0.7f);

		int samples = 48 * 60; // 60 ms
		float[] expected = runLegacyPerSample(legacyInst, samples);
		float[] actual = runBlockGenerate(blockInst, samples);
		assertAudioMatches("SubtractiveChain", expected, actual, DELTA);

		// Verify release tail also matches
		legacyInst.noteRelease(36);
		blockInst.noteRelease(36);
		float[] expectedRel = runLegacyPerSample(legacyInst, samples);
		float[] actualRel = runBlockGenerate(blockInst, samples);
		assertAudioMatches("SubtractiveChainRelease", expectedRel, actualRel, DELTA);
	}

	@Test
	public void testFMOperatorsCompressorFunctionGlideSampleHoldCrusherSpectralMatch() throws Exception {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		kb.voices = 3;
		Glide glide = new Glide();
		glide.glideUp = 0.2;
		glide.glideDown = 0.2;
		Operator opMod = new Operator();
		opMod.octave = 1;
		opMod.attack = 0.01;
		opMod.decay = 0.2;
		opMod.sustain = 0.4;
		opMod.feedback = 0.3;
		Operator opCarrier = new Operator();
		opCarrier.attack = 0.01;
		opCarrier.decay = 0.3;
		opCarrier.sustain = 0.7;
		Function fn = new Function();
		fn.expressionString = "tanh(x * 1.5 + a * y)";
		fn.a = 0.25;
		LFO clockLfo = new LFO();
		clockLfo.waveForm = LFO.WaveForm.SQUARE_WAVE;
		clockLfo.frequency = 15.0;
		SampleHold sh = new SampleHold();
		Crusher crusher = new Crusher();
		crusher.level = 0.3;
		crusher.rate = 0.2;
		SpectralFilter sf = new SpectralFilter();
		sf.spectralMap2[0][2] = true;
		sf.spectralMap2[0][7] = true;
		sf.spectralMap2[0][14] = true;
		Compressor comp = new Compressor();
		comp.amount = 2.0;
		comp.delay = 0.5;
		comp.gain = 1.2;
		Amp distAmp = new Amp();
		distAmp.distortion = true;
		distAmp.volume = 0.7;
		distAmp.overdrive = 2.0;
		distAmp.tone = 0.3;
		Output output = new Output();

		glide.input1 = kb.output1;
		glide.mod1 = kb.output2;
		opMod.mod1 = kb.output2;
		opMod.mod2 = glide.output1;
		opCarrier.input1 = opMod.output1;
		opCarrier.mod1 = kb.output2;
		opCarrier.mod2 = glide.output1;
		sh.input1 = opCarrier.output1;
		sh.mod1 = clockLfo.output1;
		fn.input1 = opCarrier.output1;
		fn.input2 = sh.output1;
		sf.input1 = fn.output1;
		sf.input2 = kb.output1;
		crusher.input1 = sf.output1;
		comp.input1 = crusher.output1;
		distAmp.input1 = fn.output1;
		output.input1 = comp.output1;
		output.input2 = distAmp.output1;

		inst.modules.addAll(Arrays.asList(kb, glide, opMod, opCarrier, clockLfo, sh, fn, sf, crusher, comp, distAmp, output));

		Instrument legacyInst = cloneInstrument(inst);
		Instrument blockInst = cloneInstrument(inst);

		legacyInst.initialize(SAMPLE_RATE);
		blockInst.initialize(SAMPLE_RATE);
		assertEquals(48, blockInst.getBlockSize());

		// Note: Crusher legacy had single-voice return bug; press 1 voice to verify exact match across all modules
		legacyInst.notePress(40, 0.85f);
		blockInst.notePress(40, 0.85f);

		int samples = 48 * 40;
		float[] expected = runLegacyPerSample(legacyInst, samples);
		float[] actual = runBlockGenerate(blockInst, samples);
		assertAudioMatches("ComplexChain", expected, actual, DELTA);
	}

	@Test
	public void testFeedbackCycleFallsBackToBlockSizeOne() throws Exception {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		Oscillator osc1 = new Oscillator();
		osc1.waveForm = Oscillator.WaveForm.SINE_WAVE;
		Oscillator osc2 = new Oscillator();
		osc2.waveForm = Oscillator.WaveForm.SINE_WAVE;
		Output output = new Output();

		osc1.input1 = kb.output1;
		osc2.input1 = kb.output1;
		// Cross-FM feedback cycle between osc1 and osc2
		osc1.mod1 = osc2.output1;
		osc2.mod1 = osc1.output1;
		output.input1 = osc1.output1;
		output.input2 = osc2.output1;

		inst.modules.addAll(Arrays.asList(kb, osc1, osc2, output));

		Instrument legacyInst = cloneInstrument(inst);
		Instrument blockInst = cloneInstrument(inst);

		legacyInst.initialize(SAMPLE_RATE);
		blockInst.initialize(SAMPLE_RATE);
		assertEquals("Cyclic synthesis graph must fall back to blockSize=1", 1, blockInst.getBlockSize());

		legacyInst.notePress(48, 1.0f);
		blockInst.notePress(48, 1.0f);

		int samples = 48 * 20;
		float[] expected = runLegacyPerSample(legacyInst, samples);
		float[] actual = runBlockGenerate(blockInst, samples);
		assertAudioMatches("CyclicFeedback", expected, actual, DELTA);
	}

	@Test
	public void testVoiceSilencePropagationSkipsInactiveVoices() {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		kb.voices = 8;
		Envelope env = new Envelope();
		env.attack = 0.0;
		env.sustain = 1.0;
		env.release = 0.01;
		Oscillator osc = new Oscillator();
		osc.waveForm = Oscillator.WaveForm.SAWTOOTH_WAVE;
		Amp amp = new Amp();
		amp.tone = 0.0;
		Filter filter = new Filter();
		filter.cutoff = 0.6;
		filter.resonance = 1.5;
		SpectralFilter sf = new SpectralFilter();
		sf.spectralMap2[0][5] = true;
		Pan pan = new Pan();
		Output output = new Output();

		env.input1 = kb.output2;
		osc.input1 = kb.output1;
		amp.input1 = osc.output1;
		amp.mod1 = env.output1;
		filter.input1 = amp.output1;
		sf.input1 = filter.output1;
		pan.input1 = sf.output1;
		output.input1 = pan.output1;
		output.input2 = pan.output2;

		inst.modules.addAll(Arrays.asList(kb, env, osc, amp, filter, sf, pan, output));
		inst.initialize(SAMPLE_RATE);

		// Press only voice 0
		inst.notePress(36, 1.0f);
		float[] sample = new float[2];
		for (int i = 0; i < 48 * 10; i++) {
			inst.generate(sample);
		}

		// Voice 0 should be active, voices 1..7 should be marked silent downstream of Amp
		assertFalse(amp.output1.voiceSilent[0]);
		assertFalse(filter.output1.voiceSilent[0]);
		assertFalse(sf.output1.voiceSilent[0]);
		assertFalse(pan.output1.voiceSilent[0]);
		for (int v = 1; v < 8; v++) {
			assertTrue("Amp voice " + v + " should be silent", amp.output1.voiceSilent[v]);
			assertTrue("Filter voice " + v + " should be silent", filter.output1.voiceSilent[v]);
			assertTrue("SpectralFilter voice " + v + " should be silent", sf.output1.voiceSilent[v]);
			assertTrue("Pan voice " + v + " should be silent", pan.output1.voiceSilent[v]);
		}
	}

	@Test
	public void testPCMBlockMatchesPerSample() {
		PCM pcmLegacy = new PCM();
		PCM pcmBlock = new PCM();
		pcmLegacy.initialize(2, SAMPLE_RATE);
		pcmBlock.initialize(2, SAMPLE_RATE);

		short[] wave = new short[1024];
		for (int i = 0; i < wave.length; i++) {
			wave[i] = (short) (Math.sin(2.0 * Math.PI * i / 64.0) * 20000.0);
		}
		PCM.Sample sampleL = new PCM.Sample(0, wave, SAMPLE_RATE, 1, 0, wave.length - 1, 0.0);
		PCM.Sample sampleR = new PCM.Sample(0, wave, SAMPLE_RATE, 1, 0, wave.length - 1, 0.0);
		for (int i = 0; i < 128; i++) {
			pcmLegacy.notes[i] = new PCM.Note();
			pcmLegacy.notes[i].sampleL = sampleL;
			pcmLegacy.notes[i].sampleR = sampleR;
			pcmBlock.notes[i] = new PCM.Note();
			pcmBlock.notes[i].sampleL = sampleL;
			pcmBlock.notes[i].sampleR = sampleR;
		}

		Module.Link pitch = new Module.Link(pcmLegacy, 1);
		pitch.initializeBuffers(2, 48);
		pitch.value[0] = 0.36f;
		pitch.syncBlockFromValue(2, 48);

		Module.Link gate = new Module.Link(pcmLegacy, 2);
		gate.initializeBuffers(2, 48);
		gate.value[0] = 1.0f;
		gate.syncBlockFromValue(2, 48);

		pcmLegacy.input1 = pitch;
		pcmLegacy.mod1 = gate;
		pcmBlock.input1 = pitch;
		pcmBlock.mod1 = gate;

		pcmLegacy.doEnvelope(0);
		pcmLegacy.doEnvelope(1);
		pcmBlock.doEnvelope(0);
		pcmBlock.doEnvelope(1);

		float[] expectedL = new float[48];
		float[] expectedR = new float[48];
		for (int s = 0; s < 48; s++) {
			pcmLegacy.doSynthesis(0, 1);
			expectedL[s] = pcmLegacy.output1.value[0];
			expectedR[s] = pcmLegacy.output2.value[0];
		}

		pcmBlock.doSynthesisBlock(0, 1, 48);
		assertAudioMatches("PCM L", expectedL, pcmBlock.output1.block[0], DELTA);
		assertAudioMatches("PCM R", expectedR, pcmBlock.output2.block[0], DELTA);
		assertTrue(pcmBlock.output1.voiceSilent[1]);
	}

	@Test
	public void testMixerAllFunctionsAndModulationMatchPerSample() {
		for (Mixer.MixFunction fn : Mixer.MixFunction.values()) {
			for (boolean modulated : new boolean[] { false, true }) {
				Mixer legacy = new Mixer();
				Mixer block = new Mixer();
				legacy.mixFunction = fn;
				block.mixFunction = fn;
				legacy.level1 = 0.7;
				legacy.level2 = 0.5;
				legacy.level3 = 0.3;
				legacy.bias = 0.1;
				legacy.modulation = 0.4;
				block.level1 = 0.7;
				block.level2 = 0.5;
				block.level3 = 0.3;
				block.bias = 0.1;
				block.modulation = 0.4;

				legacy.initialize(2, SAMPLE_RATE);
				block.initialize(2, SAMPLE_RATE);

				Module.Link in1 = new Module.Link(legacy, 1);
				Module.Link in2 = new Module.Link(legacy, 2);
				Module.Link mod = new Module.Link(legacy, 3);
				in1.initializeBuffers(2, 48);
				in2.initializeBuffers(2, 48);
				mod.initializeBuffers(2, 48);
				for (int v = 0; v < 2; v++) {
					in1.voiceSilent[v] = false;
					in2.voiceSilent[v] = false;
					mod.voiceSilent[v] = false;
					for (int s = 0; s < 48; s++) {
						in1.block[v][s] = (float) Math.sin((s + v * 7) * 0.2);
						in2.block[v][s] = (float) Math.cos((s + v * 3) * 0.15);
						mod.block[v][s] = (float) Math.sin(s * 0.1) * 0.5f;
					}
				}

				legacy.input1 = in1;
				legacy.input2 = in2;
				block.input1 = in1;
				block.input2 = in2;
				if (modulated) {
					legacy.mod1 = mod;
					block.mod1 = mod;
				}
				legacy.doEnvelope(0);
				block.doEnvelope(0);

				float[][] expected = new float[2][48];
				for (int s = 0; s < 48; s++) {
					for (int v = 0; v < 2; v++) {
						in1.value[v] = in1.block[v][s];
						in2.value[v] = in2.block[v][s];
						mod.value[v] = mod.block[v][s];
					}
					legacy.doSynthesis(0, 1);
					expected[0][s] = legacy.output1.value[0];
					expected[1][s] = legacy.output1.value[1];
				}

				block.doSynthesisBlock(0, 1, 48);
				assertAudioMatches("Mixer " + fn + " mod=" + modulated + " v0", expected[0], block.output1.block[0], DELTA);
				assertAudioMatches("Mixer " + fn + " mod=" + modulated + " v1", expected[1], block.output1.block[1], DELTA);
			}
		}
	}

	@Test
	public void testReverbAndMultiOscBlockSynthesizeCleanly() throws Exception {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		kb.voices = 4;
		Envelope env = new Envelope();
		env.attack = 0.01;
		env.sustain = 0.8;
		MultiOsc mosc = new MultiOsc();
		mosc.waveForm = Oscillator.WaveForm.PULSE_WAVE;
		mosc.chorusWidth = 1.5;
		Amp amp = new Amp();
		Reverb reverb = new Reverb();
		reverb.amount = 0.4;
		reverb.depth = 0.5;
		Output output = new Output();

		env.input1 = kb.output2;
		mosc.input1 = kb.output1;
		amp.input1 = mosc.output1;
		amp.mod1 = env.output1;
		reverb.input1 = amp.output1;
		output.input1 = reverb.output1;
		output.input2 = reverb.output2;
		inst.modules.addAll(Arrays.asList(kb, env, mosc, amp, reverb, output));

		inst.initialize(SAMPLE_RATE);
		assertEquals(48, inst.getBlockSize());
		inst.notePress(36, 0.9f);
		float[] audio = runBlockGenerate(inst, 48 * 40);
		float peak = 0.0f;
		for (float sample : audio) {
			assertFalse(Float.isNaN(sample));
			assertFalse(Float.isInfinite(sample));
			peak = Math.max(peak, Math.abs(sample));
		}
		assertTrue("Expected audible output from MultiOsc + Reverb, peak=" + peak, peak > 0.01f);
	}

	@Test
	public void testBuiltInInstrumentsSynthesizeCleanlyInBlockMode() throws Exception {
		File instrumentsDir = new File("src/main/assets/Instruments");
		if (!instrumentsDir.exists()) {
			instrumentsDir = new File("app/src/main/assets/Instruments");
		}
		assertTrue(instrumentsDir.isDirectory());

		File[] files = instrumentsDir.listFiles((dir, name) -> name.endsWith(".modsynth"));
		assertNotNull(files);
		Arrays.sort(files);

		for (File file : files) {
			Instrument inst;
			try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(file))) {
				inst = (Instrument) in.readObject();
			}
			// Skip PCM instruments in JVM unit tests since PCM.loadSample() requires Android ContentResolver
			boolean hasPCM = false;
			boolean hasRandomInit = false;
			for (Module m : inst.modules) {
				if (m instanceof PCM) {
					hasPCM = true;
				}
				if (m instanceof MultiOsc || (m instanceof Oscillator && ((Oscillator) m).noise > 0)
						|| (m instanceof LFO && ((LFO) m).random > 0)) {
					hasRandomInit = true;
				}
			}
			if (hasPCM) {
				continue;
			}

			Instrument blockInst = cloneInstrument(inst);
			blockInst.initialize(SAMPLE_RATE);
			assertTrue(file.getName() + " should use blockSize >= 1", blockInst.getBlockSize() >= 1);

			blockInst.notePress(36, 0.9f);
			blockInst.notePress(43, 0.8f);
			float[] blockAudio = runBlockGenerate(blockInst, 48 * 30);
			for (float sample : blockAudio) {
				assertFalse(file.getName() + " produced NaN", Float.isNaN(sample));
				assertFalse(file.getName() + " produced Inf", Float.isInfinite(sample));
			}

			if (!hasRandomInit) {
				// Deterministic built-in instruments must match legacy per-sample output
				Instrument legacyInst = cloneInstrument(inst);
				legacyInst.initialize(SAMPLE_RATE);
				legacyInst.notePress(36, 0.9f);
				legacyInst.notePress(43, 0.8f);
				float[] legacyAudio = runLegacyPerSample(legacyInst, 48 * 30);
				assertAudioMatches(file.getName(), legacyAudio, blockAudio, 1e-3f);
			}
		}
	}

	@Test
	public void testLinkSyncBlockFromValueDoesNotOverwriteValue() {
		Keyboard kb = new Keyboard();
		kb.initialize(2, SAMPLE_RATE);
		Module.Link link = kb.output2;

		link.value[0] = 0.75f;
		link.syncBlockFromValue(2, 48);
		assertFalse(link.voiceSilent[0]);

		// Simulate a race where value[0] transitions to 0.0f and then to a non-zero gate
		link.value[0] = 0.0f;
		link.syncBlockFromValue(2, 48);
		assertTrue(link.voiceSilent[0]);
		assertEquals(0.0f, link.block[0][0], 0.0f);

		// Writing a non-zero value and syncing must fill the block and preserve value[0]
		link.value[0] = 0.9f;
		link.syncBlockFromValue(2, 48);
		assertFalse(link.voiceSilent[0]);
		assertEquals(0.9f, link.value[0], 0.0f);
		assertEquals(0.9f, link.block[0][47], 0.0f);
	}

	@Test
	public void testLinkClearVoiceBlockResetsFilledValueCache() {
		Keyboard kb = new Keyboard();
		kb.initialize(2, SAMPLE_RATE);
		Module.Link link = kb.output1;

		link.value[0] = 0.5f;
		link.syncBlockFromValue(2, 48);
		assertFalse(link.voiceSilent[0]);
		assertEquals(0.5f, link.block[0][0], 0.0f);

		link.clearVoiceBlock(0, 48);
		assertTrue(link.voiceSilent[0]);
		assertEquals(0.0f, link.block[0][0], 0.0f);

		// Setting value back to the same 0.5f must refill block[0] instead of hitting stale filledValue cache
		link.value[0] = 0.5f;
		link.syncBlockFromValue(2, 48);
		assertFalse(link.voiceSilent[0]);
		for (int s = 0; s < 48; s++) {
			assertEquals(0.5f, link.block[0][s], 0.0f);
		}
	}

	@Test
	public void testSetEditingBeforeInitializeAndSampleRateChangeReinitializes() {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		Oscillator osc = new Oscillator();
		osc.waveForm = Oscillator.WaveForm.SINE_WAVE;
		Output output = new Output();

		osc.input1 = kb.output1;
		output.input1 = osc.output1;
		output.input2 = osc.output1;
		inst.modules.addAll(Arrays.asList(kb, osc, output));

		// Exiting edit mode before initialize(sampleRate) must not prematurely initialize at 0 Hz
		inst.setEditing(true);
		inst.setEditing(false);
		assertFalse(inst.initialized);

		inst.initialize(24000);
		assertTrue(inst.initialized);
		assertEquals(24, inst.getBlockSize());
		assertEquals(24, output.blockLeft.length);

		// Changing sample rate on an already-initialized instrument must resize buffers and blockSize
		inst.initialize(48000);
		assertEquals(48, inst.getBlockSize());
		assertEquals(48, output.blockLeft.length);
		assertEquals(48, osc.output1.block[0].length);

		inst.notePress(36, 1.0f);
		float[] audio = runBlockGenerate(inst, 48 * 5);
		float peak = 0.0f;
		for (float s : audio) {
			assertFalse(Float.isNaN(s));
			assertFalse(Float.isInfinite(s));
			peak = Math.max(peak, Math.abs(s));
		}
		assertTrue("Expected audible output after sample-rate reinitialization", peak > 0.1f);
	}

	@Test
	public void testLegacyModLinksMigratedBeforeModuleOrdering() {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		Oscillator osc = new Oscillator();
		osc.waveForm = Oscillator.WaveForm.SAWTOOTH_WAVE;
		LFO resetLfo = new LFO();
		resetLfo.frequency = 5.0;
		Output output = new Output();

		// Legacy layout: modLinks == false with resetLfo connected on input4 (migrates to mod2)
		osc.modLinks = false;
		osc.input1 = kb.output1;
		osc.input4 = resetLfo.output1;
		output.input1 = osc.output1;
		output.input2 = osc.output1;

		// Deliberately place producer (resetLfo) AFTER consumer (osc)
		inst.modules.addAll(Arrays.asList(output, osc, resetLfo, kb));
		inst.initialize(SAMPLE_RATE);

		assertTrue(osc.modLinks);
		assertEquals(resetLfo.output1, osc.mod2);
		assertEquals("Migrated legacy DAG must not be misclassified as feedback", 48, inst.getBlockSize());
		assertTrue("resetLfo must be ordered before osc",
				inst.modules.indexOf(resetLfo) < inst.modules.indexOf(osc));
	}

	@Test
	public void testLFOTriggeredPulsedFadeInAndStartVoiceGreaterThanZero() {
		// Deterministic triggered + pulsed + positive + fadeIn parity check
		for (boolean positive : new boolean[] { false, true }) {
			for (boolean pulse : new boolean[] { false, true }) {
				LFO legacy = new LFO();
				LFO block = new LFO();
				legacy.waveForm = LFO.WaveForm.SAWTOOTH_WAVE;
				block.waveForm = LFO.WaveForm.SAWTOOTH_WAVE;
				legacy.frequency = 12.0;
				block.frequency = 12.0;
				legacy.positive = positive;
				block.positive = positive;
				legacy.pulse = pulse;
				block.pulse = pulse;
				legacy.fadeIn = 0.5;
				block.fadeIn = 0.5;

				legacy.initialize(3, SAMPLE_RATE);
				block.initialize(3, SAMPLE_RATE);

				Module.Link trig = new Module.Link(legacy, 1);
				trig.initializeBuffers(3, 48);
				for (int s = 0; s < 48; s++) {
					trig.block[1][s] = (s == 10) ? 1.0f : 0.0f;
					trig.block[2][s] = (s == 25) ? 1.0f : 0.0f;
				}
				trig.voiceSilent[1] = false;
				trig.voiceSilent[2] = false;

				legacy.input1 = trig;
				block.input1 = trig;

				for (int b = 0; b < 4; b++) {
					for (int v = 0; v < 3; v++) {
						legacy.doEnvelope(v);
						block.doEnvelope(v);
					}
					float[][] expected = new float[3][48];
					for (int s = 0; s < 48; s++) {
						for (int v = 1; v <= 2; v++) {
							trig.value[v] = (b == 0) ? trig.block[v][s] : 0.0f;
						}
						legacy.doSynthesis(1, 2);
						expected[1][s] = legacy.output1.value[1];
						expected[2][s] = legacy.output1.value[2];
					}
					if (b > 0) {
						trig.clearVoiceBlock(1, 48);
						trig.clearVoiceBlock(2, 48);
					}
					block.doSynthesisBlock(1, 2, 48);
					assertAudioMatches("LFO pos=" + positive + " pulse=" + pulse + " b=" + b + " v1",
							expected[1], block.output1.block[1], DELTA);
					assertAudioMatches("LFO pos=" + positive + " pulse=" + pulse + " b=" + b + " v2",
							expected[2], block.output1.block[2], DELTA);
					assertEquals(expected[1][47], block.output1.value[1], DELTA);
					assertEquals(expected[2][47], block.output1.value[2], DELTA);
				}
			}
		}

		// Triggered + fadeIn + random with startVoice > 0 and empty range must not read voice 0 or fail
		LFO randomLfo = new LFO();
		randomLfo.waveForm = LFO.WaveForm.SINE_WAVE;
		randomLfo.frequency = 10.0;
		randomLfo.fadeIn = 0.4;
		randomLfo.random = 0.5;
		randomLfo.initialize(3, SAMPLE_RATE);

		Module.Link trig = new Module.Link(randomLfo, 1);
		trig.initializeBuffers(3, 48);
		trig.block[1][0] = 1.0f;
		trig.voiceSilent[1] = false;
		randomLfo.input1 = trig;
		for (int v = 0; v < 3; v++) {
			randomLfo.doEnvelope(v);
		}
		// Empty voice range is a no-op
		randomLfo.doSynthesisBlock(2, 1, 48);
		assertTrue(randomLfo.output1.voiceSilent[1]);
		// startVoice = 1 with voice 0 untouched
		randomLfo.doSynthesisBlock(1, 2, 48);
		assertTrue(randomLfo.output1.voiceSilent[0]);
		assertFalse(randomLfo.output1.voiceSilent[1]);
		assertEquals(randomLfo.output1.block[1][47], randomLfo.output1.value[1], 0.0f);
	}

	@Test
	public void testDirectMultiBlockStatePersistenceForSampleHoldCrusherFunctionAndOscillator() {
		// 1. SampleHold: latch in block 0, hold across block 1 and block 2 with no new trigger
		SampleHold shLegacy = new SampleHold();
		SampleHold shBlock = new SampleHold();
		shLegacy.initialize(2, SAMPLE_RATE);
		shBlock.initialize(2, SAMPLE_RATE);

		Module.Link shIn = new Module.Link(shLegacy, 1);
		Module.Link shGate = new Module.Link(shLegacy, 2);
		shIn.initializeBuffers(2, 48);
		shGate.initializeBuffers(2, 48);
		shLegacy.input1 = shIn;
		shLegacy.mod1 = shGate;
		shBlock.input1 = shIn;
		shBlock.mod1 = shGate;

		for (int b = 0; b < 3; b++) {
			shIn.voiceSilent[0] = false;
			shGate.voiceSilent[0] = false;
			for (int s = 0; s < 48; s++) {
				shIn.block[0][s] = (b == 0) ? 0.625f : -0.9f;
				shGate.block[0][s] = (b == 0 && s >= 10) ? 1.0f : (b == 1 ? 1.0f : 0.0f);
			}
			float[] expected = new float[48];
			for (int s = 0; s < 48; s++) {
				shIn.value[0] = shIn.block[0][s];
				shGate.value[0] = shGate.block[0][s];
				shLegacy.doSynthesis(0, 0);
				expected[s] = shLegacy.output1.value[0];
			}
			shBlock.doSynthesisBlock(0, 0, 48);
			assertAudioMatches("SampleHold block " + b, expected, shBlock.output1.block[0], DELTA);
			assertEquals(expected[47], shBlock.output1.value[0], DELTA);
		}

		// 2. Crusher: high rate (decimation > 1 block) must retain held sample across consecutive direct blocks
		Crusher crLegacy = new Crusher();
		Crusher crBlock = new Crusher();
		crLegacy.rate = 0.99;
		crBlock.rate = 0.99;
		crLegacy.level = 0.2;
		crBlock.level = 0.2;
		crLegacy.initialize(1, SAMPLE_RATE);
		crBlock.initialize(1, SAMPLE_RATE);
		crLegacy.doEnvelope(0);
		crBlock.doEnvelope(0);

		Module.Link crIn = new Module.Link(crLegacy, 1);
		crIn.initializeBuffers(1, 48);
		crLegacy.input1 = crIn;
		crBlock.input1 = crIn;

		for (int b = 0; b < 5; b++) {
			crIn.voiceSilent[0] = false;
			for (int s = 0; s < 48; s++) {
				crIn.block[0][s] = (float) Math.sin((b * 48 + s) * 0.07);
			}
			float[] expected = new float[48];
			for (int s = 0; s < 48; s++) {
				crIn.value[0] = crIn.block[0][s];
				crLegacy.doSynthesis(0, 0);
				expected[s] = crLegacy.output1.value[0];
			}
			crBlock.doSynthesisBlock(0, 0, 48);
			assertAudioMatches("Crusher direct block " + b, expected, crBlock.output1.block[0], DELTA);
			assertEquals(expected[47], crBlock.output1.value[0], DELTA);
		}

		// 3. Function: must retain last finite output across blocks when expression evaluates to NaN/Inf
		Function fnLegacy = new Function();
		Function fnBlock = new Function();
		fnLegacy.expressionString = "1 / x";
		fnBlock.expressionString = "1 / x";
		fnLegacy.initialize(1, SAMPLE_RATE);
		fnBlock.initialize(1, SAMPLE_RATE);
		fnLegacy.doEnvelope(0);
		fnBlock.doEnvelope(0);

		Module.Link fnIn = new Module.Link(fnLegacy, 1);
		fnIn.initializeBuffers(1, 48);
		fnLegacy.input1 = fnIn;
		fnBlock.input1 = fnIn;

		for (int b = 0; b < 2; b++) {
			fnIn.voiceSilent[0] = false;
			for (int s = 0; s < 48; s++) {
				fnIn.block[0][s] = (b == 0) ? 2.0f : 0.0f; // block 1 yields Infinity -> must hold 0.5f from block 0
			}
			float[] expected = new float[48];
			for (int s = 0; s < 48; s++) {
				fnIn.value[0] = fnIn.block[0][s];
				fnLegacy.doSynthesis(0, 0);
				expected[s] = fnLegacy.output1.value[0];
			}
			fnBlock.doSynthesisBlock(0, 0, 48);
			assertAudioMatches("Function direct block " + b, expected, fnBlock.output1.block[0], DELTA);
			assertEquals(0.5f, fnBlock.output1.value[0], DELTA);
		}

		// 4. Oscillator with noise > 0: persists output1.value[voice] across direct blocks
		Oscillator osc = new Oscillator();
		osc.waveForm = Oscillator.WaveForm.SINE_WAVE;
		osc.noise = 0.25;
		osc.initialize(1, SAMPLE_RATE);
		osc.doEnvelope(0);
		osc.doSynthesisBlock(0, 0, 48);
		assertEquals(osc.output1.block[0][47], osc.output1.value[0], 0.0f);
	}

	@Test
	public void testMixerLiveFunctionSwitchWithoutPriorEnvelope() {
		Mixer mixer = new Mixer();
		mixer.mixFunction = Mixer.MixFunction.ADD;
		mixer.level1 = 0.8;
		mixer.level2 = 0.5;
		mixer.initialize(1, SAMPLE_RATE);

		Module.Link in1 = new Module.Link(mixer, 1);
		Module.Link in2 = new Module.Link(mixer, 2);
		in1.initializeBuffers(1, 48);
		in2.initializeBuffers(1, 48);
		in1.voiceSilent[0] = false;
		in2.voiceSilent[0] = false;
		for (int s = 0; s < 48; s++) {
			in1.block[0][s] = 0.5f;
			in2.block[0][s] = 0.4f;
		}
		mixer.input1 = in1;
		mixer.input2 = in2;
		// input3 intentionally left null

		// Cache ADD gains via doEnvelope(0) (sets flevel3 = 0.0f)
		mixer.doEnvelope(0);

		// Switch live to MULTIPLY before next doEnvelope(0)
		mixer.mixFunction = Mixer.MixFunction.MULTIPLY;
		mixer.doSynthesisBlock(0, 0, 48);
		float expectedMul = (0.8f * 0.5f) * (0.5f * 0.4f) * 1.0f;
		for (int s = 0; s < 48; s++) {
			assertEquals("Live MULTIPLY switch must not zero output via stale flevel3",
					expectedMul, mixer.output1.block[0][s], DELTA);
		}

		// Switch live to MIN before next doEnvelope(0)
		mixer.mixFunction = Mixer.MixFunction.MIN;
		mixer.doSynthesisBlock(0, 0, 48);
		float expectedMin = Math.min(0.8f * 0.5f, 0.5f * 0.4f);
		for (int s = 0; s < 48; s++) {
			assertEquals("Live MIN switch must not clamp positive signal to 0 via stale flevel3",
					expectedMin, mixer.output1.block[0][s], DELTA);
		}
	}

	@Test
	public void testPCMStereoAsymmetricEndOfSampleMatchesPerSample() {
		// Test both L shorter than R and R shorter than L on non-looped stereo samples
		for (boolean leftShorter : new boolean[] { true, false }) {
			PCM pcmLegacy = new PCM();
			PCM pcmBlock = new PCM();
			pcmLegacy.initialize(1, SAMPLE_RATE);
			pcmBlock.initialize(1, SAMPLE_RATE);

			short[] shortWave = new short[24];
			short[] longWave = new short[120];
			for (int i = 0; i < shortWave.length; i++) {
				shortWave[i] = (short) (Math.sin(2.0 * Math.PI * i / 12.0) * 18000.0);
			}
			for (int i = 0; i < longWave.length; i++) {
				longWave[i] = (short) (Math.cos(2.0 * Math.PI * i / 16.0) * 18000.0);
			}
			short[] waveL = leftShorter ? shortWave : longWave;
			short[] waveR = leftShorter ? longWave : shortWave;

			PCM.Sample sampleL = new PCM.Sample(0, waveL, SAMPLE_RATE, 0, 0, waveL.length - 1, 0.0);
			PCM.Sample sampleR = new PCM.Sample(0, waveR, SAMPLE_RATE, 0, 0, waveR.length - 1, 0.0);
			for (int i = 0; i < 128; i++) {
				pcmLegacy.notes[i] = new PCM.Note();
				pcmLegacy.notes[i].sampleL = sampleL;
				pcmLegacy.notes[i].sampleR = sampleR;
				pcmBlock.notes[i] = new PCM.Note();
				pcmBlock.notes[i].sampleL = sampleL;
				pcmBlock.notes[i].sampleR = sampleR;
			}

			Module.Link pitch = new Module.Link(pcmLegacy, 1);
			pitch.initializeBuffers(1, 48);
			pitch.value[0] = 0.36f;
			pitch.syncBlockFromValue(1, 48);

			Module.Link gate = new Module.Link(pcmLegacy, 2);
			gate.initializeBuffers(1, 48);
			gate.value[0] = 1.0f;
			gate.syncBlockFromValue(1, 48);

			pcmLegacy.input1 = pitch;
			pcmLegacy.mod1 = gate;
			pcmBlock.input1 = pitch;
			pcmBlock.mod1 = gate;

			// Run two envelope steps so attack volume ramps above 0 before playback ends
			pcmLegacy.doEnvelope(0);
			pcmBlock.doEnvelope(0);
			pcmLegacy.doEnvelope(0);
			pcmBlock.doEnvelope(0);

			float[] expectedL = new float[48];
			float[] expectedR = new float[48];
			for (int s = 0; s < 48; s++) {
				pcmLegacy.doSynthesis(0, 0);
				expectedL[s] = pcmLegacy.output1.value[0];
				expectedR[s] = pcmLegacy.output2.value[0];
			}

			pcmBlock.doSynthesisBlock(0, 0, 48);
			assertAudioMatches("PCM asymmetric leftShorter=" + leftShorter + " L", expectedL, pcmBlock.output1.block[0], DELTA);
			assertAudioMatches("PCM asymmetric leftShorter=" + leftShorter + " R", expectedR, pcmBlock.output2.block[0], DELTA);
		}
	}

	@Test
	public void testCrusherMultiVoiceBlockSynthesis() {
		for (boolean modRate : new boolean[] { false, true }) {
			Crusher crusher = new Crusher();
			crusher.level = 0.3;
			crusher.rate = 0.6;
			crusher.modulation = 0.25;
			crusher.modulateRate = modRate;
			crusher.initialize(3, SAMPLE_RATE);
			for (int v = 0; v < 3; v++) {
				crusher.doEnvelope(v);
			}

			Module.Link in = new Module.Link(crusher, 1);
			Module.Link mod = new Module.Link(crusher, 2);
			in.initializeBuffers(3, 48);
			mod.initializeBuffers(3, 48);
			for (int v = 0; v < 3; v++) {
				in.voiceSilent[v] = false;
				mod.voiceSilent[v] = false;
				for (int s = 0; s < 48; s++) {
					in.block[v][s] = (float) Math.sin((s + 1) * 0.1 * (v + 1));
					mod.block[v][s] = (float) Math.cos(s * 0.08 + v) * 0.4f;
				}
			}
			crusher.input1 = in;
			crusher.mod1 = mod;

			// Compare each voice independently against a single-voice legacy Crusher (avoiding legacy multi-voice bug)
			Crusher[] singleLegacy = new Crusher[3];
			float[][] expected = new float[3][48];
			for (int v = 0; v < 3; v++) {
				singleLegacy[v] = new Crusher();
				singleLegacy[v].level = crusher.level;
				singleLegacy[v].rate = crusher.rate;
				singleLegacy[v].modulation = crusher.modulation;
				singleLegacy[v].modulateRate = modRate;
				singleLegacy[v].initialize(1, SAMPLE_RATE);
				singleLegacy[v].doEnvelope(0);
				Module.Link sIn = new Module.Link(singleLegacy[v], 1);
				Module.Link sMod = new Module.Link(singleLegacy[v], 2);
				sIn.initializeBuffers(1, 48);
				sMod.initializeBuffers(1, 48);
				singleLegacy[v].input1 = sIn;
				singleLegacy[v].mod1 = sMod;
				for (int s = 0; s < 48; s++) {
					sIn.value[0] = in.block[v][s];
					sMod.value[0] = mod.block[v][s];
					singleLegacy[v].doSynthesis(0, 0);
					expected[v][s] = singleLegacy[v].output1.value[0];
				}
			}

			crusher.doSynthesisBlock(0, 2, 48);
			for (int v = 0; v < 3; v++) {
				assertAudioMatches("Crusher multi-voice modRate=" + modRate + " v=" + v,
						expected[v], crusher.output1.block[v], DELTA);
			}
		}
	}

	@Test
	public void testVoiceSilencePropagationThroughSampleHoldCrusherAndDelay() throws Exception {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		kb.voices = 4;
		Envelope env = new Envelope();
		env.attack = 0.0;
		env.sustain = 1.0;
		env.release = 0.01;
		Oscillator osc = new Oscillator();
		osc.waveForm = Oscillator.WaveForm.SAWTOOTH_WAVE;
		LFO clockLfo = new LFO();
		clockLfo.waveForm = LFO.WaveForm.SQUARE_WAVE;
		clockLfo.frequency = 20.0;
		Amp amp = new Amp();
		amp.tone = 0.0;
		SampleHold sh = new SampleHold();
		Crusher crusher = new Crusher();
		crusher.level = 0.2;
		crusher.rate = 0.3;
		Delay delay = new Delay();
		delay.delayTime = 0.02;
		delay.delayLevel = 0.4;
		delay.feedback = 0.2;
		Output output = new Output();

		env.input1 = kb.output2;
		osc.input1 = kb.output1;
		amp.input1 = osc.output1;
		amp.mod1 = env.output1;
		sh.input1 = amp.output1;
		sh.mod1 = clockLfo.output1;
		crusher.input1 = sh.output1;
		delay.input1 = crusher.output1;
		output.input1 = delay.output1;
		output.input2 = delay.output1;

		inst.modules.addAll(Arrays.asList(kb, env, osc, clockLfo, amp, sh, crusher, delay, output));

		Instrument legacyInst = cloneInstrument(inst);
		Instrument blockInst = cloneInstrument(inst);
		legacyInst.initialize(SAMPLE_RATE);
		blockInst.initialize(SAMPLE_RATE);

		// Press only voice 0 so voices 1..3 remain inactive
		legacyInst.notePress(36, 1.0f);
		blockInst.notePress(36, 1.0f);

		// Locate modules inside blockInst
		SampleHold bSh = null;
		Crusher bCrusher = null;
		Delay bDelay = null;
		for (Module m : blockInst.modules) {
			if (m instanceof SampleHold) bSh = (SampleHold) m;
			if (m instanceof Crusher) bCrusher = (Crusher) m;
			if (m instanceof Delay) bDelay = (Delay) m;
		}
		assertNotNull(bSh);
		assertNotNull(bCrusher);
		assertNotNull(bDelay);

		float[] blockAudio = runBlockGenerate(blockInst, 48 * 30);
		float[] legacyAudio = runLegacyPerSample(legacyInst, 48 * 30);
		// Voice 0 output matches legacy per-sample synthesis
		assertAudioMatches("SilenceChainActiveVoice", legacyAudio, blockAudio, DELTA);

		// Voice 0 is active while voices 1..3 stay silent through SampleHold, Crusher, and Delay
		assertFalse(bSh.output1.voiceSilent[0]);
		assertFalse(bCrusher.output1.voiceSilent[0]);
		assertFalse(bDelay.output1.voiceSilent[0]);
		for (int v = 1; v < 4; v++) {
			assertTrue("SampleHold voice " + v + " should remain silent", bSh.output1.voiceSilent[v]);
			assertTrue("Crusher voice " + v + " should remain silent", bCrusher.output1.voiceSilent[v]);
			assertTrue("Delay voice " + v + " should remain silent", bDelay.output1.voiceSilent[v]);
		}
	}

	@Test
	public void testReverbBlockMatchesPerSampleAcrossModes() {
		double[][] configs = {
				{ 0.5, 0.5, 0.9 },
				{ 1.0, 1.0, 0.0 },
				{ 0.8, 0.05, 0.5 },
				{ 0.0, 0.5, 0.9 },
				{ 0.7, 0.9, 1.0 }
		};
		for (double[] cfg : configs) {
			for (boolean stereoIn : new boolean[] { false, true }) {
				Reverb legacy = new Reverb();
				Reverb block = new Reverb();
				legacy.amount = cfg[0];
				legacy.depth = cfg[1];
				legacy.tone = cfg[2];
				block.amount = cfg[0];
				block.depth = cfg[1];
				block.tone = cfg[2];

				legacy.initialize(2, SAMPLE_RATE);
				block.initialize(2, SAMPLE_RATE);

				Module.Link in1 = new Module.Link(legacy, 1);
				Module.Link in2 = new Module.Link(legacy, 2);
				in1.initializeBuffers(2, 48);
				in2.initializeBuffers(2, 48);
				legacy.input1 = in1;
				block.input1 = in1;
				if (stereoIn) {
					legacy.input2 = in2;
					block.input2 = in2;
				}

				int numBlocks = 100; // 100 ms (wraps allpass and FDN lines)
				for (int b = 0; b < numBlocks; b++) {
					legacy.doEnvelope(0);
					block.doEnvelope(0);
					if (b < 20) {
						in1.voiceSilent[0] = false;
						in1.voiceSilent[1] = false;
						in2.voiceSilent[0] = false;
						in2.voiceSilent[1] = false;
						for (int s = 0; s < 48; s++) {
							int t = b * 48 + s;
							in1.block[0][s] = (float) Math.sin(t * 0.09) * 0.6f;
							in1.block[1][s] = (float) Math.sin(t * 0.17) * 0.3f;
							in2.block[0][s] = (float) Math.cos(t * 0.11) * 0.5f;
							in2.block[1][s] = (float) Math.cos(t * 0.23) * 0.25f;
						}
					} else {
						in1.clearVoiceBlock(0, 48);
						in1.clearVoiceBlock(1, 48);
						in2.clearVoiceBlock(0, 48);
						in2.clearVoiceBlock(1, 48);
					}

					float[] expectedL = new float[48];
					float[] expectedR = new float[48];
					for (int s = 0; s < 48; s++) {
						for (int v = 0; v < 2; v++) {
							in1.value[v] = in1.voiceSilent[v] ? 0.0f : in1.block[v][s];
							in2.value[v] = in2.voiceSilent[v] ? 0.0f : in2.block[v][s];
						}
						legacy.doSynthesis(0, 1);
						expectedL[s] = legacy.output1.value[0];
						expectedR[s] = legacy.output2.value[0];
					}

					block.doSynthesisBlock(0, 1, 48);
					String label = "Reverb cfg=" + Arrays.toString(cfg) + " stereo=" + stereoIn + " b=" + b;
					assertAudioMatches(label + " L", expectedL, block.output1.block[0], DELTA);
					assertAudioMatches(label + " R", expectedR, block.output2.block[0], DELTA);
					assertEquals(expectedL[47], block.output1.value[0], DELTA);
					assertEquals(expectedR[47], block.output2.value[0], DELTA);
				}
			}
		}
	}

	@Test
	public void testReverbStabilityStereoToneDepthAndSilenceBypass() {
		// 1. Silence bypass when no input has arrived, and auto-sleep after tail decays
		Reverb rev = new Reverb();
		rev.amount = 0.6;
		rev.depth = 0.0; // shortest RT60 (~0.10s)
		rev.tone = 0.5;
		rev.initialize(2, SAMPLE_RATE);

		Module.Link in = new Module.Link(rev, 1);
		in.initializeBuffers(2, 48);
		rev.input1 = in;

		// Initial silent block stays silent
		rev.doSynthesisBlock(0, 1, 48);
		assertTrue(rev.output1.voiceSilent[0]);
		assertTrue(rev.output2.voiceSilent[0]);

		// Feed impulse burst, verify stereo decorrelation (L != R) and audible tail
		in.voiceSilent[0] = false;
		in.block[0][0] = 1.0f;
		rev.doSynthesisBlock(0, 1, 48);
		assertFalse(rev.output1.voiceSilent[0]);
		in.clearVoiceBlock(0, 48);

		float diffLR = 0.0f;
		float tailPeak = 0.0f;
		for (int b = 0; b < 80; b++) { // 80 ms of tail
			rev.doSynthesisBlock(0, 1, 48);
			for (int s = 0; s < 48; s++) {
				float l = rev.output1.block[0][s];
				float r = rev.output2.block[0][s];
				tailPeak = Math.max(tailPeak, Math.max(Math.abs(l), Math.abs(r)));
				diffLR = Math.max(diffLR, Math.abs(l - r));
			}
		}
		assertTrue("Expected audible reverb tail after impulse", tailPeak > 0.02f);
		assertTrue("Expected stereo decorrelation from mono input", diffLR > 0.01f);

		// Continue silent blocks until short tail decays and reverb enters silent bypass
		for (int b = 0; b < 1500; b++) {
			rev.doSynthesisBlock(0, 1, 48);
		}
		assertTrue("Reverb should return to voiceSilent after tail decays", rev.output1.voiceSilent[0]);
		assertTrue("Reverb should return to voiceSilent after tail decays", rev.output2.voiceSilent[0]);

		// 2. Deeper depth produces longer, higher-energy tail than shallow depth
		double shortEnergy = measureReverbTailEnergy(0.05);
		double longEnergy = measureReverbTailEnergy(0.85);
		assertTrue("Expected deeper reverb to have stronger tail energy (" + longEnergy + " vs " + shortEnergy + ")",
				longEnergy > shortEnergy * 2.0);

		// 3. Darker tone (tone=0.95) attenuates high frequencies compared to bright tone (tone=0.0)
		double brightHighEnergy = measureReverbHighFreqResponse(0.0);
		double darkHighEnergy = measureReverbHighFreqResponse(0.95);
		assertTrue("Expected bright tone to preserve more HF energy (" + brightHighEnergy + " vs " + darkHighEnergy + ")",
				brightHighEnergy > darkHighEnergy * 2.0);

		// 4. Extreme worst-case stability (amount=1, depth=1, tone=0, plus out-of-range params & sample rates)
		for (int sr : new int[] { 8000, 22050, 44100, 48000, 96000 }) {
			Reverb extreme = new Reverb();
			extreme.amount = 1.5; // out-of-range, should clamp to 1.0
			extreme.depth = 1.5;  // out-of-range, should clamp to 1.0
			extreme.tone = -0.2;  // out-of-range, should clamp to 0.0
			extreme.initialize(1, sr);
			int bs = Module.getBlockSize(sr);
			Module.Link eIn = new Module.Link(extreme, 1);
			eIn.initializeBuffers(1, bs);
			extreme.input1 = eIn;

			float maxPeak = 0.0f;
			for (int b = 0; b < 300; b++) {
				extreme.doEnvelope(0);
				eIn.voiceSilent[0] = false;
				for (int s = 0; s < bs; s++) {
					eIn.block[0][s] = ((b * bs + s) % 31 < 15) ? 1.0f : -1.0f;
				}
				extreme.doSynthesisBlock(0, 0, bs);
				for (int s = 0; s < bs; s++) {
					float l = extreme.output1.block[0][s];
					float r = extreme.output2.block[0][s];
					assertFalse("NaN at sr=" + sr, Float.isNaN(l) || Float.isNaN(r));
					assertFalse("Inf at sr=" + sr, Float.isInfinite(l) || Float.isInfinite(r));
					maxPeak = Math.max(maxPeak, Math.max(Math.abs(l), Math.abs(r)));
				}
			}
			assertTrue("Unbounded reverb output at sr=" + sr + ": maxPeak=" + maxPeak, maxPeak > 0.05f && maxPeak < 4.0f);
		}
	}

	private static double measureReverbTailEnergy(double depth) {
		Reverb r = new Reverb();
		r.amount = 1.0;
		r.depth = depth;
		r.tone = 0.5;
		r.initialize(1, SAMPLE_RATE);
		Module.Link in = new Module.Link(r, 1);
		in.initializeBuffers(1, 48);
		r.input1 = in;

		// 10 ms burst
		for (int b = 0; b < 10; b++) {
			in.voiceSilent[0] = false;
			for (int s = 0; s < 48; s++) {
				in.block[0][s] = (float) Math.sin((b * 48 + s) * 0.13);
			}
			r.doSynthesisBlock(0, 0, 48);
		}
		in.clearVoiceBlock(0, 48);

		// Measure tail energy between 200 ms and 400 ms after burst
		double energy = 0.0;
		for (int b = 0; b < 400; b++) {
			r.doSynthesisBlock(0, 0, 48);
			if (b >= 200) {
				for (int s = 0; s < 48; s++) {
					float l = r.output1.block[0][s];
					float rd = r.output2.block[0][s];
					energy += l * l + rd * rd;
				}
			}
		}
		return energy;
	}

	private static double measureReverbHighFreqResponse(double tone) {
		Reverb r = new Reverb();
		r.amount = 1.0;
		r.depth = 0.5;
		r.tone = tone;
		r.initialize(1, SAMPLE_RATE);
		Module.Link in = new Module.Link(r, 1);
		in.initializeBuffers(1, 48);
		r.input1 = in;

		// Feed Nyquist/4 (~12 kHz) sine for 200 ms and sum output energy
		double energy = 0.0;
		for (int b = 0; b < 200; b++) {
			in.voiceSilent[0] = false;
			for (int s = 0; s < 48; s++) {
				in.block[0][s] = (float) Math.sin((b * 48 + s) * (Math.PI * 0.5));
			}
			r.doSynthesisBlock(0, 0, 48);
			if (b >= 100) {
				for (int s = 0; s < 48; s++) {
					float l = r.output1.block[0][s];
					energy += l * l;
				}
			}
		}
		return energy;
	}

	@SuppressWarnings("unused")
	private static class ForbiddenAudioThreadViewer {
		public void setCurrentStep(Integer step) {
			throw new AssertionError("Audio thread must not invoke viewer.setCurrentStep via reflection");
		}
		public void setCurrentBeat(Integer beat) {
			throw new AssertionError("Audio thread must not invoke viewer.setCurrentBeat via reflection");
		}
	}

	@Test
	public void testSequencerSpectralFilterAndMelodyPublishVolatileStateWithoutViewerReflection() {
		ForbiddenAudioThreadViewer forbiddenViewer = new ForbiddenAudioThreadViewer();

		// 1. Sequencer updates volatile currentStep without touching viewer
		Sequencer seq = new Sequencer();
		seq.activeSteps = 4;
		seq.looping = true;
		seq.voices = 1;
		seq.initialize(1, SAMPLE_RATE);
		seq.viewer = forbiddenViewer;

		Module.Link clock = new Module.Link(seq, 1);
		clock.initializeBuffers(1, 48);
		seq.mod1 = clock;

		assertEquals(-1, seq.currentStep);
		for (int i = 0; i < 6; i++) {
			clock.value[0] = 1.0f;
			seq.doEnvelope(0);
			assertEquals((i + 1) % 4, seq.currentStep);
			clock.value[0] = 0.0f;
			seq.doEnvelope(0);
		}
		// Re-initializing resets step alongside currentStep
		seq.initialize(1, SAMPLE_RATE);
		assertEquals(-1, seq.currentStep);
		clock.value[0] = 1.0f;
		seq.doEnvelope(0);
		assertEquals(1, seq.currentStep);
		clock.value[0] = 0.0f;
		seq.doEnvelope(0);

		// 2. SpectralFilter updates volatile currentStep without touching viewer
		SpectralFilter sf = new SpectralFilter();
		sf.modulation = 1.0;
		sf.initialize(2, SAMPLE_RATE);
		sf.viewer = forbiddenViewer;

		Module.Link cutoffMod = new Module.Link(sf, 1);
		cutoffMod.initializeBuffers(2, 48);
		sf.mod1 = cutoffMod;

		cutoffMod.value[0] = 0.5f;
		sf.doEnvelope(0);
		assertEquals((int) (0.5 * SpectralFilter.STEPS), sf.currentStep);

		cutoffMod.value[0] = 0.8f;
		sf.doEnvelope(0);
		assertEquals((int) (0.8 * SpectralFilter.STEPS), sf.currentStep);

		sf.mod1 = null;
		sf.doEnvelope(0);
		assertEquals(0, sf.currentStep);

		// 3. Melody updates volatile currentBeat without touching viewer and tracks live note edits
		Melody melody = new Melody();
		melody.voices = 2;
		melody.looping = true;
		Note n1 = new Note();
		n1.start = 0;
		n1.duration = 2;
		n1.pitch = 12;
		n1.velocity = 0.8f;
		Note n2 = new Note();
		n2.start = 2;
		n2.duration = 2;
		n2.pitch = 19;
		n2.velocity = 0.9f;
		melody.notes.add(n1);
		melody.notes.add(n2);
		melody.initialize(2, SAMPLE_RATE);
		melody.viewer = forbiddenViewer;

		Module.Link melodyClock = new Module.Link(melody, 1);
		melodyClock.initializeBuffers(2, 48);
		melody.mod1 = melodyClock;

		// Step through 4-beat loop: 1, 2, 3, 0 (initial step=0 increments to 1 on first clock)
		int[] expectedBeats = { 1, 2, 3, 0 };
		for (int expectedBeat : expectedBeats) {
			melodyClock.value[0] = 1.0f;
			melody.doEnvelope(0);
			assertEquals(expectedBeat, melody.currentBeat);
			melodyClock.value[0] = 0.0f;
			melody.doEnvelope(0);
		}

		// Extend n2 duration in place and notify cache; loop length must expand to 6
		n2.duration = 4;
		melody.notifyNotesChanged();
		int[] expectedExtended = { 1, 2, 3, 4, 5, 0 };
		for (int expectedBeat : expectedExtended) {
			melodyClock.value[0] = 1.0f;
			melody.doEnvelope(0);
			assertEquals(expectedBeat, melody.currentBeat);
			melodyClock.value[0] = 0.0f;
			melody.doEnvelope(0);
		}

		// Shrink n2 duration in place and notify cache; loop length must contract back to 4
		n2.duration = 2;
		melody.notifyNotesChanged();
		for (int expectedBeat : expectedBeats) {
			melodyClock.value[0] = 1.0f;
			melody.doEnvelope(0);
			assertEquals(expectedBeat, melody.currentBeat);
			melodyClock.value[0] = 0.0f;
			melody.doEnvelope(0);
		}

		// Re-initializing resets step alongside currentBeat
		melodyClock.value[0] = 1.0f;
		melody.doEnvelope(0);
		assertEquals(1, melody.currentBeat);
		melodyClock.value[0] = 0.0f;
		melody.doEnvelope(0);
		melody.initialize(2, SAMPLE_RATE);
		assertEquals(0, melody.currentBeat);
		melodyClock.value[0] = 1.0f;
		melody.doEnvelope(0);
		assertEquals(1, melody.currentBeat);
		melodyClock.value[0] = 0.0f;
		melody.doEnvelope(0);

		// Empty melody must not throw ArithmeticException
		melody.notes.clear();
		melody.notifyNotesChanged();
		melodyClock.value[0] = 1.0f;
		melody.doEnvelope(0);
		assertEquals(0, melody.currentBeat);
	}

	private static class InitProbeModule extends Module {
		transient Instrument owner;
		transient boolean editingDuringInit;
		transient boolean observeEditingDuringInit;

		@Override
		public void initialize(int voices, int sampleRate) {
			super.initialize(voices, sampleRate);
			if (observeEditingDuringInit && owner != null) {
				editingDuringInit = owner.isEditing();
			}
		}

		@Override
		public int getInputCount() {
			return 0;
		}

		@Override
		public int getModCount() {
			return 0;
		}

		@Override
		public int getOutputCount() {
			return 0;
		}

		@Override
		public boolean doesSynthesis() {
			return false;
		}

		@Override
		public void doEnvelope(int voice) {
		}

		@Override
		public void doSynthesis(int startVoice, int endVoice) {
		}
	}

	@Test
	public void testInstrumentIsEditingIsLockFreeAndClearsAfterReinitialize() throws Exception {
		Instrument inst = new Instrument();
		InitProbeModule probe = new InitProbeModule();
		probe.owner = inst;
		inst.modules.add(probe);
		inst.initialize(SAMPLE_RATE);

		// 1. setEditing(false) keeps isEditing() == true while initialize() runs, then clears it
		inst.setEditing(true);
		assertTrue(inst.isEditing());
		probe.observeEditingDuringInit = true;
		inst.setEditing(false);
		assertTrue("isEditing() must stay true until reinitialization finishes", probe.editingDuringInit);
		assertFalse(inst.isEditing());
		assertTrue(inst.initialized);

		// 2. isEditing() must return without blocking even when another thread holds inst's monitor
		final boolean[] lockHeld = new boolean[1];
		final boolean[] releaseLock = new boolean[1];
		final boolean[] readResult = new boolean[1];
		final Object monitor = new Object();

		inst.setEditing(true);
		Thread lockHolder = new Thread(() -> {
			synchronized (inst) {
				synchronized (monitor) {
					lockHeld[0] = true;
					monitor.notifyAll();
					while (!releaseLock[0]) {
						try {
							monitor.wait();
						} catch (InterruptedException e) {
							Thread.currentThread().interrupt();
							return;
						}
					}
				}
			}
		});
		lockHolder.start();
		synchronized (monitor) {
			while (!lockHeld[0]) {
				monitor.wait(1000);
			}
		}

		Thread reader = new Thread(() -> readResult[0] = inst.isEditing());
		reader.start();
		reader.join(500);
		assertFalse("isEditing() must not block on Instrument monitor lock", reader.isAlive());
		assertTrue(readResult[0]);

		synchronized (monitor) {
			releaseLock[0] = true;
			monitor.notifyAll();
		}
		lockHolder.join(1000);
	}

	private static float[][] getOscWaveTable(Oscillator osc) throws Exception {
		java.lang.reflect.Field f = Oscillator.class.getDeclaredField("newWaveTable");
		f.setAccessible(true);
		return (float[][]) f.get(osc);
	}

	@Test
	public void testOscillatorSharesWaveTablesAcrossInstancesAndSampleRateTiers() throws Exception {
		Oscillator oscA = new Oscillator();
		Oscillator oscB = new Oscillator();
		MultiOsc multi = new MultiOsc();

		for (Oscillator.WaveForm wf : new Oscillator.WaveForm[] {
				Oscillator.WaveForm.SQUARE_WAVE,
				Oscillator.WaveForm.SAWTOOTH_WAVE,
				Oscillator.WaveForm.PULSE_WAVE,
				Oscillator.WaveForm.TRIANGLE_WAVE,
				Oscillator.WaveForm.SINE_WAVE
		}) {
			oscA.waveForm = wf;
			oscB.waveForm = wf;
			multi.waveForm = wf;
			oscA.initialize(2, 48000);
			oscB.initialize(2, 48000);
			multi.initialize(2, 48000);

			float[][] tA = getOscWaveTable(oscA);
			float[][] tB = getOscWaveTable(oscB);
			float[][] tM = getOscWaveTable(multi);
			assertTrue(wf + " should share table between Oscillator instances", tA == tB);
			assertTrue(wf + " should share table with MultiOsc", tA == tM);
		}

		// Verify SAWTOOTH_WAVE and PULSE_WAVE share the same table
		oscA.waveForm = Oscillator.WaveForm.SAWTOOTH_WAVE;
		oscA.updateWaveTable();
		oscB.waveForm = Oscillator.WaveForm.PULSE_WAVE;
		oscB.updateWaveTable();
		assertTrue(getOscWaveTable(oscA) == getOscWaveTable(oscB));

		// Verify rateDivisor views reuse underlying octave rows and zero out high octaves
		oscA.waveForm = Oscillator.WaveForm.SQUARE_WAVE;
		oscA.initialize(1, 48000); // rateDivisor = 0
		float[][] sq48 = getOscWaveTable(oscA);

		int[] sampleRates = { 22050, 11025, 8000 };
		int[] divisors = { 1, 2, 3 };
		for (int i = 0; i < sampleRates.length; i++) {
			Oscillator oscLow = new Oscillator();
			oscLow.waveForm = Oscillator.WaveForm.SQUARE_WAVE;
			oscLow.initialize(1, sampleRates[i]);
			float[][] sqLow = getOscWaveTable(oscLow);
			assertTrue("Row 0 should be reused at sr=" + sampleRates[i], sqLow[0] == sq48[0]);
			int d = divisors[i];
			for (int w = 1; w < sqLow.length; w++) {
				if (w + d < sqLow.length) {
					assertTrue("Row " + w + " should reuse base row " + (w + d), sqLow[w] == sq48[w + d]);
				} else {
					for (float v : sqLow[w]) {
						assertEquals("High octave row " + w + " must be silent", 0.0f, v, 0.0f);
					}
				}
			}
		}

		// Verify SINE_WAVE reuses a single sine row and zeroes out out-of-range rows
		Oscillator sin48 = new Oscillator();
		sin48.waveForm = Oscillator.WaveForm.SINE_WAVE;
		sin48.initialize(1, 48000);
		float[][] sinTable48 = getOscWaveTable(sin48);
		for (int w = 1; w < sinTable48.length; w++) {
			assertTrue("All active sine rows should share one array", sinTable48[w] == sinTable48[0]);
		}
		Oscillator sin8 = new Oscillator();
		sin8.waveForm = Oscillator.WaveForm.SINE_WAVE;
		sin8.initialize(1, 8000); // rateDivisor = 3
		float[][] sinTable8 = getOscWaveTable(sin8);
		for (int w = 0; w < 7; w++) {
			assertTrue(sinTable8[w] == sinTable48[0]);
		}
		for (int w = 7; w < sinTable8.length; w++) {
			for (float v : sinTable8[w]) {
				assertEquals(0.0f, v, 0.0f);
			}
		}

		// Verify HARMONICS remains per-instance
		Oscillator h1 = new Oscillator();
		Oscillator h2 = new Oscillator();
		h1.waveForm = Oscillator.WaveForm.HARMONICS;
		h2.waveForm = Oscillator.WaveForm.HARMONICS;
		h1.harmonics = new double[] { 1.0, 0.5 };
		h2.harmonics = new double[] { 0.5, 1.0 };
		h1.initialize(1, 48000);
		h2.initialize(1, 48000);
		assertFalse(getOscWaveTable(h1) == getOscWaveTable(h2));
	}

	@Test
	public void testFilterSmoothingConvergesWithoutStallAndBiQuadResultIsExact() throws Exception {
		Filter filter = new Filter();
		filter.filterType = BiQuadraticFilter.Type.LOWPASS;
		filter.resonance = 0.5;
		filter.cutoff = 0.6;
		filter.initialize(4, SAMPLE_RATE);

		for (int v = 0; v < 4; v++) {
			filter.doEnvelope(v);
		}

		// Small change triggers exponential smoothing (|delta| < 0.25)
		filter.resonance = 0.55;
		filter.cutoff = 0.65;
		for (int tick = 0; tick < 200; tick++) {
			for (int v = 0; v < 4; v++) {
				filter.doEnvelope(v);
			}
		}

		java.lang.reflect.Field fSmoothRes = Filter.class.getDeclaredField("smoothResonance");
		java.lang.reflect.Field fSmoothCut = Filter.class.getDeclaredField("smoothCutofff");
		java.lang.reflect.Field fFilters = Filter.class.getDeclaredField("filter");
		fSmoothRes.setAccessible(true);
		fSmoothCut.setAccessible(true);
		fFilters.setAccessible(true);

		assertEquals("smoothResonance must snap to exact target without IEEE-754 stall",
				0.55, fSmoothRes.getDouble(filter), 0.0);
		assertEquals("smoothCutofff must snap to exact target without IEEE-754 stall",
				0.65, fSmoothCut.getDouble(filter), 0.0);

		BiQuadraticFilter[] bqs = (BiQuadraticFilter[]) fFilters.get(filter);
		assertNotNull(bqs);
		double expectedFreq = Math.max(1, Math.min(10000, filter.cutoffToFrequency(0.65f)));
		for (int v = 0; v < 4; v++) {
			assertEquals("Voice " + v + " Q must reach final snapped resonance", 0.55, bqs[v].getQ(), 0.0);
			assertEquals("Voice " + v + " frequency must match target cutoff", expectedFreq, bqs[v].getFrequency(), 1e-4);
		}

		// Verify resonance 0 -> >0 re-enables Q and frequency cleanly on all voices
		filter.resonance = 0.0;
		for (int v = 0; v < 4; v++) {
			filter.doEnvelope(v);
		}
		for (int v = 0; v < 4; v++) {
			assertEquals(1e-9, bqs[v].getQ(), 0.0);
		}
		filter.resonance = 2.0;
		for (int v = 0; v < 4; v++) {
			filter.doEnvelope(v);
		}
		for (int v = 0; v < 4; v++) {
			assertEquals(2.0, bqs[v].getQ(), 0.0);
		}

		// Verify setupFilters() resets per-voice caches so recreated filters get configured
		filter.filterType = BiQuadraticFilter.Type.BANDPASS;
		filter.setupFilters();
		bqs = (BiQuadraticFilter[]) fFilters.get(filter);
		for (int v = 0; v < 4; v++) {
			filter.doEnvelope(v);
			assertEquals(expectedFreq, bqs[v].getFrequency(), 1e-4);
		}

		// Verify BiQuadraticFilter.result() and log_result() remain accurate after lazy refactor
		BiQuadraticFilter lp = new BiQuadraticFilter(BiQuadraticFilter.Type.LOWPASS, 1000.0, 48000.0, 0.7071);
		assertEquals("Lowpass DC power gain should be 1.0", 1.0, lp.result(0.0), 1e-6);
		assertEquals("Lowpass cutoff dB should be ~-3 dB", -3.01, lp.log_result(1000.0), 0.1);
		BiQuadraticFilter hp = new BiQuadraticFilter(BiQuadraticFilter.Type.HIGHPASS, 1000.0, 48000.0, 0.7071);
		assertEquals("Highpass DC power gain should be 0.0", 0.0, hp.result(0.0), 1e-6);
		BiQuadraticFilter bp = new BiQuadraticFilter(BiQuadraticFilter.Type.BANDPASS, 1000.0, 48000.0, 2.0);
		assertEquals("Bandpass center power gain should be 1.0", 1.0, bp.result(1000.0), 1e-6);
		BiQuadraticFilter notch = new BiQuadraticFilter(BiQuadraticFilter.Type.NOTCH, 1000.0, 48000.0, 2.0);
		assertEquals("Notch center power gain should be 0.0", 0.0, notch.result(1000.0), 1e-6);
	}

	@Test
	public void testOscillatorAndLFOLockFreePrngMatchesBetweenPerSampleAndBlock() throws Exception {
		java.lang.reflect.Field fRng = Module.class.getDeclaredField("rngState");
		fRng.setAccessible(true);

		// 1. Oscillator (SAWTOOTH and PULSE) with noise > 0 match per-sample and block given identical seed
		for (Oscillator.WaveForm wf : new Oscillator.WaveForm[] {
				Oscillator.WaveForm.SAWTOOTH_WAVE,
				Oscillator.WaveForm.PULSE_WAVE
		}) {
			Oscillator legacy = new Oscillator();
			Oscillator block = new Oscillator();
			legacy.waveForm = wf;
			block.waveForm = wf;
			legacy.noise = 0.4;
			block.noise = 0.4;
			legacy.octave = 2;
			block.octave = 2;
			legacy.pitch = 6; // fractional octave so PULSE_WAVE blends t1/t2 and exercises noise branch
			block.pitch = 6;
			legacy.initialize(2, SAMPLE_RATE);
			block.initialize(2, SAMPLE_RATE);
			// Even starting from seed 0 must self-recover to a non-zero sequence
			fRng.setInt(legacy, 0);
			fRng.setInt(block, 0);

			for (int b = 0; b < 20; b++) {
				for (int v = 0; v < 2; v++) {
					legacy.doEnvelope(v);
					block.doEnvelope(v);
				}
				float[][] expected = new float[2][48];
				for (int s = 0; s < 48; s++) {
					legacy.doSynthesis(0, 1);
					expected[0][s] = legacy.output1.value[0];
					expected[1][s] = legacy.output1.value[1];
				}
				block.doSynthesisBlock(0, 1, 48);
				assertAudioMatches("Osc " + wf + " noise b=" + b + " v0", expected[0], block.output1.block[0], DELTA);
				assertAudioMatches("Osc " + wf + " noise b=" + b + " v1", expected[1], block.output1.block[1], DELTA);
			}
			if (wf == Oscillator.WaveForm.SAWTOOTH_WAVE) {
				assertTrue("Oscillator RNG state should advance", fRng.getInt(block) != 0);
			}
		}

		// 2. LFO with random > 0 matches per-sample and block given identical seed (free-running and triggered)
		for (boolean triggered : new boolean[] { false, true }) {
			LFO legacy = new LFO();
			LFO block = new LFO();
			legacy.waveForm = LFO.WaveForm.SAWTOOTH_WAVE;
			block.waveForm = LFO.WaveForm.SAWTOOTH_WAVE;
			legacy.frequency = 120.0;
			block.frequency = 120.0;
			legacy.random = 0.5;
			block.random = 0.5;
			legacy.initialize(2, SAMPLE_RATE);
			block.initialize(2, SAMPLE_RATE);
			fRng.setInt(legacy, 0x12345678);
			fRng.setInt(block, 0x12345678);

			Module.Link trig = new Module.Link(legacy, 1);
			trig.initializeBuffers(2, 48);
			if (triggered) {
				legacy.input1 = trig;
				block.input1 = trig;
			}

			for (int b = 0; b < 30; b++) {
				for (int v = 0; v < 2; v++) {
					legacy.doEnvelope(v);
					block.doEnvelope(v);
				}
				if (triggered) {
					trig.voiceSilent[0] = false;
					trig.voiceSilent[1] = false;
					for (int s = 0; s < 48; s++) {
						float tv = (b % 10 == 0 && s == 5) ? 1.0f : 0.0f;
						trig.block[0][s] = tv;
						trig.block[1][s] = tv;
					}
				}
				float[][] expected = new float[2][48];
				for (int s = 0; s < 48; s++) {
					if (triggered) {
						trig.value[0] = trig.block[0][s];
						trig.value[1] = trig.block[1][s];
					}
					legacy.doSynthesis(0, 1);
					expected[0][s] = legacy.output1.value[0];
					expected[1][s] = legacy.output1.value[1];
				}
				block.doSynthesisBlock(0, 1, 48);
				assertAudioMatches("LFO random trig=" + triggered + " b=" + b + " v0", expected[0], block.output1.block[0], DELTA);
				assertAudioMatches("LFO random trig=" + triggered + " b=" + b + " v1", expected[1], block.output1.block[1], DELTA);
			}
			assertTrue("LFO RNG state should advance", fRng.getInt(block) != 0x12345678);
		}
	}

	@Test
	public void testSequencerAndMelodyUseDeterministicModulePrng() throws Exception {
		java.lang.reflect.Field fRng = Module.class.getDeclaredField("rngState");
		fRng.setAccessible(true);

		// 1. Sequencer random mode produces identical in-range sequences for identical seeds
		Sequencer seqA = new Sequencer();
		Sequencer seqB = new Sequencer();
		seqA.random = true;
		seqB.random = true;
		seqA.activeSteps = 8;
		seqB.activeSteps = 8;
		seqA.voices = 1;
		seqB.voices = 1;
		seqA.initialize(1, SAMPLE_RATE);
		seqB.initialize(1, SAMPLE_RATE);
		fRng.setInt(seqA, 0x2468ACE1);
		fRng.setInt(seqB, 0x2468ACE1);

		Module.Link clkA = new Module.Link(seqA, 1);
		Module.Link clkB = new Module.Link(seqB, 1);
		clkA.initializeBuffers(1, 48);
		clkB.initializeBuffers(1, 48);
		seqA.mod1 = clkA;
		seqB.mod1 = clkB;

		boolean sawDifferentSteps = false;
		int firstStep = -1;
		for (int i = 0; i < 20; i++) {
			clkA.value[0] = 1.0f;
			clkB.value[0] = 1.0f;
			seqA.doEnvelope(0);
			seqB.doEnvelope(0);
			assertEquals(seqA.currentStep, seqB.currentStep);
			assertTrue(seqA.currentStep >= 0 && seqA.currentStep < 8);
			if (i == 0) {
				firstStep = seqA.currentStep;
			} else if (seqA.currentStep != firstStep) {
				sawDifferentSteps = true;
			}
			clkA.value[0] = 0.0f;
			clkB.value[0] = 0.0f;
			seqA.doEnvelope(0);
			seqB.doEnvelope(0);
		}
		assertTrue("Sequencer random mode should vary steps", sawDifferentSteps);
		assertTrue("Sequencer RNG state should advance", fRng.getInt(seqA) != 0x2468ACE1);

		// 2. Melody random mode produces identical in-range beats for identical seeds
		Melody melA = new Melody();
		Melody melB = new Melody();
		for (Melody m : new Melody[] { melA, melB }) {
			m.random = true;
			m.voices = 1;
			Note note = new Note();
			note.start = 0;
			note.duration = 8;
			note.pitch = 12;
			note.velocity = 0.8f;
			m.notes.add(note);
			m.initialize(1, SAMPLE_RATE);
			fRng.setInt(m, 0x13579BDF);
		}
		Module.Link mClkA = new Module.Link(melA, 1);
		Module.Link mClkB = new Module.Link(melB, 1);
		mClkA.initializeBuffers(1, 48);
		mClkB.initializeBuffers(1, 48);
		melA.mod1 = mClkA;
		melB.mod1 = mClkB;

		boolean sawDifferentBeats = false;
		int firstBeat = -1;
		for (int i = 0; i < 20; i++) {
			mClkA.value[0] = 1.0f;
			mClkB.value[0] = 1.0f;
			melA.doEnvelope(0);
			melB.doEnvelope(0);
			assertEquals(melA.currentBeat, melB.currentBeat);
			assertTrue(melA.currentBeat >= 0 && melA.currentBeat < 8);
			if (i == 0) {
				firstBeat = melA.currentBeat;
			} else if (melA.currentBeat != firstBeat) {
				sawDifferentBeats = true;
			}
			mClkA.value[0] = 0.0f;
			mClkB.value[0] = 0.0f;
			melA.doEnvelope(0);
			melB.doEnvelope(0);
		}
		assertTrue("Melody random mode should vary beats", sawDifferentBeats);
		assertTrue("Melody RNG state should advance", fRng.getInt(melA) != 0x13579BDF);
	}

	@Test
	public void testDoesEnvelopeFilteringCrusherAndMetering() {
		Instrument inst = new Instrument();

		LFO gateLfo = new LFO();
		gateLfo.frequency = 100.0;
		gateLfo.waveForm = LFO.WaveForm.SQUARE_WAVE;

		Oscillator osc = new Oscillator();
		osc.waveForm = Oscillator.WaveForm.SINE_WAVE;
		osc.octave = 4;

		Crusher crusher = new Crusher();
		crusher.level = 0.0;
		crusher.rate = 0.0;
		crusher.modulation = 0.0;
		crusher.input1 = osc.output1;

		SampleHold sh = new SampleHold();
		sh.input1 = osc.output1;
		sh.mod1 = gateLfo.output1;

		Function func = new Function();
		func.expressionString = "t";

		Mixer mix = new Mixer();
		mix.input1 = crusher.output1;
		mix.input2 = sh.output1;
		mix.input3 = func.output1;
		mix.level1 = 1.0;
		mix.level2 = 0.5;
		mix.level3 = 0.5;

		Output out = new Output();
		out.input1 = mix.output1;

		inst.modules.add(gateLfo);
		inst.modules.add(osc);
		inst.modules.add(crusher);
		inst.modules.add(sh);
		inst.modules.add(func);
		inst.modules.add(mix);
		inst.modules.add(out);

		inst.initialize(SAMPLE_RATE);

		// Verify doesEnvelope filtering
		assertTrue("Crusher must participate in envelope loop", crusher.doesEnvelope());
		assertFalse("SampleHold must skip envelope loop", sh.doesEnvelope());
		assertFalse("Function must skip envelope loop", func.doesEnvelope());

		assertEquals(inst.modules.size() - 2, inst.envelopeModuleCount);
		assertEquals(inst.envelopeModuleCount, inst.envelopeModules.length);

		boolean foundCrusher = false;
		boolean foundSh = false;
		boolean foundFunc = false;
		for (Module m : inst.envelopeModules) {
			if (m == crusher) {
				foundCrusher = true;
			} else if (m == sh) {
				foundSh = true;
			} else if (m == func) {
				foundFunc = true;
			}
		}
		assertTrue("Crusher should be in envelopeModules", foundCrusher);
		assertFalse("SampleHold should not be in envelopeModules", foundSh);
		assertFalse("Function should not be in envelopeModules", foundFunc);

		// Run audio and verify SampleHold/Function metering and Function timeIncrement still work
		sh.min = 0.0f;
		sh.max = 0.0f;
		func.min = 0.0f;
		func.max = 0.0f;
		runBlockGenerate(inst, 2400);
		assertTrue("SampleHold metering should update even when skipped from envelopeModules",
				sh.max > 0.0f || sh.min < 0.0f);
		assertTrue("Function metering should update even when skipped from envelopeModules",
				func.max > 0.0f);
		assertEquals("Function t should advance accurately without doEnvelope",
				2399.0f / SAMPLE_RATE, func.output1.value[0], DELTA);

		// Verify Crusher produced non-zero output at level = 0.0
		assertTrue("Crusher should be non-silent before level change",
				crusher.max > 0.0f || crusher.min < 0.0f);

		// Verify Crusher picks up live level = 1.0 change through doEnvelope (crush == 0 -> output 0)
		crusher.level = 1.0;
		crusher.modulation = 0.0;
		crusher.rate = 0.0;
		runBlockGenerate(inst, 2400);
		for (int s = 0; s < inst.blockSize; s++) {
			assertEquals("Crusher output should be 0 at level=1.0 after doEnvelope",
					0.0f, crusher.output1.block[0][s], 0.0f);
		}
	}

	private static class EnvelopeSpyModule extends Module {
		private final boolean participatesInEnvelope;
		transient int envelopeCalls;

		EnvelopeSpyModule(boolean participatesInEnvelope) {
			this.participatesInEnvelope = participatesInEnvelope;
		}

		@Override
		public boolean doesEnvelope() {
			return participatesInEnvelope;
		}

		@Override
		public boolean doesSynthesis() {
			return false;
		}

		@Override
		public int getInputCount() {
			return 0;
		}

		@Override
		public int getModCount() {
			return 0;
		}

		@Override
		public int getOutputCount() {
			return 0;
		}

		@Override
		public void doEnvelope(int voice) {
			envelopeCalls++;
		}

		@Override
		public void doSynthesis(int startVoice, int endVoice) {
		}
	}

	@Test
	public void testDoEnvelopesRespectsDoesEnvelopeEditingAndConcurrentReinit() throws Exception {
		Instrument inst = new Instrument();
		EnvelopeSpyModule activeSpy = new EnvelopeSpyModule(true);
		EnvelopeSpyModule skippedSpy = new EnvelopeSpyModule(false);
		inst.modules.add(activeSpy);
		inst.modules.add(skippedSpy);
		inst.initialize(SAMPLE_RATE);

		// Direct doEnvelopes() must only call modules with doesEnvelope() == true
		inst.doEnvelopes();
		assertEquals(1, activeSpy.envelopeCalls);
		assertEquals(0, skippedSpy.envelopeCalls);

		// While editing, doEnvelopes() must be a no-op
		inst.setEditing(true);
		inst.doEnvelopes();
		assertEquals(1, activeSpy.envelopeCalls);
		inst.setEditing(false);
		inst.doEnvelopes();
		assertEquals(2, activeSpy.envelopeCalls);

		// Concurrent doEnvelopes() during repeated edit/reinit cycles with changing module counts must not throw
		final AtomicBoolean running = new AtomicBoolean(true);
		final AtomicReference<Throwable> failure = new AtomicReference<>();
		Thread caller = new Thread(() -> {
			try {
				while (running.get()) {
					inst.doEnvelopes();
				}
			} catch (Throwable t) {
				failure.compareAndSet(null, t);
			}
		});
		caller.start();
		try {
			for (int i = 0; i < 100; i++) {
				inst.setEditing(true);
				EnvelopeSpyModule extra1 = new EnvelopeSpyModule(true);
				EnvelopeSpyModule extra2 = new EnvelopeSpyModule(true);
				inst.addModule(extra1);
				inst.addModule(extra2);
				inst.setEditing(false);

				inst.setEditing(true);
				inst.deleteModule(extra1);
				inst.deleteModule(extra2);
				inst.setEditing(false);
			}
		} finally {
			running.set(false);
			caller.join(2000);
		}
		if (failure.get() != null) {
			throw new AssertionError("Concurrent doEnvelopes() threw during reinitialization", failure.get());
		}
	}

	@Test
	public void testCrusherInitialLevelAppliesOnBlockZeroAndFunctionSampleRateEdgeCases() {
		// 1. Crusher with initial level = 1.0 must output 0 on block 0 without a prior doEnvelope()
		Instrument inst = new Instrument();
		Oscillator osc = new Oscillator();
		osc.waveForm = Oscillator.WaveForm.SINE_WAVE;
		osc.octave = 4;

		Crusher crusher = new Crusher();
		crusher.level = 1.0;
		crusher.rate = 0.0;
		crusher.modulation = 0.0;
		crusher.input1 = osc.output1;

		Output out = new Output();
		out.input1 = crusher.output1;

		inst.modules.add(osc);
		inst.modules.add(crusher);
		inst.modules.add(out);
		inst.initialize(SAMPLE_RATE);

		runBlockGenerate(inst, inst.getBlockSize());
		for (int s = 0; s < inst.getBlockSize(); s++) {
			assertEquals("Crusher block 0 sample " + s + " should be 0 when initialized with level=1.0",
					0.0f, crusher.output1.block[0][s], 0.0f);
		}

		// 2. Function.initialize with sampleRate <= 0 sets timeIncrement = 0.0 without NaN/Inf
		Function func = new Function();
		func.expressionString = "t";
		func.initialize(1, 0);
		func.doSynthesisBlock(0, 0, 1);
		assertEquals(0.0f, func.output1.value[0], 0.0f);
		assertFalse(Float.isNaN(func.output1.value[0]));
		assertFalse(Float.isInfinite(func.output1.value[0]));

		// 3. Reinitializing Function at a new sample rate updates timeIncrement accurately
		func.initialize(1, 24000);
		func.doSynthesisBlock(0, 0, 24);
		float after24k = func.output1.value[0];
		assertEquals(23.0f / 24000.0f, after24k, DELTA);

		func.initialize(1, 48000);
		func.doSynthesisBlock(0, 0, 48);
		// t advanced by 24/24000 in the first block, then 47/48000 before the last sample of the second block
		assertEquals(24.0f / 24000.0f + 47.0f / 48000.0f, func.output1.value[0], DELTA);
	}

	@Test
	public void testDelayNoEchoBufferAllocationDuringSynthesis() throws Exception {
		java.lang.reflect.Field fEchoTable = Delay.class.getDeclaredField("echoTable");
		fEchoTable.setAccessible(true);

		Delay delay = new Delay();
		delay.delayTime = 0.0005; // 24 samples at 48 kHz
		delay.delayLevel = 0.5;
		delay.feedback = 0.25;
		delay.initialize(Instrument.MAX_VOICES, SAMPLE_RATE);

		float[][] echoTable = (float[][]) fEchoTable.get(delay);
		assertNotNull("Voice 0 buffer should be pre-allocated", echoTable[0]);
		for (int v = 1; v < Instrument.MAX_VOICES; v++) {
			assertTrue("Unused voice " + v + " buffer should stay null after initialize", echoTable[v] == null);
		}

		Module.Link in = new Module.Link(delay, 0);
		in.initializeBuffers(Instrument.MAX_VOICES, 48);
		delay.input1 = in;
		delay.output1.initializeBuffers(Instrument.MAX_VOICES, 48);

		// Active non-zero input on unprepared voice 2 must NOT allocate during block or per-sample synthesis
		in.block[2][0] = 0.5f;
		in.voiceSilent[2] = false;
		delay.doSynthesisBlock(0, 3, 48);
		for (int v = 1; v < Instrument.MAX_VOICES; v++) {
			assertTrue("Voice " + v + " must not allocate echo buffer during doSynthesisBlock", echoTable[v] == null);
		}
		assertEquals("Unprepared voice 2 should pass dry signal", 0.25f, delay.output1.block[2][0], 1e-6f);

		in.value[2] = 0.5f;
		delay.doSynthesis(0, 3);
		for (int v = 1; v < Instrument.MAX_VOICES; v++) {
			assertTrue("Voice " + v + " must not allocate echo buffer during doSynthesis", echoTable[v] == null);
		}
		assertEquals("Unprepared voice 2 should pass dry signal in doSynthesis", 0.25f, delay.output1.value[2], 1e-6f);

		// Preparing voices on voice-count change allocates only the newly active voices
		delay.prepareVoices(3);
		assertNotNull("Prepared voice 1 should allocate echo buffer", echoTable[1]);
		assertNotNull("Prepared voice 2 should allocate echo buffer", echoTable[2]);
		assertTrue("Inactive voice 3 should still be null", echoTable[3] == null);

		// Voice 2 now produces delayed echo after 24 samples
		in.block[2][0] = 1.0f;
		for (int s = 1; s < 48; s++) {
			in.block[2][s] = 0.0f;
		}
		in.voiceSilent[2] = false;
		delay.doSynthesisBlock(0, 2, 48);
		assertEquals("Dry impulse on sample 0", 0.5f, delay.output1.block[2][0], 1e-6f);
		assertEquals("Delayed echo on sample 24", 0.5f, delay.output1.block[2][24], 1e-6f);
	}

	@Test
	public void testMultiOscAndOperatorDoSynthesisMatchesBlock() throws Exception {
		java.lang.reflect.Field fP1 = Oscillator.class.getDeclaredField("fp_phase1");
		java.lang.reflect.Field fP2 = MultiOsc.class.getDeclaredField("fp_phase2");
		java.lang.reflect.Field fP3 = MultiOsc.class.getDeclaredField("fp_phase3");
		java.lang.reflect.Field fP4 = MultiOsc.class.getDeclaredField("fp_phase4");
		java.lang.reflect.Field fP5 = MultiOsc.class.getDeclaredField("fp_phase5");
		fP1.setAccessible(true);
		fP2.setAccessible(true);
		fP3.setAccessible(true);
		fP4.setAccessible(true);
		fP5.setAccessible(true);

		Oscillator.WaveForm[] forms = { Oscillator.WaveForm.SAWTOOTH_WAVE, Oscillator.WaveForm.PULSE_WAVE };
		boolean[] useMod = { false, true };
		for (Oscillator.WaveForm wf : forms) {
			for (boolean withMod : useMod) {
				MultiOsc legacy = new MultiOsc();
				MultiOsc block = new MultiOsc();
				for (MultiOsc m : new MultiOsc[] { legacy, block }) {
					m.waveForm = wf;
					m.octave = 4;
					m.duty = 0.35;
					m.modulation = 0.4;
					m.chorusWidth = 1.5;
					m.initialize(2, SAMPLE_RATE);
					((int[]) fP1.get(m))[0] = 1000;
					((int[]) fP2.get(m))[0] = 2000;
					((int[]) fP3.get(m))[0] = 3000;
					((int[]) fP4.get(m))[0] = 4000;
					((int[]) fP5.get(m))[0] = 5000;
					((int[]) fP1.get(m))[1] = 6000;
					((int[]) fP2.get(m))[1] = 7000;
					((int[]) fP3.get(m))[1] = 8000;
					((int[]) fP4.get(m))[1] = 9000;
					((int[]) fP5.get(m))[1] = 10000;
					m.output1.initializeBuffers(2, 48);
					m.doEnvelope(0);
					m.doEnvelope(1);
				}
				if (withMod) {
					Module.Link ml = new Module.Link(legacy, 0);
					Module.Link mb = new Module.Link(block, 0);
					ml.initializeBuffers(2, 48);
					mb.initializeBuffers(2, 48);
					mb.voiceSilent[0] = false;
					mb.voiceSilent[1] = false;
					for (int s = 0; s < 48; s++) {
						float v0 = (float) Math.sin(s * 0.2);
						float v1 = (float) Math.cos(s * 0.15);
						mb.block[0][s] = v0;
						mb.block[1][s] = v1;
					}
					legacy.mod1 = ml;
					block.mod1 = mb;
				}
				float[][] expected = new float[2][48];
				for (int s = 0; s < 48; s++) {
					if (withMod) {
						legacy.mod1.value[0] = block.mod1.block[0][s];
						legacy.mod1.value[1] = block.mod1.block[1][s];
					}
					legacy.doSynthesis(0, 1);
					expected[0][s] = legacy.output1.value[0];
					expected[1][s] = legacy.output1.value[1];
				}
				block.doSynthesisBlock(0, 1, 48);
				assertAudioMatches("MultiOsc " + wf + " mod=" + withMod + " v0", expected[0], block.output1.block[0], DELTA);
				assertAudioMatches("MultiOsc " + wf + " mod=" + withMod + " v1", expected[1], block.output1.block[1], DELTA);
			}
		}

		// Operator with feedback and non-zero min
		Operator opLegacy = new Operator();
		Operator opBlock = new Operator();
		for (Operator op : new Operator[] { opLegacy, opBlock }) {
			op.octave = 4;
			op.feedback = 0.6;
			op.min = 0.2;
			op.max = 0.9;
			op.initialize(2, SAMPLE_RATE);
			op.output1.initializeBuffers(2, 48);
			op.doEnvelope(0);
			op.doEnvelope(1);
		}
		Module.Link inLegacy = new Module.Link(opLegacy, 0);
		Module.Link inBlock = new Module.Link(opBlock, 0);
		inLegacy.initializeBuffers(2, 48);
		inBlock.initializeBuffers(2, 48);
		inBlock.voiceSilent[0] = false;
		inBlock.voiceSilent[1] = false;
		for (int s = 0; s < 48; s++) {
			inBlock.block[0][s] = 0.25f * (float) Math.sin(s * 0.3);
			inBlock.block[1][s] = 0.15f * (float) Math.cos(s * 0.2);
		}
		opLegacy.input1 = inLegacy;
		opBlock.input1 = inBlock;
		float[][] opExpected = new float[2][48];
		for (int s = 0; s < 48; s++) {
			inLegacy.value[0] = inBlock.block[0][s];
			inLegacy.value[1] = inBlock.block[1][s];
			opLegacy.doSynthesis(0, 1);
			opExpected[0][s] = opLegacy.output1.value[0];
			opExpected[1][s] = opLegacy.output1.value[1];
		}
		opBlock.doSynthesisBlock(0, 1, 48);
		assertAudioMatches("Operator v0", opExpected[0], opBlock.output1.block[0], DELTA);
		assertAudioMatches("Operator v1", opExpected[1], opBlock.output1.block[1], DELTA);
	}

	@Test
	public void testOutputDirectPeakLimiterAndRecovery() {
		Output outSample = new Output();
		Output outBlock = new Output();
		outSample.initialize(1, SAMPLE_RATE);
		outBlock.initialize(1, SAMPLE_RATE);

		Module.Link inL = new Module.Link(outSample, 0);
		Module.Link inR = new Module.Link(outSample, 0);
		inL.initializeBuffers(1, 4);
		inR.initializeBuffers(1, 4);
		outSample.input1 = inL;
		outSample.input2 = inR;
		outBlock.input1 = inL;
		outBlock.input2 = inR;

		// Single extreme peak of 100.0f should limit directly to 0.01f
		inL.value[0] = 100.0f;
		inR.value[0] = -50.0f;
		outSample.fleft = 0.0f;
		outSample.fright = 0.0f;
		outSample.doSynthesis(0, 0);
		assertEquals(0.01f, Output.limiter, 1e-6f);
		assertEquals(1.0f, outSample.fleft, 1e-5f);
		assertEquals(-0.5f, outSample.fright, 1e-5f);

		// Recovery step in doEnvelope should increase limiter by 0.001f
		outSample.doEnvelope(0);
		assertEquals(0.011f, Output.limiter, 1e-6f);

		// Block mode with peak 1.5f should limit directly to 1.0f / 1.5f
		outBlock.initialize(1, SAMPLE_RATE);
		inL.voiceSilent[0] = false;
		inR.voiceSilent[0] = false;
		inL.block[0][0] = 1.5f;
		inL.block[0][1] = 0.75f;
		inL.block[0][2] = -1.5f;
		inL.block[0][3] = 0.0f;
		inR.block[0][0] = 0.0f;
		inR.block[0][1] = 0.0f;
		inR.block[0][2] = 0.0f;
		inR.block[0][3] = 0.0f;
		outBlock.doSynthesisBlock(0, 0, 4);
		assertEquals(1.0f / 1.5f, Output.limiter, 1e-6f);
		assertEquals(1.0f, outBlock.blockLeft[0], 1e-5f);
		assertEquals(0.5f, outBlock.blockLeft[1], 1e-5f);
		assertEquals(-1.0f, outBlock.blockLeft[2], 1e-5f);
		assertEquals(0.0f, outBlock.blockLeft[3], 1e-5f);
	}

	@Test
	public void testDelayPerSampleModulationAndMaxDelayClamp() {
		// 1. Per-sample mod1 modulation matches between doSynthesis and doSynthesisBlock
		//    and reflects intra-block modulation changes (not stepped at envelope rate)
		Delay dLegacy = new Delay();
		Delay dBlock = new Delay();
		Delay dUnmod = new Delay();
		for (Delay d : new Delay[] { dLegacy, dBlock, dUnmod }) {
			d.delayTime = 0.0005; // 24 samples at 48 kHz
			d.flangeAmount = 0.04; // +/- 19.2 samples
			d.delayLevel = 1.0;
			d.feedback = 0.2;
			d.initialize(1, SAMPLE_RATE);
			d.output1.initializeBuffers(1, 48);
		}

		Module.Link inLegacy = new Module.Link(dLegacy, 0);
		Module.Link inBlock = new Module.Link(dBlock, 0);
		Module.Link modLegacy = new Module.Link(dLegacy, 0);
		Module.Link modBlock = new Module.Link(dBlock, 0);
		inLegacy.initializeBuffers(1, 48);
		inBlock.initializeBuffers(1, 48);
		modLegacy.initializeBuffers(1, 48);
		modBlock.initializeBuffers(1, 48);
		dLegacy.input1 = inLegacy;
		dBlock.input1 = inBlock;
		dUnmod.input1 = inBlock;
		dLegacy.mod1 = modLegacy;
		dBlock.mod1 = modBlock;

		boolean observedModDifference = false;
		for (int b = 0; b < 4; b++) {
			inBlock.voiceSilent[0] = false;
			modBlock.voiceSilent[0] = false;
			for (int s = 0; s < 48; s++) {
				int idx = b * 48 + s;
				inBlock.block[0][s] = (float) Math.sin(idx * 0.23);
				modBlock.block[0][s] = (float) Math.sin(idx * 0.17);
			}
			float[] expected = new float[48];
			for (int s = 0; s < 48; s++) {
				inLegacy.value[0] = inBlock.block[0][s];
				modLegacy.value[0] = modBlock.block[0][s];
				dLegacy.doSynthesis(0, 0);
				expected[s] = dLegacy.output1.value[0];
			}
			dBlock.doSynthesisBlock(0, 0, 48);
			dUnmod.doSynthesisBlock(0, 0, 48);
			assertAudioMatches("Delay mod1 block " + b, expected, dBlock.output1.block[0], DELTA);
			for (int s = 0; s < 48; s++) {
				if (Math.abs(dBlock.output1.block[0][s] - dUnmod.output1.block[0][s]) > 1e-3f) {
					observedModDifference = true;
				}
			}
		}
		assertTrue("Expected intra-block mod1 to modulate Delay output", observedModDifference);

		// 2. Max delayTime = 1.0 must clamp to sr - 1 (not wrap to 0-sample dry output)
		int sr = 100;
		Delay maxDelay = new Delay();
		maxDelay.delayTime = 1.0;
		maxDelay.delayLevel = 1.0;
		maxDelay.feedback = 0.0;
		maxDelay.initialize(1, sr);
		maxDelay.doEnvelope(0);

		Module.Link impulseIn = new Module.Link(maxDelay, 0);
		impulseIn.initializeBuffers(1, 1);
		maxDelay.input1 = impulseIn;

		impulseIn.value[0] = 1.0f;
		maxDelay.doSynthesis(0, 0);
		assertEquals("Sample 0 at delayTime=1.0 must not wrap to dry impulse", 0.0f, maxDelay.output1.value[0], 0.0f);

		impulseIn.value[0] = 0.0f;
		for (int i = 1; i < sr - 1; i++) {
			maxDelay.doSynthesis(0, 0);
			assertEquals("Sample " + i + " before sr-1 should be 0", 0.0f, maxDelay.output1.value[0], 0.0f);
		}
		maxDelay.doSynthesis(0, 0);
		assertEquals("Delayed impulse should arrive at sample sr-1", 1.0f, maxDelay.output1.value[0], 1e-6f);
	}

	@Test
	public void testInstrumentPreallocatesDelayEchoBuffersForActiveVoices() throws Exception {
		java.lang.reflect.Field fEchoTable = Delay.class.getDeclaredField("echoTable");
		fEchoTable.setAccessible(true);

		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		kb.voices = 1;
		Delay delay = new Delay();
		Output out = new Output();
		delay.input1 = kb.output1;
		out.input1 = delay.output1;
		inst.modules.addAll(Arrays.asList(kb, delay, out));

		// Mono instrument allocates only voice 0
		inst.initialize(SAMPLE_RATE);
		float[][] echoTable = (float[][]) fEchoTable.get(delay);
		assertNotNull(echoTable[0]);
		for (int v = 1; v < Instrument.MAX_VOICES; v++) {
			assertTrue("Mono instrument should not allocate voice " + v, echoTable[v] == null);
		}

		// Increasing keyboard voices pre-allocates newly active voices off the audio thread
		kb.voices = 4;
		inst.updateVoiceCount();
		for (int v = 0; v < 4; v++) {
			assertNotNull("Active voice " + v + " should be pre-allocated", echoTable[v]);
		}
		for (int v = 4; v < Instrument.MAX_VOICES; v++) {
			assertTrue("Inactive voice " + v + " should remain null", echoTable[v] == null);
		}
	}

	@Test
	public void testOutputSanitizesNonFiniteInputsAndHandlesConcurrentRecovery() throws Exception {
		Output out = new Output();
		out.initialize(1, SAMPLE_RATE);

		Module.Link inL = new Module.Link(out, 0);
		Module.Link inR = new Module.Link(out, 0);
		inL.initializeBuffers(1, 4);
		inR.initializeBuffers(1, 4);
		out.input1 = inL;
		out.input2 = inR;

		// Per-sample mode: Infinity and NaN must produce 0.0f without poisoning limiter
		inL.value[0] = Float.POSITIVE_INFINITY;
		inR.value[0] = Float.NaN;
		out.fleft = 0.0f;
		out.fright = 0.0f;
		out.doSynthesis(0, 0);
		assertEquals(0.0f, out.fleft, 0.0f);
		assertEquals(0.0f, out.fright, 0.0f);
		assertEquals(1.0f, Output.limiter, 0.0f);

		// Block mode: Infinity, -Infinity, NaN alongside valid samples must stay finite
		inL.voiceSilent[0] = false;
		inR.voiceSilent[0] = false;
		inL.block[0][0] = Float.POSITIVE_INFINITY;
		inL.block[0][1] = Float.NEGATIVE_INFINITY;
		inL.block[0][2] = Float.NaN;
		inL.block[0][3] = 2.0f;
		inR.block[0][0] = 0.5f;
		inR.block[0][1] = Float.NaN;
		inR.block[0][2] = -0.25f;
		inR.block[0][3] = 0.0f;
		out.doSynthesisBlock(0, 0, 4);
		for (int s = 0; s < 4; s++) {
			assertFalse(Float.isNaN(out.blockLeft[s]));
			assertFalse(Float.isInfinite(out.blockLeft[s]));
			assertFalse(Float.isNaN(out.blockRight[s]));
			assertFalse(Float.isInfinite(out.blockRight[s]));
		}
		assertEquals(0.0f, out.blockLeft[0], 0.0f);
		assertEquals(0.5f, out.blockRight[0], 1e-6f);
		assertEquals(1.0f, out.blockLeft[3], 1e-5f);
		assertEquals(0.5f, Output.limiter, 1e-6f);

		// Concurrent doEnvelope(0) recovery and doSynthesisBlock attenuation must stay bounded and valid
		final AtomicBoolean running = new AtomicBoolean(true);
		final AtomicReference<Throwable> failure = new AtomicReference<>();
		Thread envThread = new Thread(() -> {
			try {
				while (running.get()) {
					out.doEnvelope(0);
				}
			} catch (Throwable t) {
				failure.compareAndSet(null, t);
			}
		});
		envThread.start();
		try {
			inL.block[0][0] = 4.0f;
			inL.block[0][1] = -4.0f;
			inL.block[0][2] = 0.5f;
			inL.block[0][3] = 0.0f;
			for (int i = 0; i < 200; i++) {
				out.doSynthesisBlock(0, 0, 4);
				float lim = Output.limiter;
				assertTrue("Limiter must remain in (0, 1], got " + lim, lim > 0.0f && lim <= 1.0f);
			}
		} finally {
			running.set(false);
			envThread.join(2000);
		}
		if (failure.get() != null) {
			throw new AssertionError("Concurrent Output recovery/attenuation failed", failure.get());
		}
	}

	@Test
	public void testOperatorBlockZeroMinAppliesBeforeDoEnvelope() {
		Operator opSample = new Operator();
		Operator opBlock = new Operator();
		for (Operator op : new Operator[] { opSample, opBlock }) {
			op.octave = 4;
			op.min = 0.5;
			op.max = 1.0;
			op.initialize(1, SAMPLE_RATE);
			op.output1.initializeBuffers(1, 48);
		}
		// Set non-zero phase increment without calling doEnvelope() so waveTable walks past 0
		try {
			java.lang.reflect.Field fFreq = Operator.class.getDeclaredField("fp_freq1");
			fFreq.setAccessible(true);
			((int[]) fFreq.get(opSample))[0] = 100 << 16;
			((int[]) fFreq.get(opBlock))[0] = 100 << 16;
		} catch (Exception e) {
			throw new RuntimeException(e);
		}

		float[] expected = new float[48];
		float peak = 0.0f;
		for (int s = 0; s < 48; s++) {
			opSample.doSynthesis(0, 0);
			expected[s] = opSample.output1.value[0];
			peak = Math.max(peak, Math.abs(expected[s]));
		}
		opBlock.doSynthesisBlock(0, 0, 48);
		assertTrue("Operator with min > 0 must synthesize non-zero audio on block 0 before doEnvelope", peak > 0.25f);
		assertAudioMatches("Operator block 0 before doEnvelope", expected, opBlock.output1.block[0], DELTA);
	}

	@Test
	public void testPCMDoSynthesisSingleChannelAndDegenerateLoopGuard() {
		short[] wave = new short[64];
		for (int i = 0; i < wave.length; i++) {
			wave[i] = (short) (Math.sin(2.0 * Math.PI * i / 16.0) * 16000.0);
		}

		// 1. Degenerate loop (mode == 1 with startLoopOffset == endLoopOffset) must terminate and match block
		PCM pcmDegSample = new PCM();
		PCM pcmDegBlock = new PCM();
		pcmDegSample.initialize(1, SAMPLE_RATE);
		pcmDegBlock.initialize(1, SAMPLE_RATE);
		PCM.Sample degSample = new PCM.Sample(0, wave, SAMPLE_RATE, 1, 10, 10, 0.0);
		for (int i = 0; i < 128; i++) {
			pcmDegSample.notes[i] = new PCM.Note();
			pcmDegSample.notes[i].sampleL = degSample;
			pcmDegSample.notes[i].sampleR = null;
			pcmDegBlock.notes[i] = new PCM.Note();
			pcmDegBlock.notes[i].sampleL = degSample;
			pcmDegBlock.notes[i].sampleR = null;
		}
		Module.Link pitch = new Module.Link(pcmDegSample, 1);
		pitch.initializeBuffers(1, 48);
		pitch.value[0] = 0.36f;
		pitch.syncBlockFromValue(1, 48);
		Module.Link gate = new Module.Link(pcmDegSample, 2);
		gate.initializeBuffers(1, 48);
		gate.value[0] = 1.0f;
		gate.syncBlockFromValue(1, 48);

		pcmDegSample.input1 = pitch;
		pcmDegSample.mod1 = gate;
		pcmDegBlock.input1 = pitch;
		pcmDegBlock.mod1 = gate;
		pcmDegSample.doEnvelope(0);
		pcmDegBlock.doEnvelope(0);
		pcmDegSample.doEnvelope(0);
		pcmDegBlock.doEnvelope(0);

		// Seed stale right-channel output before single-channel playback
		pcmDegSample.output2.value[0] = 0.75f;
		pcmDegBlock.output2.block[0][0] = 0.75f;
		pcmDegBlock.output2.voiceSilent[0] = false;

		float[] expectedL = new float[48];
		float[] expectedR = new float[48];
		for (int s = 0; s < 48; s++) {
			pcmDegSample.doSynthesis(0, 0);
			expectedL[s] = pcmDegSample.output1.value[0];
			expectedR[s] = pcmDegSample.output2.value[0];
		}
		pcmDegBlock.doSynthesisBlock(0, 0, 48);
		assertAudioMatches("PCM degenerate loop L", expectedL, pcmDegBlock.output1.block[0], DELTA);
		assertAudioMatches("PCM single-channel cleared R", expectedR, pcmDegBlock.output2.block[0], DELTA);
		assertEquals("Inactive right channel must be cleared to 0.0f", 0.0f, pcmDegSample.output2.value[0], 0.0f);
		assertTrue("Inactive right channel block should be marked silent", pcmDegBlock.output2.voiceSilent[0]);
	}

	@Test
	public void testPCMSamplePreExtractsShortBufferWithoutSynthesisAllocation() {
		java.nio.ByteBuffer directBytes = java.nio.ByteBuffer.allocateDirect(64 * 2);
		java.nio.ShortBuffer directShorts = directBytes.asShortBuffer();
		assertFalse("Direct ShortBuffer should not have backing array", directShorts.hasArray());
		for (int i = 0; i < 64; i++) {
			directShorts.put((short) (i * 256));
		}

		PCM.Sample sample = new PCM.Sample(0, directShorts, null, SAMPLE_RATE, 0, 0, 63, 0.0, 0.0f, 0.0f, 1.0f, 1.0f);
		short[] first = sample.getData();
		short[] second = sample.getData();
		assertNotNull(first);
		assertEquals(64, first.length);
		assertTrue("getData() should return pre-extracted array without reallocating", first == second);
		for (int i = 0; i < 64; i++) {
			assertEquals((short) (i * 256), first[i]);
		}

		// Shared pre-extracted array across multiple keys returns the exact same array instance
		PCM.Sample keyA = new PCM.Sample(0, first, SAMPLE_RATE, 0, 0, 63, 0.0, 0.0f, 0.0f, 1.0f, 1.0f);
		PCM.Sample keyB = new PCM.Sample(2, first, SAMPLE_RATE, 0, 0, 63, 0.0, 0.0f, 0.0f, 1.0f, 1.0f);
		assertTrue("Multiple keys in a region should share one short[]", keyA.getData() == keyB.getData());
	}

	@Test
	public void testDoEnvelopeMathCachingAndPitchParity() throws Exception {
		// 1. Oscillator: pitch/octave/weight parity below Nyquist, above Nyquist, and below C0
		Oscillator osc = new Oscillator();
		osc.initialize(1, SAMPLE_RATE);
		Module.Link pitchIn = new Module.Link(osc, 0);
		pitchIn.initializeBuffers(1, 1);
		osc.input1 = pitchIn;

		java.lang.reflect.Field fOscFreq = Oscillator.class.getDeclaredField("fp_freq1");
		java.lang.reflect.Field fOscOct = Oscillator.class.getDeclaredField("waveOctave");
		java.lang.reflect.Field fOscWt = Oscillator.class.getDeclaredField("waveOctaveWeight");
		java.lang.reflect.Field fWaveSize = Oscillator.class.getDeclaredField("WAVE_SIZE");
		java.lang.reflect.Field fMaxOctave = Oscillator.class.getDeclaredField("MAX_OCTAVE");
		fOscFreq.setAccessible(true);
		fOscOct.setAccessible(true);
		fOscWt.setAccessible(true);
		fWaveSize.setAccessible(true);
		fMaxOctave.setAccessible(true);
		int[] oscFreq = (int[]) fOscFreq.get(osc);
		int[] oscOct = (int[]) fOscOct.get(osc);
		float[] oscWt = (float[]) fOscWt.get(osc);
		int waveSize = fWaveSize.getInt(null);
		int maxOctave = fMaxOctave.getInt(null);

		float[] testPitches = { -0.2f, 0.0f, 0.12f, 0.24f, 0.36f, 0.48f, 0.555f, 0.96f, 1.5f };
		double wsDivSr = (double) waveSize / (double) SAMPLE_RATE;
		for (float p : testPitches) {
			pitchIn.value[0] = p;
			osc.doEnvelope(0);
			float expectedFreq = Math.max(0.0f, Math.min(osc.pitchToFrequency(p), SAMPLE_RATE / 2.0f));
			int expectedFpFreq = (int) (wsDivSr * expectedFreq * 65536.0);
			float expectedOctPos = osc.frequencyToPitch(expectedFreq) * Module.NOTES_PER_VOLT / 12.0f;
			int expectedOct = (int) Math.max(0.0f, Math.min(maxOctave - 1, expectedOctPos));
			float expectedWt = (expectedOct >= maxOctave - 1) ? 0.0f : (Math.max(0.0f, expectedOctPos) - expectedOct);
			assertEquals("Osc freq mismatch for p=" + p, expectedFpFreq, oscFreq[0]);
			assertEquals("Osc octave mismatch for p=" + p, expectedOct, oscOct[0]);
			assertEquals("Osc weight mismatch for p=" + p, expectedWt, oscWt[0], 1e-4f);
		}

		// Low sample rate Nyquist clamping exercises nyquistOctavePos < MAX_OCTAVE - 1 with fractional weight
		int lowSr = 8000;
		Oscillator oscLow = new Oscillator();
		oscLow.initialize(1, lowSr);
		Module.Link lowPitchIn = new Module.Link(oscLow, 0);
		lowPitchIn.initializeBuffers(1, 1);
		lowPitchIn.value[0] = 1.2f; // well above 4000 Hz Nyquist
		oscLow.input1 = lowPitchIn;
		oscLow.doEnvelope(0);
		float lowNyquistOctPos = oscLow.frequencyToPitch(lowSr * 0.5f) * Module.NOTES_PER_VOLT / 12.0f;
		int expectedLowOct = (int) lowNyquistOctPos;
		float expectedLowWt = lowNyquistOctPos - expectedLowOct;
		assertTrue("Low-rate Nyquist octave should be below MAX_OCTAVE - 1", expectedLowOct < maxOctave - 1);
		assertEquals("Low-rate Nyquist octave mismatch", expectedLowOct, ((int[]) fOscOct.get(oscLow))[0]);
		assertEquals("Low-rate Nyquist weight mismatch", expectedLowWt, ((float[]) fOscWt.get(oscLow))[0], 1e-4f);

		// 2. MultiOsc: cached chorus ratios and waveOctave match direct formulas across voices and chorusWidth changes
		MultiOsc mo = new MultiOsc();
		mo.octave = 4;
		mo.pitch = 3;
		mo.detune = 7;
		mo.chorusWidth = 2.0;
		mo.initialize(2, SAMPLE_RATE);
		Module.Link moIn = new Module.Link(mo, 0);
		moIn.initializeBuffers(2, 1);
		moIn.value[0] = 0.12f;
		moIn.value[1] = 0.36f;
		mo.input1 = moIn;
		mo.doEnvelope(0);
		mo.doEnvelope(1);

		java.lang.reflect.Field fM1 = Oscillator.class.getDeclaredField("fp_freq1");
		java.lang.reflect.Field fM2 = MultiOsc.class.getDeclaredField("fp_freq2");
		java.lang.reflect.Field fM3 = MultiOsc.class.getDeclaredField("fp_freq3");
		java.lang.reflect.Field fM4 = MultiOsc.class.getDeclaredField("fp_freq4");
		java.lang.reflect.Field fM5 = MultiOsc.class.getDeclaredField("fp_freq5");
		fM1.setAccessible(true);
		fM2.setAccessible(true);
		fM3.setAccessible(true);
		fM4.setAccessible(true);
		fM5.setAccessible(true);

		for (int v = 0; v < 2; v++) {
			float fBase = mo.pitchToFrequency(moIn.value[v]);
			double baseExp = mo.octave + mo.pitch / 12.0;
			int e1 = (int) (wsDivSr * (float) (Math.pow(2, baseExp + mo.detune / 1200.0) * fBase) * 65536.0);
			int e2 = (int) (wsDivSr * (float) (Math.pow(2, baseExp + (mo.detune - 5.0 * mo.chorusWidth) / 1200.0) * fBase) * 65536.0);
			int e3 = (int) (wsDivSr * (float) (Math.pow(2, baseExp + (mo.detune + 7.0 * mo.chorusWidth) / 1200.0) * fBase) * 65536.0);
			int e4 = (int) (wsDivSr * (float) (Math.pow(2, baseExp + (mo.detune - 11.0 * mo.chorusWidth) / 1200.0) * fBase) * 65536.0);
			int e5 = (int) (wsDivSr * (float) (Math.pow(2, baseExp + (mo.detune + 13.0 * mo.chorusWidth) / 1200.0) * fBase) * 65536.0);
			int a1 = ((int[]) fM1.get(mo))[v];
			int a2 = ((int[]) fM2.get(mo))[v];
			int a3 = ((int[]) fM3.get(mo))[v];
			int a4 = ((int[]) fM4.get(mo))[v];
			int a5 = ((int[]) fM5.get(mo))[v];
			assertEquals("MultiOsc fp_freq1 v=" + v, e1, a1, Math.max(2, e1 * 1e-5));
			assertEquals("MultiOsc fp_freq2 v=" + v, e2, a2, Math.max(2, e2 * 1e-5));
			assertEquals("MultiOsc fp_freq3 v=" + v, e3, a3, Math.max(2, e3 * 1e-5));
			assertEquals("MultiOsc fp_freq4 v=" + v, e4, a4, Math.max(2, e4 * 1e-5));
			assertEquals("MultiOsc fp_freq5 v=" + v, e5, a5, Math.max(2, e5 * 1e-5));
		}
		mo.chorusWidth = 5.0;
		mo.doEnvelope(0);
		mo.doEnvelope(1);
		for (int v = 0; v < 2; v++) {
			float fBase = mo.pitchToFrequency(moIn.value[v]);
			double baseExp = mo.octave + mo.pitch / 12.0;
			int e2 = (int) (wsDivSr * (float) (Math.pow(2, baseExp + (mo.detune - 5.0 * mo.chorusWidth) / 1200.0) * fBase) * 65536.0);
			int e3 = (int) (wsDivSr * (float) (Math.pow(2, baseExp + (mo.detune + 7.0 * mo.chorusWidth) / 1200.0) * fBase) * 65536.0);
			int e4 = (int) (wsDivSr * (float) (Math.pow(2, baseExp + (mo.detune - 11.0 * mo.chorusWidth) / 1200.0) * fBase) * 65536.0);
			int e5 = (int) (wsDivSr * (float) (Math.pow(2, baseExp + (mo.detune + 13.0 * mo.chorusWidth) / 1200.0) * fBase) * 65536.0);
			assertEquals("MultiOsc updated fp_freq2 v=" + v, e2, ((int[]) fM2.get(mo))[v], Math.max(2, e2 * 1e-5));
			assertEquals("MultiOsc updated fp_freq3 v=" + v, e3, ((int[]) fM3.get(mo))[v], Math.max(2, e3 * 1e-5));
			assertEquals("MultiOsc updated fp_freq4 v=" + v, e4, ((int[]) fM4.get(mo))[v], Math.max(2, e4 * 1e-5));
			assertEquals("MultiOsc updated fp_freq5 v=" + v, e5, ((int[]) fM5.get(mo))[v], Math.max(2, e5 * 1e-5));
		}

		// Exact C-note octaves in MultiOsc must not drop by an octave due to float round-down
		MultiOsc moOct = new MultiOsc();
		moOct.initialize(1, SAMPLE_RATE);
		Module.Link moOctIn = new Module.Link(moOct, 0);
		moOctIn.initializeBuffers(1, 1);
		moOct.input1 = moOctIn;
		int[] expectedOcts = { 1, 2, 4, 8 };
		float[] cOctPitches = { 0.12f, 0.24f, 0.48f, 0.96f };
		for (int i = 0; i < cOctPitches.length; i++) {
			moOctIn.value[0] = cOctPitches[i];
			moOct.doEnvelope(0);
			assertEquals("MultiOsc octave mismatch for p=" + cOctPitches[i],
					expectedOcts[i], ((int[]) fOscOct.get(moOct))[0]);
		}

		// 3. Operator: cached frequency updates on octave/pitch/detune/mod2 changes and keyScale updates
		Operator op = new Operator();
		op.octave = 4;
		op.pitch = 0;
		op.detune = 0;
		op.keyScale = true;
		op.initialize(1, SAMPLE_RATE);
		Module.Link opPitch = new Module.Link(op, 0);
		opPitch.initializeBuffers(1, 1);
		opPitch.value[0] = 0.25f;
		op.mod2 = opPitch;
		java.lang.reflect.Field fOpFreq = Operator.class.getDeclaredField("fp_freq1");
		java.lang.reflect.Field fOpKf = Operator.class.getDeclaredField("cachedKeyfactor");
		fOpFreq.setAccessible(true);
		fOpKf.setAccessible(true);

		op.doEnvelope(0);
		int freqA = ((int[]) fOpFreq.get(op))[0];
		float kfA = ((float[]) fOpKf.get(op))[0];
		assertEquals(1.0f - (float) Math.sqrt(0.25f * 0.9f), kfA, 1e-6f);

		op.pitch = 12;
		op.doEnvelope(0);
		int freqB = ((int[]) fOpFreq.get(op))[0];
		assertTrue("Operator fp_freq1 should double for +12 semitones", Math.abs(freqB - freqA * 2) <= 2);

		opPitch.value[0] = 0.64f;
		op.doEnvelope(0);
		float kfB = ((float[]) fOpKf.get(op))[0];
		assertEquals(1.0f - (float) Math.sqrt(0.64f * 0.9f), kfB, 1e-6f);

		// 4. Compressor, Keyboard, and Amp cache updates when parameters change
		Compressor comp = new Compressor();
		comp.delay = 0.2;
		comp.initialize(2, SAMPLE_RATE);
		java.lang.reflect.Field fDelay = Compressor.class.getDeclaredField("fdelay");
		fDelay.setAccessible(true);
		comp.doEnvelope(0);
		assertEquals((float) Math.pow(0.2, 0.001), fDelay.getFloat(comp), 1e-6f);
		comp.delay = 0.8;
		comp.doEnvelope(0);
		assertEquals((float) Math.pow(0.8, 0.001), fDelay.getFloat(comp), 1e-6f);

		Amp amp = new Amp();
		amp.tone = 0.25;
		amp.initialize(2, SAMPLE_RATE);
		java.lang.reflect.Field fTone2 = Amp.class.getDeclaredField("tone2");
		fTone2.setAccessible(true);
		amp.doEnvelope(0);
		assertEquals(0.5f, fTone2.getFloat(amp), 1e-6f);
		amp.tone = 0.64;
		amp.doEnvelope(0);
		assertEquals(0.8f, fTone2.getFloat(amp), 1e-6f);

		Keyboard kb = new Keyboard();
		kb.voices = 2;
		kb.portamento = 0.7;
		kb.initialize(2, SAMPLE_RATE);
		java.lang.reflect.Field fPort = Keyboard.class.getDeclaredField("fPortamento");
		fPort.setAccessible(true);
		kb.doEnvelope(0);
		assertEquals((float) Math.pow(0.7, 250.0 / Instrument.ENVELOPE_RATE), fPort.getFloat(kb), 1e-6f);
		kb.portamento = 0.8;
		kb.doEnvelope(0);
		assertEquals((float) Math.pow(0.8, 250.0 / Instrument.ENVELOPE_RATE), fPort.getFloat(kb), 1e-6f);
	}

	@Test
	public void testNotePressReleaseDeferEnvelopesToAudioThread() {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		kb.voices = 2;
		EnvelopeSpyModule spy = new EnvelopeSpyModule(true);
		Output out = new Output();
		inst.modules.add(kb);
		inst.modules.add(spy);
		inst.modules.add(out);
		inst.initialize(SAMPLE_RATE);

		// notePress must not invoke doEnvelope() synchronously on the caller thread
		inst.notePress(36, 0.9f);
		assertEquals("notePress should not call doEnvelope synchronously", 0, spy.envelopeCalls);
		assertEquals(2, inst.pendingEnvelopeTicks);

		// First generate() flushes the 2 pending envelope ticks on the audio thread
		float[] sample = new float[2];
		inst.generate(sample);
		assertEquals(0, inst.pendingEnvelopeTicks);
		assertEquals("Audio thread should run 2 immediate ticks + 1 block-end tick (x2 voices)", 6, spy.envelopeCalls);
		assertTrue("Keyboard gate output should be active immediately on block 0", kb.output2.value[0] > 0.0f);

		// noteRelease must also defer to the audio thread
		spy.envelopeCalls = 0;
		inst.noteRelease(36);
		assertEquals("noteRelease should not call doEnvelope synchronously", 0, spy.envelopeCalls);
		assertEquals(2, inst.pendingEnvelopeTicks);

		// Advance to next block boundary so generateBlock() runs
		for (int i = 1; i < inst.getBlockSize(); i++) {
			inst.generate(sample);
		}
		inst.generate(sample);
		assertEquals(0, inst.pendingEnvelopeTicks);
		assertEquals("Keyboard gate output should drop to 0 on release block", 0.0f, kb.output2.value[0], 0.0f);
		assertTrue("Audio thread should have run pending release ticks", spy.envelopeCalls >= 4);
	}

	@Test
	public void testIsSoundingStaysTrueUntilDeferredReleaseFlushesOnSilentSustain() {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		Envelope env = new Envelope();
		env.attack = 0.0;
		env.decay = 0.01;
		env.sustain = 0.0;
		env.release = 0.05;
		Oscillator osc = new Oscillator();
		Amp amp = new Amp();
		Output out = new Output();

		env.input1 = kb.output2;
		osc.input1 = kb.output1;
		amp.input1 = osc.output1;
		amp.mod1 = env.output1;
		out.input1 = amp.output1;
		out.input2 = amp.output1;
		inst.modules.addAll(Arrays.asList(kb, env, osc, amp, out));
		inst.initialize(SAMPLE_RATE);

		float[] sample = new float[2];
		// Simulate MySynth idle callbacks (>100 isSounding() checks while silent) before playing
		for (int c = 0; c < 105; c++) {
			if (inst.isSounding()) {
				inst.generate(sample);
			}
		}
		assertFalse("Idle instrument should not be sounding", inst.isSounding());

		inst.notePress(36, 0.9f);
		// Run long enough for decay to reach sustain=0 while MySynth checks isSounding() each block
		for (int b = 0; b < 1000; b++) {
			assertTrue(inst.isSounding());
			for (int s = 0; s < inst.getBlockSize(); s++) {
				inst.generate(sample);
			}
		}
		// Advance mid-block so flush requires multiple generate() calls across block boundary
		inst.generate(sample);
		assertFalse("Output should be quiet after decaying to zero sustain", out.isSounding());
		assertFalse("Envelope should not be releasing while key is still held", env.isSounding());
		assertTrue("Keyboard gate must still be high before release", kb.output2.value[0] > 0.0f);

		// Releasing the decayed note must keep inst.isSounding() true until generateBlock() flushes gate to 0
		inst.noteRelease(36);
		assertTrue("Instrument must report isSounding() while release ticks are pending", inst.isSounding());

		int safetyLimit = inst.getBlockSize() * 4;
		int generated = 0;
		while (inst.isSounding() && generated < safetyLimit) {
			inst.generate(sample);
			generated++;
		}
		assertEquals("Pending ticks must be flushed via isSounding()-gated generate()", 0, inst.pendingEnvelopeTicks);
		assertEquals("Keyboard gate must drop to 0 after deferred release flushes", 0.0f, kb.output2.value[0], 0.0f);
		assertFalse("Instrument should stop sounding once silent release is flushed", inst.isSounding());
	}

	@Test
	public void testStaccatoPressAndReleaseBeforeGeneratePreservesNoteTrigger() {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		Envelope env = new Envelope();
		env.attack = 0.0;
		env.decay = 0.2;
		env.sustain = 0.0;
		env.release = 0.2;
		Oscillator osc = new Oscillator();
		osc.waveForm = Oscillator.WaveForm.SAWTOOTH_WAVE;
		Amp amp = new Amp();
		Output out = new Output();
		EnvelopeSpyModule spy = new EnvelopeSpyModule(true);

		env.input1 = kb.output2;
		osc.input1 = kb.output1;
		amp.input1 = osc.output1;
		amp.mod1 = env.output1;
		out.input1 = amp.output1;
		out.input2 = amp.output1;
		inst.modules.addAll(Arrays.asList(kb, env, osc, amp, spy, out));
		inst.initialize(SAMPLE_RATE);

		// Drain initial quiet cycles via isSounding() checks (matching MySynth audio loop) until idle
		float[] sample = new float[2];
		for (int c = 0; c < 105; c++) {
			if (inst.isSounding()) {
				inst.generate(sample);
			}
		}
		assertFalse("Idle instrument should not be sounding", inst.isSounding());
		spy.envelopeCalls = 0;

		// Back-to-back press and release arriving in the same MIDI packet / between audio blocks
		inst.notePress(48, 0.9f);
		inst.noteRelease(48);
		assertEquals("Caller thread must not invoke doEnvelope()", 0, spy.envelopeCalls);
		assertEquals(4, inst.pendingEnvelopeTicks);
		assertTrue("Instrument must report isSounding() so audio thread wakes up for staccato event", inst.isSounding());

		float peak = 0.0f;
		for (int i = 0; i < inst.getBlockSize() * 10; i++) {
			assertTrue("Instrument should remain sounding during release tail", inst.isSounding());
			inst.generate(sample);
			peak = Math.max(peak, Math.max(Math.abs(sample[0]), Math.abs(sample[1])));
		}
		assertEquals(0, inst.pendingEnvelopeTicks);
		assertEquals("Gate must finish at 0 after staccato press+release", 0.0f, kb.output2.value[0], 0.0f);
		assertTrue("Staccato press+release before generate() must produce audible release tail, peak=" + peak, peak > 0.05f);
	}

	@Test
	public void testNoteEventsGuardedByLifecycleAndConcurrentWithAudioThread() throws Exception {
		Instrument inst = new Instrument();
		Keyboard kb = new Keyboard();
		kb.voices = 4;
		Envelope env = new Envelope();
		env.attack = 0.0;
		env.sustain = 0.5;
		env.release = 0.02;
		Oscillator osc = new Oscillator();
		Amp amp = new Amp();
		Output out = new Output();

		env.input1 = kb.output2;
		osc.input1 = kb.output1;
		amp.input1 = osc.output1;
		amp.mod1 = env.output1;
		out.input1 = amp.output1;
		out.input2 = amp.output1;
		inst.modules.addAll(Arrays.asList(kb, env, osc, amp, out));

		// Before initialize(), note events must be ignored
		inst.notePress(36, 0.9f);
		inst.noteRelease(36);
		assertEquals(0, inst.pendingEnvelopeTicks);

		inst.initialize(SAMPLE_RATE);

		// Entering edit mode must clear pending events and reject incoming MIDI/UI note events
		inst.notePress(36, 0.9f);
		assertEquals(2, inst.pendingEnvelopeTicks);
		inst.setEditing(true);
		assertEquals(0, inst.pendingEnvelopeTicks);
		inst.notePress(40, 0.8f);
		inst.noteRelease(40);
		assertEquals(0, inst.pendingEnvelopeTicks);
		inst.setEditing(false);

		// Concurrent UI + MIDI note events against continuous audio-thread synthesis
		final AtomicBoolean running = new AtomicBoolean(true);
		final AtomicReference<Throwable> error = new AtomicReference<>();

		Thread producerA = new Thread(() -> {
			try {
				for (int i = 0; i < 500; i++) {
					int note = 36 + (i % 12);
					inst.notePress(note, 0.8f);
					inst.noteRelease(note);
				}
			} catch (Throwable t) {
				error.compareAndSet(null, t);
			}
		});
		Thread producerB = new Thread(() -> {
			try {
				for (int i = 0; i < 500; i++) {
					int note = 48 + (i % 12);
					inst.notePress(note, 0.7f);
					inst.noteRelease(note);
				}
			} catch (Throwable t) {
				error.compareAndSet(null, t);
			}
		});
		Thread audioThread = new Thread(() -> {
			try {
				float[] sample = new float[2];
				while (running.get() || inst.pendingEnvelopeTicks > 0) {
					inst.generate(sample);
					if (Float.isNaN(sample[0]) || Float.isNaN(sample[1])
							|| Float.isInfinite(sample[0]) || Float.isInfinite(sample[1])) {
						throw new AssertionError("Invalid audio sample: " + sample[0] + ", " + sample[1]);
					}
				}
			} catch (Throwable t) {
				error.compareAndSet(null, t);
			}
		});

		audioThread.start();
		producerA.start();
		producerB.start();
		producerA.join(5000);
		producerB.join(5000);
		running.set(false);
		audioThread.join(5000);

		if (error.get() != null) {
			throw new AssertionError("Concurrent note/audio failure", error.get());
		}
		// Flush one more block in case the last event arrived after audioThread's loop check
		float[] sample = new float[2];
		for (int i = 0; i <= inst.getBlockSize(); i++) {
			inst.generate(sample);
		}
		assertEquals(0, inst.pendingEnvelopeTicks);
		for (int v = 0; v < 4; v++) {
			assertEquals("All voices should be released after paired press/release stress test",
					0.0f, kb.output2.value[v], 0.0f);
		}

		// terminate() must clear pending events and reject subsequent note events
		inst.notePress(60, 1.0f);
		assertEquals(2, inst.pendingEnvelopeTicks);
		inst.terminate();
		assertEquals(0, inst.pendingEnvelopeTicks);
		inst.notePress(60, 1.0f);
		assertEquals(0, inst.pendingEnvelopeTicks);
	}

	@Test
	public void testCrusherDoSynthesisDoesNotSkipHigherVoices() throws Exception {
		Crusher crusher = new Crusher();
		crusher.level = 0.0;
		crusher.rate = 0.5;
		crusher.modulation = 0.0;
		crusher.initialize(2, SAMPLE_RATE);
		crusher.doEnvelope(0);

		Module.Link in = new Module.Link(crusher, 0);
		in.initializeBuffers(2, 1);
		in.value[0] = 0.5f;
		in.value[1] = 0.7f;
		crusher.input1 = in;
		crusher.output1.initializeBuffers(2, 1);

		java.lang.reflect.Field fRateCount = Crusher.class.getDeclaredField("rateCount");
		fRateCount.setAccessible(true);
		float[] rc = (float[]) fRateCount.get(crusher);
		// Voice 0 stays below 1.0 (0.0 + 0.5 < 1.0), voice 1 crosses 1.0 (0.6 + 0.5 >= 1.0)
		rc[0] = 0.0f;
		rc[1] = 0.6f;

		crusher.doSynthesis(0, 1);
		assertEquals("Voice 0 should hold its previous output", 0.0f, crusher.output1.value[0], 0.0f);
		assertTrue("Voice 1 must still be processed even when voice 0 skips", crusher.output1.value[1] > 0.5f);
	}
}
