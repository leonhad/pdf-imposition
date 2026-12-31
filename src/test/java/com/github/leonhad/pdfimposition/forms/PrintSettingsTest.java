package com.github.leonhad.pdfimposition.forms;

import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PrintSettingsTest {

	@Test
	public void settingsUseDefaultDpiAndExposeSupportedOptions() throws Exception {
		withSettings(settings -> {
			assertEquals(300, settings.getDpi());
			assertEquals(List.of(150, 200, 300, 600, 120), settings.getSupportedDpiValues());
		});
	}

	@Test
	public void invalidStoredDpiFallsBackToDefault() throws Exception {
		String nodeName = "pdf-imposition-test-" + UUID.randomUUID();
		Preferences preferences = Preferences.userRoot().node(nodeName);
		try {
			preferences.putInt("print.dpi", 400);
			assertEquals(300, new PrintSettings(preferences).getDpi());
		} finally {
			preferences.removeNode();
		}
	}

	@Test
	public void settingsPersistPrinterAndDpi() throws Exception {
		String nodeName = "pdf-imposition-test-" + UUID.randomUUID();
		Preferences preferences = Preferences.userRoot().node(nodeName);
		try {
			PrintSettings settings = new PrintSettings(preferences);
			settings.setPrinterName("Test printer");
			settings.setDpi(600);

			PrintSettings reloaded = new PrintSettings(preferences);
			assertEquals("Test printer", reloaded.getPrinterName());
			assertEquals(600, reloaded.getDpi());
			reloaded.setPrinterName(null);
			assertNull(reloaded.getPrinterName());
		} finally {
			preferences.removeNode();
		}
	}

	@Test
	public void settingsRejectUnsupportedDpi() throws Exception {
		withSettings(settings -> {
			try {
				settings.setDpi(400);
				fail("Expected unsupported DPI to be rejected");
			} catch (IllegalArgumentException expected) {
				assertTrue(expected.getMessage().contains("400"));
			}
		});
	}

	private static void withSettings(SettingsTestAction action) throws Exception {
		String nodeName = "pdf-imposition-test-" + UUID.randomUUID();
		Preferences preferences = Preferences.userRoot().node(nodeName);
		try {
			action.run(new PrintSettings(preferences));
		} finally {
			preferences.removeNode();
		}
	}

	@FunctionalInterface
	private interface SettingsTestAction {
		void run(PrintSettings settings) throws Exception;
	}
}