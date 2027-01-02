package com.gallantrealm.modsynth.module;

import java.io.Serializable;
import java.util.concurrent.atomic.AtomicReferenceArray;
import com.gallantrealm.android.Translator;
import com.gallantrealm.modsynth.FastMath;

public class Oscillator extends Module {
	private static final long serialVersionUID = 1L;

	private static final int RATE_DIVISOR_COUNT = 4;
	private static final Object WAVE_TABLE_LOCK = new Object();
	private static final AtomicReferenceArray<float[][]> sharedSquareTables = new AtomicReferenceArray<>(RATE_DIVISOR_COUNT);
	private static final AtomicReferenceArray<float[][]> sharedSawtoothTables = new AtomicReferenceArray<>(RATE_DIVISOR_COUNT);
	private static final AtomicReferenceArray<float[][]> sharedTriangleTables = new AtomicReferenceArray<>(RATE_DIVISOR_COUNT);
	private static final AtomicReferenceArray<float[][]> sharedSinTables = new AtomicReferenceArray<>(RATE_DIVISOR_COUNT);
	private static float[][] sharedSquareBase;
	private static float[][] sharedSawtoothBase;
	private static float[][] sharedTriangleBase;
	private static float[] sharedSinRow;
	private static float[] emptyWaveRow;

	static final int K64 = 65536;
	static final int WAVE_SIZE = 4096; // number of samples in the wave table
	static final int WAVE_MASK = 0xfff; // one less than wave size
	static final int MAX_OCTAVE = 10;

	public enum WaveForm implements Serializable {
		SQUARE_WAVE, SAWTOOTH_WAVE, TRIANGLE_WAVE, SINE_WAVE, PULSE_WAVE, HARMONICS;
//		private static final long serialVersionUID = 1L;

		public String toString() {
			String string;
			if (this == SQUARE_WAVE) {
				string = "Square";
			} else if (this == SAWTOOTH_WAVE) {
				string = "Sawtooth";
			} else if (this == TRIANGLE_WAVE) {
				string = "Triangle";
			} else if (this == SINE_WAVE) {
				string = "Sine";
			} else if (this == PULSE_WAVE) {
				string = "Pulse";
			} else if (this == HARMONICS) {
				string = "Harmonics";
			} else {
				string = "Square";
			}
			return Translator.getTranslator().translate(string);
		}
	};

	public WaveForm waveForm = WaveForm.SQUARE_WAVE;
	public double duty = 0.5;
	public int octave = 0;
	public int pitch = 0;
	public double detune = 0.0;
	public double modulation = 0.5;
	public double[] harmonics;

	// public double[] waveTable; unused but don't use
	public transient double wavesizeDivSamplerate; // changed from non-transient
	// public double frequency; unused but don't use
	// public int phase; unused but don't use
	// public int fp_freq; unused but don't use
	public double noise;

	public CC octaveCC;
	public CC pitchCC;
	public CC detuneCC;
	public CC noiseCC;
	public CC modulationCC;
	public CC waveformCC;

	transient int[] fp_freq1;
	transient int[] fp_phase1;
	transient volatile float[][] newWaveTable;
	transient int[] waveOctave; // used to index new wave table
	transient float[] waveOctaveWeight; // used to blend wave tables between octaves
	transient float[] randomizer; // used in noise
	transient float[] lastTrigger;
	transient float[] lastPitch;
	transient double smoothModulation; // debounce modulation

	public Oscillator() {
	}

	@Override
	public int getInputCount() {
		return 1;
	}

	@Override
	public int getModCount() {
		return 2;
	}

	@Override
	public int getOutputCount() {
		return 1;
	}

	@Override
	public String getInputName(int n) {
		return "Pitch";
	}

	@Override
	public String getModName(int n) {
		if (n == 0) {
			return "Phase";
		} else {
			return "Reset";
		}
	}

	@Override
	public String getOutputName(int n) {
		return "Out";
	}

	private static int getRateDivisor(int sampleRate) {
		if (sampleRate >= 40000) {
			return 0;
		} else if (sampleRate >= 20000) {
			return 1;
		} else if (sampleRate >= 10000) {
			return 2;
		} else {
			return 3;
		}
	}

	private static float[] getEmptyWaveRow() {
		if (emptyWaveRow == null) {
			emptyWaveRow = new float[WAVE_SIZE];
		}
		return emptyWaveRow;
	}

