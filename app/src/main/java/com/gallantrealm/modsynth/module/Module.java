package com.gallantrealm.modsynth.module;

import java.io.Serializable;
import java.util.Arrays;
import com.gallantrealm.modsynth.Instrument;

public abstract class Module implements Serializable {
	private static final long serialVersionUID = 1L;
	public static final float C0 = 16.352f;
	public static final int NOTES_PER_VOLT = 100;   // NOTE: don't change this unless you provide a new option!!

	static final float[] zeros = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
	static final float[] ones = {1, 1, 1, 1, 1, 1, 1, 1, 1, 1};
	static final float[] big = {1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000, 1000};
	static final float[] small = {-1000, -1000, -1000, -1000, -1000, -1000, -1000, -1000, -1000, -1000};

	public int iconId;
	public float xPosition;
	public float yPosition;

	public transient int sampleRate = 22050;
	public transient boolean isSelected;
	public transient Object viewer;    // Object to avoid a dependency on the viewer (for VST).  Cast it when needed
	public transient boolean dirty;
	public transient int predecessorCount;
	public transient int stringifyId;
	
	public transient double min;
	public transient double max;
	public transient double lastmin;
	public transient double lastmax;

	public static final class Link implements Serializable {
		private static final long serialVersionUID = 1L;

		public Module module;
		public int outputN;

		public transient float[] value;
		public transient float[][] block;
		public transient boolean[] voiceSilent;
		public transient float[] filledValue;

		public Link(Module module, int outputN) {
			this.module = module;
			this.outputN = outputN;
		}

		public void initializeBuffers(int voices, int blockSize) {
			value = new float[voices];
			block = new float[voices][blockSize];
			voiceSilent = new boolean[voices];
			Arrays.fill(voiceSilent, true);
			filledValue = new float[voices];
			Arrays.fill(filledValue, Float.NaN);
		}

		public void clearVoiceBlock(int voice, int blockSize) {
			if (!voiceSilent[voice]) {
				float[] buf = block[voice];
				for (int s = 0; s < blockSize; s++) {
					buf[s] = 0.0f;
				}
				value[voice] = 0.0f;
				filledValue[voice] = 0.0f;
				voiceSilent[voice] = true;
			}
		}

		public void syncBlockFromValue(int voices, int blockSize) {
			for (int voice = 0; voice < voices; voice++) {
				float v = value[voice];
				if (v == 0.0f) {
					if (!voiceSilent[voice]) {
						float[] buf = block[voice];
						for (int s = 0; s < blockSize; s++) {
							buf[s] = 0.0f;
						}
						voiceSilent[voice] = true;
					}
					filledValue[voice] = 0.0f;
				} else if (filledValue[voice] != v) {
					float[] buf = block[voice];
					for (int s = 0; s < blockSize; s++) {
						buf[s] = v;
					}
					filledValue[voice] = v;
					voiceSilent[voice] = false;
				}
			}
		}

		public void syncValueFromBlock(int voices, int blockSize) {
			int last = blockSize - 1;
			for (int voice = 0; voice < voices; voice++) {
				value[voice] = voiceSilent[voice] ? 0.0f : block[voice][last];
			}
		}

		public String toString() {
			return "" + module.stringifyId + ":" + outputN;
		}
	}

	public Link input1;
	public Link input2;
	public Link input3;
	public Link input4; // not used anymore
	public boolean modLinks = true;
	public Link mod1;
	public Link mod2;
	public Link output1 = new Link(this, 1);
	public Link output2 = new Link(this, 2);
	public Link output3 = new Link(this, 3);

	public Module() {
	}

	public final boolean isOnModule(float x, float y) {
		if (x >= xPosition - 10 && x <= xPosition + 10 + getWidth()) {
			if (y >= yPosition - 10 && y <= yPosition + 10 + getHeight()) {
				return true;
			}
		}
		return false;
	}

	public float getHeight() {
		return 100; // + Math.max(50 * Math.max(0, getOutputCount() - 2), 50 * Math.max(0, getInputCount() - 3));
	}

	public float getWidth() {
		return 100;
	}
	
	public String getInputName(int n) {
		return "";
	}
	
	public String getOutputName(int n) {
		return "";
	}
	
	public String getModName(int n) {
		return "";
	}

	public final float getInputX(int n) {
		return xPosition;
	}

	public final float getInputY(int n) {
		return yPosition + getHeight() / getInputCount() * (n + 0.5f);
	}

	public final float getModX(int n) {
		if (n == 0) { // the control input bottom
			return xPosition + getWidth() / 2;
		} else { // the control input top
			return xPosition + getWidth() / 2;
		}
	}

	public final float getModY(int n) {
		if (n == 0) { // the control input bottom
			return yPosition + getHeight();
		} else { // the control input top
			return yPosition;
		}
	}

	public final float getOutputX(int n) {
		return xPosition + getWidth();
	}

	public final float getOutputY(int n) {
		return yPosition + getHeight() / getOutputCount() * (n + 0.5f);
	}

	public Object getViewer(Instrument instrument) {
		if (viewer == null) {
			try {
				Class viewerClass = getClass().getClassLoader().loadClass("com.gallantrealm.modsynth.viewer." + getClass().getSimpleName() + "Viewer");
				viewer = viewerClass.getConstructor(Module.class, Instrument.class).newInstance(this, instrument);
			} catch (Exception e) {
				e.printStackTrace();
			}
		}
		return viewer;
	}

	public abstract int getInputCount();

	public abstract int getModCount();

	public abstract int getOutputCount();

