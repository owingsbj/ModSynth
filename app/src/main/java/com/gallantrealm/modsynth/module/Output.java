package com.gallantrealm.modsynth.module;

public class Output extends Module {
	private static final long serialVersionUID = 1L;

	// public Scope.Type scopeType;
	public int scopeStyle;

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
		return 0;
	}

	@Override
	public String getInputName(int n) {
		if (n == 0) {
			return "In L";
		} else {
			return "In R";
		}
	}

	@Override
	public String getModName(int n) {
		return "Scope";
	}

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		int blockSize = getBlockSize(sampleRate);
		blockLeft = new float[blockSize];
		blockRight = new float[blockSize];
		quietCycles = 0;
		blockPeak = 0.0f;
		limiter = 1.0f;
	}

	@Override
	public void doEnvelope(int voice) {
		if (voice == 0) {
			float current = limiter;
			if (current < 1.0f) {
				limiter = Math.min(1.0f, current + 0.001f);
			}
		}
	}

	public transient float fleft;
	public transient float fright;
	public transient float[] blockLeft;
	public transient float[] blockRight;
	private transient float blockPeak;

	public static transient volatile float limiter;

	@Override
	public final void doSynthesis(int startVoice, int endVoice) {
		if (input1 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				fleft += input1.value[voice];
			}
		}
		if (input2 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				fright += input2.value[voice];
			}
		}
		float current = limiter;
		float newleft = fleft * current;
		float newright = fright * current;
		if (newleft > 1.0f || newright > 1.0f || newleft < -1.0f || newright < -1.0f) {
			while (newleft > 1.0f || newright > 1.0f || newleft < -1.0f || newright < -1.0f) {
				current = Math.max(0.0f, current - 0.01f);
				newleft = fleft * current;
				newright = fright * current;
			}
			limiter = current;
		}
		fleft = newleft;
		fright = newright;
	}

	@Override
	public final void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		float[] left = blockLeft;
		float[] right = blockRight;
		for (int s = 0; s < blockSize; s++) {
			left[s] = 0.0f;
			right[s] = 0.0f;
		}
		Link in1 = input1;
		if (in1 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				if (!in1.voiceSilent[voice]) {
					float[] vBuf = in1.block[voice];
					for (int s = 0; s < blockSize; s++) {
						left[s] += vBuf[s];
					}
				}
			}
		}
		Link in2 = input2;
		if (in2 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				if (!in2.voiceSilent[voice]) {
					float[] vBuf = in2.block[voice];
					for (int s = 0; s < blockSize; s++) {
						right[s] += vBuf[s];
					}
				}
			}
		}
		float current = limiter;
		float initial = current;
		float peak = 0.0f;
		for (int s = 0; s < blockSize; s++) {
			float l = left[s];
			float r = right[s];
			float nl = l * current;
			float nr = r * current;
			if (nl > 1.0f || nr > 1.0f || nl < -1.0f || nr < -1.0f) {
				while (nl > 1.0f || nr > 1.0f || nl < -1.0f || nr < -1.0f) {
					current = Math.max(0.0f, current - 0.01f);
					nl = l * current;
					nr = r * current;
				}
			}
			left[s] = nl;
			right[s] = nr;
			float absSum = Math.abs(nl + nr);
			if (absSum > peak) {
				peak = absSum;
			}
		}
		if (current != initial) {
			limiter = current;
		}
		fleft = left[blockSize - 1];
		fright = right[blockSize - 1];
		blockPeak = peak;
	}

	transient int quietCycles;

	public boolean isSounding() {
		double output = Math.max(Math.abs(fleft + fright), blockPeak);
		if (output < 0.0001) {
			quietCycles += 1;
		} else {
			quietCycles = 0;
		}
		if (quietCycles > 100) {
			return false;
		}
		return true;
	}

}
