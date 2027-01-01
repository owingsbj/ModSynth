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

	public boolean[][] spectralMap2 = new boolean[STEPS][BANDS];

	public double resonance = 0.25f;
	public double spread = 1.0f;
	public double modulation = 1.0f;
	public CC resonanceCC;
	public CC spreadCC;
	public CC modulationCC;

	private transient PentaBandpassFilter[][] filter;
	private transient double[][] smoothLevels;
	private transient int[] step, lastStep, subStep;
	private transient float[] lastPitch;
	private transient float[] lastSpread;
	private transient double[] lastResonance;
	private transient float cachedRatioSpread;
	private transient double cachedBandRatio;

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
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		if (input1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				output1.value[voice] = 0;
			}
		} else {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				int voiceStep = step[voice];
				int nextVoiceStep = voiceStep + 1 < STEPS ? voiceStep + 1 : voiceStep;
				double subStepWeight = subStep[voice] / (double) SUBSTEPS;
				float value = 0;
				for (int b = 0; b < BAND_GROUPS; b++) {
					int c = 5 * b;
					double vol1 = (spectralMap2[voiceStep][c] ? 0.01 : 0.00) * (1 - subStepWeight);
					double vol2 = (spectralMap2[nextVoiceStep][c] ? 0.01 : 0.00) * subStepWeight;
					double l1 = smoothLevels[voice][c] = 0.99 * smoothLevels[voice][c] + vol1 + vol2;
					c += 1;
					vol1 = (spectralMap2[voiceStep][c] ? 0.01 : 0.00) * (1 - subStepWeight);
					vol2 = (spectralMap2[nextVoiceStep][c] ? 0.01 : 0.00) * subStepWeight;
					double l2 = smoothLevels[voice][c] = 0.99 * smoothLevels[voice][c] + vol1 + vol2;
					c += 1;
					vol1 = (spectralMap2[voiceStep][c] ? 0.01 : 0.00) * (1 - subStepWeight);
					vol2 = (spectralMap2[nextVoiceStep][c] ? 0.01 : 0.00) * subStepWeight;
					double l3 = smoothLevels[voice][c] = 0.99 * smoothLevels[voice][c] + vol1 + vol2;
					c += 1;
					vol1 = (spectralMap2[voiceStep][c] ? 0.01 : 0.00) * (1 - subStepWeight);
					vol2 = (spectralMap2[nextVoiceStep][c] ? 0.01 : 0.00) * subStepWeight;
					double l4 = smoothLevels[voice][c] = 0.99 * smoothLevels[voice][c] + vol1 + vol2;
					c += 1;
					vol1 = (spectralMap2[voiceStep][c] ? 0.01 : 0.00) * (1 - subStepWeight);
					vol2 = (spectralMap2[nextVoiceStep][c] ? 0.01 : 0.00) * subStepWeight;
					double l5 = smoothLevels[voice][c] = 0.99 * smoothLevels[voice][c] + vol1 + vol2;
					value += filter[voice][b].filter(input1.value[voice], l1, l2, l3, l4, l5);
				}
				output1.value[voice] = value;
			}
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
