package com.gallantrealm.modsynth;

import com.gallantrealm.modsynth.module.Amp;
import com.gallantrealm.modsynth.module.Keyboard;
import com.gallantrealm.modsynth.module.Module;
import com.gallantrealm.modsynth.module.Output;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.ObjectInputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class BuiltInInstrumentsTest {

	private static final double DELTA = 1e-6;

	@Test
	public void testBuiltInFinalAmpsHaveVolume100AndCC7() throws Exception {
		File instrumentsDir = new File("src/main/assets/Instruments");
		if (!instrumentsDir.exists()) {
			instrumentsDir = new File("app/src/main/assets/Instruments");
		}
		assertTrue("Expected Instruments directory at " + instrumentsDir.getAbsolutePath(), instrumentsDir.isDirectory());

		File[] files = instrumentsDir.listFiles((dir, name) -> name.endsWith(".modsynth"));
		assertNotNull(files);
		assertTrue("Expected built-in instruments to exist", files.length > 0);
		Arrays.sort(files);

		for (File file : files) {
			Instrument instrument;
			try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(file))) {
				instrument = (Instrument) in.readObject();
			}
			assertNotNull("Failed to deserialize " + file.getName(), instrument);

			List<Amp> finalAmps = findFinalAmps(instrument);
			if ("OP6+.modsynth".equals(file.getName())) {
				assertTrue("OP6+ has no Amp modules", finalAmps.isEmpty());
				continue;
			}

			assertFalse("Expected at least one final Amp in " + file.getName(), finalAmps.isEmpty());
			Set<Amp> finalAmpSet = new HashSet<>(finalAmps);

			for (Amp amp : finalAmps) {
				assertEquals(file.getName() + " final Amp volume should be 1.0 (100)", 1.0, amp.volume, DELTA);
				assertNotNull(file.getName() + " final Amp volumeCC should not be null", amp.volumeCC);
				assertEquals(file.getName() + " final Amp volumeCC should be CC 7", 7, amp.volumeCC.cc);
				assertEquals(file.getName() + " final Amp volumeCC minRange", 0, amp.volumeCC.minRange);
				assertEquals(file.getName() + " final Amp volumeCC maxRange", 100, amp.volumeCC.maxRange);
				assertFalse(file.getName() + " final Amp volumeCC should not be inverted", amp.volumeCC.invert);

				// Verify CC 7 updates volume as expected
				amp.initialize(1, 44100);
				amp.updateCC(7, 0.5);
				assertEquals(file.getName() + " CC 7 at 0.5", 0.5, amp.volume, DELTA);
				amp.updateCC(7, 1.0);
				assertEquals(file.getName() + " CC 7 at 1.0", 1.0, amp.volume, DELTA);
			}

			// Verify non-final modulator Amps (e.g. FreqMod, Scratcher) are not bound to CC 7
			for (Module module : instrument.modules) {
				if (module instanceof Amp && !finalAmpSet.contains(module)) {
					Amp modAmp = (Amp) module;
					int cc = modAmp.volumeCC == null ? 0 : modAmp.volumeCC.cc;
					assertEquals(file.getName() + " non-final Amp should not be bound to CC 7", 0, cc);
				}
			}
		}
	}

	@Test
	public void testBuiltInInstrumentsHaveNoHiddenPortamento() throws Exception {
		File instrumentsDir = new File("src/main/assets/Instruments");
		if (!instrumentsDir.exists()) {
			instrumentsDir = new File("app/src/main/assets/Instruments");
		}
		File[] files = instrumentsDir.listFiles((dir, name) -> name.endsWith(".modsynth"));
		assertNotNull(files);
		Arrays.sort(files);

		StringBuilder hidden = new StringBuilder();
		for (File file : files) {
			Instrument instrument;
			try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(file))) {
				instrument = (Instrument) in.readObject();
			}
			Keyboard kb = instrument.getKeyboardModule();
			if (kb != null && kb.portamento != 0.0) {
				int progress = Keyboard.portamentoToProgress(kb.portamento);
				if (progress == 0 || kb.portamento < Keyboard.MIN_PORTAMENTO) {
					hidden.append(file.getName())
						.append(" (voices=").append(kb.voices)
						.append(", portamento=").append(kb.portamento)
						.append(")\n");
				}
			}
		}
		assertEquals("Instruments with hidden or sub-threshold portamento:\n" + hidden, 0, hidden.length());
	}

	private static List<Amp> findFinalAmps(Instrument instrument) {
		Output output = instrument.getOutputModule();
		List<Amp> result = new ArrayList<>();
		if (output == null) {
			return result;
		}
		Set<Module> visited = new HashSet<>();
		Queue<Module> queue = new ArrayDeque<>();
		visited.add(output);
		queue.add(output);

		while (!queue.isEmpty()) {
			Module current = queue.poll();
			for (Module.Link link : getAudioInputs(current)) {
				if (link == null || link.module == null) {
					continue;
				}
				Module upstream = link.module;
				if (!visited.add(upstream)) {
					continue;
				}
				if (upstream instanceof Amp) {
					result.add((Amp) upstream);
				} else {
					queue.add(upstream);
				}
			}
		}
		return result;
	}

	private static List<Module.Link> getAudioInputs(Module module) {
		List<Module.Link> links = new ArrayList<>();
		if (module.modLinks) {
			if (module.input1 != null) links.add(module.input1);
			if (module.input2 != null) links.add(module.input2);
			if (module.input3 != null) links.add(module.input3);
		} else {
			if (module.input1 != null) links.add(module.input1);
			if (module.input3 != null) links.add(module.input3);
		}
		return links;
	}
}
