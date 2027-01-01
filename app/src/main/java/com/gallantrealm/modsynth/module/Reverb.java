package com.gallantrealm.modsynth.module;

import java.util.Arrays;

public class Reverb extends Module {
	private static final long serialVersionUID = 1L;

	private static final int N_FDN = 8;
	private static final float AP_GAIN = 0.5f;
	private static final float TAIL_SILENCE_THRESHOLD = 1e-6f;
	private static final float DENORMAL_THRESHOLD = 1e-20f;

	// Mutually prime delay lengths at 48 kHz (scaled for other sample rates)
	private static final int AP_L1_48K = 149;
	private static final int AP_L2_48K = 257;
	private static final int AP_R1_48K = 163;
	private static final int AP_R2_48K = 271;
	private static final int[] FDN_LEN_48K = {
			1409, 1597, 1811, 2053, 2333, 2647, 2999, 3407
	};

	public double amount = 0.5;
	public double depth = 0.5;
	public double tone = 0.9;
	// public double echo = 0.5;
	public CC amountCC;
	public CC depthCC;
	public CC toneCC;
	// public CC echoCC;

	@Override
	public int getInputCount() {
		return 2;
	}

	@Override
	public int getModCount() {
		return 0;
	}

	@Override
	public int getOutputCount() {
		return 2;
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
	public String getOutputName(int n) {
		if (n == 0) {
			return "Out L";
		} else {
			return "Out R";
		}
	}

	// Input allpass diffusers (2 series per stereo channel)
	private transient float[] apBufL1;
	private transient float[] apBufL2;
	private transient float[] apBufR1;
	private transient float[] apBufR2;
	private transient int apIdxL1;
	private transient int apIdxL2;
	private transient int apIdxR1;
	private transient int apIdxR2;

	// 8-channel damped Householder FDN
	private transient float[][] fdnBuf;
	private transient int[] fdnIdx;
	private transient float[] fdnLp;
	private transient float[] fdnGain;

	// Post-reverb stereo tone filter state
	private transient float lastLeftValue;
	private transient float lastRightValue;

	// Cached envelope parameters
	private transient float damp;
	private transient float invDamp;
	private transient float postTone;
	private transient float invPostTone;
	private transient float inGain;
	private transient float famount;
	private transient double lastDepth;
	private transient double lastTone;
	private transient double lastAmount;

	// Silence-tail tracking to bypass DSP when inactive
	private transient boolean tailActive;
	private transient int silentTailSamples;
	private transient int maxTailSilenceSamples;

	// Per-block scratch buffers
	private transient float[] mixLeft;
	private transient float[] mixRight;
	private transient float[] diffLeft;
	private transient float[] diffRight;

	private static boolean isPrime(int n) {
		if (n < 2) {
			return false;
		}
		if ((n & 1) == 0) {
			return n == 2;
		}
		for (int d = 3; d * d <= n; d += 2) {
			if (n % d == 0) {
				return false;
			}
		}
		return true;
	}

	private static int nextPrime(int n) {
		if (n <= 2) {
			return 2;
		}
		int candidate = (n & 1) == 0 ? n + 1 : n;
		while (!isPrime(candidate)) {
			candidate += 2;
		}
		return candidate;
	}

	private static int scalePrime(int base48k, int sampleRate, int minVal) {
		int scaled = (int) Math.round(base48k * (sampleRate / 48000.0));
		return nextPrime(Math.max(minVal, scaled));
	}

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);

		int apL1Len = scalePrime(AP_L1_48K, sampleRate, 7);
		int apR1Len = scalePrime(AP_R1_48K, sampleRate, apL1Len + 2);
		int apL2Len = scalePrime(AP_L2_48K, sampleRate, apR1Len + 2);
		int apR2Len = scalePrime(AP_R2_48K, sampleRate, apL2Len + 2);

