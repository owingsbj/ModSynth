package com.gallantrealm.modsynth;

import android.util.Log;

import java.util.ArrayList;
import com.gallantrealm.modsynth.module.Arpeggiator;
import com.gallantrealm.modsynth.module.Compressor;
import com.gallantrealm.modsynth.module.Crusher;
import com.gallantrealm.modsynth.module.Function;
import com.gallantrealm.modsynth.module.Keyboard;
import com.gallantrealm.modsynth.module.Melody;
import com.gallantrealm.modsynth.module.Module;
import com.gallantrealm.modsynth.module.Module.Link;
import com.gallantrealm.modsynth.module.MultiOsc;
import com.gallantrealm.modsynth.module.Operator;
import com.gallantrealm.modsynth.module.Output;
import com.gallantrealm.modsynth.module.Pan;
import com.gallantrealm.modsynth.module.Reverb;
import com.gallantrealm.modsynth.module.SampleHold;
import com.gallantrealm.modsynth.module.SpectralFilter;
import com.gallantrealm.modsynth.module.Unison;
import com.gallantrealm.modsynth.viewer.ModuleViewer;
import com.gallantrealm.mysynth.AbstractInstrument;

public class Instrument extends AbstractInstrument {
	private static final long serialVersionUID = 1L;

	public static final int MAX_VOICES = 10;
	public static final int ENVELOPE_RATE = 1000; // 1000 times per second  (note, if this is lowered, fast vibrato/tremelo sounds wrong)

	int mode; // UNUSED
	boolean chorusWidthSet; // UNUSED
	float chorusWidth; // UNUSED
	public ArrayList<Module> modules = new ArrayList<Module>();
	public Module selectedModule;

	// --- Transient fields
	public transient volatile boolean initialized;
	public transient volatile boolean editing;
	public transient boolean dirty;
	public transient Keyboard keyboardModule;
	public transient boolean scopeShowing;
	transient Module[] synthesisModules;
	transient volatile Module[] envelopeModules;
	transient Module[] meterModules;
	transient Link[] envelopeOnlyLinks;
	transient Link[] synthesisOutputLinks;
	transient Link[] meterLinks;
	transient int envelopeModuleCount;
	transient int synthesisModuleCount;
	transient int moduleCount;
	transient int blockSize = 1;
	transient int blockIndex = 1;
	transient volatile int voiceCount = 1;
	transient volatile int pendingEnvelopeTicks;
	transient Output outputModule;

	private static final int EVENT_QUEUE_CAPACITY = 256;
	private transient Object noteEventLock;
	private transient boolean[] pendingEventPress;
	private transient int[] pendingEventNote;
	private transient float[] pendingEventVelocity;
	private transient int pendingEventHead;
	private transient int pendingEventCount;
	private transient boolean[] drainEventPress;
	private transient int[] drainEventNote;
	private transient float[] drainEventVelocity;


	private synchronized void orderModules() {
		ArrayList<Module> newModules = new ArrayList<Module>();
		Output speaker = getOutputModule();
		if (speaker != null) {
			for (Module module : modules) {
				module.predecessorCount = -1;
			}
			for (Module module : modules) {
				countPredecessors(module);
			}
			for (Module module : modules) {
				int position = 0;
				for (Module newModule : newModules) {
					if (module.predecessorCount > newModule.predecessorCount) {
						position++;
					}
				}
				newModules.add(position, module);
			}
			modules = newModules;
		}
	}

	private int countPredecessors(Module module) {
		if (module.predecessorCount >= 0) {
			return module.predecessorCount;
		}
		module.predecessorCount = 0;
		if (module.input1 != null && module.input1.module != module) {
			module.predecessorCount += 1 + countPredecessors(module.input1.module);
		}
		if (module.input2 != null && module.input2.module != module) {
			module.predecessorCount += 1 + countPredecessors(module.input2.module);
		}
		if (module.input3 != null && module.input3.module != module) {
			module.predecessorCount += 1 + countPredecessors(module.input3.module);
		}
		if (module.mod1 != null && module.mod1.module != module) {
			module.predecessorCount += 1 + countPredecessors(module.mod1.module);
		}
		if (module.mod2 != null && module.mod2.module != module) {
			module.predecessorCount += 1 + countPredecessors(module.mod2.module);
		}
		return module.predecessorCount;
	}

