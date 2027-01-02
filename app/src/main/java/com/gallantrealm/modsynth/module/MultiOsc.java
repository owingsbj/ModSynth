package com.gallantrealm.modsynth.module;

public class MultiOsc extends Oscillator {
	private static final long serialVersionUID = 1L;

	public double chorusWidth = 1.0;
	public CC chorusWidthCC;

	private transient int[] fp_freq2;
	private transient int[] fp_phase2;
	private transient int[] fp_freq3;
	private transient int[] fp_phase3;
	private transient int[] fp_freq4;
	private transient int[] fp_phase4;
	private transient int[] fp_freq5;
	private transient int[] fp_phase5;
	private transient double[] lastChorusWidth;

	public MultiOsc() {
	}

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		fp_freq2 = new int[voices];
		fp_phase2 = new int[voices];
		fp_freq3 = new int[voices];
		fp_phase3 = new int[voices];
		fp_freq4 = new int[voices];
		fp_phase4 = new int[voices];
		fp_freq5 = new int[voices];
		fp_phase5 = new int[voices];
		for (int i = 0; i < voices; i++) {
			fp_phase1[i] = (int) (10000000000.0 * Math.random());
			fp_phase2[i] = (int) (-10000000000.0 * Math.random());
			fp_phase3[i] = (int) (20000000000.0 * Math.random());
			fp_phase4[i] = (int) (-20000000000.0 * Math.random());
			fp_phase5[i] = (int) (30000000000.0 * Math.random());
		}
		lastChorusWidth = new double[voices];
		for (int v = 0; v < voices; v++) {
			lastChorusWidth[v] = Double.NaN;
		}
		updateChorusRatios(chorusWidth);
		if (chorusWidthCC == null) {
			chorusWidthCC = new CC();
		}
	}

	private transient double cachedChorusWidth = Double.NaN;
	private transient double ratio2, ratio3, ratio4, ratio5;

	private void updateChorusRatios(double width) {
		double cw = width / 1200.0;
		ratio2 = Math.pow(2.0, -5.0 * cw);
		ratio3 = Math.pow(2.0, 7.0 * cw);
		ratio4 = Math.pow(2.0, -11.0 * cw);
		ratio5 = Math.pow(2.0, 13.0 * cw);
		cachedChorusWidth = width;
	}

	@Override
	public void doEnvelope(int voice) {
		float newPitch = (float) ((octave * 12 + pitch + detune / 100.0) / NOTES_PER_VOLT + (input1 != null ? input1.value[voice] : 0));
		double currentChorusWidth = chorusWidth;
		if (newPitch != lastPitch[voice] || lastChorusWidth[voice] != currentChorusWidth) {
			lastPitch[voice] = newPitch;
			lastChorusWidth[voice] = currentChorusWidth;
			if (currentChorusWidth != cachedChorusWidth) {
				updateChorusRatios(currentChorusWidth);
			}
			float frequency = pitchToFrequency(newPitch);
			double baseFreq = wavesizeDivSamplerate * frequency * K64;
			fp_freq1[voice] = (int) baseFreq;
			fp_freq2[voice] = (int) (baseFreq * ratio2);
			fp_freq3[voice] = (int) (baseFreq * ratio3);
			fp_freq4[voice] = (int) (baseFreq * ratio4);
			fp_freq5[voice] = (int) (baseFreq * ratio5);
			int oct = (int) (newPitch * NOTES_PER_VOLT / 12.0f);
			waveOctave[voice] = (oct < 0) ? 0 : ((oct >= MAX_OCTAVE) ? (MAX_OCTAVE - 1) : oct);
		}
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		Link m1 = mod1;
		Link out1 = output1;
		boolean isPulse = (waveForm == WaveForm.PULSE_WAVE);
		float fMod = (float) modulation;
		float modScale = fMod * 32767.0f;
		float dutyModScale = fMod * (WAVE_SIZE * 0.25f);
		int baseDuty = (int) (duty * (WAVE_SIZE * 0.5));
		float[][] waveTables = newWaveTable;

		if (isPulse) {
			if (m1 != null) {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					int p1 = fp_phase1[voice] + fp_freq1[voice];
					int p2 = fp_phase2[voice] + fp_freq2[voice];
					int p3 = fp_phase3[voice] + fp_freq3[voice];
					int p4 = fp_phase4[voice] + fp_freq4[voice];
					int p5 = fp_phase5[voice] + fp_freq5[voice];
					fp_phase1[voice] = p1;
					fp_phase2[voice] = p2;
					fp_phase3[voice] = p3;
					fp_phase4[voice] = p4;
					fp_phase5[voice] = p5;
					float[] table = waveTables[waveOctave[voice]];
					int i1 = p1 >> 16;
					int i2 = p2 >> 16;
					int i3 = p3 >> 16;
					int i4 = p4 >> 16;
					int i5 = p5 >> 16;
					int dduty = baseDuty + (int) (dutyModScale * m1.value[voice]);
					float val = table[i1 & WAVE_MASK]
							+ table[i2 & WAVE_MASK]
							+ table[i3 & WAVE_MASK]
							+ table[i4 & WAVE_MASK]
							+ table[i5 & WAVE_MASK]
							- (table[(i1 + dduty) & WAVE_MASK]
							+ table[(i2 + dduty) & WAVE_MASK]
							+ table[(i3 + dduty) & WAVE_MASK]
							+ table[(i4 + dduty) & WAVE_MASK]
							+ table[(i5 + dduty) & WAVE_MASK]);
					out1.value[voice] = val * 0.2f;
				}
			} else {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					int p1 = fp_phase1[voice] + fp_freq1[voice];
					int p2 = fp_phase2[voice] + fp_freq2[voice];
					int p3 = fp_phase3[voice] + fp_freq3[voice];
					int p4 = fp_phase4[voice] + fp_freq4[voice];
					int p5 = fp_phase5[voice] + fp_freq5[voice];
					fp_phase1[voice] = p1;
					fp_phase2[voice] = p2;
					fp_phase3[voice] = p3;
					fp_phase4[voice] = p4;
					fp_phase5[voice] = p5;
					float[] table = waveTables[waveOctave[voice]];
					int i1 = p1 >> 16;
					int i2 = p2 >> 16;
					int i3 = p3 >> 16;
					int i4 = p4 >> 16;
					int i5 = p5 >> 16;
					float val = table[i1 & WAVE_MASK]
							+ table[i2 & WAVE_MASK]
							+ table[i3 & WAVE_MASK]
							+ table[i4 & WAVE_MASK]
							+ table[i5 & WAVE_MASK]
							- (table[(i1 + baseDuty) & WAVE_MASK]
							+ table[(i2 + baseDuty) & WAVE_MASK]
							+ table[(i3 + baseDuty) & WAVE_MASK]
							+ table[(i4 + baseDuty) & WAVE_MASK]
							+ table[(i5 + baseDuty) & WAVE_MASK]);
					out1.value[voice] = val * 0.2f;
				}
			}
		} else if (m1 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				int p1 = fp_phase1[voice] + fp_freq1[voice];
				int p2 = fp_phase2[voice] + fp_freq2[voice];
				int p3 = fp_phase3[voice] + fp_freq3[voice];
				int p4 = fp_phase4[voice] + fp_freq4[voice];
				int p5 = fp_phase5[voice] + fp_freq5[voice];
				fp_phase1[voice] = p1;
				fp_phase2[voice] = p2;
				fp_phase3[voice] = p3;
				fp_phase4[voice] = p4;
				fp_phase5[voice] = p5;
				float[] table = waveTables[waveOctave[voice]];
				int offset = (int) (modScale * m1.value[voice]);
				float val = table[((p1 >> 16) + offset) & WAVE_MASK]
						+ table[((p2 >> 16) + offset) & WAVE_MASK]
						+ table[((p3 >> 16) + offset) & WAVE_MASK]
						+ table[((p4 >> 16) + offset) & WAVE_MASK]
						+ table[((p5 >> 16) + offset) & WAVE_MASK];
				out1.value[voice] = val * 0.2f;
			}
		} else {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				int p1 = fp_phase1[voice] + fp_freq1[voice];
				int p2 = fp_phase2[voice] + fp_freq2[voice];
				int p3 = fp_phase3[voice] + fp_freq3[voice];
				int p4 = fp_phase4[voice] + fp_freq4[voice];
				int p5 = fp_phase5[voice] + fp_freq5[voice];
				fp_phase1[voice] = p1;
				fp_phase2[voice] = p2;
				fp_phase3[voice] = p3;
				fp_phase4[voice] = p4;
				fp_phase5[voice] = p5;
				float[] table = waveTables[waveOctave[voice]];
				float val = table[(p1 >> 16) & WAVE_MASK]
						+ table[(p2 >> 16) & WAVE_MASK]
						+ table[(p3 >> 16) & WAVE_MASK]
						+ table[(p4 >> 16) & WAVE_MASK]
						+ table[(p5 >> 16) & WAVE_MASK];
				out1.value[voice] = val * 0.2f;
			}
		}
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		Link m1 = mod1;
		Link out1 = output1;
		boolean isPulse = (waveForm == WaveForm.PULSE_WAVE);
		float fMod = (float) modulation;
		float modScale = fMod * 32767.0f;
		float dutyModScale = fMod * (WAVE_SIZE * 0.25f);
		int baseDuty = (int) (duty * (WAVE_SIZE * 0.5));
		float[][] waveTables = newWaveTable;

		for (int voice = startVoice; voice <= endVoice; voice++) {
			int p1 = fp_phase1[voice];
			int p2 = fp_phase2[voice];
			int p3 = fp_phase3[voice];
			int p4 = fp_phase4[voice];
			int p5 = fp_phase5[voice];
			int f1 = fp_freq1[voice];
			int f2 = fp_freq2[voice];
			int f3 = fp_freq3[voice];
			int f4 = fp_freq4[voice];
			int f5 = fp_freq5[voice];
			float[] table = waveTables[waveOctave[voice]];
			float[] out = out1.block[voice];

			if (isPulse) {
				if (m1 != null) {
					float[] mod = m1.block[voice];
					for (int s = 0; s < blockSize; s++) {
						p1 += f1;
						p2 += f2;
						p3 += f3;
						p4 += f4;
						p5 += f5;
						int i1 = p1 >> 16;
						int i2 = p2 >> 16;
						int i3 = p3 >> 16;
						int i4 = p4 >> 16;
						int i5 = p5 >> 16;
						int dduty = baseDuty + (int) (dutyModScale * mod[s]);
						float val = table[i1 & WAVE_MASK]
								+ table[i2 & WAVE_MASK]
								+ table[i3 & WAVE_MASK]
								+ table[i4 & WAVE_MASK]
								+ table[i5 & WAVE_MASK]
								- (table[(i1 + dduty) & WAVE_MASK]
								+ table[(i2 + dduty) & WAVE_MASK]
								+ table[(i3 + dduty) & WAVE_MASK]
								+ table[(i4 + dduty) & WAVE_MASK]
								+ table[(i5 + dduty) & WAVE_MASK]);
						out[s] = val * 0.2f;
					}
				} else {
					for (int s = 0; s < blockSize; s++) {
						p1 += f1;
						p2 += f2;
						p3 += f3;
						p4 += f4;
						p5 += f5;
						int i1 = p1 >> 16;
						int i2 = p2 >> 16;
						int i3 = p3 >> 16;
						int i4 = p4 >> 16;
						int i5 = p5 >> 16;
						float val = table[i1 & WAVE_MASK]
								+ table[i2 & WAVE_MASK]
								+ table[i3 & WAVE_MASK]
								+ table[i4 & WAVE_MASK]
								+ table[i5 & WAVE_MASK]
								- (table[(i1 + baseDuty) & WAVE_MASK]
								+ table[(i2 + baseDuty) & WAVE_MASK]
								+ table[(i3 + baseDuty) & WAVE_MASK]
								+ table[(i4 + baseDuty) & WAVE_MASK]
								+ table[(i5 + baseDuty) & WAVE_MASK]);
						out[s] = val * 0.2f;
					}
				}
			} else if (m1 != null) {
				float[] mod = m1.block[voice];
				for (int s = 0; s < blockSize; s++) {
					p1 += f1;
					p2 += f2;
					p3 += f3;
					p4 += f4;
					p5 += f5;
					int offset = (int) (modScale * mod[s]);
					float val = table[((p1 >> 16) + offset) & WAVE_MASK]
							+ table[((p2 >> 16) + offset) & WAVE_MASK]
							+ table[((p3 >> 16) + offset) & WAVE_MASK]
							+ table[((p4 >> 16) + offset) & WAVE_MASK]
							+ table[((p5 >> 16) + offset) & WAVE_MASK];
					out[s] = val * 0.2f;
				}
			} else {
				for (int s = 0; s < blockSize; s++) {
					p1 += f1;
					p2 += f2;
					p3 += f3;
					p4 += f4;
					p5 += f5;
					float val = table[(p1 >> 16) & WAVE_MASK]
							+ table[(p2 >> 16) & WAVE_MASK]
							+ table[(p3 >> 16) & WAVE_MASK]
							+ table[(p4 >> 16) & WAVE_MASK]
							+ table[(p5 >> 16) & WAVE_MASK];
					out[s] = val * 0.2f;
				}
			}

			fp_phase1[voice] = p1;
			fp_phase2[voice] = p2;
			fp_phase3[voice] = p3;
			fp_phase4[voice] = p4;
			fp_phase5[voice] = p5;
			out1.voiceSilent[voice] = false;
		}
	}

	@Override
	public void updateCC(int cc, double value) {
		if (chorusWidthCC.cc == cc) {
			double v = chorusWidthCC.range(value);
			chorusWidth = 12.0 * Math.pow(Math.max(1.0 / 100.0, v), 2.0);
		}
	}

}
