package com.github.leonhad.pdfimposition.forms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.PrinterJob;
import java.io.IOException;

import javax.swing.SwingUtilities;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.Assume;
import org.junit.Test;

import com.github.leonhad.pdfimposition.exception.PrintDialogException;

public class UiHelpersTest {

	@Test
	public void closePrintDocumentReturnsOriginalFailureWhenDocumentIsNull() {
		IOException failure = new IOException("print failed");
		assertSame(failure, MainForm.closePrintDocument(null, failure, false));
		assertNull(MainForm.closePrintDocument(null, null, false));
	}

	@Test
	public void closePrintDocumentClosesDocumentAndPropagatesFailure() throws IOException {
		try (PDDocument document = new PDDocument()) {
			assertNull(MainForm.closePrintDocument(document, null, false));
		}
	}

	@Test
	public void closePrintDocumentSuppressesCloseErrorUnlessCancelled() {
		IOException closeFailure = new IOException("close failed");
		PDDocument failingDocument = new PDDocument() {
			@Override
			public void close() throws IOException {
				throw closeFailure;
			}
		};

		assertSame(closeFailure, MainForm.closePrintDocument(failingDocument, null, false));
		assertNull(MainForm.closePrintDocument(failingDocument, null, true));

		IOException printFailure = new IOException("print failed");
		assertSame(printFailure, MainForm.closePrintDocument(failingDocument, printFailure, false));
		assertEquals(1, printFailure.getSuppressed().length);
	}

	@Test
	public void hiDpiImageIconScalesLogicalSizeAndPaintsSmoothedImage() {
		BufferedImage image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				image.setRGB(x, y, 0xFFFF0000);
			}
		}

		MainForm.HiDpiImageIcon icon = new MainForm.HiDpiImageIcon(image, 2.0);
		assertEquals(64, icon.getIconWidth());
		assertEquals(64, icon.getIconHeight());

		BufferedImage target = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = target.createGraphics();
		try {
			icon.paintIcon(null, graphics, 0, 0);
		} finally {
			graphics.dispose();
		}
		assertEquals(0xFFFF0000, target.getRGB(5, 5));
	}

	@Test
	public void showPrintDialogReturnsUserChoice() throws PrintDialogException {
		assertTrue(MainForm.showPrintDialog(new StubPrinterJob(true, null)));
		assertFalse(MainForm.showPrintDialog(new StubPrinterJob(false, null)));
	}

	@Test
	public void showPrintDialogWrapsDialogFailure() {
		IllegalStateException failure = new IllegalStateException("dialog unavailable");
		try {
			MainForm.showPrintDialog(new StubPrinterJob(false, failure));
			fail("Expected PrintDialogException");
		} catch (PrintDialogException expected) {
			assertSame(failure, expected.getCause());
		}
	}

	@Test
	public void showPrintDialogWrapsInterruptedWait() {
		Thread.currentThread().interrupt();
		try {
			MainForm.showPrintDialog(new StubPrinterJob(false, null));
			fail("Expected PrintDialogException");
		} catch (PrintDialogException expected) {
			assertTrue(expected.getCause() instanceof InterruptedException);
		} finally {
			Thread.interrupted();
		}
	}

	@Test
	public void showPrintDialogWrapsUnexpectedDialogError() {
		AssertionError failure = new AssertionError("dialog crashed");
		try {
			MainForm.showPrintDialog(new StubPrinterJob(false, null, failure));
			fail("Expected PrintDialogException");
		} catch (PrintDialogException expected) {
			assertTrue(expected.getCause() instanceof java.lang.reflect.InvocationTargetException);
			assertSame(failure, expected.getCause().getCause());
		}
	}

	@Test
	public void loadApplicationIconReadsPackagedResource() {
		assertNotNull(MainForm.loadApplicationIcon());
	}

	@Test
	public void aboutFormLoadsPreSizedIconAndDetectsDisplayScale() {
		BufferedImage icon = AboutForm.loadIcon("/images/icon-64x64.png");
		assertNotNull(icon);
		assertEquals(64, icon.getWidth());
		assertEquals(64, icon.getHeight());
		assertTrue(AboutForm.displayScale(null) >= 1.0);
	}

	@Test
	public void mainFormInitializesHiddenWindowAndCleansUp() throws Exception {
		Assume.assumeFalse(GraphicsEnvironment.isHeadless());
		SwingUtilities.invokeAndWait(() -> {
			MainForm form = new MainForm(new String[0]);
			try {
				assertNotNull(form.getJMenuBar());
				assertNotNull(form.getContentPane());
			} finally {
				form.dispose();
			}
		});
	}

	private static final class StubPrinterJob extends PrinterJob {
		private final boolean approved;
		private final RuntimeException dialogFailure;
		private final Error dialogError;

		private StubPrinterJob(boolean approved, RuntimeException dialogFailure) {
			this(approved, dialogFailure, null);
		}

		private StubPrinterJob(boolean approved, RuntimeException dialogFailure, Error dialogError) {
			this.approved = approved;
			this.dialogFailure = dialogFailure;
			this.dialogError = dialogError;
		}

		@Override
		public boolean printDialog() {
			if (dialogFailure != null) {
				throw dialogFailure;
			}
			if (dialogError != null) {
				throw dialogError;
			}
			return approved;
		}

		@Override
		public void setPrintable(java.awt.print.Printable printable) {
			throw new UnsupportedOperationException("Not used by showPrintDialog");
		}

		@Override
		public void setPrintable(java.awt.print.Printable printable, PageFormat format) {
			throw new UnsupportedOperationException("Not used by showPrintDialog");
		}

		@Override
		public void setPageable(java.awt.print.Pageable pageable) {
			throw new UnsupportedOperationException("Not used by showPrintDialog");
		}

		@Override
		public PageFormat pageDialog(PageFormat format) {
			return format;
		}

		@Override
		public PageFormat defaultPage(PageFormat format) {
			return format;
		}

		@Override
		public PageFormat validatePage(PageFormat format) {
			return format;
		}

		@Override
		public void print() {
			throw new UnsupportedOperationException("Not used by showPrintDialog");
		}

		@Override
		public void setCopies(int copies) {
			throw new UnsupportedOperationException("Not used by showPrintDialog");
		}

		@Override
		public int getCopies() {
			return 1;
		}

		@Override
		public String getUserName() {
			return "test";
		}

		@Override
		public void setJobName(String jobName) {
			throw new UnsupportedOperationException("Not used by showPrintDialog");
		}

		@Override
		public String getJobName() {
			return "test";
		}

		@Override
		public void cancel() {
			throw new UnsupportedOperationException("Not used by showPrintDialog");
		}

		@Override
		public boolean isCancelled() {
			return false;
		}
	}
}
