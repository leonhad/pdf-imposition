package com.github.leonhad.pdfimposition;

import java.util.Locale;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;

import com.github.leonhad.pdfimposition.forms.MainForm;

public class Main {
	public static void main(String[] args) {
		System.setProperty("sun.java2d.uiScale.enabled", "true");
		System.setProperty("sun.java2d.uiScale", "1.5");
		System.setProperty("java.awt.headless", "false");
		if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) {
			System.setProperty("apple.laf.useScreenMenuBar", "true");
			System.setProperty("com.apple.mrj.application.apple.menu.about.name", "PDF Imposition");
		}

		try {
			UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
		} catch (ClassNotFoundException | InstantiationException | IllegalAccessException | UnsupportedLookAndFeelException ex) {
			JOptionPane.showMessageDialog(null, ex.getMessage(), "Unexpected Error", JOptionPane.ERROR_MESSAGE);
		}

		SwingUtilities.invokeLater(() -> {
			var frame = new MainForm(args);
			frame.setVisible(true);
		});
	}
}