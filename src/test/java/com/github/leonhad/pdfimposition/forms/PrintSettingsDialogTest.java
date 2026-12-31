package com.github.leonhad.pdfimposition.forms;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.prefs.Preferences;

import javax.print.PrintService;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;

import org.junit.Assume;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class PrintSettingsDialogTest {

	@Test
	public void printerChoicesIncludeDefaultAvailableAndUnavailablePrinters() {
		PrintService printService = printService("Office printer");

		List<PrintSettingsDialog.PrinterChoice> defaults = PrintSettingsDialog.printerChoices(null, printService);
		assertEquals(2, defaults.size());
		assertEquals("System default", defaults.get(0).label());
		assertNull(defaults.get(0).printerName());

		List<PrintSettingsDialog.PrinterChoice> available =
				PrintSettingsDialog.printerChoices("Office printer", printService);
		assertEquals(2, available.size());
		assertEquals("Office printer", available.get(1).label());
		assertEquals("Office printer", available.get(1).printerName());

		List<PrintSettingsDialog.PrinterChoice> unavailable =
				PrintSettingsDialog.printerChoices("Missing printer", printService);
		assertEquals(3, unavailable.size());
		assertEquals("Unavailable: Missing printer", unavailable.get(2).label());
		assertEquals("Missing printer", unavailable.get(2).printerName());
	}

	@Test
	public void dialogRendersSavedChoicesAndSavePersistsChanges() throws Exception {
		withSettings(settings -> {
			String printerName = "Missing printer " + UUID.randomUUID();
			settings.setPrinterName(printerName);
			withDialog(settings, dialog -> {
				JComboBox<?> printerChoices = printerChoices(dialog);
				JComboBox<?> dpiChoices = dpiChoices(dialog);
				assertEquals("Unavailable: " + printerName, printerChoices.getSelectedItem().toString());
				assertEquals(Integer.valueOf(300), dpiChoices.getSelectedItem());
				assertEquals("System default", render(printerChoices, printerChoices.getItemAt(0), 0));
				assertEquals("300 dpi", render(dpiChoices, dpiChoices.getSelectedItem(), dpiChoices.getSelectedIndex()));
				assertEquals("Other printer", render(printerChoices, "Other printer", -1));
				assertEquals("Other resolution", render(dpiChoices, "Other resolution", -1));

				dpiChoices.setSelectedItem(600);
				button(dialog, "Save").doClick();
				assertEquals(printerName, settings.getPrinterName());
				assertEquals(600, settings.getDpi());
			});
		});
	}

	@Test
	public void cancelDiscardsDialogChanges() throws Exception {
		withSettings(settings -> {
			settings.setPrinterName("Saved printer");
			settings.setDpi(200);
			withDialog(settings, dialog -> {
				printerChoices(dialog).setSelectedIndex(0);
				dpiChoices(dialog).setSelectedItem(600);
				button(dialog, "Cancel").doClick();
				assertEquals("Saved printer", settings.getPrinterName());
				assertEquals(200, settings.getDpi());
			});
		});
	}

	private static PrintService printService(String name) {
		return (PrintService) Proxy.newProxyInstance(PrintService.class.getClassLoader(),
				new Class<?>[] {PrintService.class}, (proxy, method, args) -> {
					if ("getName".equals(method.getName())) {
						return name;
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}

	private static JComboBox<?> printerChoices(PrintSettingsDialog dialog) {
		JComboBox<?> comboBox = findComboBox(dialog.getContentPane(),
				choices -> choices.getItemCount() > 0 && "System default".equals(choices.getItemAt(0).toString()));
		assertNotNull(comboBox);
		return comboBox;
	}

	private static JComboBox<?> dpiChoices(PrintSettingsDialog dialog) {
		JComboBox<?> comboBox = findComboBox(dialog.getContentPane(),
				choices -> choices.getItemCount() > 0 && choices.getItemAt(0) instanceof Integer);
		assertNotNull(comboBox);
		return comboBox;
	}

	private static JButton button(PrintSettingsDialog dialog, String text) {
		JButton button = findComponent(dialog.getContentPane(), JButton.class,
				candidate -> text.equals(candidate.getText()));
		assertNotNull(button);
		return button;
	}

	private static JComboBox<?> findComboBox(Container container, Predicate<JComboBox<?>> condition) {
		for (Component component : container.getComponents()) {
			if (component instanceof JComboBox<?> comboBox && condition.test(comboBox)) {
				return comboBox;
			}
			if (component instanceof Container child) {
				JComboBox<?> comboBox = findComboBox(child, condition);
				if (comboBox != null) {
					return comboBox;
				}
			}
		}
		return null;
	}

	private static <T extends Component> T findComponent(Container container, Class<T> type,
			Predicate<T> condition) {
		for (Component component : container.getComponents()) {
			if (type.isInstance(component)) {
				T candidate = type.cast(component);
				if (condition.test(candidate)) {
					return candidate;
				}
			}
			if (component instanceof Container child) {
				T candidate = findComponent(child, type, condition);
				if (candidate != null) {
					return candidate;
				}
			}
		}
		return null;
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static String render(JComboBox<?> comboBox, Object value, int index) {
		Component rendered = ((ListCellRenderer) comboBox.getRenderer())
				.getListCellRendererComponent(new JList<>(), value, index, false, false);
		return ((JLabel) rendered).getText();
	}

	private static void withDialog(PrintSettings settings, DialogTestAction action) throws Exception {
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		SwingUtilities.invokeAndWait(() -> {
			MainForm owner = new MainForm(new String[0]);
			PrintSettingsDialog dialog = null;
			try {
				dialog = new PrintSettingsDialog(owner, settings);
				action.run(dialog);
			} finally {
				if (dialog != null) {
					dialog.dispose();
				}
				owner.dispose();
			}
		});
	}

	private static void withSettings(SettingsTestAction action) throws Exception {
		String nodeName = "pdf-imposition-dialog-test-" + UUID.randomUUID();
		Preferences preferences = Preferences.userRoot().node(nodeName);
		try {
			action.run(new PrintSettings(preferences));
		} finally {
			preferences.removeNode();
		}
	}

	@FunctionalInterface
	private interface DialogTestAction {
		void run(PrintSettingsDialog dialog);
	}

	@FunctionalInterface
	private interface SettingsTestAction {
		void run(PrintSettings settings) throws Exception;
	}
}