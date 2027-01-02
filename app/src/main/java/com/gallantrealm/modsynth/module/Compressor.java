package com.gallantrealm.modsynth.module;

public class Compressor extends Module {
	private static final long serialVersionUID = 1L;

	public double amount = 0.0;
	public double delay = 0.0;
	public double gain = 1.0;
	public CC amountCC;
	public CC delayCC;
	public CC gainCC;

	private transient int voices;

	@Override
	public int getInputCount() {
		return 1;
	}

	@Override
	public int getModCount() {
		return 0;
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
	public String getOutputName(int n) {
		return "Out";
	}

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		this.voices = voices;
		lastDelay = delay;
		fdelay = (float) Math.pow(delay, 0.001);
		famount = (float) amount;
		fgain = (float) gain;
		if (amountCC == null) {
			amountCC = new CC();
			delayCC = new CC();
			gainCC = new CC();
		}
	}

	transient float fdelay, famount, fmax, fgain;
	private transient double lastDelay = Double.NaN;

	@Override
	public void doEnvelope(int voice) {
		if (voice == 0) {
			double currentDelay = delay;
			if (currentDelay != lastDelay) {
				lastDelay = currentDelay;
				fdelay = (float) Math.pow(currentDelay, 0.001);
			}
			famount = (float) amount;
			fgain = (float) gain;
		}
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		float value = 0.0f;
		for (int voice = startVoice; voice <= endVoice; voice++) {
			float input;
			if (input1 != null) {
				input = input1.value[voice];
			} else {
				input = 0;
			}
			value += input;
		}
		float m = Math.abs(value);
		fmax = Math.max(m, fmax * fdelay);
		value = value / (1.0f + famount * fmax);
		value = value * fgain;
		output1.value[0] = value;
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		Link in1 = input1;
		Link out1 = output1;
		for (int voice = Math.max(1, startVoice); voice <= endVoice; voice++) {
			out1.clearVoiceBlock(voice, blockSize);
		}
		float[] out0 = out1.block[0];
		for (int s = 0; s < blockSize; s++) {
			out0[s] = 0.0f;
		}
		boolean anyInput = false;
		if (in1 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				if (!in1.voiceSilent[voice]) {
					anyInput = true;
					float[] in = in1.block[voice];
					for (int s = 0; s < blockSize; s++) {
						out0[s] += in[s];
					}
				}
			}
		}
		float max = fmax;
		float del = fdelay;
		float amt = famount;
		float g = fgain;
		if (!anyInput) {
			for (int s = 0; s < blockSize; s++) {
				max *= del;
			}
			fmax = max;
			out1.clearVoiceBlock(0, blockSize);
			return;
		}
		for (int s = 0; s < blockSize; s++) {
			float value = out0[s];
			float m = Math.abs(value);
			max = Math.max(m, max * del);
			out0[s] = (value / (1.0f + amt * max)) * g;
		}
		fmax = max;
		out1.voiceSilent[0] = false;
	}

	@Override
	public void updateCC(int cc, double value) {
		if (amountCC.cc == cc) {
			amount = amountCC.range(value) * 10;
		}
		if (delayCC.cc== cc) {
			delay = delayCC.range(value);
		}
		if (gainCC.cc== cc) {
			gain = 10.0 * gainCC.range(value);
		}
	}

}