	private static float[][] createRateDivisorView(float[][] base, int rateDivisor) {
		if (rateDivisor == 0) {
			return base;
		}
		float[] empty = getEmptyWaveRow();
		float[][] view = new float[MAX_OCTAVE][];
		view[0] = base[0];
		for (int w = 1; w < MAX_OCTAVE; w++) {
			int src = w + rateDivisor;
			view[w] = (src < MAX_OCTAVE) ? base[src] : empty;
		}
		return view;
	}

	private static float[][] getSharedSquareTable(int rateDivisor) {
		float[][] cached = sharedSquareTables.get(rateDivisor);
		if (cached != null) {
			return cached;
		}
		synchronized (WAVE_TABLE_LOCK) {
			cached = sharedSquareTables.get(rateDivisor);
			if (cached != null) {
				return cached;
			}
			if (sharedSquareBase == null) {
				float[][] base = new float[MAX_OCTAVE][WAVE_SIZE];
				for (int i = 0; i < WAVE_SIZE; i++) {
					base[0][i] = (i < WAVE_SIZE / 2) ? 1.0f : -1.0f;
				}
				for (int w = 1; w < MAX_OCTAVE; w++) {
					int maxHarmonic = 1 << (MAX_OCTAVE - 1 - w);
					float[] row = base[w];
					for (int i = 0; i < WAVE_SIZE; i++) {
						float sum = 0.0f;
						for (int h = 1; h <= maxHarmonic; h += 2) {
							sum += FastMath.sin(FastMath.toRadians(360.0f * h * i / WAVE_SIZE)) / h;
						}
						row[i] = sum;
					}
				}
				sharedSquareBase = base;
			}
			cached = createRateDivisorView(sharedSquareBase, rateDivisor);
			sharedSquareTables.set(rateDivisor, cached);
			return cached;
		}
	}

	private static float[][] getSharedSawtoothTable(int rateDivisor) {
		float[][] cached = sharedSawtoothTables.get(rateDivisor);
		if (cached != null) {
			return cached;
		}
		synchronized (WAVE_TABLE_LOCK) {
			cached = sharedSawtoothTables.get(rateDivisor);
			if (cached != null) {
				return cached;
			}
			if (sharedSawtoothBase == null) {
				float[][] base = new float[MAX_OCTAVE][WAVE_SIZE];
				for (int i = 0; i < WAVE_SIZE; i++) {
					base[0][i] = 2.0f * (WAVE_SIZE - i) / WAVE_SIZE - 1.0f;
				}
				for (int w = 1; w < MAX_OCTAVE; w++) {
					int maxHarmonic = 1 << (MAX_OCTAVE - 1 - w);
					float[] row = base[w];
					for (int i = 0; i < WAVE_SIZE; i++) {
						float sum = 0.0f;
						for (int h = 1; h <= maxHarmonic; h++) {
							sum += FastMath.sin(FastMath.toRadians(360.0f * h * i / WAVE_SIZE)) / h / 2.0;
						}
						row[i] = sum;
					}
				}
				sharedSawtoothBase = base;
			}
			cached = createRateDivisorView(sharedSawtoothBase, rateDivisor);
			sharedSawtoothTables.set(rateDivisor, cached);
			return cached;
		}
	}

	private static float[][] getSharedTriangleTable(int rateDivisor) {
		float[][] cached = sharedTriangleTables.get(rateDivisor);
		if (cached != null) {
			return cached;
		}
		synchronized (WAVE_TABLE_LOCK) {
			cached = sharedTriangleTables.get(rateDivisor);
			if (cached != null) {
				return cached;
			}
			if (sharedTriangleBase == null) {
				float[][] base = new float[MAX_OCTAVE][WAVE_SIZE];
				for (int i = 0; i < WAVE_SIZE; i++) {
					if (i < WAVE_SIZE / 2) {
						base[0][i] = (float) (4 * i) / (float) WAVE_SIZE - 1.0f;
					} else {
						base[0][i] = 3.0f - (float) (4 * i) / (float) WAVE_SIZE;
					}
				}
				for (int w = 1; w < MAX_OCTAVE; w++) {
					int maxHarmonic = 1 << (MAX_OCTAVE - 1 - w);
					float[] row = base[w];
					for (int i = 0; i < WAVE_SIZE; i++) {
						float sum = 0.0f;
						int sign = 2;
						for (int h = 1; h <= maxHarmonic; h += 2) {
							sum += sign * FastMath.sin(FastMath.toRadians(360.0f * h * i / WAVE_SIZE)) / (2 * h * h);
							sign *= -1;
						}
						row[i] = sum;
					}
				}
				sharedTriangleBase = base;
			}
			cached = createRateDivisorView(sharedTriangleBase, rateDivisor);
			sharedTriangleTables.set(rateDivisor, cached);
			return cached;
		}
	}

