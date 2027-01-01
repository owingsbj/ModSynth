package com.gallantrealm.modsynth.module;

import java.util.Arrays;

import com.gallantrealm.modsynth.Instrument;
import com.gallantrealm.modsynth.PentaBandpassFilter;

public class SpectralFilter extends Module {
	private static final long serialVersionUID = 1L;

	public static final int BANDS = 25;
	public static final int BAND_GROUPS = 5;
	public static final int STEPS = 25;
	public static final int SUBSTEPS = 10; // how many times to adjust levels per step

	private static final double ENV_SMOOTH_DECAY = 0.65; // ~2.3ms time constant at 1kHz envelope rate
	private static final double ENV_SMOOTH_ATTACK = 1.0 - ENV_SMOOTH_DECAY;
	private static final double LEVEL_EPSILON = 1e-5;

	public boolean[][] spectralMap2 = new boolean[STEPS][BANDS];

	public double resonance = 0.25f;
	public double spread = 1.0f;
	public double modulation = 1.0f;
	public CC resonanceCC;
	public CC spreadCC;
	public CC modulationCC;

	private transient PentaBandpassFilter[][] filter;
	private transient double[][] smoothLevels;
	private transient double[][] levelSteps;
	private transient double invSamplesPerEnvelope;
	private transient int[] step, lastStep, subStep;
	private transient float[] lastPitch;
	private transient float[] lastSpread;
	private transient double[] lastResonance;
	private transient float cachedRatioSpread;
	private transient double cachedBandRatio;
	private transient double[] blockAccum;

	@Override
	public int getInputCount() {
		return 2;
	}

	@Override
	public int getModCount() {
		return 1;
	}

	@Override
	public int getOutputCount() {
		return 1;
	}

	@Override
	public String getInputName(int n) {
		if (n == 0) {
			return "In";
		} else {
			return "Pitch";
		}
	}

	@Override
	public String getModName(int n) {
		return "Cutoff";
	}

	@Override
	public String getOutputName(int n) {
		return "Out";
	}