		apBufL1 = new float[apL1Len];
		apBufL2 = new float[apL2Len];
		apBufR1 = new float[apR1Len];
		apBufR2 = new float[apR2Len];
		apIdxL1 = 0;
		apIdxL2 = 0;
		apIdxR1 = 0;
		apIdxR2 = 0;

		fdnBuf = new float[N_FDN][];
		fdnIdx = new int[N_FDN];
		fdnLp = new float[N_FDN];
		fdnGain = new float[N_FDN];
		int prevLen = apR2Len + 2;
		for (int k = 0; k < N_FDN; k++) {
			int len = scalePrime(FDN_LEN_48K[k], sampleRate, prevLen);
			fdnBuf[k] = new float[len];
			prevLen = len + 2;
		}

		maxTailSilenceSamples = fdnBuf[N_FDN - 1].length + apR2Len + 64;
		tailActive = false;
		silentTailSamples = 0;
		lastLeftValue = 0.0f;
		lastRightValue = 0.0f;

		int blockSize = getBlockSize(sampleRate);
		mixLeft = new float[blockSize];
		mixRight = new float[blockSize];
		diffLeft = new float[blockSize];
		diffRight = new float[blockSize];

		lastDepth = Double.NaN;
		lastTone = Double.NaN;
		lastAmount = Double.NaN;
		updateParameters();

