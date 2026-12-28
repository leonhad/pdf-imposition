package com.github.leonhad.pdfimposition;

import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.io.IOException;

import org.apache.pdfbox.multipdf.LayerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.util.Matrix;

public final class PdfImposer {

	private PdfImposer() {
	}

	public static PDDocument createTwoUpDocument(PDDocument sourceDocument) throws IOException {
		if (sourceDocument == null || sourceDocument.getNumberOfPages() == 0) {
			throw new IllegalArgumentException("The source PDF must contain at least one page.");
		}

		PDDocument outputDocument = new PDDocument();
		try {
			LayerUtility layerUtility = new LayerUtility(outputDocument);
			for (int firstPageIndex = 0; firstPageIndex < sourceDocument.getNumberOfPages(); firstPageIndex += 2) {
				PageForm firstPage = importPage(sourceDocument, layerUtility, firstPageIndex);
				PageForm secondPage = firstPageIndex + 1 < sourceDocument.getNumberOfPages()
						? importPage(sourceDocument, layerUtility, firstPageIndex + 1) : null;

				double sheetWidth = Math.max(longSide(firstPage.bounds),
						secondPage == null ? 0 : longSide(secondPage.bounds));
				double sheetHeight = Math.max(shortSide(firstPage.bounds),
						secondPage == null ? 0 : shortSide(secondPage.bounds));
				PDPage outputPage = new PDPage(new PDRectangle((float) sheetWidth, (float) sheetHeight));
				outputDocument.addPage(outputPage);

				try (PDPageContentStream contentStream = new PDPageContentStream(outputDocument, outputPage)) {
					drawPage(contentStream, firstPage, 0, sheetWidth / 2, sheetHeight);
					if (secondPage != null) {
						drawPage(contentStream, secondPage, sheetWidth / 2, sheetWidth / 2, sheetHeight);
					}
				}
			}
			return outputDocument;
		} catch (IOException | RuntimeException e) {
			try {
				outputDocument.close();
			} catch (IOException closeFailure) {
				e.addSuppressed(closeFailure);
			}
			throw e;
		}
	}

	private static PageForm importPage(PDDocument sourceDocument, LayerUtility layerUtility, int pageIndex)
			throws IOException {
		PDFormXObject form = layerUtility.importPageAsForm(sourceDocument, pageIndex);
		PDRectangle box = form.getBBox();
		Rectangle2D bounds = new Rectangle2D.Double(box.getLowerLeftX(), box.getLowerLeftY(),
				box.getWidth(), box.getHeight());
		Matrix formMatrix = form.getMatrix();
		if (formMatrix != null) {
			AffineTransform transform = formMatrix.createAffineTransform();
			bounds = transform.createTransformedShape(bounds).getBounds2D();
		}
		if (bounds.getWidth() <= 0 || bounds.getHeight() <= 0
				|| !Double.isFinite(bounds.getWidth()) || !Double.isFinite(bounds.getHeight())) {
			throw new IOException("Page " + (pageIndex + 1) + " has invalid dimensions.");
		}
		return new PageForm(form, bounds);
	}

	private static void drawPage(PDPageContentStream contentStream, PageForm pageForm, double slotX,
			double slotWidth, double sheetHeight) throws IOException {
		double scale = Math.min(slotWidth / pageForm.bounds.getWidth(), sheetHeight / pageForm.bounds.getHeight());
		double x = slotX + (slotWidth - pageForm.bounds.getWidth() * scale) / 2
				- pageForm.bounds.getMinX() * scale;
		double y = (sheetHeight - pageForm.bounds.getHeight() * scale) / 2
				- pageForm.bounds.getMinY() * scale;
		AffineTransform transform = new AffineTransform();
		transform.translate(x, y);
		transform.scale(scale, scale);

		contentStream.saveGraphicsState();
		contentStream.transform(new Matrix(transform));
		contentStream.drawForm(pageForm.form);
		contentStream.restoreGraphicsState();
	}

	private static double longSide(Rectangle2D bounds) {
		return Math.max(bounds.getWidth(), bounds.getHeight());
	}

	private static double shortSide(Rectangle2D bounds) {
		return Math.min(bounds.getWidth(), bounds.getHeight());
	}

	private static class PageForm {
		private final PDFormXObject form;
		private final Rectangle2D bounds;

		private PageForm(PDFormXObject form, Rectangle2D bounds) {
			this.form = form;
			this.bounds = bounds;
		}
	}
}