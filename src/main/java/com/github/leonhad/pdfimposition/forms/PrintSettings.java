package com.github.leonhad.pdfimposition.forms;

import java.util.List;
import java.util.prefs.Preferences;

public final class PrintSettings {
	private static final String DPI_KEY = "print.dpi";
	private static final String PRINTER_KEY = "print.printer";
	private static final int DEFAULT_DPI = 300;
	private static final List<Integer> SUPPORTED_DPI_VALUES = List.of(150, 200, 300, 600, 120);

	private final Preferences preferences;

	public PrintSettings() {
		this(Preferences.userNodeForPackage(PrintSettings.class));
	}

	PrintSettings(Preferences preferences) {
		this.preferences = preferences;
	}

	public int getDpi() {
		int dpi = preferences.getInt(DPI_KEY, DEFAULT_DPI);
		return SUPPORTED_DPI_VALUES.contains(dpi) ? dpi : DEFAULT_DPI;
	}

	public void setDpi(int dpi) {
		if (!SUPPORTED_DPI_VALUES.contains(dpi)) {
			throw new IllegalArgumentException("Unsupported print DPI: " + dpi);
		}
		preferences.putInt(DPI_KEY, dpi);
	}

	public String getPrinterName() {
		return preferences.get(PRINTER_KEY, null);
	}

	public void setPrinterName(String printerName) {
		if (printerName == null || printerName.isBlank()) {
			preferences.remove(PRINTER_KEY);
		} else {
			preferences.put(PRINTER_KEY, printerName);
		}
	}

	public List<Integer> getSupportedDpiValues() {
		return SUPPORTED_DPI_VALUES;
	}
}