		if (amountCC == null) {
			amountCC = new CC();
			depthCC = new CC();
			toneCC = new CC();
		}
	}

	private void updateParameters() {
		if (depth != lastDepth) {
			double d = Math.max(0.0, Math.min(1.0, depth));
			double s = Math.sqrt(d);
			double rt60 = 0.10 + 0.80 * s + 4.10 * d; // 0.10s .. 5.00s
			double gSum = 0.0;
			double denom = rt60 * sampleRate;
			for (int k = 0; k < N_FDN; k++) {
				double g = Math.pow(10.0, -3.0 * fdnBuf[k].length / denom);
				if (g > 0.995) {
					g = 0.995;
				}
				fdnGain[k] = (float) g;
				gSum += g;
			}
			double gAvg = gSum / N_FDN;
			inGain = (float) (0.50 * Math.sqrt(1.0 - 0.75 * gAvg * gAvg));
			lastDepth = depth;
		}
		if (tone != lastTone) {
			double t = Math.max(0.0, Math.min(1.0, tone));
			float t2 = Math.min((float) Math.sqrt(t), 0.99f);
			damp = t2 * 0.55f;
			invDamp = 1.0f - damp;
			postTone = t2 * 0.85f;
			invPostTone = 1.0f - postTone;
			lastTone = tone;
		}
		if (amount != lastAmount) {
			double a = Math.max(0.0, Math.min(1.0, amount));
			famount = (float) a;
			lastAmount = amount;
		}
	}

	private void clearReverbState() {
		Arrays.fill(apBufL1, 0.0f);
		Arrays.fill(apBufL2, 0.0f);
		Arrays.fill(apBufR1, 0.0f);
		Arrays.fill(apBufR2, 0.0f);
		for (int k = 0; k < N_FDN; k++) {
			Arrays.fill(fdnBuf[k], 0.0f);
			fdnLp[k] = 0.0f;
		}
		lastLeftValue = 0.0f;
		lastRightValue = 0.0f;
		tailActive = false;
		silentTailSamples = 0;
	}

	private static float flushDenormal(float v) {
		return (v > -DENORMAL_THRESHOLD && v < DENORMAL_THRESHOLD) ? 0.0f : v;
	}

	private static int processAllpassBlock(float[] in, float[] out, float scale, float[] buf, int startIdx, int blockSize) {
		int len = buf.length;
		int idx = startIdx;
		int s = 0;
		while (s < blockSize) {
			int chunk = Math.min(blockSize - s, len - idx);
			int end = s + chunk;
			for (; s < end; s++, idx++) {
				float delayed = buf[idx];
				float v = in[s] * scale + AP_GAIN * delayed;
				buf[idx] = v;
				out[s] = delayed - AP_GAIN * v;
			}
			if (idx == len) {
				idx = 0;
			}
		}
		return idx;
	}

	@Override
	public void doEnvelope(int voice) {
		if (depth != lastDepth || tone != lastTone || amount != lastAmount) {
			updateParameters();
		}
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		float sample1 = 0.0f;
		float sample2 = 0.0f;
		for (int voice = startVoice; voice <= endVoice; voice++) {
			if (input1 != null) {
				sample1 += input1.value[voice];
			}
			if (input2 != null) {
				sample2 += input2.value[voice];
			} else {
				sample2 = sample1;
			}
		}
		boolean inputSilent = (sample1 == 0.0f && sample2 == 0.0f);
		if (inputSilent && !tailActive) {
			output1.value[0] = 0.0f;
			output2.value[0] = 0.0f;
			return;
		}
		if (!inputSilent) {
			tailActive = true;
			silentTailSamples = 0;
		}

		// Input allpass diffusion
		float dL = sample1 * inGain;
		{
			float delayed = apBufL1[apIdxL1];
			float v = dL + AP_GAIN * delayed;
			apBufL1[apIdxL1] = v;
			if (++apIdxL1 == apBufL1.length) apIdxL1 = 0;
			dL = delayed - AP_GAIN * v;
		}
		{
			float delayed = apBufL2[apIdxL2];
			float v = dL + AP_GAIN * delayed;
			apBufL2[apIdxL2] = v;
			if (++apIdxL2 == apBufL2.length) apIdxL2 = 0;
			dL = delayed - AP_GAIN * v;
		}
		float dR = sample2 * inGain;
		{
			float delayed = apBufR1[apIdxR1];
			float v = dR + AP_GAIN * delayed;
			apBufR1[apIdxR1] = v;
			if (++apIdxR1 == apBufR1.length) apIdxR1 = 0;
			dR = delayed - AP_GAIN * v;
		}
		{
			float delayed = apBufR2[apIdxR2];
			float v = dR + AP_GAIN * delayed;
			apBufR2[apIdxR2] = v;
			if (++apIdxR2 == apBufR2.length) apIdxR2 = 0;
			dR = delayed - AP_GAIN * v;
		}

		// 8-channel damped Householder FDN
		float[] b0 = fdnBuf[0], b1 = fdnBuf[1], b2 = fdnBuf[2], b3 = fdnBuf[3];
		float[] b4 = fdnBuf[4], b5 = fdnBuf[5], b6 = fdnBuf[6], b7 = fdnBuf[7];
		int i0 = fdnIdx[0], i1 = fdnIdx[1], i2 = fdnIdx[2], i3 = fdnIdx[3];
		int i4 = fdnIdx[4], i5 = fdnIdx[5], i6 = fdnIdx[6], i7 = fdnIdx[7];
		float d = damp;
		float invD = invDamp;

		float lp0 = fdnLp[0] * d + b0[i0] * invD; float f0 = lp0 * fdnGain[0];
		float lp1 = fdnLp[1] * d + b1[i1] * invD; float f1 = lp1 * fdnGain[1];
		float lp2 = fdnLp[2] * d + b2[i2] * invD; float f2 = lp2 * fdnGain[2];
		float lp3 = fdnLp[3] * d + b3[i3] * invD; float f3 = lp3 * fdnGain[3];
		float lp4 = fdnLp[4] * d + b4[i4] * invD; float f4 = lp4 * fdnGain[4];
		float lp5 = fdnLp[5] * d + b5[i5] * invD; float f5 = lp5 * fdnGain[5];
		float lp6 = fdnLp[6] * d + b6[i6] * invD; float f6 = lp6 * fdnGain[6];
		float lp7 = fdnLp[7] * d + b7[i7] * invD; float f7 = lp7 * fdnGain[7];

		float sum = (f0 + f1 + f2 + f3 + f4 + f5 + f6 + f7) * 0.25f;

		b0[i0] =  dL + (sum - f0); if (++i0 == b0.length) i0 = 0;
		b1[i1] =  dR + (sum - f1); if (++i1 == b1.length) i1 = 0;
		b2[i2] = -dL + (sum - f2); if (++i2 == b2.length) i2 = 0;
		b3[i3] = -dR + (sum - f3); if (++i3 == b3.length) i3 = 0;
		b4[i4] =  dL + (sum - f4); if (++i4 == b4.length) i4 = 0;
		b5[i5] =  dR + (sum - f5); if (++i5 == b5.length) i5 = 0;
		b6[i6] = -dL + (sum - f6); if (++i6 == b6.length) i6 = 0;
		b7[i7] = -dR + (sum - f7); if (++i7 == b7.length) i7 = 0;

		fdnIdx[0] = i0; fdnIdx[1] = i1; fdnIdx[2] = i2; fdnIdx[3] = i3;
		fdnIdx[4] = i4; fdnIdx[5] = i5; fdnIdx[6] = i6; fdnIdx[7] = i7;
		fdnLp[0] = flushDenormal(lp0); fdnLp[1] = flushDenormal(lp1);
		fdnLp[2] = flushDenormal(lp2); fdnLp[3] = flushDenormal(lp3);
		fdnLp[4] = flushDenormal(lp4); fdnLp[5] = flushDenormal(lp5);
		fdnLp[6] = flushDenormal(lp6); fdnLp[7] = flushDenormal(lp7);

		float revL = (lp0 + lp2 - lp4 - lp6) * 0.5f;
		float revR = (lp1 + lp3 - lp5 - lp7) * 0.5f;

		float llv = lastLeftValue * postTone + revL * invPostTone;
		float lrv = lastRightValue * postTone + revR * invPostTone;
		lastLeftValue = flushDenormal(llv);
		lastRightValue = flushDenormal(lrv);

		float amt = famount;
		float invAmt = 1.0f - amt;
		output1.value[0] = invAmt * sample1 + amt * llv;
		output2.value[0] = invAmt * sample2 + amt * lrv;

		if (inputSilent) {
			float mag = (llv < 0.0f ? -llv : llv) + (lrv < 0.0f ? -lrv : lrv) + (sum < 0.0f ? -sum : sum);
			if (mag < TAIL_SILENCE_THRESHOLD) {
				if (++silentTailSamples >= maxTailSilenceSamples) {
					clearReverbState();
				}
			} else {
				silentTailSamples = 0;
			}
		}
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		if (blockSize <= 0) {
			return;
		}
		Link in1 = input1;
		Link in2 = input2;
		Link out1 = output1;
		Link out2 = output2;
		for (int voice = Math.max(1, startVoice); voice <= endVoice; voice++) {
			out1.clearVoiceBlock(voice, blockSize);
			out2.clearVoiceBlock(voice, blockSize);
		}

		boolean inputSilent = true;
		if (in1 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				if (!in1.voiceSilent[voice]) {
					inputSilent = false;
					break;
				}
			}
		}
		if (inputSilent && in2 != null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				if (!in2.voiceSilent[voice]) {
					inputSilent = false;
					break;
				}
			}
		}
		if (inputSilent && !tailActive) {
			out1.clearVoiceBlock(0, blockSize);
			out2.clearVoiceBlock(0, blockSize);
			return;
		}

		if (mixLeft == null || mixLeft.length < blockSize) {
			mixLeft = new float[blockSize];
			mixRight = new float[blockSize];
			diffLeft = new float[blockSize];
			diffRight = new float[blockSize];
		}

		float[] mL = mixLeft;
		float[] mR = mixRight;
		float[] diffL = diffLeft;
		float[] diffR = diffRight;

		for (int s = 0; s < blockSize; s++) {
			mL[s] = 0.0f;
			mR[s] = 0.0f;
		}
		if (!inputSilent) {
			tailActive = true;
			silentTailSamples = 0;
			if (in1 != null) {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					if (!in1.voiceSilent[voice]) {
						float[] in = in1.block[voice];
						for (int s = 0; s < blockSize; s++) {
							mL[s] += in[s];
						}
					}
				}
			}
			if (in2 != null) {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					if (!in2.voiceSilent[voice]) {
						float[] in = in2.block[voice];
						for (int s = 0; s < blockSize; s++) {
							mR[s] += in[s];
						}
					}
				}
			} else {
				System.arraycopy(mL, 0, mR, 0, blockSize);
			}
		}

		// Stage 1: Input diffusion (2 series allpass filters per channel, branch-free inner loops)
		float ig = inGain;
		apIdxL1 = processAllpassBlock(mL, diffL, ig, apBufL1, apIdxL1, blockSize);
		apIdxL2 = processAllpassBlock(diffL, diffL, 1.0f, apBufL2, apIdxL2, blockSize);
		apIdxR1 = processAllpassBlock(mR, diffR, ig, apBufR1, apIdxR1, blockSize);
		apIdxR2 = processAllpassBlock(diffR, diffR, 1.0f, apBufR2, apIdxR2, blockSize);

		// Stage 2: 8-channel damped Householder FDN (chunked branch-free circular indexing)
		float[] b0 = fdnBuf[0], b1 = fdnBuf[1], b2 = fdnBuf[2], b3 = fdnBuf[3];
		float[] b4 = fdnBuf[4], b5 = fdnBuf[5], b6 = fdnBuf[6], b7 = fdnBuf[7];
		int l0 = b0.length, l1 = b1.length, l2 = b2.length, l3 = b3.length;
		int l4 = b4.length, l5 = b5.length, l6 = b6.length, l7 = b7.length;
		int i0 = fdnIdx[0], i1 = fdnIdx[1], i2 = fdnIdx[2], i3 = fdnIdx[3];
		int i4 = fdnIdx[4], i5 = fdnIdx[5], i6 = fdnIdx[6], i7 = fdnIdx[7];
		float lp0 = fdnLp[0], lp1 = fdnLp[1], lp2 = fdnLp[2], lp3 = fdnLp[3];
		float lp4 = fdnLp[4], lp5 = fdnLp[5], lp6 = fdnLp[6], lp7 = fdnLp[7];
		float g0 = fdnGain[0], g1 = fdnGain[1], g2 = fdnGain[2], g3 = fdnGain[3];
		float g4 = fdnGain[4], g5 = fdnGain[5], g6 = fdnGain[6], g7 = fdnGain[7];

		float d = damp;
		float invD = invDamp;
		float pt = postTone;
		float invPt = invPostTone;
		float llv = lastLeftValue;
		float lrv = lastRightValue;
		float amt = famount;
		float invAmt = 1.0f - amt;
		float[] outL0 = out1.block[0];
		float[] outR0 = out2.block[0];
		float tailPeak = 0.0f;

		int s = 0;
		while (s < blockSize) {
			int rem = blockSize - s;
			int r = l0 - i0; if (r < rem) rem = r;
			r = l1 - i1; if (r < rem) rem = r;
			r = l2 - i2; if (r < rem) rem = r;
			r = l3 - i3; if (r < rem) rem = r;
			r = l4 - i4; if (r < rem) rem = r;
			r = l5 - i5; if (r < rem) rem = r;
			r = l6 - i6; if (r < rem) rem = r;
			r = l7 - i7; if (r < rem) rem = r;
			int end = s + rem;

			for (; s < end; s++) {
				float dL = diffL[s];
				float dR = diffR[s];

				lp0 = lp0 * d + b0[i0] * invD; float f0 = lp0 * g0;
				lp1 = lp1 * d + b1[i1] * invD; float f1 = lp1 * g1;
				lp2 = lp2 * d + b2[i2] * invD; float f2 = lp2 * g2;
				lp3 = lp3 * d + b3[i3] * invD; float f3 = lp3 * g3;
				lp4 = lp4 * d + b4[i4] * invD; float f4 = lp4 * g4;
				lp5 = lp5 * d + b5[i5] * invD; float f5 = lp5 * g5;
				lp6 = lp6 * d + b6[i6] * invD; float f6 = lp6 * g6;
				lp7 = lp7 * d + b7[i7] * invD; float f7 = lp7 * g7;

				float sum = (f0 + f1 + f2 + f3 + f4 + f5 + f6 + f7) * 0.25f;

				b0[i0++] =  dL + (sum - f0);
				b1[i1++] =  dR + (sum - f1);
				b2[i2++] = -dL + (sum - f2);
				b3[i3++] = -dR + (sum - f3);
				b4[i4++] =  dL + (sum - f4);
				b5[i5++] =  dR + (sum - f5);
				b6[i6++] = -dL + (sum - f6);
				b7[i7++] = -dR + (sum - f7);

				float revL = (lp0 + lp2 - lp4 - lp6) * 0.5f;
				float revR = (lp1 + lp3 - lp5 - lp7) * 0.5f;

				llv = llv * pt + revL * invPt;
				lrv = lrv * pt + revR * invPt;

				outL0[s] = invAmt * mL[s] + amt * llv;
				outR0[s] = invAmt * mR[s] + amt * lrv;

				if (inputSilent) {
					float mag = (llv < 0.0f ? -llv : llv) + (lrv < 0.0f ? -lrv : lrv) + (sum < 0.0f ? -sum : sum);
					if (mag > tailPeak) {
						tailPeak = mag;
					}
				}
			}

			if (i0 == l0) i0 = 0;
			if (i1 == l1) i1 = 0;
			if (i2 == l2) i2 = 0;
			if (i3 == l3) i3 = 0;
			if (i4 == l4) i4 = 0;
			if (i5 == l5) i5 = 0;
			if (i6 == l6) i6 = 0;
			if (i7 == l7) i7 = 0;
		}

		fdnIdx[0] = i0; fdnIdx[1] = i1; fdnIdx[2] = i2; fdnIdx[3] = i3;
		fdnIdx[4] = i4; fdnIdx[5] = i5; fdnIdx[6] = i6; fdnIdx[7] = i7;
		fdnLp[0] = flushDenormal(lp0); fdnLp[1] = flushDenormal(lp1);
		fdnLp[2] = flushDenormal(lp2); fdnLp[3] = flushDenormal(lp3);
		fdnLp[4] = flushDenormal(lp4); fdnLp[5] = flushDenormal(lp5);
		fdnLp[6] = flushDenormal(lp6); fdnLp[7] = flushDenormal(lp7);
		lastLeftValue = flushDenormal(llv);
		lastRightValue = flushDenormal(lrv);

		out1.value[0] = outL0[blockSize - 1];
		out2.value[0] = outR0[blockSize - 1];
		out1.voiceSilent[0] = false;
		out2.voiceSilent[0] = false;

		if (inputSilent) {
			if (tailPeak < TAIL_SILENCE_THRESHOLD) {
				silentTailSamples += blockSize;
				if (silentTailSamples >= maxTailSilenceSamples) {
					clearReverbState();
				}
			} else {
				silentTailSamples = 0;
			}
		}
	}

	@Override
	public void updateCC(int cc, double value) {
		if (amountCC.cc == cc) {
			amount = amountCC.range(value);
		}
		if (depthCC.cc == cc) {
			double v = depthCC.range(value);
			depth = v * v;
		}
		if (toneCC.cc == cc) {
			tone = 1.0 - toneCC.range(value);
		}
	}

}
