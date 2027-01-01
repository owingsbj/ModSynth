package com.gallantrealm.modsynth.module;

public class SampleHold extends Module {
	private static final long serialVersionUID = 1L;

	private transient double lastGate[];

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
		return "Latch";
	}

	@Override
	public String getOutputName(int n) {
		return "Out";
	}

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		lastGate = new double[voices];
	}

	@Override
	public boolean doesEnvelope() {
		return false;
	}

	@Override
	public void doEnvelope(int voice) {
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		for (int voice = startVoice; voice <= endVoice; voice++) {
			float value = 0;
			if (input1 != null) {
				value = input1.value[voice];
			}
			float gate = 0;
			if (mod1 != null) {
				gate = mod1.value[voice];
			}
			if (lastGate[voice] <= 0 && gate > 0) {
				output1.value[voice] = value;
			}
			lastGate[voice] = gate;
		}
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		if (blockSize <= 0) {
			return;
		}
		Link in1 = input1;
		Link m1 = mod1;
		Link out1 = output1;

		for (int voice = startVoice; voice <= endVoice; voice++) {
			double lg = lastGate[voice];
			float held = out1.value[voice];
			if (m1 == null || m1.voiceSilent[voice]) {
				lg = 0.0;
				if (held == 0.0f) {
					out1.clearVoiceBlock(voice, blockSize);
				} else {
					float[] out = out1.block[voice];
					for (int s = 0; s < blockSize; s++) {
						out[s] = held;
					}
					out1.voiceSilent[voice] = false;
				}
			} else if ((in1 == null || in1.voiceSilent[voice]) && held == 0.0f) {
				lg = m1.block[voice][blockSize - 1];
				out1.clearVoiceBlock(voice, blockSize);
			} else {
				float[] in = (in1 != null) ? in1.block[voice] : null;
				float[] mod = m1.block[voice];
				float[] out = out1.block[voice];
				for (int s = 0; s < blockSize; s++) {
					float gate = mod[s];
					if (lg <= 0.0 && gate > 0.0f) {
						held = (in != null) ? in[s] : 0.0f;
					}
					lg = gate;
					out[s] = held;
				}
				out1.voiceSilent[voice] = false;
			}
			lastGate[voice] = lg;
			out1.value[voice] = held;
		}
	}

}