	private static float[][] getSharedSinTable(int rateDivisor) {
		float[][] cached = sharedSinTables.get(rateDivisor);
		if (cached != null) {
			return cached;
		}
		synchronized (WAVE_TABLE_LOCK) {
			cached = sharedSinTables.get(rateDivisor);
			if (cached != null) {
				return cached;
			}
			if (sharedSinRow == null) {
				float[] row = new float[WAVE_SIZE];
				for (int i = 0; i < WAVE_SIZE; i++) {
					row[i] = FastMath.sin(FastMath.toRadians(360.0f * i / WAVE_SIZE));
				}
				sharedSinRow = row;
			}
			float[] empty = getEmptyWaveRow();
			float[][] view = new float[MAX_OCTAVE][];
			for (int w = 0; w < MAX_OCTAVE; w++) {
				view[w] = (w + rateDivisor < MAX_OCTAVE) ? sharedSinRow : empty;
			}
			sharedSinTables.set(rateDivisor, view);
			return view;
		}
	}

	public void updateWaveTable() {
		int rateDivisor = getRateDivisor(sampleRate);
		if (waveForm == WaveForm.SQUARE_WAVE) {
			newWaveTable = getSharedSquareTable(rateDivisor);
		} else if (waveForm == WaveForm.SAWTOOTH_WAVE || waveForm == WaveForm.PULSE_WAVE) {
			newWaveTable = getSharedSawtoothTable(rateDivisor);
		} else if (waveForm == WaveForm.TRIANGLE_WAVE) {
			newWaveTable = getSharedTriangleTable(rateDivisor);
		} else if (waveForm == WaveForm.SINE_WAVE) {
			newWaveTable = getSharedSinTable(rateDivisor);
		} else if (waveForm == WaveForm.HARMONICS) {
			newWaveTable = new float[MAX_OCTAVE][WAVE_SIZE];
			int harmonicCount = 0;
			if (harmonics != null) {
				harmonicCount = harmonics.length;
			}
			float max = 0.0f;
			for (int w = 0; w < MAX_OCTAVE; w++) {
				if (MAX_OCTAVE - 1 - w - rateDivisor >= 0) {
					int maxHarmonic = Math.min(harmonicCount, 1 << MAX_OCTAVE - 1 - w - rateDivisor);
					for (int i = 0; i < WAVE_SIZE; i++) {
						newWaveTable[w][i] = 0;
						for (int h = 0; h < maxHarmonic; h++) {
							float y = (float) (FastMath.sin((h + 1) * FastMath.toRadians(360.0f * i / WAVE_SIZE)) * harmonics[h] / harmonicCount);
							newWaveTable[w][i] += y;
						}
						max = FastMath.max(max, newWaveTable[w][i]);
					}
					if (max > 0.0) {
						for (int i = 0; i < WAVE_SIZE; i++) {
							newWaveTable[w][i] = newWaveTable[w][i] / max;
						}
					}
				}
			}
		}
	}

	public double getDuty() {
		return duty;
	}

	public void setDuty(double duty) {
		this.duty = duty;
	}