	public void setupFilters(int voices) {
		if (filter == null) {
			filter = new PentaBandpassFilter[Instrument.MAX_VOICES][BAND_GROUPS];
			for (int v = 0; v < Instrument.MAX_VOICES; v++) {
				for (int b = 0; b < BAND_GROUPS; b++) {
					filter[v][b] = new PentaBandpassFilter(100, sampleRate, resonance * 10 * BANDS);
				}
			}
		} else {
			for (int v = 0; v < voices; v++) {
				for (int b = 0; b < BAND_GROUPS; b++) {
					filter[v][b].configure(sampleRate, resonance * 10 * BANDS);
				}
			}
		}
	}

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		if (resonanceCC == null) {
			resonanceCC = new CC();
		}
		if (spreadCC == null) {
			spreadCC = new CC();
		}
		if (modulationCC == null) {
			modulationCC = new CC();
		}
		if (spectralMap2 == null) {
			spectralMap2 = new boolean[STEPS][BANDS];
		}
		smoothLevels = new double[voices][BANDS];
		levelSteps = new double[voices][BANDS];
		int blockSize = getBlockSize(sampleRate);
		blockAccum = new double[blockSize];
		invSamplesPerEnvelope = 1.0 / blockSize;
		step = new int[voices];
		lastStep = new int[voices];
		subStep = new int[voices];
		lastPitch = new float[voices];
		lastSpread = new float[voices];
		lastResonance = new double[voices];
		Arrays.fill(lastPitch, Float.NaN);
		Arrays.fill(lastSpread, Float.NaN);
		Arrays.fill(lastResonance, Double.NaN);
		cachedRatioSpread = Float.NaN;
		setupFilters(voices);
	}

	@Override
	public void doEnvelope(int voice) {
		float currentSpread = (float) spread;
		double currentResonance = resonance;
		float pitch = (input2 != null) ? input2.value[voice] : 0.0f;

		if (pitch != lastPitch[voice] || currentSpread != lastSpread[voice] || currentResonance != lastResonance[voice]) {
			if (voice > 0 && pitch == lastPitch[0] && currentSpread == lastSpread[0] && currentResonance == lastResonance[0]) {
				for (int b = 0; b < BAND_GROUPS; b++) {
					filter[voice][b].copyCoefficientsFrom(filter[0][b]);
				}
			} else {
				if (currentSpread != cachedRatioSpread) {
					cachedRatioSpread = currentSpread;
					cachedBandRatio = Math.pow(2.0, (double) currentSpread * NOTES_PER_VOLT / (12.0 * BANDS));
				}
				double ratio = cachedBandRatio;
				double maxFreq = Math.min(10000.0, sampleRate * 0.49);
				double f = pitchToFrequency(pitch);
				double q = currentResonance * 10 * BANDS;
				boolean qChanged = (currentResonance != lastResonance[voice]);
				for (int b = 0; b < BAND_GROUPS; b++) {
					double f1 = Math.max(1.0, Math.min(maxFreq, f));
					f *= ratio;
					double f2 = Math.max(1.0, Math.min(maxFreq, f));
					f *= ratio;
					double f3 = Math.max(1.0, Math.min(maxFreq, f));
					f *= ratio;
					double f4 = Math.max(1.0, Math.min(maxFreq, f));
					f *= ratio;
					double f5 = Math.max(1.0, Math.min(maxFreq, f));
					f *= ratio;
					if (qChanged) {
						filter[voice][b].setQ(q);
					}
					filter[voice][b].setFrequencies(f1, f2, f3, f4, f5);
				}
			}
			lastPitch[voice] = pitch;
			lastSpread[voice] = currentSpread;
			lastResonance[voice] = currentResonance;
		}
		step[voice] = 0;
		subStep[voice] = 0;
		if (mod1 != null) {
			double pos = modulation * mod1.value[voice] * STEPS;
			if (pos <= 0.0) {
				step[voice] = 0;
				subStep[voice] = 0;
			} else if (pos >= STEPS - 1) {
				step[voice] = STEPS - 1;
				subStep[voice] = 0;
			} else {
				int s = (int) pos;
				step[voice] = s;
				subStep[voice] = (int) ((pos - s) * SUBSTEPS);
			}
			if (step[voice] != lastStep[voice] && viewer != null) {
				try {
					viewer.getClass().getMethod("setCurrentStep", Integer.class).invoke(viewer, step[voice]);
				} catch (Exception e) {
					e.printStackTrace();
				}
			}
			lastStep[voice] = step[voice];
		}

		// Compute target band levels and envelope-rate smoothing
		int voiceStep = step[voice];
		int nextVoiceStep = voiceStep + 1 < STEPS ? voiceStep + 1 : voiceStep;
		double subStepWeight = subStep[voice] / (double) SUBSTEPS;
		double invSubStepWeight = 1.0 - subStepWeight;
		boolean[] mapRow1 = spectralMap2[voiceStep];
		boolean[] mapRow2 = spectralMap2[nextVoiceStep];
		double[] levels = smoothLevels[voice];
		double[] steps = levelSteps[voice];

		for (int c = 0; c < BANDS; c++) {
			double target;
			if (voiceStep == nextVoiceStep || subStepWeight == 0.0) {
				target = mapRow1[c] ? 1.0 : 0.0;
			} else {
				target = (mapRow1[c] ? invSubStepWeight : 0.0) + (mapRow2[c] ? subStepWeight : 0.0);
			}
			double current = levels[c];
			if (target == 0.0 && current < LEVEL_EPSILON) {
				levels[c] = 0.0;
				steps[c] = 0.0;
			} else {
				double next = ENV_SMOOTH_DECAY * current + ENV_SMOOTH_ATTACK * target;
				if (target == 0.0 && next < LEVEL_EPSILON) {
					next = 0.0;
				} else if (Math.abs(next - target) < LEVEL_EPSILON) {
					next = target;
				}
				if (Math.abs(next - current) < LEVEL_EPSILON) {
					levels[c] = next;
					steps[c] = 0.0;
				} else {
					steps[c] = (next - current) * invSamplesPerEnvelope;
				}
			}
		}
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		if (input1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				output1.value[voice] = 0;
			}
		} else {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				double x = input1.value[voice];
				double[] levels = smoothLevels[voice];
				double[] steps = levelSteps[voice];
				PentaBandpassFilter[] voiceFilters = filter[voice];
				double value = 0.0;
				for (int b = 0; b < BAND_GROUPS; b++) {
					int c = 5 * b;
					double l1 = levels[c] += steps[c];
					double l2 = levels[c + 1] += steps[c + 1];
					double l3 = levels[c + 2] += steps[c + 2];
					double l4 = levels[c + 3] += steps[c + 3];
					double l5 = levels[c + 4] += steps[c + 4];
					value += voiceFilters[b].filter(x, l1, l2, l3, l4, l5);
				}
				output1.value[voice] = (float) value;
			}
		}
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		Link in1 = input1;
		Link out1 = output1;
		if (in1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				out1.clearVoiceBlock(voice, blockSize);
			}
			return;
		}
		double[] accum = blockAccum;
		for (int voice = startVoice; voice <= endVoice; voice++) {
			double[] levels = smoothLevels[voice];
			double[] steps = levelSteps[voice];
			PentaBandpassFilter[] voiceFilters = filter[voice];

			if (in1.voiceSilent[voice]) {
				boolean allSilent = true;
				for (int b = 0; b < BAND_GROUPS; b++) {
					if (!voiceFilters[b].isSilent()) {
						allSilent = false;
						break;
					}
				}
				if (allSilent) {
					for (int c = 0; c < BANDS; c++) {
						levels[c] += steps[c] * blockSize;
					}
					out1.clearVoiceBlock(voice, blockSize);
					continue;
				}
			}

			float[] in = in1.block[voice];
			float[] out = out1.block[voice];
			for (int s = 0; s < blockSize; s++) {
				accum[s] = 0.0;
			}
			for (int b = 0; b < BAND_GROUPS; b++) {
				voiceFilters[b].filterBlock(in, accum, blockSize, levels, steps, 5 * b);
			}
			for (int s = 0; s < blockSize; s++) {
				out[s] = (float) accum[s];
			}
			out1.voiceSilent[voice] = false;
		}
	}

	@Override
	public void updateCC(int cc, double value) {
		if (resonanceCC != null && resonanceCC.cc == cc) {
			double v = resonanceCC.range(value);
			resonance = v * v;
			setupFilters(Instrument.MAX_VOICES);
		}
		if (spreadCC != null && spreadCC.cc == cc) {
			double v = spreadCC.range(value);
			spread = v;
		}
		if (modulationCC != null && modulationCC.cc == cc) {
			double v = modulationCC.range(value);
			modulation = v * v;
		}
	}

}
