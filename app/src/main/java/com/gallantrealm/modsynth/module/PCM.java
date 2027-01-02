package com.gallantrealm.modsynth.module;

import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import com.gallantrealm.modsynth.AssetLoader;
import com.gallantrealm.modsynth.BiQuadraticFilter;
import com.gallantrealm.modsynth.ClientModel;
import com.gallantrealm.modsynth.Instrument;
import jp.kshoji.com.sun.media.sound.ModelByteBuffer;
import jp.kshoji.com.sun.media.sound.SF2GlobalRegion;
import jp.kshoji.com.sun.media.sound.SF2Layer;
import jp.kshoji.com.sun.media.sound.SF2LayerRegion;
import jp.kshoji.com.sun.media.sound.SF2Region;
import jp.kshoji.com.sun.media.sound.SF2Sample;
import jp.kshoji.com.sun.media.sound.SF2Soundbank;
import uk.co.labbookpages.WavFile;

public class PCM extends Module {
	private static final long serialVersionUID = 1L;

	static final double K64 = 65536;
	static final double BUTTERWORTH_Q = 1.0 / Math.sqrt(2.0);
	static final float DEFAULT_FILTER_FC_CENTS = 13500.0f;
	static final float MIN_FILTER_FC_CENTS = 1500.0f;

	static float sustainToLinear(float sustainCentibels) {
		if (sustainCentibels <= 0.0f) {
			return 1.0f;
		}
		if (sustainCentibels >= 1000.0f) {
			return 0.0f;
		}
		return (float) Math.pow(10.0, -sustainCentibels / 200.0);
	}

	static float filterFcToHz(float fcCents) {
		if (fcCents >= DEFAULT_FILTER_FC_CENTS) {
			return 0.0f;
		}
		return (float) (8.176 * Math.pow(2.0, Math.max(MIN_FILTER_FC_CENTS, fcCents) / 1200.0));
	}

	public boolean loop;
	public double duty = 0.5;
	public int octave = 0;
	public int pitch = 0;
	public double detune = 0.0;
	public String sampleName;
	public int loopStart;
	public int loopEnd;
	public int patchNum; // for sf2 files with multiple instruments
	public boolean new1 = true;
	public CC octaveCC;
	public CC pitchCC;
	public CC detuneCC;

