package com.gallantrealm.modsynth.module;

public class Amp extends Module {
	private static final long serialVersionUID = 1L;

	public double overdrive = 0.0;
	public double volume = 1.0;
	public double tone = Math.sqrt(0.5);
	public double modulation = 1.0; // unused
	public CC volumeCC;
	public CC toneCC;
	public CC overdriveCC;
	public boolean distortion;
	public CC distortionCC;

	private transient float tone2;
	private transient float[] smoothAmp;
	private transient float[] lastFilteredValue;
	private transient float[] distSum;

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
		return "Gain";
	}

	@Override
	public String getOutputName(int n) {
		return "Out";
	}

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		lastFilteredValue = new float[voices];
		smoothAmp = new float[voices];
		distSum = new float[getBlockSize(sampleRate)];
		if (volumeCC == null) {
			volumeCC = new CC();
		}
		if (toneCC == null) {
			toneCC = new CC();
		}
		if (overdriveCC == null) {
			overdriveCC = new CC();
		}
		if (distortionCC == null) {
			distortionCC = new CC();
		}
		distortionCC.setRangeLimits(0, 1);
		lastTone = tone;
		tone2 = Math.min((float) Math.sqrt(tone), 0.99f);
		fvolume = (float) (volume * (overdrive + 1.0));
	}

	private transient float fvolume;
	private transient double lastTone = Double.NaN;

	@Override
	public void doEnvelope(int voice) {
		if (voice == 0) {
			double currentTone = tone;
			if (currentTone != lastTone) {
				lastTone = currentTone;
				tone2 = Math.min((float) Math.sqrt(currentTone), 0.99f);
			}
			fvolume = (float) (volume * (overdrive + 1.0));
		}
	}

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		if (input1 == null) {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				output1.value[voice] = 0.0f;
			}
		} else if (mod1 == null) {
			if (tone2 > 0 && !distortion) {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					float value = fvolume * input1.value[voice];
					value = lastFilteredValue[voice] * tone2 + value * (1.0f - tone2);
					lastFilteredValue[voice] = value;
					output1.value[voice] = value;
				}
			} else {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					float value = fvolume * input1.value[voice];
					output1.value[voice] = value;
				}
			}
		} else {
			if (tone2 > 0 && !distortion) {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					float amp = 0.9f * smoothAmp[voice] + 0.1f * mod1.value[voice];
					smoothAmp[voice] = amp;
					float value = fvolume * input1.value[voice] * amp;
					value = lastFilteredValue[voice] * tone2 + value * (1.0f - tone2);
					lastFilteredValue[voice] = value;
					output1.value[voice] = value;
				}
			} else {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					float amp = 0.9f * smoothAmp[voice] + 0.1f * mod1.value[voice];
					smoothAmp[voice] = amp;
					float value = fvolume * input1.value[voice] * amp;
					output1.value[voice] = value;
				}
			}
		}
		if (distortion) {
			float v = 0;
			for (int voice = startVoice; voice <= endVoice; voice++) {
				v += output1.value[voice];
				output1.value[voice] = 0;
			}
			if (tone2 > 0) {
				v = lastFilteredValue[0] * tone2 + v * (1.0f - tone2);
				lastFilteredValue[0] = v;
			}
			if (v > 0.5) {
				output1.value[0] = v / (v + 0.5f);
			} else if (v < -0.5) {
				v = -v;
				v = v / (v + 0.5f);
				output1.value[0] = -v;
			} else {
				output1.value[0] = v;
			}
		}
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		Link in1 = input1;
		Link m1 = mod1;
		Link out1 = output1;
		float fvol = fvolume;
		float t2 = tone2;
		float invT2 = 1.0f - t2;

		if (!distortion) {
			if (in1 == null) {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					out1.clearVoiceBlock(voice, blockSize);
				}
				return;
			}
			if (m1 == null) {
				if (t2 > 0) {
					for (int voice = startVoice; voice <= endVoice; voice++) {
						float lfv = lastFilteredValue[voice];
						if (in1.voiceSilent[voice] && Math.abs(lfv) < 1e-7f) {
							lastFilteredValue[voice] = 0.0f;
							out1.clearVoiceBlock(voice, blockSize);
							continue;
						}
						float[] in = in1.block[voice];
						float[] out = out1.block[voice];
						for (int s = 0; s < blockSize; s++) {
							float value = fvol * in[s];
							lfv = lfv * t2 + value * invT2;
							out[s] = lfv;
						}
						lastFilteredValue[voice] = lfv;
						out1.voiceSilent[voice] = false;
					}
				} else {
					for (int voice = startVoice; voice <= endVoice; voice++) {
						if (in1.voiceSilent[voice]) {
							out1.clearVoiceBlock(voice, blockSize);
							continue;
						}
						float[] in = in1.block[voice];
						float[] out = out1.block[voice];
						for (int s = 0; s < blockSize; s++) {
							out[s] = fvol * in[s];
						}
						out1.voiceSilent[voice] = false;
					}
				}
			} else {
				if (t2 > 0) {
					for (int voice = startVoice; voice <= endVoice; voice++) {
						float amp = smoothAmp[voice];
						float lfv = lastFilteredValue[voice];
						if (m1.voiceSilent[voice] && Math.abs(amp) < 1e-7f && Math.abs(lfv) < 1e-7f) {
							smoothAmp[voice] = 0.0f;
							lastFilteredValue[voice] = 0.0f;
							out1.clearVoiceBlock(voice, blockSize);
							continue;
						}
						float[] in = in1.block[voice];
						float[] mod = m1.block[voice];
						float[] out = out1.block[voice];
						for (int s = 0; s < blockSize; s++) {
							amp = 0.9f * amp + 0.1f * mod[s];
							float value = fvol * in[s] * amp;
							lfv = lfv * t2 + value * invT2;
							out[s] = lfv;
						}
						smoothAmp[voice] = amp;
						lastFilteredValue[voice] = lfv;
						out1.voiceSilent[voice] = false;
					}
				} else {
					for (int voice = startVoice; voice <= endVoice; voice++) {
						float amp = smoothAmp[voice];
						if (m1.voiceSilent[voice] && Math.abs(amp) < 1e-7f) {
							smoothAmp[voice] = 0.0f;
							out1.clearVoiceBlock(voice, blockSize);
							continue;
						}
						if (in1.voiceSilent[voice]) {
							float[] mod = m1.block[voice];
							for (int s = 0; s < blockSize; s++) {
								amp = 0.9f * amp + 0.1f * mod[s];
							}
							smoothAmp[voice] = amp;
							out1.clearVoiceBlock(voice, blockSize);
							continue;
						}
						float[] in = in1.block[voice];
						float[] mod = m1.block[voice];
						float[] out = out1.block[voice];
						for (int s = 0; s < blockSize; s++) {
							amp = 0.9f * amp + 0.1f * mod[s];
							out[s] = fvol * in[s] * amp;
						}
						smoothAmp[voice] = amp;
						out1.voiceSilent[voice] = false;
					}
				}
			}
			return;
		}

		// Distortion path: sum all voices into voice 0, apply tone filter & soft clipping
		float[] sum = distSum;
		for (int s = 0; s < blockSize; s++) {
			sum[s] = 0.0f;
		}
		if (in1 != null) {
			if (m1 == null) {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					if (voice > 0) {
						out1.clearVoiceBlock(voice, blockSize);
					}
					if (!in1.voiceSilent[voice]) {
						float[] in = in1.block[voice];
						for (int s = 0; s < blockSize; s++) {
							sum[s] += fvol * in[s];
						}
					}
				}
			} else {
				for (int voice = startVoice; voice <= endVoice; voice++) {
					if (voice > 0) {
						out1.clearVoiceBlock(voice, blockSize);
					}
					float amp = smoothAmp[voice];
					if (m1.voiceSilent[voice] && Math.abs(amp) < 1e-7f) {
						smoothAmp[voice] = 0.0f;
						continue;
					}
					float[] in = in1.block[voice];
					float[] mod = m1.block[voice];
					if (in1.voiceSilent[voice]) {
						for (int s = 0; s < blockSize; s++) {
							amp = 0.9f * amp + 0.1f * mod[s];
						}
					} else {
						for (int s = 0; s < blockSize; s++) {
							amp = 0.9f * amp + 0.1f * mod[s];
							sum[s] += fvol * in[s] * amp;
						}
					}
					smoothAmp[voice] = amp;
				}
			}
		} else {
			for (int voice = startVoice; voice <= endVoice; voice++) {
				if (voice > 0) {
					out1.clearVoiceBlock(voice, blockSize);
				}
			}
		}

		float[] out0 = out1.block[0];
		float lfv0 = lastFilteredValue[0];
		if (t2 > 0) {
			for (int s = 0; s < blockSize; s++) {
				float v = lfv0 * t2 + sum[s] * invT2;
				lfv0 = v;
				if (v > 0.5f) {
					out0[s] = v / (v + 0.5f);
				} else if (v < -0.5f) {
					v = -v;
					out0[s] = -(v / (v + 0.5f));
				} else {
					out0[s] = v;
				}
			}
			lastFilteredValue[0] = lfv0;
		} else {
			for (int s = 0; s < blockSize; s++) {
				float v = sum[s];
				if (v > 0.5f) {
					out0[s] = v / (v + 0.5f);
				} else if (v < -0.5f) {
					v = -v;
					out0[s] = -(v / (v + 0.5f));
				} else {
					out0[s] = v;
				}
			}
		}
		out1.voiceSilent[0] = false;
	}

	@Override
	public void updateCC(int cc, double value) {
		if (volumeCC.cc == cc) {
			volume = volumeCC.range(value);
		}
		if (toneCC.cc == cc) {
			tone = 1.0 - Math.sqrt(toneCC.range(value));
		}
		if (overdriveCC.cc == cc) {
			overdrive = 10.0 * overdriveCC.range(value);
		}
		if (distortionCC.cc == cc) {
			distortion = distortionCC.range(value) < 0.5 ? false : true;
		}
	}

}