	private transient float nyquistOctavePos;

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		wavesizeDivSamplerate = (double) WAVE_SIZE / (double) sampleRate;
		nyquistOctavePos = (sampleRate > 0) ? (frequencyToPitch(sampleRate * 0.5f) * NOTES_PER_VOLT / 12.0f) : 0.0f;
		fp_freq1 = new int[voices];
		fp_phase1 = new int[voices];
		waveOctave = new int[voices];
		waveOctaveWeight = new float[voices];
		randomizer = new float[voices];
		lastTrigger = new float[voices];
		lastPitch = new float[voices];
		for (int v = 0; v < voices; v++) {
			lastPitch[v] = -1000;
		}
		updateWaveTable();
		if (octaveCC == null) {
			octaveCC = new CC();
		}
		if (pitchCC == null) {
			pitchCC = new CC();
		}
		if (detuneCC == null) {
			detuneCC = new CC();
		}
		if (noiseCC == null) {
			noiseCC = new CC();
		}
		if (modulationCC == null) {
			modulationCC = new CC();
		}
		if (waveformCC == null) {
			waveformCC = new CC();
			waveformCC.setRangeLimits(0, WaveForm.values().length - 1);
		}
	}

	@Override
	public void doEnvelope(int voice) {
		float newPitch = (float) ((octave * 12 + pitch + detune / 100.0) / NOTES_PER_VOLT + (input1 != null ? input1.value[voice] : 0));
		if (newPitch != lastPitch[voice]) {
			lastPitch[voice] = newPitch;
			float maxFreq = sampleRate * 0.5f;
			float frequency = pitchToFrequency(newPitch);
			float octPos;
			if (frequency > maxFreq) {
				frequency = maxFreq;
				octPos = nyquistOctavePos;
			} else {
				if (frequency < 0.0f) {
					frequency = 0.0f;
				}
				octPos = newPitch * NOTES_PER_VOLT / 12.0f;
			}
			fp_freq1[voice] = (int) (wavesizeDivSamplerate * frequency * K64);
			int oct = (int) Math.max(0.0f, Math.min(MAX_OCTAVE - 1, octPos));
			waveOctave[voice] = oct;
			if (oct >= MAX_OCTAVE - 1) {
				waveOctaveWeight[voice] = 0.0f;
			} else {
				waveOctaveWeight[voice] = Math.max(0.0f, octPos) - oct;
			}
		}
		if (voice == 0) {
			if (smoothModulation - modulation > 0.25 || smoothModulation - modulation < -0.25) {
				smoothModulation = modulation;
			} else {
				smoothModulation = 0.9 * smoothModulation + 0.1 * modulation;
			}
		}
	}

	int t; // unused

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		if (mod2 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				if (mod2.value[voice] > 0 && lastTrigger[voice] <= 0) {
					fp_phase1[voice] = 0;
				}
				lastTrigger[voice] = mod2.value[voice];
			}
		}
		if (waveForm == WaveForm.PULSE_WAVE) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				int new_phase = fp_phase1[voice] + (int) ((1.0 + randomizer[voice]) * fp_freq1[voice]);
				fp_phase1[voice] = new_phase;
				int w = waveOctave[voice];
				int dduty = (int) (duty * WAVE_SIZE / 2.0);
				if (mod1 != null) {
					dduty -= (int) (smoothModulation * mod1.value[voice] * WAVE_SIZE / 4);
				}
				float newValue = newWaveTable[w][(new_phase >> 16) & WAVE_MASK] - newWaveTable[w][((new_phase >> 16) + dduty) & WAVE_MASK];
				float weight = waveOctaveWeight[voice];
				if (weight == 0.0f) {
					output1.value[voice] = newValue;
				} else {
					float newValue2 = newWaveTable[w + 1][(new_phase >> 16) & WAVE_MASK] - newWaveTable[w + 1][((new_phase >> 16) + dduty) & WAVE_MASK];
					output1.value[voice] = (1.0f - weight) * newValue + weight * newValue2;
				}
				if (noise > 0.0 && newValue >= 0 && output1.value[voice] < 0) {
					randomizer[voice] = (float) noise * (nextRandomFloat() - 0.5f);
				}
			}
		} else {
			if (noise > 0.0) {
				if (mod1 != null) {
					for (int voice = startVoice; voice <= endVoice; voice++) {
						int new_phase = fp_phase1[voice] + (int) ((1.0 + randomizer[voice]) * fp_freq1[voice]);
						fp_phase1[voice] = new_phase;
						int w = waveOctave[voice];
						int offset = (int) (smoothModulation * mod1.value[voice] * 32767.0);
						float newValue = newWaveTable[w][((new_phase >> 16) + offset) & WAVE_MASK];
						if (newValue >= 0 && output1.value[voice] < 0) {
							randomizer[voice] = (float) noise * (nextRandomFloat() - 0.5f);
						}
						output1.value[voice] = newValue;
					}
				} else { // mod1 == null
					for (int voice = startVoice; voice <= endVoice; voice++) {
						int new_phase = fp_phase1[voice] + (int) ((1.0 + randomizer[voice]) * fp_freq1[voice]);
						fp_phase1[voice] = new_phase;
						int w = waveOctave[voice];
						float newValue = newWaveTable[w][(new_phase >> 16) & WAVE_MASK];
						if (newValue >= 0 && output1.value[voice] < 0) {
							randomizer[voice] = (float) noise * (nextRandomFloat() - 0.5f);
						}
						output1.value[voice] = newValue;
					}
				}
			} else { // noise == 0
				if (mod1 != null) {
					for (int voice = startVoice; voice <= endVoice; voice++) {
						int new_phase = fp_phase1[voice] + (int) (fp_freq1[voice]);
						fp_phase1[voice] = new_phase;
						int wave = waveOctave[voice];
						int offset = (int) (smoothModulation * mod1.value[voice] * 32767.0);
						float newValue = newWaveTable[wave][((new_phase >> 16) + offset) & WAVE_MASK];
						float weight = waveOctaveWeight[voice];
						if (weight == 0.0f) {
							output1.value[voice] = newValue;
						} else {
							float newValue2 = newWaveTable[wave + 1][((new_phase >> 16) + offset) & WAVE_MASK];
							output1.value[voice] = (1.0f - weight) * newValue + weight * newValue2;
						}
					}
				} else { // mod1 == null
					for (int voice = startVoice; voice <= endVoice; voice++) {
						int new_phase = fp_phase1[voice] + (int) (fp_freq1[voice]);
						fp_phase1[voice] = new_phase;
						int wave = waveOctave[voice];
						float newValue = newWaveTable[wave][(new_phase >> 16) & WAVE_MASK];
						float weight = waveOctaveWeight[voice];
						if (weight == 0.0f) {
							output1.value[voice] = newValue;
						} else {
							float newValue2 = newWaveTable[wave + 1][((new_phase >> 16)) & WAVE_MASK];
							output1.value[voice] = (1.0f - weight) * newValue + weight * newValue2;
						}
					}
				}
			}
		}
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		Link m1 = mod1;
		Link m2 = mod2;
		Link out1 = output1;
		float[][] tables = newWaveTable;
		boolean isPulse = (waveForm == WaveForm.PULSE_WAVE);
		boolean hasNoise = (noise > 0.0);
		float fNoise = (float) noise;
		double smMod = smoothModulation;

		if (isPulse) {
			int baseDuty = (int) (duty * WAVE_SIZE / 2.0);
			for (int voice = startVoice; voice <= endVoice; voice++) {
				int phase = fp_phase1[voice];
				int freq = fp_freq1[voice];
				int w = waveOctave[voice];
				float weight = waveOctaveWeight[voice];
				float invWeight = 1.0f - weight;
				float[] t1 = tables[w];
				float[] t2 = (weight != 0.0f) ? tables[w + 1] : null;
				float[] mod = (m1 != null) ? m1.block[voice] : null;
				float[] reset = (m2 != null) ? m2.block[voice] : null;
				float[] out = out1.block[voice];
				float lt = lastTrigger[voice];
				float rand = randomizer[voice];

				for (int s = 0; s < blockSize; s++) {
					if (reset != null) {
						float trig = reset[s];
						if (trig > 0.0f && lt <= 0.0f) {
							phase = 0;
						}
						lt = trig;
					}
					phase += (int) ((1.0 + rand) * freq);
					int dduty = baseDuty;
					if (mod != null) {
						dduty -= (int) (smMod * mod[s] * WAVE_SIZE / 4);
					}
					int idx = phase >> 16;
					float newValue = t1[idx & WAVE_MASK] - t1[(idx + dduty) & WAVE_MASK];
					float outVal;
					if (t2 == null) {
						outVal = newValue;
					} else {
						float newValue2 = t2[idx & WAVE_MASK] - t2[(idx + dduty) & WAVE_MASK];
						outVal = invWeight * newValue + weight * newValue2;
					}
					out[s] = outVal;
					if (hasNoise && newValue >= 0.0f && outVal < 0.0f) {
						rand = fNoise * (nextRandomFloat() - 0.5f);
					}
				}
				fp_phase1[voice] = phase;
				lastTrigger[voice] = lt;
				randomizer[voice] = rand;
				out1.voiceSilent[voice] = false;
			}
			return;
		}

		if (hasNoise) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				int phase = fp_phase1[voice];
				int freq = fp_freq1[voice];
				float[] t1 = tables[waveOctave[voice]];
				float[] mod = (m1 != null) ? m1.block[voice] : null;
				float[] reset = (m2 != null) ? m2.block[voice] : null;
				float[] out = out1.block[voice];
				float lt = lastTrigger[voice];
				float rand = randomizer[voice];
				float prevOut = out1.value[voice];

				for (int s = 0; s < blockSize; s++) {
					if (reset != null) {
						float trig = reset[s];
						if (trig > 0.0f && lt <= 0.0f) {
							phase = 0;
						}
						lt = trig;
					}
					phase += (int) ((1.0 + rand) * freq);
					int idx = phase >> 16;
					if (mod != null) {
						idx += (int) (smMod * mod[s] * 32767.0);
					}
					float newValue = t1[idx & WAVE_MASK];
					if (newValue >= 0.0f && prevOut < 0.0f) {
						rand = fNoise * (nextRandomFloat() - 0.5f);
					}
					prevOut = newValue;
					out[s] = newValue;
				}
				fp_phase1[voice] = phase;
				lastTrigger[voice] = lt;
				randomizer[voice] = rand;
				out1.value[voice] = prevOut;
				out1.voiceSilent[voice] = false;
			}
			return;
		}

		// Standard noise == 0, non-pulse oscillator (most common hot path)
		for (int voice = startVoice; voice <= endVoice; voice++) {
			int phase = fp_phase1[voice];
			int freq = fp_freq1[voice];
			int w = waveOctave[voice];
			float weight = waveOctaveWeight[voice];
			float invWeight = 1.0f - weight;
			float[] t1 = tables[w];
			float[] t2 = (weight != 0.0f) ? tables[w + 1] : null;
			float[] mod = (m1 != null) ? m1.block[voice] : null;
			float[] reset = (m2 != null) ? m2.block[voice] : null;
			float[] out = out1.block[voice];

			if (reset == null) {
				if (mod == null) {
					if (t2 == null) {
						for (int s = 0; s < blockSize; s++) {
							phase += freq;
							out[s] = t1[(phase >> 16) & WAVE_MASK];
						}
					} else {
						for (int s = 0; s < blockSize; s++) {
							phase += freq;
							int idx = (phase >> 16) & WAVE_MASK;
							out[s] = invWeight * t1[idx] + weight * t2[idx];
						}
					}
				} else {
					if (t2 == null) {
						for (int s = 0; s < blockSize; s++) {
							phase += freq;
							int idx = ((phase >> 16) + (int) (smMod * mod[s] * 32767.0)) & WAVE_MASK;
							out[s] = t1[idx];
						}
					} else {
						for (int s = 0; s < blockSize; s++) {
							phase += freq;
							int idx = ((phase >> 16) + (int) (smMod * mod[s] * 32767.0)) & WAVE_MASK;
							out[s] = invWeight * t1[idx] + weight * t2[idx];
						}
					}
				}
			} else {
				float lt = lastTrigger[voice];
				for (int s = 0; s < blockSize; s++) {
					float trig = reset[s];
					if (trig > 0.0f && lt <= 0.0f) {
						phase = 0;
					}
					lt = trig;
					phase += freq;
					int idx = phase >> 16;
					if (mod != null) {
						idx += (int) (smMod * mod[s] * 32767.0);
					}
					idx &= WAVE_MASK;
					if (t2 == null) {
						out[s] = t1[idx];
					} else {
						out[s] = invWeight * t1[idx] + weight * t2[idx];
					}
				}
				lastTrigger[voice] = lt;
			}
			fp_phase1[voice] = phase;
			out1.voiceSilent[voice] = false;
		}
	}

	@Override
	public void updateCC(int cc, double value) {
		if (octaveCC.cc == cc) {
			octave = (int) (octaveCC.range(value) * 10.0) - 5;
		}
		if (pitchCC.cc == cc) {
			pitch = (int) (pitchCC.range(value) * 12.0);
		}
		if (detuneCC.cc == cc) {
			detune = detuneCC.range(value) * 100 - 50;
		}
		if (noiseCC.cc == cc) {
			noise = Math.pow(noiseCC.range(value), 2.0);
		}
		if (modulationCC.cc == cc) {
			modulation = Math.pow(modulationCC.range(value), 2.0);
		}
		if (waveformCC.cc == cc) {
			WaveForm newWaveForm = WaveForm.values()[(int) Math.round(waveformCC.range(value))];
			if (!newWaveForm.equals(waveForm)) {
				waveForm = newWaveForm;
				updateWaveTable();
			}
		}
	}

}
