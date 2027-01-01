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

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		fp_delayTime = new int[voices];
		if (!respectdelayLevel) {
			delayLevel = 1.0;
			respectdelayLevel = true;
		}
		echoTable = new float[voices][sampleRate];
		echoIndex = new int[voices];
		silentSamples = new int[voices];
		for (int v = 0; v < voices; v++) {
			silentSamples[v] = sampleRate;
		}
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

	private transient float fdelayLevel;
	
	@Override
	public void doEnvelope(int voice) {
		fdelayLevel = (float)delayLevel;
		if (mod1 != null) {
			fp_delayTime[voice] = (int) ((delayTime + flangeAmount * (mod1.value[voice]) / 100.0) * sampleRate);
		} else {
			fp_delayTime[voice] = (int) (delayTime * sampleRate);
		}
		fp_delayTime[voice] = Math.max(0, Math.min(sampleRate, fp_delayTime[voice]));
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		if (input1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				output1.value[voice] = 0;
			}
		} else {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				if (mod1 != null) {
					int delay = (int) ((delayTime + flangeAmount * (mod1.value[voice]) / 100.0) * sampleRate);
					fp_delayTime[voice] = (delay < 0) ? 0 : ((delay > sampleRate) ? sampleRate : delay);
				}
				float sample = input1.value[voice];
				int ei = (echoIndex[voice] + 1);
				if (ei == sampleRate) {
					ei = 0;
				}
				echoTable[voice][ei] = sample;
				int delayIndex = ei - fp_delayTime[voice];
				if (delayIndex < 0) {
					delayIndex += sampleRate;
				}
				float delayedSampleL = echoTable[voice][delayIndex];
				output1.value[voice] = fdelayLevel * delayedSampleL + (1.0f - fdelayLevel) * sample;
				echoTable[voice][ei] += feedback * delayedSampleL;
				echoIndex[voice] = ei;
			}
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
		Link m1 = mod1;
		int sr = sampleRate;
		if (sr <= 0) {
			return;
		}
		float dl = fdelayLevel;
		float invDl = 1.0f - dl;
		double fb = feedback;

		if (m1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				boolean inSilent = in1.voiceSilent[voice];
				if (inSilent && silentSamples[voice] >= sr) {
					echoIndex[voice] = (echoIndex[voice] + blockSize) % sr;
					out1.clearVoiceBlock(voice, blockSize);
					continue;
				}
				float[] in = in1.block[voice];
				float[] out = out1.block[voice];
				float[] echo = echoTable[voice];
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
					float stored = (float) (sample + fb * delayedSampleL);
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
			double dTime = delayTime;
			double fAmt = flangeAmount;
			for (int voice = startVoice; voice <= endVoice; voice++) {
				boolean inSilent = in1.voiceSilent[voice];
				if (inSilent && silentSamples[voice] >= sr) {
					float modLast = m1.voiceSilent[voice] ? 0.0f : m1.block[voice][blockSize - 1];
					int delay = (int) ((dTime + fAmt * modLast / 100.0) * sr);
					fp_delayTime[voice] = (delay < 0) ? 0 : ((delay > sr) ? sr : delay);
					echoIndex[voice] = (echoIndex[voice] + blockSize) % sr;
					out1.clearVoiceBlock(voice, blockSize);
					continue;
				}
				float[] in = in1.block[voice];
				float[] mod = m1.block[voice];
				float[] out = out1.block[voice];
				float[] echo = echoTable[voice];
				int ei = echoIndex[voice];
				int dt = fp_delayTime[voice];
				boolean blockAllSilent = inSilent;
				for (int s = 0; s < blockSize; s++) {
					int delay = (int) ((dTime + fAmt * mod[s] / 100.0) * sr);
					dt = (delay < 0) ? 0 : ((delay > sr) ? sr : delay);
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
					float stored = (float) (sample + fb * delayedSampleL);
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
