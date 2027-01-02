package com.gallantrealm.modsynth.module;

import java.util.concurrent.atomic.AtomicInteger;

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
		limiterBits.set(Float.floatToRawIntBits(1.0f));
		limiter = 1.0f;
	}

	@Override
	public void doEnvelope(int voice) {
		if (voice == 0) {
			while (true) {
				int oldBits = limiterBits.get();
				float current = Float.intBitsToFloat(oldBits);
				if (current >= 1.0f) {
					break;
				}
				float next = Math.min(1.0f, current + 0.001f);
				if (limiterBits.compareAndSet(oldBits, Float.floatToRawIntBits(next))) {
					limiter = next;
					break;
				}
			}
		}
	}

	private static float attenuateLimiter(float target) {
		while (true) {
			int oldBits = limiterBits.get();
			float existing = Float.intBitsToFloat(oldBits);
			if (target >= existing) {
				return existing;
			}
			if (limiterBits.compareAndSet(oldBits, Float.floatToRawIntBits(target))) {
				limiter = target;
				return target;
			}
		}
	}

	public transient float fleft;
	public transient float fright;
	public transient float[] blockLeft;
	public transient float[] blockRight;
	private transient float blockPeak;

	private static final AtomicInteger limiterBits = new AtomicInteger(Float.floatToRawIntBits(1.0f));
	public static volatile float limiter = 1.0f;

	@Override
	public final void doSynthesis(int startVoice, int endVoice) {
		Link in1 = input1;
		if (in1 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				fleft += in1.value[voice];
			}
		}
		Link in2 = input2;
		if (in2 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				fright += in2.value[voice];
			}
		}
		float absL = Math.abs(fleft);
		if (!(absL <= Float.MAX_VALUE)) {
			fleft = 0.0f;
			absL = 0.0f;
		}
		float absR = Math.abs(fright);
		if (!(absR <= Float.MAX_VALUE)) {
			fright = 0.0f;
			absR = 0.0f;
		}
		float current = Float.intBitsToFloat(limiterBits.get());
		float rawPeak = Math.max(absL, absR);
		if (rawPeak * current > 1.0f) {
			current = attenuateLimiter(1.0f / rawPeak);
		}
		fleft *= current;
		fright *= current;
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
		float current = Float.intBitsToFloat(limiterBits.get());
		float initial = current;
		float peak = 0.0f;
		for (int s = 0; s < blockSize; s++) {
			float l = left[s];
			float r = right[s];
			float absL = Math.abs(l);
			if (!(absL <= Float.MAX_VALUE)) {
				l = 0.0f;
				absL = 0.0f;
			}
			float absR = Math.abs(r);
			if (!(absR <= Float.MAX_VALUE)) {
				r = 0.0f;
				absR = 0.0f;
			}
			float rawPeak = Math.max(absL, absR);
			if (rawPeak * current > 1.0f) {
				current = 1.0f / rawPeak;
			}
			float nl = l * current;
			float nr = r * current;
			left[s] = nl;
			right[s] = nr;
			float absSum = Math.abs(nl + nr);
			if (absSum > peak) {
				peak = absSum;
			}
		}
		if (current < initial) {
			attenuateLimiter(current);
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
