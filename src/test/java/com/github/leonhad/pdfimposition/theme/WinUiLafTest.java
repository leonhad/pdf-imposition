package com.github.leonhad.pdfimposition.theme;

import java.awt.Color;

import javax.swing.LookAndFeel;
import javax.swing.UIManager;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class WinUiLafTest {

	@Test
	public void installsWinUiInspiredLightDefaults() throws Exception {
		LookAndFeel previousLookAndFeel = UIManager.getLookAndFeel();
		try {
			UIManager.setLookAndFeel(new WinUiLaf());

			assertEquals("WinUI-inspired Light", UIManager.getLookAndFeel().getName());
			assertEquals(8, UIManager.getInt("Component.arc"));
			assertEquals(6, UIManager.getInt("Button.arc"));
			assertEquals(new Color(0, 120, 212), UIManager.getColor("Component.focusColor"));
			assertEquals(new Color(0, 120, 212), UIManager.getColor("Button.default.background"));
			assertNotNull(UIManager.getColor("Panel.background"));
		} finally {
			UIManager.setLookAndFeel(previousLookAndFeel);
		}
	}
}