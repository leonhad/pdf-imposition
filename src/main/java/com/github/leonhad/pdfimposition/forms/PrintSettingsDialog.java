package com.github.leonhad.pdfimposition.forms;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.print.PrinterJob;
import java.util.ArrayList;
import java.util.List;

import javax.print.PrintService;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.WindowConstants;

final class PrintSettingsDialog extends JDialog {
	private final transient PrintSettings settings;
	private final JComboBox<PrinterChoice> printerChoices;
	private final JComboBox<Integer> dpiChoices;

	PrintSettingsDialog(MainForm owner, PrintSettings settings) {
		super(owner, "Print Settings", true);
		this.settings = settings;
		setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

		List<PrinterChoice> choices = printerChoices(settings.getPrinterName(), PrinterJob.lookupPrintServices());
		printerChoices = new JComboBox<>(choices.toArray(PrinterChoice[]::new));
		for (PrinterChoice choice : choices) {
			if (java.util.Objects.equals(choice.printerName(), settings.getPrinterName())) {
				printerChoices.setSelectedItem(choice);
				break;
			}
		}
		printerChoices.setRenderer(new DefaultListCellRenderer() {
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index,
					boolean isSelected, boolean cellHasFocus) {
				Object label = value instanceof PrinterChoice choice ? choice.label() : value;
				return super.getListCellRendererComponent(list, label, index, isSelected, cellHasFocus);
			}
		});
		dpiChoices = new JComboBox<>(settings.getSupportedDpiValues().toArray(Integer[]::new));
		dpiChoices.setSelectedItem(settings.getDpi());
		dpiChoices.setRenderer(new DefaultListCellRenderer() {
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index,
					boolean isSelected, boolean cellHasFocus) {
				Object label = value instanceof Integer dpi ? dpi + " dpi" : value;
				return super.getListCellRendererComponent(list, label, index, isSelected, cellHasFocus);
			}
		});

		JPanel fields = new JPanel(new GridBagLayout());
		GridBagConstraints labelConstraints = new GridBagConstraints();
		labelConstraints.gridx = 0;
		labelConstraints.anchor = GridBagConstraints.WEST;
		labelConstraints.insets = new Insets(4, 4, 4, 8);
		GridBagConstraints controlConstraints = new GridBagConstraints();
		controlConstraints.gridx = 1;
		controlConstraints.weightx = 1.0;
		controlConstraints.fill = GridBagConstraints.HORIZONTAL;
		controlConstraints.insets = new Insets(4, 0, 4, 4);
		labelConstraints.gridy = 0;
		controlConstraints.gridy = 0;
		fields.add(new JLabel("Default printer:"), labelConstraints);
		fields.add(printerChoices, controlConstraints);
		labelConstraints.gridy = 1;
		controlConstraints.gridy = 1;
		fields.add(new JLabel("Print resolution:"), labelConstraints);
		fields.add(dpiChoices, controlConstraints);
		fields.setBorder(BorderFactory.createEmptyBorder(12, 12, 4, 12));

		JButton saveButton = new JButton("Save");
		saveButton.addActionListener(event -> saveSettings());
		JButton cancelButton = new JButton("Cancel");
		cancelButton.addActionListener(event -> dispose());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		buttons.add(cancelButton);
		buttons.add(saveButton);
		buttons.setBorder(BorderFactory.createEmptyBorder(0, 8, 8, 8));

		add(fields, BorderLayout.CENTER);
		add(buttons, BorderLayout.SOUTH);
		getRootPane().setDefaultButton(saveButton);
		pack();
		setLocationRelativeTo(owner);
	}

	private void saveSettings() {
		PrinterChoice selectedPrinter = (PrinterChoice) printerChoices.getSelectedItem();
		if (selectedPrinter != null) {
			settings.setPrinterName(selectedPrinter.printerName());
		}
		settings.setDpi((Integer) dpiChoices.getSelectedItem());
		dispose();
	}

	static List<PrinterChoice> printerChoices(String selectedPrinterName, PrintService... printServices) {
		List<PrinterChoice> choices = new ArrayList<>();
		choices.add(new PrinterChoice("System default", null));
		boolean selectedPrinterFound = selectedPrinterName == null;
		for (PrintService service : printServices) {
			String name = service.getName();
			choices.add(new PrinterChoice(name, name));
			if (name.equals(selectedPrinterName)) {
				selectedPrinterFound = true;
			}
		}
		if (selectedPrinterName != null && !selectedPrinterFound) {
			choices.add(new PrinterChoice("Unavailable: " + selectedPrinterName, selectedPrinterName));
		}
		return choices;
	}

	record PrinterChoice(String label, String printerName) {
		@Override
		public String toString() {
			return label;
		}
	}
}