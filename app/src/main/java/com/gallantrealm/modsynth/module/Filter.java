package com.gallantrealm.modsynth.module;

import java.util.Arrays;
import com.gallantrealm.modsynth.BiQuadraticFilter;

public class Filter extends Module {
	private static final long serialVersionUID = 1L;
	private static final double SMOOTH_EPSILON = 1e-5;

	public BiQuadraticFilter.Type filterType = BiQuadraticFilter.Type.LOWPASS;
	public double resonance = 0.5f;
	public double cutoff = 1.0f;
	public double sweep = 1.0f;
	// private double smoothCutoff[]; // unused, should have been transient
	public CC filterTypeCC;
	public CC resonanceCC;
	public CC cutoffCC;
	public CC sweepCC;

	private transient BiQuadraticFilter[] filter;

	@Override
	public int getInputCount() {
		return 1;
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
		return "In";
	}

	@Override
	public String getModName(int n) {
		return "Cutoff";
	}

	@Override
	public String getOutputName(int n) {
		return "Out";
	}

	public void setupFilters() {
		if (filter != null) {
			for (int v = 0; v < filter.length; v++) {
				filter[v] = new BiQuadraticFilter(filterType, 100, sampleRate, resonance);
			}
		}
		if (lastCutoff != null) {
			Arrays.fill(lastCutoff, Double.NaN);
		}
		if (lastResonance != null) {
			Arrays.fill(lastResonance, Double.NaN);
		}
	}

	transient double[] lastCutoff;
	transient double[] lastResonance;

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		lastCutoff = new double[voices];
		lastResonance = new double[voices];
		filter = new BiQuadraticFilter[voices];
		setupFilters();
		if (resonanceCC == null) {
			resonanceCC = new CC();
		}
		if (cutoffCC == null) {
			cutoffCC = new CC();
		}
		if (sweepCC == null) {
			sweepCC = new CC();
		}
		if (filterTypeCC == null) {
			filterTypeCC = new CC();
			filterTypeCC.setRangeLimits(0, BiQuadraticFilter.Type.values().length - 1);
		}
	}

	transient double smoothResonance, smoothCutofff;

	@Override
	public void doEnvelope(int voice) {
		if (resonance > 0) {
			if (voice == 0) {
				double dRes = smoothResonance - resonance;
				if (dRes > 0.25 || dRes < -0.25 || Math.abs(dRes) < SMOOTH_EPSILON) {
					smoothResonance = resonance;
				} else {
					smoothResonance = 0.9 * smoothResonance + 0.1 * resonance;
					if (Math.abs(smoothResonance - resonance) < SMOOTH_EPSILON) {
						smoothResonance = resonance;
					}
				}
				double dCut = smoothCutofff - cutoff;
				if (dCut > 0.25 || dCut < -0.25 || Math.abs(dCut) < SMOOTH_EPSILON) {
					smoothCutofff = cutoff;
				} else {
					smoothCutofff = 0.9 * smoothCutofff + 0.1 * cutoff;
					if (Math.abs(smoothCutofff - cutoff) < SMOOTH_EPSILON) {
						smoothCutofff = cutoff;
					}
				}
			}
			boolean qChanged = (lastResonance[voice] != smoothResonance);
			if (qChanged) {
				lastResonance[voice] = smoothResonance;
				filter[voice].setQ(smoothResonance);
			}
			float fcutoff = (float) (smoothCutofff + ((mod1 != null) ? sweep * mod1.value[voice] : 0));
			if (qChanged || lastCutoff[voice] != fcutoff) {
				lastCutoff[voice] = fcutoff;
				float frequency = Math.max(1, Math.min(10000, cutoffToFrequency(fcutoff)));
				frequency = Math.max(0.0f, Math.min(frequency, sampleRate / 2.0f));
				filter[voice].setFrequency(frequency);
				if (output1.value[voice] > 100 || output1.value[voice] < -100) {
					filter[voice].reset();
				}
			}
		} else if (lastResonance[voice] != 0.0) {
			lastResonance[voice] = 0.0;
			filter[voice].setQ(0);
		}
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		if (input1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				output1.value[voice] = 0;
			}
		} else if (resonance <= 0) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				output1.value[voice] = input1.value[voice];
			}
		} else {
			if (filter == null) {
				setupFilters();
			}
			for (int voice = startVoice; voice <= endVoice; voice++) {
				output1.value[voice] = (float) filter[voice].filter(input1.value[voice]);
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
		} else if (resonance <= 0) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				if (in1.voiceSilent[voice]) {
					out1.clearVoiceBlock(voice, blockSize);
				} else {
					System.arraycopy(in1.block[voice], 0, out1.block[voice], 0, blockSize);
					out1.voiceSilent[voice] = false;
				}
			}
		} else {
			if (filter == null) {
				setupFilters();
			}
			BiQuadraticFilter[] filters = filter;
			for (int voice = startVoice; voice <= endVoice; voice++) {
				BiQuadraticFilter f = filters[voice];
				if (in1.voiceSilent[voice] && f.isSilent()) {
					f.reset();
					out1.clearVoiceBlock(voice, blockSize);
				} else {
					f.filterBlock(in1.block[voice], out1.block[voice], blockSize);
					out1.voiceSilent[voice] = false;
				}
			}
		}
	}

	@Override
	public void updateCC(int cc, double value) {
		if (resonanceCC != null && resonanceCC.cc == cc) {
			double v = resonanceCC.range(value) * 100.0 / 10.0;
			resonance = v * v;
		}
		if (cutoffCC != null && cutoffCC.cc == cc) {
			cutoff = cutoffCC.range(value);
		}
		if (sweepCC != null && sweepCC.cc == cc) {
			double v = sweepCC.range(value);
			sweep = v * v;
		}
		if (filterTypeCC != null && filterTypeCC.cc == cc) {
			BiQuadraticFilter.Type newFilterType = BiQuadraticFilter.Type.values()[(int) Math.round(filterTypeCC.range(value))];
			if (!newFilterType.equals(filterType)) {
				filterType = newFilterType;
				setupFilters();
			}
		}
	}

}
