package com.github.leonhad.pdfimposition.forms;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.Assume;
import org.junit.Test;

import com.github.leonhad.pdfimposition.imposition.ImpositionSettings;
import com.github.leonhad.pdfimposition.project.ImpositionProjectFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class MainFormWorkflowTest {

	@Test
	public void renderDpiHonorsDimensionLimitForOversizedPages() {
		float dpi = MainForm.calculateRenderDpi(14_400, 14_400, 0, 1.0, 1.0);
		assertTrue(dpi < 24);
		assertTrue(14_400 * dpi / 72 <= 2048.01);

		float rotatedDpi = MainForm.calculateRenderDpi(14_400, 720, 90, 2.0, 4.0);
		assertTrue(14_400 * rotatedDpi / 72 <= 2048.01);

		float userUnitDpi = MainForm.calculateRenderDpi(14_400, 720, 0, 10, 1.0, 1.0);
		assertTrue(144_000 * userUnitDpi / 72 <= 2048.01);
	}

	@Test
	public void impositionControlsBuildSettingsAndPaintFoldDiagrams() throws Exception {
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		MainForm form = createForm(new String[0]);
		try {
			JComboBox<?> paperSize = field(form, "paperSize", JComboBox.class);
			Object customPaper = findChoice(paperSize, "Custom");
			paperSize.setSelectedItem(customPaper);
			assertTrue(field(form, "customWidthMm", JSpinner.class).isEnabled());
			assertTrue(field(form, "customHeightMm", JSpinner.class).isEnabled());
			field(form, "customWidthMm", JSpinner.class).setValue(320.0);
			field(form, "customHeightMm", JSpinner.class).setValue(450.0);
			field(form, "marginTopMm", JSpinner.class).setValue(5.0);
			field(form, "marginRightMm", JSpinner.class).setValue(6.0);
			field(form, "marginBottomMm", JSpinner.class).setValue(7.0);
			field(form, "marginLeftMm", JSpinner.class).setValue(8.0);
			field(form, "folioSections", JSpinner.class).setValue(3);
			((JComboBox<?>) field(form, "backOrientation", JComboBox.class)).setSelectedIndex(1);
			((javax.swing.JCheckBox) field(form, "equalFlyleaves", javax.swing.JCheckBox.class)).setSelected(false);
			((javax.swing.JCheckBox) field(form, "foldingGuides", javax.swing.JCheckBox.class)).setSelected(true);
			((javax.swing.JCheckBox) field(form, "bleedEnabled", javax.swing.JCheckBox.class)).doClick();
			field(form, "bleedMm", JSpinner.class).setValue(4.0);
			((javax.swing.JCheckBox) field(form, "gripperEnabled", javax.swing.JCheckBox.class)).doClick();
			((JComboBox<?>) field(form, "gripperEdge", JComboBox.class)).setSelectedIndex(0);
			field(form, "gripperWidthMm", JSpinner.class).setValue(12.0);
			((javax.swing.JCheckBox) field(form, "registrationMarks", javax.swing.JCheckBox.class)).setSelected(true);
			((javax.swing.JCheckBox) field(form, "collationMarks", javax.swing.JCheckBox.class)).setSelected(true);
			((javax.swing.JCheckBox) field(form, "creepEnabled", javax.swing.JCheckBox.class)).doClick();
			field(form, "creepPerSheetMm", JSpinner.class).setValue(0.2);

			JComponent pagesPerSheet = field(form, "pagesPerSheet", JComponent.class);
			List<Component> diagrams = new ArrayList<>();
			collectDiagrams(pagesPerSheet, diagrams);
			assertEquals(3, diagrams.size());
			for (Component diagram : diagrams) {
				diagram.setSize(diagram.getPreferredSize());
				BufferedImage image = new BufferedImage(diagram.getWidth(), diagram.getHeight(),
						BufferedImage.TYPE_INT_ARGB);
				Graphics2D graphics = image.createGraphics();
				try {
					diagram.paint(graphics);
				} finally {
					graphics.dispose();
				}
			}

			field(form, "pagesPerSheet4", javax.swing.JRadioButton.class).doClick();
			ImpositionSettings fourUp = createSettings(form);
			assertEquals(4, fourUp.getPagesPerSheet());
			assertTrue(fourUp.isInvertedBack());
			assertFalse(fourUp.isEqualFlyleaves());
			assertTrue(fourUp.isFoldingGuides());
			assertTrue(fourUp.isBleedEnabled());
			assertTrue(fourUp.isGripperEnabled());
			assertTrue(fourUp.isRegistrationMarks());
			assertTrue(fourUp.isCollationMarks());
			assertTrue(fourUp.isCreepCompensation());
			field(form, "pagesPerSheet8", javax.swing.JRadioButton.class).doClick();
			assertEquals(8, createSettings(form).getPagesPerSheet());
		} finally {
			disposeForm(form);
		}
	}

	@Test
	public void savesAndOpensProjectWithRelativePdfAndRestoredOptions() throws Exception {
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		Path source = createPdf(3);
		Path projectPath = Path.of("target", "main-form-project-test-" + System.nanoTime() + ".ipp")
				.toAbsolutePath();
		MainForm form = createForm(new String[] {source.toString()});
		MainForm reopened = null;
		try {
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(field(form, "saveProjectMenuItem", JMenuItem.class).isEnabled());
				JComboBox<?> paperSize = field(form, "paperSize", JComboBox.class);
				paperSize.setSelectedItem(findChoice(paperSize, "Custom"));
				field(form, "customWidthMm", JSpinner.class).setValue(320.0);
				field(form, "customHeightMm", JSpinner.class).setValue(450.0);
				field(form, "pagesPerSheet4", javax.swing.JRadioButton.class).setSelected(true);
				field(form, "folioSections", JSpinner.class).setValue(3);
				field(form, "marginTopMm", JSpinner.class).setValue(5.0);
				field(form, "marginRightMm", JSpinner.class).setValue(6.0);
				field(form, "marginBottomMm", JSpinner.class).setValue(7.0);
				field(form, "marginLeftMm", JSpinner.class).setValue(8.0);
				((javax.swing.JComboBox<?>) field(form, "backOrientation", JComboBox.class)).setSelectedIndex(1);
				((javax.swing.JCheckBox) field(form, "equalFlyleaves", javax.swing.JCheckBox.class)).setSelected(false);
				((javax.swing.JCheckBox) field(form, "foldingGuides", javax.swing.JCheckBox.class)).setSelected(true);
				((javax.swing.JCheckBox) field(form, "bleedEnabled", javax.swing.JCheckBox.class)).setSelected(true);
				field(form, "bleedMm", JSpinner.class).setValue(4.0);
				((javax.swing.JCheckBox) field(form, "gripperEnabled", javax.swing.JCheckBox.class)).setSelected(true);
				((JComboBox<?>) field(form, "gripperEdge", JComboBox.class))
						.setSelectedItem(ImpositionSettings.GripperEdge.TOP);
				field(form, "gripperWidthMm", JSpinner.class).setValue(12.0);
				((javax.swing.JCheckBox) field(form, "registrationMarks", javax.swing.JCheckBox.class)).setSelected(true);
				((javax.swing.JCheckBox) field(form, "collationMarks", javax.swing.JCheckBox.class)).setSelected(true);
				((javax.swing.JCheckBox) field(form, "creepEnabled", javax.swing.JCheckBox.class)).setSelected(true);
				field(form, "creepPerSheetMm", JSpinner.class).setValue(0.2);
				invoke(form, "saveProject", new Class<?>[] {Path.class}, projectPath);
			});

			ImpositionProjectFile.Project project = ImpositionProjectFile.read(projectPath);
			assertEquals(source.getFileName().toString(), project.pdfPath());
			disposeForm(form);

			reopened = createForm(new String[0]);
			MainForm projectForm = reopened;
			SwingUtilities.invokeAndWait(() -> invoke(projectForm, "loadProject", new Class<?>[] {Path.class}, projectPath));
			SwingUtilities.invokeAndWait(() -> {
				assertEquals(source.toAbsolutePath().normalize(), field(projectForm, "sourcePath", Path.class));
				ImpositionSettings settings = createSettings(projectForm);
				assertEquals(4, settings.getPagesPerSheet());
				assertEquals(3, settings.getFolioSections());
				assertEquals(320.0 * 72 / 25.4, settings.getSheetWidth(), 0.0001);
				assertEquals(450.0 * 72 / 25.4, settings.getSheetHeight(), 0.0001);
				assertEquals(5.0 * 72 / 25.4, settings.getMarginTop(), 0.0001);
				assertEquals(6.0 * 72 / 25.4, settings.getMarginRight(), 0.0001);
				assertEquals(7.0 * 72 / 25.4, settings.getMarginBottom(), 0.0001);
				assertEquals(8.0 * 72 / 25.4, settings.getMarginLeft(), 0.0001);
				assertTrue(settings.isInvertedBack());
				assertFalse(settings.isEqualFlyleaves());
				assertTrue(settings.isFoldingGuides());
				assertTrue(settings.isBleedEnabled());
				assertEquals(4.0 * 72 / 25.4, settings.getBleed(), 0.0001);
				assertTrue(settings.isGripperEnabled());
				assertEquals(12.0 * 72 / 25.4, settings.getGripperWidth(), 0.0001);
				assertEquals(ImpositionSettings.GripperEdge.TOP, settings.getGripperEdge());
				assertTrue(settings.isRegistrationMarks());
				assertTrue(settings.isCollationMarks());
				assertTrue(settings.isCreepCompensation());
				assertEquals(0.2 * 72 / 25.4, settings.getCreepPerSheet(), 0.0001);
			});
		} finally {
			disposeForm(form);
			disposeForm(reopened);
			Files.deleteIfExists(source);
			Files.deleteIfExists(projectPath);
		}
	}

	@Test
	public void mainFormLoadsPdfNavigatesZoomsPreviewsAndSavesImposedPdf() throws Exception {
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		Path source = createPdf(5);
		Path output = Path.of("target", "main-form-imposed-test-" + System.nanoTime() + ".pdf");
		MainForm form = createForm(new String[] {source.toString()});
		try {
			await(() -> field(form, "previewDocument", Object.class) != null
					&& firstPageHasIcon(form));
			SwingUtilities.invokeAndWait(() -> {
				assertEquals(0, field(form, "pagesView", javax.swing.JPanel.class).getComponentCount());
				JToggleButton previewButton = field(form, "previewImposedButton", JToggleButton.class);
				assertTrue(previewButton.isSelected());
				previewButton.doClick();
				assertNull(field(form, "previewDocument", Object.class));
			});
			await(() -> field(form, "previewDocument", Object.class) == null && firstPageHasIcon(form));
			SwingUtilities.invokeAndWait(() -> {
				JTextField pageNumber = field(form, "pageNumberField", JTextField.class);
				assertTrue(pageNumber.isEnabled());
				assertTrue(field(form, "nextButton", JButton.class).isEnabled());
				pageNumber.setText("not a page");
				pageNumber.postActionEvent();
				assertEquals("1", pageNumber.getText());
				pageNumber.setText("999");
				pageNumber.postActionEvent();
				assertEquals("1", pageNumber.getText());
				pageNumber.setText("2");
				pageNumber.postActionEvent();
			});
			await(() -> field(form, "currentPage", Integer.class).intValue() == 1);
			SwingUtilities.invokeAndWait(() -> {
				assertEquals(1, field(form, "currentPage", Integer.class).intValue());
				invoke(form, "showPage", new Class<?>[] {int.class, boolean.class}, -1, true);
				invoke(form, "showPage", new Class<?>[] {int.class, boolean.class}, 100, true);

				double initialZoom = field(form, "zoomFactor", Double.class);
				field(form, "zoomInButton", JButton.class).doClick();
				assertEquals(initialZoom + 0.25, field(form, "zoomFactor", Double.class), 0.001);
				field(form, "zoomOutButton", JButton.class).doClick();
				assertEquals(initialZoom, field(form, "zoomFactor", Double.class), 0.001);
				field(form, "zoom100Button", JButton.class).doClick();
				JComponent viewport = field(form, "pageScrollPane", javax.swing.JScrollPane.class).getViewport();
				invoke(form, "handleZoomWheel", new Class<?>[] {MouseWheelEvent.class},
						wheelEvent(viewport, InputEvent.CTRL_DOWN_MASK, -1));
				assertEquals(1.25, field(form, "zoomFactor", Double.class), 0.001);
				invoke(form, "handleZoomWheel", new Class<?>[] {MouseWheelEvent.class},
						wheelEvent(viewport, 0, 1));
				field(form, "zoom100Button", JButton.class).doClick();
				field(form, "fitPageButton", JButton.class).doClick();
				field(form, "fitWidthButton", JButton.class).doClick();
				invoke(form, "saveImposedPdf", new Class<?>[] {java.io.File.class}, output.toFile());
				form.dispose();
			});
			ExecutorService executor = field(form, "renderExecutor", ExecutorService.class);
			assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
			awaitFile(output);
			try (PDDocument imposed = Loader.loadPDF(output.toFile())) {
				assertTrue(imposed.getNumberOfPages() > 0);
			}
		} finally {
			disposeForm(form);
			Files.deleteIfExists(source);
			Files.deleteIfExists(output);
		}
	}

	@Test
	public void aboutDialogDisplaysAndClosesWithButtonOrEscape() throws Exception {
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		MainForm owner = createForm(new String[0]);
		try {
			SwingUtilities.invokeAndWait(() -> {
				AboutForm about = new AboutForm(owner);
				JButton ok = findButton(about, "OK");
				assertNotNull(ok);
				ok.doClick();
				assertFalse(about.isVisible());

				AboutForm second = new AboutForm(owner);
				JButton secondOk = findButton(second, "OK");
				KeyEvent escape = new KeyEvent(secondOk, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
						0, KeyEvent.VK_ESCAPE, (char) KeyEvent.VK_ESCAPE);
				for (java.awt.event.KeyListener listener : secondOk.getKeyListeners()) {
					listener.keyPressed(escape);
				}
				assertFalse(second.isVisible());
			});
		} finally {
			disposeForm(owner);
		}
	}

	private static MainForm createForm(String[] args) throws Exception {
		AtomicReference<MainForm> reference = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> reference.set(new MainForm(args)));
		return reference.get();
	}

	private static void disposeForm(MainForm form) throws Exception {
		if (form == null) {
			return;
		}
		SwingUtilities.invokeAndWait(form::dispose);
		ExecutorService executor = field(form, "renderExecutor", ExecutorService.class);
		assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
	}

	private static Path createPdf(int pageCount) throws Exception {
		Path path = Path.of("target", "main-form-source-test-" + System.nanoTime() + ".pdf");
		try (PDDocument document = new PDDocument()) {
			for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
				PDPage page = new PDPage(PDRectangle.LETTER);
				if (pageIndex == 1) {
					page.setRotation(90);
				} else if (pageIndex == 2) {
					page.setRotation(270);
				}
				document.addPage(page);
			}
			document.save(path.toFile());
		}
		return path;
	}

	private static void await(java.util.function.BooleanSupplier condition) throws Exception {
		for (int attempt = 0; attempt < 400; attempt++) {
			AtomicBoolean completed = new AtomicBoolean();
			SwingUtilities.invokeAndWait(() -> completed.set(condition.getAsBoolean()));
			if (completed.get()) {
				return;
			}
			Thread.sleep(25);
		}
		fail("Timed out waiting for the PDF preview to render");
	}

	private static boolean firstPageHasIcon(MainForm form) {
		Map<?, ?> renderedPageCache = field(form, "renderedPageCache", Map.class);
		return renderedPageCache.containsKey(0);
	}

	private static void awaitFile(Path file) throws Exception {
		for (int attempt = 0; attempt < 400 && !Files.exists(file); attempt++) {
			Thread.sleep(25);
		}
		assertTrue("Imposed output was not created", Files.exists(file));
	}

	private static MouseWheelEvent wheelEvent(Component source, int modifiers, int rotation) {
		return new MouseWheelEvent(source, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), modifiers,
				0, 0, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation);
	}

	private static ImpositionSettings createSettings(MainForm form) {
		return (ImpositionSettings) invoke(form, "createImpositionSettings", new Class<?>[0]);
	}

	private static Object findChoice(JComboBox<?> comboBox, String text) {
		for (int index = 0; index < comboBox.getItemCount(); index++) {
			Object choice = comboBox.getItemAt(index);
			if (text.equals(choice.toString())) {
				return choice;
			}
		}
		throw new AssertionError("Missing choice: " + text);
	}

	private static void collectDiagrams(Container parent, List<Component> diagrams) {
		for (Component component : parent.getComponents()) {
			if (component.getClass().getName().endsWith("$FoldingOrderDiagram")) {
				diagrams.add(component);
			}
			if (component instanceof Container child) {
				collectDiagrams(child, diagrams);
			}
		}
	}

	private static JButton findButton(Container parent, String text) {
		for (Component component : parent.getComponents()) {
			if (component instanceof JButton button && text.equals(button.getText())) {
				return button;
			}
			if (component instanceof Container child) {
				JButton button = findButton(child, text);
				if (button != null) {
					return button;
				}
			}
		}
		return null;
	}

	private static Object invoke(MainForm form, String name, Class<?>[] parameterTypes, Object... args) {
		try {
			Method method = MainForm.class.getDeclaredMethod(name, parameterTypes);
			method.setAccessible(true);
			return method.invoke(form, args);
		} catch (ReflectiveOperationException e) {
			Throwable cause = e instanceof InvocationTargetException invocation ? invocation.getCause() : e;
			throw new AssertionError(cause);
		}
	}

	private static <T> T field(MainForm form, String name, Class<T> type) {
		try {
			Field field = MainForm.class.getDeclaredField(name);
			field.setAccessible(true);
			return type.cast(field.get(form));
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}
}