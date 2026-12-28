package com.github.leonhad.pdfimposition;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PdfImposerTest {

	@Test
	public void createsLandscapeSheetsWithTwoPagesAndLeavesOddSlotBlank() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			addColorPage(sourceDocument, Color.BLUE, false);
			addColorPage(sourceDocument, Color.GREEN, true);

			try (PDDocument imposedDocument = PdfImposer.createTwoUpDocument(sourceDocument)) {
				assertEquals(2, imposedDocument.getNumberOfPages());
				assertEquals(792, imposedDocument.getPage(0).getMediaBox().getWidth(), 0.1);
				assertEquals(612, imposedDocument.getPage(0).getMediaBox().getHeight(), 0.1);

				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				BufferedImage firstSheet = renderer.renderImage(0);
				assertColorDominates(firstSheet, firstSheet.getWidth() / 4, firstSheet.getHeight() / 2, Color.RED);
				assertColorDominates(firstSheet, firstSheet.getWidth() * 3 / 4, firstSheet.getHeight() / 2, Color.BLUE);

				BufferedImage secondSheet = renderer.renderImage(1);
				assertColorDominates(secondSheet, secondSheet.getWidth() / 4, secondSheet.getHeight() / 2, Color.GREEN);
				assertColorDominates(secondSheet, secondSheet.getWidth() * 3 / 4, secondSheet.getHeight() / 2,
						Color.WHITE);
			}
		}
	}

	@Test(expected = IllegalArgumentException.class)
	public void rejectsDocumentsWithoutPages() throws IOException {
		try (PDDocument sourceDocument = new PDDocument()) {
			PdfImposer.createTwoUpDocument(sourceDocument);
		}
	}

	private void addColorPage(PDDocument document, Color color, boolean rotated) throws IOException {
		PDPage page = new PDPage(PDRectangle.LETTER);
		if (rotated) {
			page.setRotation(90);
		}
		document.addPage(page);
		try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
			contentStream.setNonStrokingColor(color);
			contentStream.addRect(0, 0, page.getMediaBox().getWidth(), page.getMediaBox().getHeight());
			contentStream.fill();
		}
	}

	private void assertColorDominates(BufferedImage image, int x, int y, Color expected) {
		Color actual = new Color(image.getRGB(x, y));
		assertTrue("Unexpected pixel color: " + actual,
				actual.getRed() >= expected.getRed()
						&& actual.getGreen() >= expected.getGreen()
						&& actual.getBlue() >= expected.getBlue());
	}
}