	public PCM() {
	}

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
		return 2;
	}

	@Override
	public String getInputName(int n) {
		return "Pitch";
	}

	@Override
	public String getModName(int n) {
		return "Gate";
	}

	@Override
	public String getOutputName(int n) {
		if (n == 0) {
			return "Out L";
		} else {
			return "Out R";
		}
	}

	private static short[] extractShortArray(ShortBuffer buffer) {
		if (buffer == null) {
			return null;
		}
		if (buffer.hasArray() && buffer.arrayOffset() == 0 && buffer.limit() == buffer.array().length) {
			return buffer.array();
		}
		buffer.rewind();
		int len = buffer.remaining();
		short[] array = new short[len];
		if (len > 0) {
			buffer.get(array);
		}
		return array;
	}

	public static class Sample {
		public int noteOffset;
		private final short[] sarray;
		private ModelByteBuffer modelByteBuffer;
		public int sampleRate;
		public int mode;
		public long startLoopOffset;
		public long endLoopOffset;
		public double tune;
		public float attack;
		public float decay;
		public float sustain;
		public float release;
		public float filterFc;
		public Sample(int noteOffset, short[] sarray, int sampleRate, int mode, long startLoopOffset, long endLoopOffset, double tune) {
			this(noteOffset, sarray, sampleRate, mode, startLoopOffset, endLoopOffset, tune, 0.0f, 0.0f, 1.0f, 1000.0f);
		}
		public Sample(int noteOffset, short[] sarray, int sampleRate, int mode, long startLoopOffset, long endLoopOffset, double tune, float attack, float decay, float sustain, float release) {
			this.noteOffset = noteOffset;
			this.sarray = sarray;
			this.sampleRate = sampleRate;
			this.mode = mode;
			this.startLoopOffset = startLoopOffset << 16;
			this.endLoopOffset = endLoopOffset << 16;
			this.tune = tune;
			this.attack = attack;
			this.decay = decay;
			this.sustain = sustain;
			this.release = release;
		}
		public Sample(int noteOffset, ShortBuffer sbuffer, ModelByteBuffer modelByteBuffer, int sampleRate, int mode, long startLoopOffset, long endLoopOffset, double tune, float attack, float decay, float sustain, float release) {
			this(noteOffset, extractShortArray(sbuffer), sampleRate, mode, startLoopOffset, endLoopOffset, tune, attack, decay, sustain, release);
			this.modelByteBuffer = modelByteBuffer;
		}
		public short[] getData() {
			return sarray;
		}
	}

	public static class Note {
		public Sample sampleL;
		public Sample sampleR;
	}

	public transient String[] patchNames;
	public transient Note[] notes;
	public transient Sample[] voiceSampleL;
	public transient Sample[] voiceSampleR;
	public transient float[] pcmTune;
	public transient short[][] voiceArrayL;
	public transient short[][] voiceArrayR;

	transient long[] fp_freqL;
	transient long[] fp_phaseL;
	transient long[] fp_freqR;
	transient long[] fp_phaseR;
	transient float[] volume;
	transient double[] lastGate;
	transient boolean[] playing;
	transient boolean[] attacking;
	transient boolean[] sustaining;
	transient float[] lastPitch;
	transient BiQuadraticFilter[] filterL;
	transient BiQuadraticFilter[] filterR;
	transient float[] lastFilterFcL;
	transient float[] lastFilterFcR;

	@Override
	public boolean requiresUpgrade() {
		return !new1;
	}

	@Override
	public void initialize(int voices, int sampleRate) {
		super.initialize(voices, sampleRate);
		voiceSampleL = new Sample[voices];
		voiceSampleR = new Sample[voices];
		voiceArrayL = new short[voices][];
		voiceArrayR = new short[voices][];
		fp_freqL = new long[voices];
		fp_phaseL = new long[voices];
		fp_freqR = new long[voices];
		fp_phaseR = new long[voices];
		volume = new float[voices];
		lastGate = new double[voices];
		playing = new boolean[voices];
		attacking = new boolean[voices];
		sustaining = new boolean[voices];
		pcmTune = new float[voices];
		lastPitch = new float[voices];
		filterL = new BiQuadraticFilter[voices];
		filterR = new BiQuadraticFilter[voices];
		lastFilterFcL = new float[voices];
		lastFilterFcR = new float[voices];
		for (int v = 0; v < voices; v++) {
			lastPitch[v] = -1000;
			filterL[v] = new BiQuadraticFilter(BiQuadraticFilter.Type.LOWPASS, 1000, sampleRate, BUTTERWORTH_Q);
			filterR[v] = new BiQuadraticFilter(BiQuadraticFilter.Type.LOWPASS, 1000, sampleRate, BUTTERWORTH_Q);
			lastFilterFcL[v] = Float.NaN;
			lastFilterFcR[v] = Float.NaN;
		}
		new1 = true;
		if (octaveCC == null) {
			octaveCC = new CC();
		}
		if (pitchCC == null) {
			pitchCC = new CC();
		}
		if (detuneCC == null) {
			detuneCC = new CC();
		}
		try {
			loadSample();
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public void terminate() {
		unloadBuffers();
	}

	private void unloadBuffers() {
		if (notes != null) {
			try {
				for (Note note : notes) {
					if (note == null) {
						continue;
					}
					if (note.sampleL != null && note.sampleL.modelByteBuffer != null) {
						try {
							note.sampleL.modelByteBuffer.unload();
						} catch (Throwable e) {
							// this fails on more recent Android versions, so ignore
						}
						note.sampleL.modelByteBuffer = null;
					}
					if (note.sampleR != null && note.sampleR.modelByteBuffer != null) {
						try {
							note.sampleR.modelByteBuffer.unload();
						} catch (Throwable e) {
							// this fails on more recent Android versions, so ignore
						}
						note.sampleR.modelByteBuffer = null;
					}
				}
			} catch (Exception e) {
			}
		}
	}

	private File createFileFromInputStream(InputStream inputStream) {
		try {
			File f = File.createTempFile("temp", ".sf2");
			f.deleteOnExit();
			OutputStream outputStream = new FileOutputStream(f);
			byte buffer[] = new byte[1024];
			int length = 0;
			while ((length = inputStream.read(buffer)) > 0) {
				outputStream.write(buffer, 0, length);
			}
			outputStream.close();
			inputStream.close();
			return f;
		} catch (IOException e) {
			// Logging exception
		}
		return null;
	}

	public void loadSample() throws Exception {
		unloadBuffers();
		notes = new Note[128];
		patchNames = new String[0];
		for (int i = 0; i < lastPitch.length; i++) { // need to reset so doEnvelope will pick up new samples
			lastPitch[i] = -1000;
		}
		if (sampleName != null) {
			if (sampleName.toLowerCase().endsWith(".sf2")) { // SOUNDFONT

				String sampleUriName = trimName(sampleName);
				if (sampleUriName.equals("BuiltIn.sf2")) {
					sampleUriName = "android.resource://com.gallantrealm.modsynth/raw/builtin";
				}

				// NOTE: In some SF2 editors, layers are referred to as Instruments, and instruments are referred to as Patches.

				System.out.println("Soundfont file is " + sampleUriName + "  patch is "+patchNum);

				ContentResolver resolver = ClientModel.getClientModel().getContext().getApplicationContext().getContentResolver();
				AssetFileDescriptor afd = resolver.openAssetFileDescriptor(Uri.parse(sampleUriName), "r");
				File file = createFileFromInputStream(afd.createInputStream());
				SF2Soundbank sf = new SF2Soundbank(file);
				System.out.println("There are " + sf.getInstruments().length + " instruments, " + sf.getLayers().length + " layers, " + sf.getSamples().length + " samples, " + sf.getResources().length + " resources");
				patchNames = new String[sf.getLayers().length];
				for (int i = 0; i < sf.getLayers().length; i++) {
					patchNames[i] = sf.getLayers()[i].getName();
				}
				if (patchNum > sf.getLayers().length) {
					patchNum = 0;
				}
				SF2Layer layer = sf.getLayers()[patchNum];
				System.out.println("Layer " + layer.getName() + " is selected.");
				SF2GlobalRegion globalRegion = layer.getGlobalRegion();
				if (globalRegion != null) {
					System.out.println("Layer has global region: " + globalRegion.getGenerators());
				}
				List<SF2LayerRegion> regions = layer.getRegions();
				System.out.println("Layer has " + regions.size() + " regions.");
				IdentityHashMap<ModelByteBuffer, short[]> loadedBuffers = new IdentityHashMap<>();
				try {
					for (SF2LayerRegion region : regions) {
						SF2Sample sample = region.getSample();
						int originalKey = sample.getOriginalPitch() > 127 ? 60 : sample.getOriginalPitch();
						int startLoopOffset = (int) sample.getStartLoop();
						int endLoopOffset = (int) sample.getEndLoop();
						int startKey = 0;
						int endKey = 127;
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_OVERRIDINGROOTKEY)) {
							originalKey = region.getGenerators().get(SF2LayerRegion.GENERATOR_OVERRIDINGROOTKEY);
							// region.getGenerators().remove(SF2LayerRegion.GENERATOR_OVERRIDINGROOTKEY);
						}
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_KEYRANGE)) {
							startKey = (region.getGenerators().get(SF2LayerRegion.GENERATOR_KEYRANGE) & 0xFF00) >> 8;
							endKey = (region.getGenerators().get(SF2LayerRegion.GENERATOR_KEYRANGE) & 0xFF);
							if (startKey > endKey) {
								int t = endKey;
								endKey = startKey;
								startKey = t;
							}
							// region.getGenerators().remove(SF2LayerRegion.GENERATOR_KEYRANGE);
						}
						int pan = 0;
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_PAN)) {
							pan = region.getGenerators().get(SF2LayerRegion.GENERATOR_PAN);
							// region.getGenerators().remove(SF2LayerRegion.GENERATOR_PAN);
						}
						double tune = 0.0;
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_COARSETUNE)) {
							tune += region.getGenerators().get(SF2LayerRegion.GENERATOR_COARSETUNE) / 12.0;
							// region.getGenerators().remove(SF2LayerRegion.GENERATOR_COARSETUNE);
						}
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_FINETUNE)) {
							tune += region.getGenerators().get(SF2LayerRegion.GENERATOR_FINETUNE) / 12.0 / 100.0;
							// region.getGenerators().remove(SF2LayerRegion.GENERATOR_FINETUNE);
						}
						int mode = 0;
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_SAMPLEMODES)) {
							mode = region.getGenerators().get(SF2LayerRegion.GENERATOR_SAMPLEMODES) & 0x01; // only last 2 bits used, last bit indicates loop
//							region.getGenerators().remove(SF2LayerRegion.GENERATOR_SAMPLEMODES);
						} else {
							if (globalRegion != null) {
								if (globalRegion.getGenerators().containsKey(SF2Region.GENERATOR_SAMPLEMODES)) {
									mode = globalRegion.getGenerators().get(SF2Region.GENERATOR_SAMPLEMODES) & 0x01;
								}
							}
						}
						float attack = 0;
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_ATTACKVOLENV)) {
							attack = region.getGenerators().get(SF2LayerRegion.GENERATOR_ATTACKVOLENV);
						} else if (globalRegion != null && globalRegion.getGenerators().containsKey(SF2Region.GENERATOR_ATTACKVOLENV)) {
							attack = globalRegion.getGenerators().get(SF2Region.GENERATOR_ATTACKVOLENV);
						}
						attack = (float) Math.pow(2, attack / 1200);
						float decay = 0;
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_DECAYVOLENV)) {
							decay = region.getGenerators().get(SF2LayerRegion.GENERATOR_DECAYVOLENV);
						} else if (globalRegion != null && globalRegion.getGenerators().containsKey(SF2Region.GENERATOR_DECAYVOLENV)) {
							decay = globalRegion.getGenerators().get(SF2Region.GENERATOR_DECAYVOLENV);
						}
						decay = (float) Math.pow(2, decay / 1200);
						float sustain = 1.0f;
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_SUSTAINVOLENV)) {
							sustain = sustainToLinear(region.getGenerators().get(SF2LayerRegion.GENERATOR_SUSTAINVOLENV));
						} else if (globalRegion != null && globalRegion.getGenerators().containsKey(SF2Region.GENERATOR_SUSTAINVOLENV)) {
							sustain = sustainToLinear(globalRegion.getGenerators().get(SF2Region.GENERATOR_SUSTAINVOLENV));
						}
						float filterFc = 0.0f;
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_INITIALFILTERFC)) {
							filterFc = filterFcToHz(region.getGenerators().get(SF2LayerRegion.GENERATOR_INITIALFILTERFC));
						} else if (globalRegion != null && globalRegion.getGenerators().containsKey(SF2Region.GENERATOR_INITIALFILTERFC)) {
							filterFc = filterFcToHz(globalRegion.getGenerators().get(SF2Region.GENERATOR_INITIALFILTERFC));
						}
						float release = 0;
						if (region.getGenerators().containsKey(SF2LayerRegion.GENERATOR_RELEASEVOLENV)) {
							release = region.getGenerators().get(SF2LayerRegion.GENERATOR_RELEASEVOLENV);
						} else if (globalRegion != null && globalRegion.getGenerators().containsKey(SF2Region.GENERATOR_RELEASEVOLENV)) {
							release = globalRegion.getGenerators().get(SF2Region.GENERATOR_RELEASEVOLENV);
						}
						release = (float) Math.pow(2, release / 1200);
						if (startKey >= 0) {
							if (sample.getFormat().getEncoding() == jp.kshoji.javax.sound.sampled.AudioFormat.Encoding.PCM_SIGNED) {
								try {
									ModelByteBuffer modelByteBuffer = sample.getDataBuffer();
									short[] data = loadedBuffers.get(modelByteBuffer);
									if (data == null) {
										ArrayList<ModelByteBuffer> modelByteBuffers = new ArrayList<ModelByteBuffer>();
										modelByteBuffers.add(modelByteBuffer);
										ModelByteBuffer.loadAll(modelByteBuffers);
										ShortBuffer buffer = modelByteBuffer.asShortBuffer();
										data = extractShortArray(buffer);
										loadedBuffers.put(modelByteBuffer, data);
									}
									int rate = (int) sample.getFormat().getSampleRate();
									String name = sample.getName();
									System.out.println("    Sample " + name + " originalKey " + originalKey + " rate " + rate + " length " + (data != null ? data.length : 0) + " mode " + mode + " loop " + startLoopOffset + "-" + endLoopOffset + " pan " + pan
											+ " keys " + startKey + "-" + endKey + " detune " + tune + " attack " + attack + " decay " + decay + " sustain " + sustain + " release " + release + " filterFc " + filterFc);
									if (sample.getPitchCorrection() != 0) {
										System.out.println("      has pitch correction of " + sample.getPitchCorrection());
									}
									for (int key = startKey; key <= endKey; key++) {
										int offset = key - originalKey;
										if (notes[key] == null) {
											notes[key] = new Note();
										}
										Sample s = new Sample(offset, data, rate, mode, startLoopOffset, endLoopOffset, tune, attack, decay, sustain, release);
										s.filterFc = filterFc;
										if (pan < 0) {
											notes[key].sampleL = s;
										} else if (pan > 0) {
											notes[key].sampleR = s;
										} else {
											notes[key].sampleL = s;
											notes[key].sampleR = s;
										}

										// TODO handle different velocity samples

									}
								} catch (Exception e) {
									e.printStackTrace();
								}
							} else {
								throw new Exception("Encoding not supported: " + sample.getFormat().getEncoding());
							}
						}
					}
				} finally {
					for (ModelByteBuffer mbb : loadedBuffers.keySet()) {
						try {
							mbb.unload();
						} catch (Throwable e) {
							// this fails on more recent Android versions, so ignore
						}
					}
				}
				System.out.println("Loaded PCM samples successfully.");

			} else { // WAV

				String sampleUriName = trimName(sampleName);
				if (sampleUriName.equals("Sax.wav")) {
					sampleUriName = "android.resource://com.gallantrealm.modsynth/raw/sax";
				}

				System.out.println("Loading wav file: " + sampleUriName);
				ContentResolver resolver = ClientModel.getClientModel().getContext().getApplicationContext().getContentResolver();
				AssetFileDescriptor afd = resolver.openAssetFileDescriptor(Uri.parse(sampleUriName), "r");
				WavFile wavFile = WavFile.openWavFile(afd.createInputStream(), afd.getLength());
				System.out.println("WAV file has " + wavFile.getNumChannels() + " channels of length " + wavFile.getNumFrames() + " sample rate " + wavFile.getSampleRate());
				int waveLength = Math.min((int) wavFile.getNumFrames(), 1000000);
				int channels = wavFile.getNumChannels();
				double[][] wavedata = new double[channels][waveLength];
				wavFile.readFrames(wavedata, waveLength);
				short[] buffer = new short[waveLength];
				for (int i = 0; i < waveLength; i++) {
					buffer[i] = (short) (wavedata[0][i] * 32767);
				}
				short[] buffer2;
				if (channels == 1) {
					buffer2 = buffer; // mono
				} else { // stereo or beyond
					buffer2 = new short[waveLength];
					for (int i = 0; i < waveLength; i++) {
						buffer2[i] = (short) (wavedata[1][i] * 32767);
					}
				}
				for (int i = 0; i < notes.length; i++) {
					notes[i] = new Note();
					notes[i].sampleL = new Sample(i - 60, buffer, (int) wavFile.getSampleRate(), loop ? 1 : 0, 0, buffer.length - 1, 0.0);
					notes[i].sampleR = new Sample(i - 60, buffer2, (int) wavFile.getSampleRate(), loop ? 1 : 0, 0, buffer2.length - 1, 0.0);
				}
				System.out.println("Loaded wav file successfully.");

			}
		}
	}

	@Override
	public void doEnvelope(int voice) {
		float newPitch = (float)(octave * 12 + pitch + detune / 100.0f) / NOTES_PER_VOLT + ((input1 != null) ? input1.value[voice] : 0);
		if (newPitch != lastPitch[voice]) {
			lastPitch[voice] = newPitch;
			float midiPitch = newPitch * NOTES_PER_VOLT + 12.0f;
			int key = Math.round(midiPitch);
			key = Math.max(0, Math.min(notes.length - 1, key));
			float pitchOffsetFromKey = midiPitch - key;
			if (notes[key] != null) {
				voiceSampleL[voice] = notes[key].sampleL;
				voiceSampleR[voice] = notes[key].sampleR;
				if (voiceSampleL[voice] != null) {
					voiceArrayL[voice] = voiceSampleL[voice].getData();
					double ratio = Math.pow(2.0, (pitchOffsetFromKey + voiceSampleL[voice].noteOffset) / 12.0 + voiceSampleL[voice].tune);
					fp_freqL[voice] = (long) (ratio * K64) * voiceSampleL[voice].sampleRate / sampleRate;
					float fc = voiceSampleL[voice].filterFc;
					if (filterL != null && fc > 0.0f && fc < sampleRate * 0.45f && lastFilterFcL[voice] != fc) {
						lastFilterFcL[voice] = fc;
						filterL[voice].setFrequency(fc);
					}
				}
				if (voiceSampleR[voice] != null) {
					voiceArrayR[voice] = voiceSampleR[voice].getData();
					double ratio = Math.pow(2.0, (pitchOffsetFromKey + voiceSampleR[voice].noteOffset) / 12.0 + voiceSampleR[voice].tune);
					fp_freqR[voice] = (long) (ratio * K64) * voiceSampleR[voice].sampleRate / sampleRate;
					float fc = voiceSampleR[voice].filterFc;
					if (filterR != null && fc > 0.0f && fc < sampleRate * 0.45f && lastFilterFcR[voice] != fc) {
						lastFilterFcR[voice] = fc;
						filterR[voice].setFrequency(fc);
					}
				}
			} else {
				voiceSampleL[voice] = null;
				voiceSampleR[voice] = null;
				voiceArrayL[voice] = null;
				voiceArrayR[voice] = null;
				fp_freqL[voice] = 0;
				fp_freqR[voice] = 0;
				playing[voice] = false;
				attacking[voice] = false;
				sustaining[voice] = false;
				volume[voice] = 0.0f;
			}
		}
		if (voiceSampleL[voice] != null) {  // TODO consider envelope for each channel
			if (mod1 != null) {
				if (mod1.value[voice] > 0 && lastGate[voice] <= 0) {
					fp_phaseL[voice] = 0;
					fp_phaseR[voice] = 0;
					if (filterL != null) {
						filterL[voice].reset();
					}
					if (filterR != null) {
						filterR[voice].reset();
					}
					playing[voice] = true;
					attacking[voice] = true;
					sustaining[voice] = true;
					volume[voice] = 0.0f;
				} else if (mod1.value[voice] <= 0 && lastGate[voice] > 0) {
					attacking[voice] = false;
					sustaining[voice] = false;
				} else {
					if (sustaining[voice]) {
						if (attacking[voice]) {
							if (volume[voice] < 1) {
								if (voiceSampleL[voice].attack <= 0) {
									volume[voice] = 1.0f;
								} else {
									volume[voice] += 1.0 / voiceSampleL[voice].attack / Instrument.ENVELOPE_RATE;
								}
							} else {
								volume[voice] = 1;
								attacking[voice] = false;
							}
						} else {
							if (volume[voice] > voiceSampleL[voice].sustain) {
								volume[voice] -= 1.0 / voiceSampleL[voice].decay / Instrument.ENVELOPE_RATE;
							} else {
								volume[voice] = voiceSampleL[voice].sustain;
							}
						}
					} else {
						if (volume[voice] > 0) {
							if (voiceSampleL[voice].release <= 0) {
								volume[voice] = 0;
							} else {
								volume[voice] -= 1.0 / voiceSampleL[voice].release / Instrument.ENVELOPE_RATE;
							}
						} else {
							volume[voice] = 0;
						}
					}
				}
				lastGate[voice] = mod1.value[voice];
			} else {
				playing[voice] = true;
				volume[voice] = 1.0f;
			}
		}
	}

	private static final float INV_32767 = 1.0f / 32767.0f;
	private static final float INV_65536 = 1.0f / 65536.0f;

	@Override
	public void doSynthesis(int startVoice, int endVoice) {
		Link out1 = output1;
		Link out2 = output2;
		float maxFilterFc = sampleRate * 0.45f;
		for (int voice = startVoice; voice <= endVoice; voice++) {
			long phaseL = fp_phaseL[voice] + fp_freqL[voice];
			long phaseR = fp_phaseR[voice] + fp_freqR[voice];
			Sample sampleL = voiceSampleL[voice];
			Sample sampleR = voiceSampleR[voice];
			if (playing[voice]) {
				float volScale = volume[voice] * INV_32767;
				short[] arrayL = voiceArrayL[voice];
				if (sampleL != null && arrayL != null) {
					if (sampleL.mode == 1) { // loop
						long loopLenL = sampleL.endLoopOffset - sampleL.startLoopOffset;
						if (loopLenL > 0) {
							while (phaseL >= sampleL.endLoopOffset) {
								phaseL -= loopLenL;
							}
						}
					}
					int indexL = (int) (phaseL >> 16) & 0x7FFFFFFF;
					if (indexL < arrayL.length - 1) {
						// choose two points on sample and obtain weighted average to anti-alias
						float weight = (phaseL & 0xFFFF) * INV_65536;
						float sL = ((1.0f - weight) * arrayL[indexL] + weight * arrayL[indexL + 1]) * volScale;
						if (filterL != null && sampleL.filterFc > 0.0f && sampleL.filterFc < maxFilterFc) {
							sL = (float) filterL[voice].filter(sL);
						}
						out1.value[voice] = sL;
					} else {
						playing[voice] = false;
						out1.value[voice] = 0.0f;
					}
				} else {
					out1.value[voice] = 0.0f;
				}
				short[] arrayR = voiceArrayR[voice];
				if (sampleR != null && arrayR != null) {
					if (sampleR.mode == 1) { // loop
						long loopLenR = sampleR.endLoopOffset - sampleR.startLoopOffset;
						if (loopLenR > 0) {
							while (phaseR >= sampleR.endLoopOffset) {
								phaseR -= loopLenR;
							}
						}
					}
					int indexR = (int) (phaseR >> 16) & 0x7FFFFFFF;
					if (indexR < arrayR.length - 1) {
						// choose two points on sample and obtain weighted average to anti-alias
						float weight = (phaseR & 0xFFFF) * INV_65536;
						float sR = ((1.0f - weight) * arrayR[indexR] + weight * arrayR[indexR + 1]) * volScale;
						if (filterR != null && sampleR.filterFc > 0.0f && sampleR.filterFc < maxFilterFc) {
							sR = (float) filterR[voice].filter(sR);
						}
						out2.value[voice] = sR;
					} else {
						playing[voice] = false;
						out2.value[voice] = 0.0f;
					}
				} else {
					out2.value[voice] = 0.0f;
				}
			} else {
				out1.value[voice] = 0.0f;
				out2.value[voice] = 0.0f;
			}
			fp_phaseL[voice] = phaseL;
			fp_phaseR[voice] = phaseR;
		}
	}

	@Override
	public void doSynthesisBlock(int startVoice, int endVoice, int blockSize) {
		Link out1 = output1;
		Link out2 = output2;
		float maxFilterFc = sampleRate * 0.45f;

		for (int voice = startVoice; voice <= endVoice; voice++) {
			if (!playing[voice]) {
				fp_phaseL[voice] += fp_freqL[voice] * blockSize;
				fp_phaseR[voice] += fp_freqR[voice] * blockSize;
				out1.clearVoiceBlock(voice, blockSize);
				out2.clearVoiceBlock(voice, blockSize);
				continue;
			}
			Sample sampleL = voiceSampleL[voice];
			Sample sampleR = voiceSampleR[voice];
			short[] arrayL = voiceArrayL[voice];
			short[] arrayR = voiceArrayR[voice];
			long phaseL = fp_phaseL[voice];
			long phaseR = fp_phaseR[voice];
			long freqL = fp_freqL[voice];
			long freqR = fp_freqR[voice];
			float volScale = volume[voice] * INV_32767;
			boolean isPlaying = true;
			float[] outL = out1.block[voice];
			float[] outR = out2.block[voice];

			boolean hasL = (sampleL != null && arrayL != null);
			boolean hasR = (sampleR != null && arrayR != null);
			boolean useFilterL = hasL && filterL != null && sampleL.filterFc > 0.0f && sampleL.filterFc < maxFilterFc;
			boolean useFilterR = hasR && filterR != null && sampleR.filterFc > 0.0f && sampleR.filterFc < maxFilterFc;

			if (hasL && hasR) {
				boolean loopL = (sampleL.mode == 1);
				long endLoopL = sampleL.endLoopOffset;
				long loopLenL = endLoopL - sampleL.startLoopOffset;
				int maxIdxL = arrayL.length - 1;
				boolean loopR = (sampleR.mode == 1);
				long endLoopR = sampleR.endLoopOffset;
				long loopLenR = endLoopR - sampleR.startLoopOffset;
				int maxIdxR = arrayR.length - 1;
				int countL = 0;
				int countR = 0;
				for (int s = 0; s < blockSize; s++) {
					phaseL += freqL;
					phaseR += freqR;
					if (isPlaying) {
						if (loopL && loopLenL > 0) {
							while (phaseL >= endLoopL) {
								phaseL -= loopLenL;
							}
						}
						int indexL = (int) (phaseL >> 16) & 0x7FFFFFFF;
						if (indexL < maxIdxL) {
							float w = (phaseL & 0xFFFF) * INV_65536;
							outL[s] = ((1.0f - w) * arrayL[indexL] + w * arrayL[indexL + 1]) * volScale;
							countL++;
						} else {
							isPlaying = false;
							outL[s] = 0.0f;
						}
						if (loopR && loopLenR > 0) {
							while (phaseR >= endLoopR) {
								phaseR -= loopLenR;
							}
						}
						int indexR = (int) (phaseR >> 16) & 0x7FFFFFFF;
						if (indexR < maxIdxR) {
							float w = (phaseR & 0xFFFF) * INV_65536;
							outR[s] = ((1.0f - w) * arrayR[indexR] + w * arrayR[indexR + 1]) * volScale;
							countR++;
						} else {
							isPlaying = false;
							outR[s] = 0.0f;
						}
					} else {
						outL[s] = 0.0f;
						outR[s] = 0.0f;
					}
				}
				if (useFilterL && countL > 0) {
					filterL[voice].filterBlock(outL, outL, countL);
				}
				if (useFilterR && countR > 0) {
					filterR[voice].filterBlock(outR, outR, countR);
				}
				out1.voiceSilent[voice] = false;
				out2.voiceSilent[voice] = false;
			} else if (hasL) {
				boolean loopL = (sampleL.mode == 1);
				long endLoopL = sampleL.endLoopOffset;
				long loopLenL = endLoopL - sampleL.startLoopOffset;
				int maxIdxL = arrayL.length - 1;
				int countL = 0;
				for (int s = 0; s < blockSize; s++) {
					phaseL += freqL;
					if (isPlaying) {
						if (loopL && loopLenL > 0) {
							while (phaseL >= endLoopL) {
								phaseL -= loopLenL;
							}
						}
						int indexL = (int) (phaseL >> 16) & 0x7FFFFFFF;
						if (indexL < maxIdxL) {
							float w = (phaseL & 0xFFFF) * INV_65536;
							outL[s] = ((1.0f - w) * arrayL[indexL] + w * arrayL[indexL + 1]) * volScale;
							countL++;
						} else {
							isPlaying = false;
							outL[s] = 0.0f;
						}
					} else {
						outL[s] = 0.0f;
					}
				}
				if (useFilterL && countL > 0) {
					filterL[voice].filterBlock(outL, outL, countL);
				}
				phaseR += freqR * blockSize;
				out1.voiceSilent[voice] = false;
				out2.clearVoiceBlock(voice, blockSize);
			} else if (hasR) {
				boolean loopR = (sampleR.mode == 1);
				long endLoopR = sampleR.endLoopOffset;
				long loopLenR = endLoopR - sampleR.startLoopOffset;
				int maxIdxR = arrayR.length - 1;
				int countR = 0;
				for (int s = 0; s < blockSize; s++) {
					phaseR += freqR;
					if (isPlaying) {
						if (loopR && loopLenR > 0) {
							while (phaseR >= endLoopR) {
								phaseR -= loopLenR;
							}
						}
						int indexR = (int) (phaseR >> 16) & 0x7FFFFFFF;
						if (indexR < maxIdxR) {
							float w = (phaseR & 0xFFFF) * INV_65536;
							outR[s] = ((1.0f - w) * arrayR[indexR] + w * arrayR[indexR + 1]) * volScale;
							countR++;
						} else {
							isPlaying = false;
							outR[s] = 0.0f;
						}
					} else {
						outR[s] = 0.0f;
					}
				}
				if (useFilterR && countR > 0) {
					filterR[voice].filterBlock(outR, outR, countR);
				}
				phaseL += freqL * blockSize;
				out1.clearVoiceBlock(voice, blockSize);
				out2.voiceSilent[voice] = false;
			} else {
				phaseL += freqL * blockSize;
				phaseR += freqR * blockSize;
				out1.clearVoiceBlock(voice, blockSize);
				out2.clearVoiceBlock(voice, blockSize);
			}

			fp_phaseL[voice] = phaseL;
			fp_phaseR[voice] = phaseR;
			playing[voice] = isPlaying;
		}
	}

	private String trimName(String sampleName) {
		if (sampleName.lastIndexOf("/") >= 0) {
			return sampleName.substring(sampleName.lastIndexOf("/") + 1);
		} else {
			return sampleName;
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
	}

}
