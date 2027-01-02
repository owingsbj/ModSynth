package com.gallantrealm.modsynth.module;

public class Delay extends Module {
	private static final long serialVersionUID = 1L;

	public double delayTime = 0.1;
	public double flangeAmount = 1.0;
	public boolean respectdelayLevel = true;
	public double delayLevel = 0.5;
	public double feedback = 0.0;
	public CC delayTimeCC;
	public CC flangeAmountCC;
	public CC delayLevelCC;
	public CC feedbackCC;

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
		return "Modulation";
	}
	
	@Override
	public String getOutputName(int n) {
		return "Out";
	}

	private transient int[] fp_delayTime;
	private transient int[] echoIndex;
	private transient float[][] echoTable;
	private transient int[] silentSamples;
	private transient float fdelayLevel;
	private transient float ffeedback;

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		fp_delayTime = new int[voices];
		if (!respectdelayLevel) {
			delayLevel = 1.0;
			respectdelayLevel = true;
		}
		// Pre-allocate voice 0; additional voice buffers are allocated via prepareVoices() when voice count changes.
		echoTable = new float[voices][];
		if (voices > 0 && sampleRate > 0) {
			echoTable[0] = new float[sampleRate];
		}
		echoIndex = new int[voices];
		silentSamples = new int[voices];
		int initialDelay = (sampleRate > 0) ? Math.max(0, Math.min(sampleRate - 1, (int) (delayTime * sampleRate))) : 0;
		for (int v = 0; v < voices; v++) {
			silentSamples[v] = sampleRate;
			fp_delayTime[v] = initialDelay;
		}
		fdelayLevel = (float) delayLevel;
		ffeedback = (float) feedback;
		if (delayTimeCC == null) {
			delayTimeCC = new CC();
		}
		if (flangeAmountCC == null) {
			flangeAmountCC = new CC();
		}
		if (delayLevelCC == null) {
			delayLevelCC = new CC();
		}
		if (feedbackCC == null) {
			feedbackCC = new CC();
		}
	}

	@Override
	public void prepareVoices(int activeVoices) {
		float[][] table = echoTable;
		int sr = sampleRate;
		if (table == null || sr <= 0) {
			return;
		}
		int limit = Math.min(activeVoices, table.length);
		for (int v = 0; v < limit; v++) {
			if (table[v] == null) {
				table[v] = new float[sr];
			}
		}
	}

	@Override
	public void doEnvelope(int voice) {
		fdelayLevel = (float) delayLevel;
		ffeedback = (float) feedback;
		int sr = sampleRate;
		if (sr > 0) {
			if (mod1 != null) {
				fp_delayTime[voice] = (int) ((delayTime + flangeAmount * (mod1.value[voice]) / 100.0) * sr);
			} else {
				fp_delayTime[voice] = (int) (delayTime * sr);
			}
			fp_delayTime[voice] = Math.max(0, Math.min(sr - 1, fp_delayTime[voice]));
		} else {
			fp_delayTime[voice] = 0;
		}
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		Link in1 = input1;
		Link out1 = output1;
		if (in1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				out1.value[voice] = 0.0f;
			}
			return;
		}
		int sr = sampleRate;
		if (sr <= 0) {
			return;
		}
		Link m1 = mod1;
		float dl = fdelayLevel;
		float invDl = 1.0f - dl;
		float fb = ffeedback;
		float baseDelay = (float) (delayTime * sr);
		float flangeScale = (float) (flangeAmount * sr * 0.01);
		int maxDelay = sr - 1;
		for (int voice = startVoice; voice <= endVoice; voice++) {
			if (m1 != null) {
				int delay = (int) (baseDelay + flangeScale * m1.value[voice]);
				fp_delayTime[voice] = (delay < 0) ? 0 : ((delay > maxDelay) ? maxDelay : delay);
			}
			float sample = in1.value[voice];
			float[] echo = echoTable[voice];
			if (echo == null) {
				out1.value[voice] = invDl * sample;
				continue;
			}
			int ei = echoIndex[voice] + 1;
			if (ei == sr) {
				ei = 0;
			}
			echo[ei] = sample;
			int delayIndex = ei - fp_delayTime[voice];
			if (delayIndex < 0) {
				delayIndex += sr;
			}
			float delayedSampleL = echo[delayIndex];
			out1.value[voice] = dl * delayedSampleL + invDl * sample;
			echo[ei] = sample + fb * delayedSampleL;
			echoIndex[voice] = ei;
		}
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		if (blockSize <= 0) {
			return;
		}
		Link in1 = input1;
		Link out1 = output1;
		if (in1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				out1.clearVoiceBlock(voice, blockSize);
			}
			return;
		}
		int sr = sampleRate;
		if (sr <= 0) {
			return;
		}
		Link m1 = mod1;
		float dl = fdelayLevel;
		float invDl = 1.0f - dl;
		float fb = ffeedback;

		if (m1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				boolean inSilent = in1.voiceSilent[voice];
				if (inSilent && silentSamples[voice] >= sr) {
					echoIndex[voice] = (echoIndex[voice] + blockSize) % sr;
					out1.clearVoiceBlock(voice, blockSize);
					continue;
				}
				float[] echo = echoTable[voice];
				if (echo == null) {
					echoIndex[voice] = (echoIndex[voice] + blockSize) % sr;
					if (inSilent) {
						out1.clearVoiceBlock(voice, blockSize);
					} else {
						float[] in = in1.block[voice];
						float[] out = out1.block[voice];
						for (int s = 0; s < blockSize; s++) {
							out[s] = invDl * in[s];
						}
						out1.voiceSilent[voice] = false;
					}
					continue;
				}
				float[] in = in1.block[voice];
				float[] out = out1.block[voice];
				int ei = echoIndex[voice];
				int dt = fp_delayTime[voice];
				boolean blockAllSilent = inSilent;
				for (int s = 0; s < blockSize; s++) {
					float sample = in[s];
					ei++;
					if (ei == sr) {
						ei = 0;
					}
					echo[ei] = sample;
					int delayIndex = ei - dt;
					if (delayIndex < 0) {
						delayIndex += sr;
					}
					float delayedSampleL = echo[delayIndex];
					float outSample = dl * delayedSampleL + invDl * sample;
					float stored = sample + fb * delayedSampleL;
					if (inSilent && Math.abs(stored) < 1e-8f) {
						stored = 0.0f;
					} else {
						blockAllSilent = false;
					}
					out[s] = outSample;
					echo[ei] = stored;
				}
				echoIndex[voice] = ei;
				if (blockAllSilent) {
					int nextSilent = silentSamples[voice] + blockSize;
					silentSamples[voice] = (nextSilent >= sr) ? sr : nextSilent;
				} else {
					silentSamples[voice] = 0;
				}
				out1.voiceSilent[voice] = false;
			}
		} else {
			float baseDelay = (float) (delayTime * sr);
			float flangeScale = (float) (flangeAmount * sr * 0.01);
			int maxDelay = sr - 1;
			for (int voice = startVoice; voice <= endVoice; voice++) {
				boolean inSilent = in1.voiceSilent[voice];
				if (inSilent && silentSamples[voice] >= sr) {
					float modLast = m1.voiceSilent[voice] ? 0.0f : m1.block[voice][blockSize - 1];
					int delay = (int) (baseDelay + flangeScale * modLast);
					fp_delayTime[voice] = (delay < 0) ? 0 : ((delay > maxDelay) ? maxDelay : delay);
					echoIndex[voice] = (echoIndex[voice] + blockSize) % sr;
					out1.clearVoiceBlock(voice, blockSize);
					continue;
				}
				float[] echo = echoTable[voice];
				if (echo == null) {
					float modLast = m1.voiceSilent[voice] ? 0.0f : m1.block[voice][blockSize - 1];
					int delay = (int) (baseDelay + flangeScale * modLast);
					fp_delayTime[voice] = (delay < 0) ? 0 : ((delay > maxDelay) ? maxDelay : delay);
					echoIndex[voice] = (echoIndex[voice] + blockSize) % sr;
					if (inSilent) {
						out1.clearVoiceBlock(voice, blockSize);
					} else {
						float[] in = in1.block[voice];
						float[] out = out1.block[voice];
						for (int s = 0; s < blockSize; s++) {
							out[s] = invDl * in[s];
						}
						out1.voiceSilent[voice] = false;
					}
					continue;
				}
				float[] in = in1.block[voice];
				float[] mod = m1.block[voice];
				float[] out = out1.block[voice];
				int ei = echoIndex[voice];
				int dt = fp_delayTime[voice];
				boolean blockAllSilent = inSilent;
				for (int s = 0; s < blockSize; s++) {
					int delay = (int) (baseDelay + flangeScale * mod[s]);
					dt = (delay < 0) ? 0 : ((delay > maxDelay) ? maxDelay : delay);
					float sample = in[s];
					ei++;
					if (ei == sr) {
						ei = 0;
					}
					echo[ei] = sample;
					int delayIndex = ei - dt;
					if (delayIndex < 0) {
						delayIndex += sr;
					}
					float delayedSampleL = echo[delayIndex];
					float outSample = dl * delayedSampleL + invDl * sample;
					float stored = sample + fb * delayedSampleL;
					if (inSilent && Math.abs(stored) < 1e-8f) {
						stored = 0.0f;
					} else {
						blockAllSilent = false;
					}
					out[s] = outSample;
					echo[ei] = stored;
				}
				fp_delayTime[voice] = dt;
				echoIndex[voice] = ei;
				if (blockAllSilent) {
					int nextSilent = silentSamples[voice] + blockSize;
					silentSamples[voice] = (nextSilent >= sr) ? sr : nextSilent;
				} else {
					silentSamples[voice] = 0;
				}
				out1.voiceSilent[voice] = false;
			}
		}
	}

	@Override
	public void updateCC(int cc, double value) {
		if (delayLevelCC.cc == cc) {
			delayLevel = delayLevelCC.range(value);
		}
		if (delayTimeCC.cc == cc) {
			double v = delayTimeCC.range(value);
			delayTime = v * v;
		}
		if (feedbackCC.cc == cc) {
			feedback = feedbackCC.range(value);
		}
		if (flangeAmountCC.cc == cc) {
			flangeAmount = flangeAmountCC.range(value);
		}
	}

}