	/**
	 * Links an input of this module to an output of another module.
	 * 
	 * @param inputN
	 *            the input, starting at 1, or mod input, starting at -1
	 * @param desiredOutput
	 *            the link object at the output of another module.
	 */
	public void link(int inputN, Link desiredOutput) {
		if (inputN == 1) {
			input1 = desiredOutput;
		} else if (inputN == 2) {
			input2 = desiredOutput;
		} else if (inputN == 3) {
			input3 = desiredOutput;
		} else if (inputN == 4) {
			input4 = desiredOutput;
		} else if (inputN == -1) {
			mod1 = desiredOutput;
		} else if (inputN == -2) {
			mod2 = desiredOutput;
		}
	}

	public String toString() {
		return this.getClass().getSimpleName();
	}

	public int getRequiredVoices() {
		return 1;
	}

	/**
	 * Pre-allocates per-voice buffers needed for up to {@code activeVoices} voices
	 * off the audio rendering thread.
	 */
	public void prepareVoices(int activeVoices) {
	}

	public static int getBlockSize(int sampleRate) {
		return (sampleRate > 0) ? Math.max(1, sampleRate / Instrument.ENVELOPE_RATE) : 1;
	}

	private static final float INV_2_24 = 1.0f / (1 << 24);
	protected transient int rngState;

	protected final void seedRandom() {
		int seed = System.identityHashCode(this) ^ (int) System.nanoTime();
		rngState = (seed != 0) ? seed : 0x6D2B79F5;
	}

	protected final float nextRandomFloat() {
		int x = rngState;
		if (x == 0) {
			x = 0x6D2B79F5;
		}
		x ^= x << 13;
		x ^= x >>> 17;
		x ^= x << 5;
		rngState = x;
		return (x >>> 8) * INV_2_24;
	}

	public void initialize(int voices, int sampleRate) {
		this.sampleRate = sampleRate;
		seedRandom();
		if (!modLinks) {
			mod1 = input2;
			mod2 = input4;
			input2 = input3;
			input3 = null;
			input4 = null;
			modLinks = true;
		}
		if (output3 == null) {
			output3 = new Link(this, 3);
		}
		int blockSize = getBlockSize(sampleRate);
		for (int i = 0; i < getOutputCount(); i++) {
			Link link = getOutput(i);
			if (link != null) {
				link.initializeBuffers(voices, blockSize);
			}
		}
	}
	
	/**
	 * Subclasses can implement this to cleanup anything if necessary
	 */
	public void  terminate() {
	}
	
	public Link getInput(int i) {
		if (i == 0) {
			return input1;
		} else if (i == 1) {
			return input2;
		} else if (i == 2) {
			return input3;
		}
		return null;
	}

	public Link getOutput(int i) {
		if (i == 0) {
			return output1;
		} else if (i == 1) {
			return output2;
		} else if (i == 2) {
			return output3;
		}
		return null;
	}

	public boolean requiresUpgrade() {
		return false;
	}

	public abstract void doEnvelope(int voice);

	public abstract void doSynthesis(int startVoice, int endVoice);

	/**
	 * Block-based synthesis across {@code blockSize} samples for voices {@code [startVoice, endVoice]}.
	 * Subclasses override this for tight, cache-friendly per-block inner loops.
	 */
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		int inCount = getInputCount();
		int outCount = getOutputCount();
		for (int s = 0; s < blockSize; s++) {
			for (int i = 0; i < inCount; i++) {
				Link in = getInput(i);
				if (in != null) {
					for (int v = startVoice; v <= endVoice; v++) {
						in.value[v] = in.block[v][s];
					}
				}
			}
			if (mod1 != null) {
				for (int v = startVoice; v <= endVoice; v++) {
					mod1.value[v] = mod1.block[v][s];
				}
			}
			if (mod2 != null) {
				for (int v = startVoice; v <= endVoice; v++) {
					mod2.value[v] = mod2.block[v][s];
				}
			}
			doSynthesis(startVoice, endVoice);
			for (int o = 0; o < outCount; o++) {
				Link out = getOutput(o);
				if (out != null) {
					for (int v = startVoice; v <= endVoice; v++) {
						out.block[v][s] = out.value[v];
						out.voiceSilent[v] = false;
					}
				}
			}
		}
	}
	
	/**
	 * Allows optimization to avoid calling doSynthesis.
	 */
	public boolean doesSynthesis() {
		return true;
	}

	public boolean doesEnvelope() {
		return true;
	}

	// pitch is represented as the piano key number (C0 being zero)
	public final float pitchToFrequency(float pitch) {
		float note = pitch * NOTES_PER_VOLT;
		return (float)Math.pow(2, note / 12) * C0;
	}

	private static final float INV_LN2 = (float) (1.0 / Math.log(2.0));
	private static final float INV_C0 = 1.0f / C0;

	public final float frequencyToPitch(float frequency) {
		float note = 12.0f * (float) Math.log(frequency * INV_C0) * INV_LN2;
		return note / NOTES_PER_VOLT;
	}
	
	// cutoff (filters) is the piano key number divided by 96
	public final float cutoffToFrequency(float cutoff) {
		double note = cutoff * NOTES_PER_VOLT;
		return (float)Math.pow(2, note / 12) * C0;
	}

	/**
	 * Override in modules to respond to changes in MIDI controls.
	 * 
	 * @param cc
	 * @param value
	 */
	public void updateCC(int cc, double value) {
	}
	
	/**
	 * Return true if the module is generating sound such that the sound engine shouldn't quiese
	 */
	public boolean isSounding() {
		return false;
	}

	/**
	 * Override in modules to handle midi clock notifications
	 */
	public void midiClock() {
	}
	
}