	private static boolean hasSynthesisFeedback(Module[] synthModules, int count) {
		for (int i = 0; i < count; i++) {
			Module consumer = synthModules[i];
			if (isBackEdge(consumer.input1, synthModules, i, count)
					|| isBackEdge(consumer.input2, synthModules, i, count)
					|| isBackEdge(consumer.input3, synthModules, i, count)
					|| isBackEdge(consumer.mod1, synthModules, i, count)
					|| isBackEdge(consumer.mod2, synthModules, i, count)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isBackEdge(Link link, Module[] synthModules, int consumerIndex, int count) {
		if (link == null || link.module == null) {
			return false;
		}
		Module producer = link.module;
		for (int j = consumerIndex; j < count; j++) {
			if (synthModules[j] == producer) {
				return true;
			}
		}
		return false;
	}

	public synchronized boolean isDirty() {
		if (dirty) {
			return true;
		}
		for (Module module : modules) {
			if (module.dirty) {
				return true;
			}
		}
		return false;
	}

	public synchronized void clearDirty() {
		dirty = false;
		for (Module module : modules) {
			if (module.viewer != null) {
				module.dirty = false;
			}
		}
	}

	public synchronized void deleteModule(Module removeModule) {
		// remove all links to the module
		for (Module module : modules) {
			if (module.input1 != null && module.input1.module == removeModule) {
				module.input1 = null;
			}
			if (module.input2 != null && module.input2.module == removeModule) {
				module.input2 = null;
			}
			if (module.input3 != null && module.input3.module == removeModule) {
				module.input3 = null;
			}
			if (module.mod1 != null && module.mod1.module == removeModule) {
				module.mod1 = null;
			}
			if (module.mod2 != null && module.mod2.module == removeModule) {
				module.mod2 = null;
			}
		}
		// remove the module
		modules.remove(removeModule);
		if (selectedModule == removeModule) {
			selectedModule = null;
		}
		if (keyboardModule == removeModule) {
			keyboardModule = getKeyboardModule();
			if (keyboardModule == null) {
				clearPendingNoteEvents();
			}
		}
		updateVoiceCount();
		dirty = true;
	}

	public synchronized Output getOutputModule() {
		for (Module module : modules) {
			if (module instanceof Output) {
				return (Output) module;
			}
		}
		return null;
	}

	public synchronized Keyboard getKeyboardModule() {
		for (Module module : modules) {
			if (module instanceof Keyboard) {
				return (Keyboard) module;
			}
		}
		return null;
	}

	public synchronized int getVoices() {
		int voices = 1;
		for (int m = 0; m < modules.size(); m++) {
			voices = Math.max(voices, modules.get(m).getRequiredVoices());
		}
		return Math.min(MAX_VOICES, voices);
	}

	public synchronized void updateVoiceCount() {
		int newVoiceCount = getVoices();
		if (initialized) {
			for (int m = 0; m < modules.size(); m++) {
				modules.get(m).prepareVoices(newVoiceCount);
			}
		}
		voiceCount = newVoiceCount;
	}

	public synchronized void setEditing(boolean edit) {
		if (edit) {
			this.editing = true;
			clearPendingNoteEvents();
		} else {
			// Reinitialize before clearing editing so lock-free audio-thread reads of
			// isEditing() never observe false while module state is being rebuilt.
			initialized = false;
			if (sampleRate > 0) {
				initialize(sampleRate);
			}
			this.editing = false;
		}
	}

	public boolean isEditing() {
		return editing;
	}

	public String requiresUpgrade() {
		for (int m = 0; m < modules.size(); m++) {
			Module module = modules.get(m);
			if (module.requiresUpgrade()) {
				return module.getClass().getSimpleName();
			}
		}
		return null;
	}

	private transient int sampleRate;
	private transient int initializedSampleRate;
	private transient int SAMPLERATE_DIV_ENVELOPERATE;

	public synchronized void initialize(int sampleRate) {
		if (sampleRate <= 0) {
			return;
		}
		if (initialized && initializedSampleRate != sampleRate) {
			initialized = false;
		}
		this.sampleRate = sampleRate;
		SAMPLERATE_DIV_ENVELOPERATE = Math.max(1, sampleRate / ENVELOPE_RATE);
		Log.d("Instrument", ">>initialize");
		if (!initialized) {
			initializedSampleRate = sampleRate;
			for (int m = 0; m < modules.size(); m++) {
				Module module = modules.get(m);
				module.initialize(MAX_VOICES, sampleRate); // use MAX_VOICES so modules don't have to be reinitialized if voicecount changes
			}
			orderModules();

			this.keyboardModule = getKeyboardModule();
			moduleCount = modules.size();
			meterModules = new Module[moduleCount];
			meterLinks = new Link[moduleCount];
			int newEnvelopeModuleCount = 0;
			synthesisModuleCount = 0;
			int envOnlyLinkCount = 0;
			int synthOutLinkCount = 0;
			for (Module m : modules) {
				if (m.doesEnvelope()) {
					newEnvelopeModuleCount += 1;
				}
				if (m.doesSynthesis()) {
					synthesisModuleCount += 1;
					synthOutLinkCount += m.getOutputCount();
				} else {
					envOnlyLinkCount += m.getOutputCount();
				}
			}
			Module[] newEnvelopeModules = new Module[newEnvelopeModuleCount];
			synthesisModules = new Module[synthesisModuleCount];
			envelopeOnlyLinks = new Link[envOnlyLinkCount];
			synthesisOutputLinks = new Link[synthOutLinkCount];
			int mod = 0;
			int emod = 0;
			int smod = 0;
			int eLinkIdx = 0;
			int sLinkIdx = 0;
			for (Module m : modules) {
				meterModules[mod] = m;
				Link meter = m.getOutput(m.getOutputCount() - 1);
				if (meter == null) {
					meter = m.getInput(0);
				}
				meterLinks[mod] = meter;
				mod += 1;
				if (m.doesEnvelope()) {
					newEnvelopeModules[emod] = m;
					emod += 1;
				}
				if (m.doesSynthesis()) {
					synthesisModules[smod] = m;
					smod += 1;
					for (int o = 0; o < m.getOutputCount(); o++) {
						Link out = m.getOutput(o);
						if (out != null) {
							synthesisOutputLinks[sLinkIdx++] = out;
						}
					}
				} else {
					for (int o = 0; o < m.getOutputCount(); o++) {
						Link out = m.getOutput(o);
						if (out != null) {
							envelopeOnlyLinks[eLinkIdx++] = out;
						}
					}
				}
			}
			envelopeModules = newEnvelopeModules;
			envelopeModuleCount = newEnvelopeModuleCount;
			if (eLinkIdx < envelopeOnlyLinks.length) {
				Link[] trimmed = new Link[eLinkIdx];
				System.arraycopy(envelopeOnlyLinks, 0, trimmed, 0, eLinkIdx);
				envelopeOnlyLinks = trimmed;
			}
			if (sLinkIdx < synthesisOutputLinks.length) {
				Link[] trimmed = new Link[sLinkIdx];
				System.arraycopy(synthesisOutputLinks, 0, trimmed, 0, sLinkIdx);
				synthesisOutputLinks = trimmed;
			}
			blockSize = hasSynthesisFeedback(synthesisModules, synthesisModuleCount)
					? 1
					: SAMPLERATE_DIV_ENVELOPERATE;
			blockIndex = blockSize;
			t = 0;
			if (noteEventLock == null) {
				noteEventLock = new Object();
				pendingEventPress = new boolean[EVENT_QUEUE_CAPACITY];
				pendingEventNote = new int[EVENT_QUEUE_CAPACITY];
				pendingEventVelocity = new float[EVENT_QUEUE_CAPACITY];
				drainEventPress = new boolean[EVENT_QUEUE_CAPACITY];
				drainEventNote = new int[EVENT_QUEUE_CAPACITY];
				drainEventVelocity = new float[EVENT_QUEUE_CAPACITY];
			}
			clearPendingNoteEvents();
			int activeVoices = getVoices();
			for (int m = 0; m < modules.size(); m++) {
				modules.get(m).prepareVoices(activeVoices);
			}
			voiceCount = activeVoices;
			outputModule = getOutputModule();

			initialized = true;
		}
		Log.d("Instrument", "<<initialize");
	}

	public synchronized void terminate() {
		Log.d("Instrument", ">>terminate");
		if (initialized) {
			initialized = false;
			clearPendingNoteEvents();
			for (int m = 0; m < modules.size(); m++) {
				Module module = modules.get(m);
				module.terminate();
			}
		}
		Log.d("Instrument", "<<terminate");
	}

	public synchronized void addModule(Module module) {
		modules.add(module);
		module.initialize(MAX_VOICES, sampleRate);
		updateVoiceCount();
		dirty = true;
	}

	public void moduleUpdated(Module module) {
		module.dirty = true;
		updateVoiceCount();
	}

	public void setScopeShowing(boolean scopeShowing) {
		this.scopeShowing = scopeShowing;
	}

	public boolean isSounding() {
		if (initialized) {
			if (keyboardModule == null) {
				return true;  // assume always sounding for headless
			}
			if (!editing && outputModule != null && pendingEnvelopeTicks > 0) {
				return true;
			}
			for (int m = 0; m < modules.size(); m++) {
				if (modules.get(m).isSounding()) {
					return true;
				}
			}
		}
		return false;
	}

	public boolean hasAdvancedModules() {
		for (Module m : modules) {
			if (m instanceof Arpeggiator) {
				return true;
			}
			if (m instanceof Compressor) {
				return true;
			}
			if (m instanceof Crusher) {
				return true;
			}
			if (m instanceof Function) {
				return true;
			}
			if (m instanceof Melody) {
				return true;
			}
			if (m instanceof MultiOsc) {
				return true;
			}
			if (m instanceof Operator) {
				return true;
			}
			if (m instanceof Pan) {
				return true;
			}
			if (m.getClass().getSimpleName().equals("PCM")) {
				return true;
			}
			if (m instanceof Reverb) {
				return true;
			}
			if (m instanceof SampleHold) {
				return true;
			}
			if (m instanceof SpectralFilter) {
				return true;
			}
			if (m instanceof Unison) {
				return true;
			}
		}
		return false;
	}

	public void doEnvelopes() {
		if (initialized && !editing) {
			Module[] envMods = this.envelopeModules;
			if (envMods == null) {
				return;
			}
			int voices = this.voiceCount;
			for (int m = 0; m < envMods.length; m++) {
				Module module = envMods[m];
				for (int voice = 0; voice < voices; voice++) {
					module.doEnvelope(voice);
				}
			}
		}
	}
	
	@Override
	public void setSustaining(boolean sustaining) {
		if (keyboardModule != null) {
			keyboardModule.setSustaining(sustaining);
		}
	}
	
	@Override
	public boolean isSustaining() {
		if (keyboardModule != null) {
			return keyboardModule.getSustaining();
		}
		return false;
	}
	
	private void clearPendingNoteEvents() {
		Object lock = this.noteEventLock;
		if (lock != null) {
			synchronized (lock) {
				pendingEventHead = 0;
				pendingEventCount = 0;
				pendingEnvelopeTicks = 0;
			}
		} else {
			pendingEnvelopeTicks = 0;
		}
	}

	private void enqueueNoteEvent(boolean press, int note, float velocity) {
		if (!initialized || editing) {
			return;
		}
		Object lock = this.noteEventLock;
		if (lock == null) {
			return;
		}
		synchronized (lock) {
			if (!initialized || editing || keyboardModule == null) {
				return;
			}
			int writeIdx;
			if (pendingEventCount < EVENT_QUEUE_CAPACITY) {
				writeIdx = (pendingEventHead + pendingEventCount) % EVENT_QUEUE_CAPACITY;
				pendingEventCount++;
			} else {
				if (!press) {
					for (int i = EVENT_QUEUE_CAPACITY - 1; i >= 0; i--) {
						int idx = (pendingEventHead + i) % EVENT_QUEUE_CAPACITY;
						if (pendingEventNote[idx] == note) {
							if (!pendingEventPress[idx]) {
								return;
							}
							break;
						}
					}
				}
				// Queue full: evict the oldest queued notePress so a noteRelease is never lost
				int evictOffset = -1;
				for (int i = 0; i < EVENT_QUEUE_CAPACITY; i++) {
					int idx = (pendingEventHead + i) % EVENT_QUEUE_CAPACITY;
					if (pendingEventPress[idx]) {
						evictOffset = i;
						break;
					}
				}
				if (evictOffset > 0) {
					for (int i = evictOffset; i > 0; i--) {
						int dst = (pendingEventHead + i) % EVENT_QUEUE_CAPACITY;
						int src = (pendingEventHead + i - 1) % EVENT_QUEUE_CAPACITY;
						pendingEventPress[dst] = pendingEventPress[src];
						pendingEventNote[dst] = pendingEventNote[src];
						pendingEventVelocity[dst] = pendingEventVelocity[src];
					}
				}
				pendingEventHead = (pendingEventHead + 1) % EVENT_QUEUE_CAPACITY;
				writeIdx = (pendingEventHead + EVENT_QUEUE_CAPACITY - 1) % EVENT_QUEUE_CAPACITY;
			}
			pendingEventPress[writeIdx] = press;
			pendingEventNote[writeIdx] = note;
			pendingEventVelocity[writeIdx] = velocity;
			pendingEnvelopeTicks = pendingEventCount * 2;
		}
	}

	@Override
	public void notePress(int note, float velocity) {
		enqueueNoteEvent(true, note, velocity);
	}

	@Override
	public void noteRelease(int note) {
		enqueueNoteEvent(false, note, 0.0f);
	}

	@Override
	public void pitchBend(float bend) {
		if (keyboardModule != null) {
			keyboardModule.pitchBend(bend);
			if (keyboardModule.viewer instanceof com.gallantrealm.modsynth.viewer.KeyboardViewer
					&& ((ModuleViewer) keyboardModule.viewer).view != null) {
				((com.gallantrealm.modsynth.viewer.KeyboardViewer) keyboardModule.viewer).updatePitchBend(bend);
			}
		}
	}

	@Override
	public void expression(float amount) {
		// Expression is not default  mapped to any function in ModSynth.  Use CC 11 to map it from a MIDI device.
	}

	@Override
	public void pressure(float amount) {
		if (keyboardModule != null) {
			keyboardModule.pressure(amount);
		}
	}

	public void controlChange(int control, double value) {
		int moduleCount = modules.size();
		for (int m = 0; m < moduleCount; m++) {
			Module module = modules.get(m);
			module.updateCC(control, value);
			if (module.viewer != null && ((ModuleViewer) module.viewer).view != null) {
				((ModuleViewer) module.viewer).updateCC(control, value);
			}
		}
		updateVoiceCount();
	}
	
	@Override
	public void midiclock() {
		int moduleCount = modules.size();
		for (int m = 0; m < moduleCount; m++) {
			Module module = modules.get(m);
			module.midiClock();
		}
	}
	
	private transient int t;
	private transient int u;

	public int getBlockSize() {
		return blockSize;
	}

	boolean flushPendingEnvelopes() {
		Object lock = this.noteEventLock;
		int eventCount = 0;
		int extraTicks;
		if (lock != null) {
			synchronized (lock) {
				if (pendingEventCount == 0 && pendingEnvelopeTicks <= 0) {
					return false;
				}
				eventCount = pendingEventCount;
				for (int i = 0; i < eventCount; i++) {
					int idx = (pendingEventHead + i) % EVENT_QUEUE_CAPACITY;
					drainEventPress[i] = pendingEventPress[idx];
					drainEventNote[i] = pendingEventNote[idx];
					drainEventVelocity[i] = pendingEventVelocity[idx];
				}
				extraTicks = Math.max(0, pendingEnvelopeTicks - eventCount * 2);
				pendingEventHead = 0;
				pendingEventCount = 0;
				pendingEnvelopeTicks = 0;
			}
		} else {
			int pending = pendingEnvelopeTicks;
			if (pending <= 0) {
				return false;
			}
			pendingEnvelopeTicks = 0;
			extraTicks = pending;
		}

		int voices = this.voiceCount;
		Keyboard kb = this.keyboardModule;
		Module[] envMods = this.envelopeModules;
		int envModCount = this.envelopeModuleCount;
		for (int e = 0; e < eventCount; e++) {
			if (kb != null) {
				if (drainEventPress[e]) {
					kb.notePress(drainEventNote[e], drainEventVelocity[e]);
				} else {
					kb.noteRelease(drainEventNote[e]);
				}
			}
			for (int p = 0; p < 2; p++) {
				for (int m = 0; m < envModCount; m++) {
					Module module = envMods[m];
					for (int voice = 0; voice < voices; voice++) {
						module.doEnvelope(voice);
					}
				}
			}
		}
		for (int p = 0; p < extraTicks; p++) {
			for (int m = 0; m < envModCount; m++) {
				Module module = envMods[m];
				for (int voice = 0; voice < voices; voice++) {
					module.doEnvelope(voice);
				}
			}
		}
		return true;
	}

	private void generateBlock(int frames) {
		int voices = this.voiceCount;
		if (flushPendingEnvelopes()) {
			t = 0;
		}
		int eLinkCount = envelopeOnlyLinks.length;
		for (int i = 0; i < eLinkCount; i++) {
			envelopeOnlyLinks[i].syncBlockFromValue(voices, frames);
		}
		for (int m = 0; m < synthesisModuleCount; m++) {
			synthesisModules[m].doSynthesisBlock(0, voices - 1, frames);
		}
		int sLinkCount = synthesisOutputLinks.length;
		for (int i = 0; i < sLinkCount; i++) {
			synthesisOutputLinks[i].syncValueFromBlock(voices, frames);
		}
		t += frames;
		if (t >= SAMPLERATE_DIV_ENVELOPERATE) {
			t = 0;
			for (int m = 0; m < envelopeModuleCount; m++) {
				Module module = envelopeModules[m];
				for (int voice = 0; voice < voices; voice++) {
					module.doEnvelope(voice);
				}
			}
			for (int m = 0; m < moduleCount; m++) {
				Link link = meterLinks[m];
				if (link != null && link.value != null) {
					Module module = meterModules[m];
					for (int voice = 0; voice < voices; voice++) {
						float val = link.value[voice];
						if (val > module.max) {
							module.max = val;
						}
						if (val < module.min) {
							module.min = val;
						}
					}
				}
			}
		}
	}

	@Override
	public void generate(float[] output) {
		if (outputModule == null) {
			output[0] = 0.0f;
			output[1] = 0.0f;
			return;
		}
		if (blockIndex >= blockSize) {
			generateBlock(blockSize);
			blockIndex = 0;
		}
		output[0] = outputModule.blockLeft[blockIndex];
		output[1] = outputModule.blockRight[blockIndex];
		blockIndex++;
	}

}
