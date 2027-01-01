package com.github.leonhad.pdfimposition;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.github.leonhad.pdfimposition.imposition.ImpositionLayout;
import com.github.leonhad.pdfimposition.imposition.ImpositionSettings;
import com.github.leonhad.pdfimposition.imposition.PdfImposer;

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
				assertColorMatches(firstSheet, firstSheet.getWidth() / 4, firstSheet.getHeight() / 2, Color.RED);
				assertColorMatches(firstSheet, firstSheet.getWidth() * 3 / 4, firstSheet.getHeight() / 2, Color.BLUE);

				BufferedImage secondSheet = renderer.renderImage(1);
				assertColorMatches(secondSheet, secondSheet.getWidth() / 4, secondSheet.getHeight() / 2, Color.GREEN);
				assertColorMatches(secondSheet, secondSheet.getWidth() * 3 / 4, secondSheet.getHeight() / 2,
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

	@Test
	public void defaultFolioGroupsFourSectionsWithoutPaddingTheLastSection() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			ImpositionSettings settings = ImpositionSettings.builder().build();
			assertEquals(4, settings.getFolioSections());
			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(2, imposedDocument.getNumberOfPages());
			}
		}
	}

	@Test(expected = CancellationException.class)
	public void cancelsImposedDocumentGenerationBetweenSheets() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			AtomicInteger checks = new AtomicInteger();
			PdfImposer.createImposedDocument(sourceDocument, ImpositionSettings.builder().build(),
					() -> checks.incrementAndGet() > 1);
		}
	}

	@Test
	public void startsNewFolioAfterFourPageSectionsForEveryPageCount() throws Exception {
		int[][] frontOrders = {
				// 2-up: nested saddle-stitch folio (16 pages per folio, 4 sections = 4 sheets)
				{16, 1}, {14, 3}, {12, 5}, {10, 7}, {0, 17},
				// 4-up: nested saddle-stitch folio, vertical sections (page 1 top-left, last bottom-left)
				// right column is swapped front/back and rotated 180? for landscape imposition
				{1, 4, 16, 13}, {5, 8, 12, 9}, {17, 0, 0, 0},
				// 8-up: 4x2 booklet layout (top row rotated 180?)
				{5, 12, 9, 8, 4, 13, 16, 1}, {0, 0, 0, 0, 0, 0, 0, 17}
		};
		int[][] backOrders = {
				{15, 2}, {13, 4}, {11, 6}, {9, 8}, {0, 0},
				{2, 3, 15, 14}, {6, 7, 11, 10}, {0, 0, 0, 0},
				{6, 11, 10, 7, 3, 14, 15, 2}, {0, 0, 0, 0, 0, 0, 0, 0}
		};
		int[] pagesPerSheet = {2, 4, 8};
		int[] columns = {2, 2, 4};
		int[] rows = {1, 2, 2};
		int[] expectedSheetCounts = {5, 3, 2};
		int[] firstFolioSheetCounts = {4, 2, 1};

		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 17; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			for (int layout = 0; layout < pagesPerSheet.length; layout++) {
				ImpositionSettings settings = ImpositionSettings.builder()
						.pagesPerSheet(pagesPerSheet[layout])
						.folioSections(4)
						.equalFlyleaves(false)
						.build();
				try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
					assertEquals(expectedSheetCounts[layout] * 2, imposedDocument.getNumberOfPages());
					PDFRenderer renderer = new PDFRenderer(imposedDocument);
					int orderOffset = layout == 0 ? 0 : layout == 1 ? 5 : 8;
					for (int sheet = 0; sheet < firstFolioSheetCounts[layout]; sheet++) {
						assertFoldOrder(renderer.renderImage(sheet * 2), frontOrders[orderOffset + sheet],
								columns[layout], rows[layout]);
						assertFoldOrder(renderer.renderImage(sheet * 2 + 1), backOrders[orderOffset + sheet],
								columns[layout], rows[layout]);
					}
					int lastFolioPage = firstFolioSheetCounts[layout] * 2;
					assertFoldOrder(renderer.renderImage(lastFolioPage), frontOrders[orderOffset + firstFolioSheetCounts[layout]],
							columns[layout], rows[layout]);
					assertFoldOrder(renderer.renderImage(lastFolioPage + 1),
							backOrders[orderOffset + firstFolioSheetCounts[layout]], columns[layout], rows[layout]);
				}
			}
		}
	}

	@Test
	public void leavesUnusedEightUpSectionBlankBeforeStartingNextFolio() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 13; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.pagesPerSheet(8)
					.folioSections(3)
					.equalFlyleaves(false)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(4, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				// 8-up 4x2 layout (top row rotated 180?): [5,12,9,8, 4,13,16,1] / [6,11,10,7, 3,14,15,2]
				// folioSections=3 => 12-page folio (nest levels 0-2); nest level 3 slots are blank.
				assertFoldOrder(renderer.renderImage(0), new int[] {5, 8, 0, 0, 4, 9, 12, 1}, 4, 2);
				assertFoldOrder(renderer.renderImage(1), new int[] {6, 7, 0, 0, 3, 10, 11, 2}, 4, 2);
				assertFoldOrder(renderer.renderImage(2), new int[] {0, 0, 0, 0, 0, 0, 0, 13}, 4, 2);
				assertFoldOrder(renderer.renderImage(3), new int[] {0, 0, 0, 0, 0, 0, 0, 0}, 4, 2);
			}
		}
	}

	@Test
	public void imposesDuplexSheetsWithSelectedPageCountAndBlankSlots() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			addColorPage(sourceDocument, Color.BLUE, false);
			addColorPage(sourceDocument, Color.GREEN, false);
			addColorPage(sourceDocument, Color.YELLOW, false);
			addColorPage(sourceDocument, Color.MAGENTA, false);
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.equalFlyleaves(false)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(4, imposedDocument.getNumberOfPages());
				assertEquals(792, imposedDocument.getPage(0).getMediaBox().getWidth(), 0.1);
				assertEquals(612, imposedDocument.getPage(0).getMediaBox().getHeight(), 0.1);
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				// Nested saddle-stitch folio (16-page capacity, 5 pages used): sheets nest by fold.
				BufferedImage firstFront = renderer.renderImage(0);
				assertColorMatches(firstFront, firstFront.getWidth() / 4, firstFront.getHeight() / 2, Color.WHITE);
				assertColorMatches(firstFront, firstFront.getWidth() * 3 / 4, firstFront.getHeight() / 2, Color.RED);
				BufferedImage firstBack = renderer.renderImage(1);
				assertColorMatches(firstBack, firstBack.getWidth() / 4, firstBack.getHeight() / 2, Color.WHITE);
				assertColorMatches(firstBack, firstBack.getWidth() * 3 / 4, firstBack.getHeight() / 2, Color.BLUE);

				BufferedImage secondFront = renderer.renderImage(2);
				assertColorMatches(secondFront, secondFront.getWidth() / 4, secondFront.getHeight() / 2, Color.WHITE);
				assertColorMatches(secondFront, secondFront.getWidth() * 3 / 4, secondFront.getHeight() / 2, Color.GREEN);
				BufferedImage secondBack = renderer.renderImage(3);
				assertColorMatches(secondBack, secondBack.getWidth() / 4, secondBack.getHeight() / 2, Color.MAGENTA);
				assertColorMatches(secondBack, secondBack.getWidth() * 3 / 4, secondBack.getHeight() / 2, Color.YELLOW);
			}
		}
	}

	@Test
	public void arrangesPagesInFoldOrderForEveryConfiguredPageCount() throws Exception {
		int[][] frontOrders = {
				{4, 1},
				{1, 4, 8, 5},
				{5, 12, 9, 8, 4, 13, 16, 1}
		};
		int[][] backOrders = {
				{3, 2},
				{2, 3, 7, 6},
				{6, 11, 10, 7, 3, 14, 15, 2}
		};
		int[] pageCounts = {2, 4, 8};
		int[] columns = {2, 2, 4};
		int[] rows = {1, 2, 2};

		for (int optionIndex = 0; optionIndex < pageCounts.length; optionIndex++) {
			int pagesPerSide = pageCounts[optionIndex];
			assertArrayEquals(frontOrders[optionIndex], ImpositionLayout.getOneSheetFrontPageOrder(pagesPerSide));
			assertArrayEquals(backOrders[optionIndex], ImpositionLayout.getOneSheetBackPageOrder(pagesPerSide));
			try (PDDocument sourceDocument = new PDDocument()) {
				for (int pageIndex = 0; pageIndex < pagesPerSide * 2; pageIndex++) {
					addColorPage(sourceDocument, foldingOrderColor(pageIndex), false);
				}
				ImpositionSettings settings = ImpositionSettings.builder()
						.sheetSize(792, 612)
						.pagesPerSheet(pagesPerSide)
						.folioSections(pagesPerSide / 2)
						.build();

				try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
					PDFRenderer renderer = new PDFRenderer(imposedDocument);
					assertFoldOrder(renderer.renderImage(0), frontOrders[optionIndex], columns[optionIndex],
							rows[optionIndex]);
					assertFoldOrder(renderer.renderImage(1), backOrders[optionIndex], columns[optionIndex],
							rows[optionIndex]);
				}
			}
		}
	}

	@Test
	public void keepsFourUpGridConsistentWithFoldingOrderDiagramOnWideSheets() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 8; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(1400, 612)
					.pagesPerSheet(4)
					.folioSections(2)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				assertFoldOrder(renderer.renderImage(0), new int[] {1, 4, 8, 5}, 2, 2);
				assertFoldOrder(renderer.renderImage(1), new int[] {2, 3, 7, 6}, 2, 2);
			}
		}
	}

	@Test
	public void ordersTwoUpPagesAcrossAllSheetsInConfiguredFolio() throws Exception {
		// 2-up booklet: sheets nest within the folio (saddle-stitch imposition).
		int[][] frontOrders = {
				{16, 1},
				{14, 3},
				{12, 5},
				{10, 7}
		};
		int[][] backOrders = {
				{15, 2},
				{13, 4},
				{11, 6},
				{9, 8}
		};

		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(8, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				for (int sheet = 0; sheet < frontOrders.length; sheet++) {
					assertFoldOrder(renderer.renderImage(sheet * 2), frontOrders[sheet], 2, 1);
					assertFoldOrder(renderer.renderImage(sheet * 2 + 1), backOrders[sheet], 2, 1);
				}
			}
		}
	}

	@Test
	public void ordersPagesAcrossIndependentFourUpSections() throws Exception {
		int[][] frontOrders = {
				{1, 4, 16, 13},
				{5, 8, 12, 9}
		};
		int[][] backOrders = {
				{2, 3, 15, 14},
				{6, 7, 11, 10}
		};

		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(4)
					.folioSections(4)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(4, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				for (int sheet = 0; sheet < frontOrders.length; sheet++) {
					assertFoldOrder(renderer.renderImage(sheet * 2), frontOrders[sheet], 2, 2);
					assertFoldOrder(renderer.renderImage(sheet * 2 + 1), backOrders[sheet], 2, 2);
				}
			}
		}
	}

	@Test
	public void rotatesPortraitPagesToFillFourUpLeaves() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 8; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(4)
					.folioSections(2)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				BufferedImage front = new PDFRenderer(imposedDocument).renderImage(0);
				assertColorMatches(front, 10, 10, Color.RED);
				assertColorMatches(front, front.getWidth() - 10, 10, Color.RED);
				assertColorMatches(front, 10, front.getHeight() - 10, Color.RED);
				assertColorMatches(front, front.getWidth() - 10, front.getHeight() - 10, Color.RED);
			}
		}
	}

	@Test
	public void partialFourUpFolioKeepsTheFourPageSectionBoundary() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 20; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(4)
					.folioSections(4)
					.equalFlyleaves(false)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(6, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				assertFoldOrder(renderer.renderImage(0), new int[] {1, 4, 16, 13}, 2, 2);
				assertFoldOrder(renderer.renderImage(1), new int[] {2, 3, 15, 14}, 2, 2);
				assertFoldOrder(renderer.renderImage(2), new int[] {5, 8, 12, 9}, 2, 2);
				assertFoldOrder(renderer.renderImage(3), new int[] {6, 7, 11, 10}, 2, 2);
				assertFoldOrder(renderer.renderImage(4), new int[] {17, 20, 0, 0}, 2, 2);
				assertFoldOrder(renderer.renderImage(5), new int[] {18, 19, 0, 0}, 2, 2);
			}
		}
	}

	@Test
	public void ordersEightUpPagesAcrossFourIndependentSectionsAndTheirSheets() throws Exception {
		int[][] frontOrders = {
				{5, 12, 9, 8, 4, 13, 16, 1},
				{21, 28, 25, 24, 20, 29, 32, 17}
		};
		int[][] backOrders = {
				{6, 11, 10, 7, 3, 14, 15, 2},
				{22, 27, 26, 23, 19, 30, 31, 18}
		};

		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 32; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(8)
					.folioSections(4)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(4, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				for (int sheet = 0; sheet < frontOrders.length; sheet++) {
					assertFoldOrder(renderer.renderImage(sheet * 2), frontOrders[sheet], 4, 2);
					assertFoldOrder(renderer.renderImage(sheet * 2 + 1), backOrders[sheet], 4, 2);
				}
			}
		}
	}

	@Test
	public void partialEightUpSectionsLeaveBlankSlotsWithoutDroppingRequiredSheets() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 20; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(8)
					.folioSections(4)
					.equalFlyleaves(false)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(4, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				assertFoldOrder(renderer.renderImage(0), new int[] {5, 12, 9, 8, 4, 13, 16, 1}, 4, 2);
				assertFoldOrder(renderer.renderImage(1), new int[] {6, 11, 10, 7, 3, 14, 15, 2}, 4, 2);
				assertFoldOrder(renderer.renderImage(2), new int[] {0, 0, 0, 0, 20, 0, 0, 17}, 4, 2);
				assertFoldOrder(renderer.renderImage(3), new int[] {0, 0, 0, 0, 19, 0, 0, 18}, 4, 2);
			}
		}
	}

	@Test
	public void splitsEmptyPagesEquallyAsFlyleavesByDefault() throws Exception {
		int[][] frontOrders = {
				{0, 0}, {5, 2}
		};
		int[][] backOrders = {
				{6, 1}, {4, 3}
		};

		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 6; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(4, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				for (int sheet = 0; sheet < frontOrders.length; sheet++) {
					assertFoldOrder(renderer.renderImage(sheet * 2), frontOrders[sheet], 2, 1);
					assertFoldOrder(renderer.renderImage(sheet * 2 + 1), backOrders[sheet], 2, 1);
				}
			}
		}
	}

	@Test
	public void placesFrontFlyleafAtTheStartOfTheBookAcrossFolios() throws Exception {
		int[][] frontOrders = {
				{15, 0}, {13, 2}, {11, 4}, {9, 6}, {0, 16}
		};
		int[][] backOrders = {
				{14, 1}, {12, 3}, {10, 5}, {8, 7}, {0, 17}
		};

		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 17; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(10, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				for (int sheet = 0; sheet < frontOrders.length; sheet++) {
					assertFoldOrder(renderer.renderImage(sheet * 2), frontOrders[sheet], 2, 1);
					assertFoldOrder(renderer.renderImage(sheet * 2 + 1), backOrders[sheet], 2, 1);
				}
			}
		}
	}

	@Test
	public void oddEmptyPagesPutTheExtraFlyleafAtTheEnd() throws Exception {
		int[][] frontOrders = {
				{0, 0}, {5, 2}
		};
		int[][] backOrders = {
				{0, 1}, {4, 3}
		};

		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 5; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(4, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				for (int sheet = 0; sheet < frontOrders.length; sheet++) {
					assertFoldOrder(renderer.renderImage(sheet * 2), frontOrders[sheet], 2, 1);
					assertFoldOrder(renderer.renderImage(sheet * 2 + 1), backOrders[sheet], 2, 1);
				}
			}
		}
	}

	@Test
	public void splitsFlyleavesInFourUpLayout() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 6; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(4)
					.folioSections(4)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(2, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				assertFoldOrder(renderer.renderImage(0), new int[] {0, 3, 0, 4}, 2, 2);
				assertFoldOrder(renderer.renderImage(1), new int[] {1, 2, 6, 5}, 2, 2);
			}
		}
	}

	@Test
	public void splitsFlyleavesInEightUpLayout() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 18; page++) {
				addColorPage(sourceDocument, foldingOrderColor(page), false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(8)
					.folioSections(4)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(4, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				assertFoldOrder(renderer.renderImage(0), new int[] {0, 5, 2, 1, 0, 6, 9, 0}, 4, 2);
				assertFoldOrder(renderer.renderImage(1), new int[] {0, 4, 3, 0, 0, 7, 8, 0}, 4, 2);
				assertFoldOrder(renderer.renderImage(2), new int[] {14, 0, 18, 17, 13, 0, 0, 10}, 4, 2);
				assertFoldOrder(renderer.renderImage(3), new int[] {15, 0, 0, 16, 12, 0, 0, 11}, 4, 2);
			}
		}
	}

	@Test
	public void gripperAndPressMarksUseTheReservedSheetArea() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.gripper(true, 50, ImpositionSettings.GripperEdge.BOTTOM)
					.registrationMarks(true)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				BufferedImage front = new PDFRenderer(imposedDocument).renderImage(0);
				assertColorMatches(front, front.getWidth() / 2, front.getHeight() - 20, Color.WHITE);
				assertColorMatches(front, 12, front.getHeight() - 12, Color.WHITE);
				assertColorMatches(front, front.getWidth() - 12, front.getHeight() - 12, Color.WHITE);
				Color barPixel = new Color(front.getRGB(front.getWidth() / 2, front.getHeight() - 603));
				assertNotEquals("Expected color bar in reserved top margin: " + barPixel, Color.WHITE, barPixel);
			}
		}
	}

	@Test
	public void supportsAllConfiguredPageCountsWithFinishingOptionsEnabled() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 32; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			for (int pagesPerSheet : new int[] {2, 4, 8}) {
				ImpositionSettings settings = ImpositionSettings.builder()
						.sheetSize(792, 612)
						.pagesPerSheet(pagesPerSheet)
						.folioSections(pagesPerSheet / 2)
						.margins(8, 8, 8, 8)
						.invertedBack(true)
						.foldingGuides(true)
						.bleed(true, 2)
						.gripper(true, 24, ImpositionSettings.GripperEdge.RIGHT)
						.registrationMarks(true)
						.creepCompensation(true, 0.5)
						.build();

				try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
					assertEquals(32 / pagesPerSheet, imposedDocument.getNumberOfPages());
					PDFRenderer renderer = new PDFRenderer(imposedDocument);
					renderer.renderImage(0);
					renderer.renderImage(imposedDocument.getNumberOfPages() - 1);
				}
			}
		}
	}

	@Test
	public void collationMarksStepByFolioAndShareTheSameHeightWithinAFolio() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 33; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.collationMarks(true)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(18, imposedDocument.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				double[] folioHeights = new double[3];
				for (int outputPage = 0; outputPage < 18; outputPage++) {
					double[] mark = blackBarCenter(renderer.renderImage(outputPage), 0, 40);
					assertEquals("collation mark x on page " + outputPage, 396, mark[0], 1.5);
					int folioIndex = outputPage / 8;
					if (folioHeights[folioIndex] == 0) {
						folioHeights[folioIndex] = mark[1];
					} else {
						assertEquals("collation mark height on page " + outputPage,
								folioHeights[folioIndex], mark[1], 0.5);
					}
				}
				// Successive folios step upward by 8 pt, forming a vertical staircase.
				assertEquals(folioHeights[0] - 8, folioHeights[1], 1.0);
				assertEquals(folioHeights[1] - 8, folioHeights[2], 1.0);
			}
		}
	}

	@Test
	public void collationMarksReserveMarginAndAvoidRegistrationColorBars() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.registrationMarks(true)
					.collationMarks(true)
					.gripper(true, 24, ImpositionSettings.GripperEdge.BOTTOM)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				BufferedImage front = new PDFRenderer(imposedDocument).renderImage(0);
				// Color bars occupy the top band, so the collation bar uses the bottom band.
				double[] mark = blackBarCenter(front, 560, 580);
				assertEquals(396, mark[0], 1.5);
			}
		}
	}

	@Test
	public void collationMarksFollowCreepPositionOfTheVerticalDivision() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			ImpositionSettings withCreep = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.creepCompensation(true, 2)
					.collationMarks(true)
					.build();
			ImpositionSettings withoutCreep = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.collationMarks(true)
					.build();

			try (PDDocument imposed = PdfImposer.createImposedDocument(sourceDocument, withCreep);
					PDDocument plain = PdfImposer.createImposedDocument(sourceDocument, withoutCreep)) {
				BufferedImage creptImage = new PDFRenderer(imposed).renderImage(0);
				double[] crept = blackBarCenter(creptImage, 0, 24);
				double[] bare = blackBarCenter(new PDFRenderer(plain).renderImage(0), 0, 24);
				assertEquals(402, crept[0], 1.5);
				assertEquals(396, bare[0], 1.5);
				assertEquals(bare[1], crept[1], 0.5);
				int barWidth = 0;
				for (int x = 380; x < 420; x++) {
					Color color = new Color(creptImage.getRGB(x, 19));
					if (color.getRed() < 60 && color.getGreen() < 60 && color.getBlue() < 60) {
						barWidth++;
					}
				}
				assertEquals("collation bar width", 6, barWidth);
			}
		}
	}

	@Test
	public void collationMarksUseHorizontalCreepDivisionsForFourUpColumns() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(4)
					.folioSections(4)
					.creepCompensation(true, 2)
					.collationMarks(true)
					.build();

			try (PDDocument imposed = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				BufferedImage front = new PDFRenderer(imposed).renderImage(0);
				// 4-up: left and right columns are separate sections, each opening at the
				// horizontal middle. Marks sit on the outer side margins at each column's
				// creep-shifted horizontal division.
				double[] left = blackBarCenter(front, 0, 40, 280, 340);
				assertEquals(14, left[0], 1.5);
				assertEquals(300, left[1], 1.5);
				double[] right = blackBarCenter(front, front.getWidth() - 40, front.getWidth(), 280, 340);
				assertEquals(778, right[0], 1.5);
				assertEquals(302, right[1], 1.5);
			}
		}
	}

	@Test
	public void collationMarksFollowColumnCreepDivisionsInBothEightUpRows() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(8)
					.folioSections(4)
					.creepCompensation(true, 2)
					.collationMarks(true)
					.build();

			try (PDDocument imposed = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				BufferedImage front = new PDFRenderer(imposed).renderImage(0);
				// Top-left, top-right, bottom-left and bottom-right sections each have one mark
				// at their own creep division; there is no mark between sections at center.
				int[] topX = {212, 582};
				int[] bottomX = {214, 588};
				for (int i = 0; i < topX.length; i++) {
					double[] top = blackBarCenter(front, topX[i] - 10, topX[i] + 10, 0, 24);
					assertEquals("top section mark " + i, topX[i], top[0], 1.5);
					double[] bottom = blackBarCenter(front, bottomX[i] - 10, bottomX[i] + 10,
							front.getHeight() - 24, front.getHeight());
					assertEquals("bottom section mark " + i, bottomX[i], bottom[0], 1.5);
				}
				assertNoBlackPixels(front, 370, 430, 0, 24);
				assertNoBlackPixels(front, 370, 430, front.getHeight() - 24, front.getHeight());
			}
		}
	}

	@Test
	public void collationMarksStepInBothEightUpBandsAcrossFolios() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 17; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(8)
					.folioSections(4)
					.collationMarks(true)
					.build();

			try (PDDocument imposed = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(4, imposed.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposed);
				double[] firstTop = blackBarCenter(renderer.renderImage(0), 0, 40);
				double[] secondTop = blackBarCenter(renderer.renderImage(2), 0, 40);
				assertEquals(firstTop[1] - 8, secondTop[1], 1.0);
				BufferedImage first = renderer.renderImage(0);
				double[] firstBottom = blackBarCenter(first, 0, first.getWidth(),
						first.getHeight() - 40, first.getHeight());
				BufferedImage second = renderer.renderImage(2);
				double[] secondBottom = blackBarCenter(second, 0, second.getWidth(),
						second.getHeight() - 40, second.getHeight());
				assertEquals(firstBottom[1] + 8, secondBottom[1], 1.0);
			}
		}
	}

	@Test
	public void collationMarksStepAcrossFoliosOnFourUpSideMargins() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 33; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(4)
					.folioSections(4)
					.creepCompensation(true, 2)
					.collationMarks(true)
					.build();

			try (PDDocument imposed = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(10, imposed.getNumberOfPages());
				PDFRenderer renderer = new PDFRenderer(imposed);
				for (int folio = 0; folio < 3; folio++) {
					int page = folio == 2 ? 8 : folio * 4;
					BufferedImage image = renderer.renderImage(page);
					double[] left = blackBarCenter(image, 0, 45, 280, 340);
					assertEquals("left staircase x in folio " + folio, 30 - folio * 8, left[0], 1.5);
					assertEquals("left division y in folio " + folio, 300, left[1], 1.5);
					double[] right = blackBarCenter(image, image.getWidth() - 45, image.getWidth(), 280, 340);
					assertEquals("right staircase x in folio " + folio,
							(double) image.getWidth() - 30 + folio * 8, right[0], 1.5);
					assertEquals("right division y in folio " + folio, 302, right[1], 1.5);
				}
			}
		}
	}

	@Test(expected = IllegalArgumentException.class)
	public void rejectsSixteenPagesPerSheet() {
		ImpositionSettings.builder().pagesPerSheet(16).build();
	}

	@Test
	public void invertsOnlyTheBackSideWhenRequested() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.WHITE, false);
			addTopLeftMarkerPage(sourceDocument);
			addColorPage(sourceDocument, Color.WHITE, false);
			addColorPage(sourceDocument, Color.WHITE, false);
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(1)
					.invertedBack(true)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				BufferedImage front = renderer.renderImage(0);
				BufferedImage back = renderer.renderImage(1);
				assertColorEquals(front, 32, 80, Color.WHITE);
				// 180° rotation moves the top-left marker to bottom-right (not a vertical or horizontal flip).
				assertColorEquals(back, back.getWidth() - 32, back.getHeight() - 80, Color.RED);
				assertColorEquals(back, back.getWidth() / 2 + 32, back.getHeight() - 80, Color.WHITE);
				assertColorEquals(back, back.getWidth() - 32, 80, Color.WHITE);
			}
		}
	}

	@Test
	public void invertedBackRotatesEightUpPagesByAnotherHalfTurn() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				if (page == 1 || page == 5) {
					addTopLeftMarkerPage(sourceDocument);
				} else {
					addColorPage(sourceDocument, Color.WHITE, false);
				}
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(8)
					.folioSections(4)
					.invertedBack(true)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				PDFRenderer renderer = new PDFRenderer(imposedDocument);
				BufferedImage back = renderer.renderImage(1);
				// Back layout: [6,11,10,7, 3,14,15,2] (top row also rotated 180° by the 8-up layout).
				// Page 6 (top-left cell): layout 180° + inverted back 180° = original orientation.
				assertColorEquals(back, 16, 40, Color.RED);
				assertColorEquals(back, 182, 266, Color.WHITE);
				// Page 2 (bottom-right cell): only inverted back 180°, marker moves to bottom-right.
				assertColorEquals(back, 776, 572, Color.RED);
				assertColorEquals(back, 610, 346, Color.WHITE);
			}
		}
	}

	@Test
	public void twoUpCreepPushesLeftAndRightPagesApart() throws Exception {
		assertCreepOffsets(2, 4, 0, new double[][] {{-30, 30}}, new double[][] {{0, 0}});
		assertCreepOffsets(2, 4, 2, new double[][] {{-20, 20}}, new double[][] {{0, 0}});
	}

	@Test
	public void fourUpCreepPushesLeftRightAndTopBottomPagesApart() throws Exception {
		// Sheet 0: left column nest 0 (30 pt), right column nest 1 (20 pt, rotated 180°).
		assertCreepOffsets(4, 4, 0,
				new double[][] {{-30, 20}, {-30, 20}},
				new double[][] {{-30, -20}, {30, 20}});
		// Sheet 1: left column nest 2 (10 pt), right column nest 3 (0 pt, innermost).
		assertCreepOffsets(4, 4, 2,
				new double[][] {{-10, 0}, {-10, 0}},
				new double[][] {{-10, 0}, {10, 0}});
	}

	@Test
	public void eightUpCreepPushesEachColumnPairApartOnBothRows() throws Exception {
		// Top row nests [2,2,3,3] (rotated 180°), bottom row nests [1,1,0,0].
		assertCreepOffsets(8, 4, 0,
				new double[][] {{-10, 10, 0, 0}, {-20, 20, -30, 30}},
				new double[][] {{0, 0, 0, 0}, {0, 0, 0, 0}});
	}

	@Test
	public void creepStaysOutwardWhenBackSideIsInverted() throws Exception {
		assertCreepOffsets(2, 4, 1, new double[][] {{-30, 30}}, new double[][] {{0, 0}}, true);
	}

	@Test
	public void bleedDoesNotApplyToTwoUpCreepCorners() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				addFullBleedPage(sourceDocument);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(4)
					.bleed(true, 10)
					.creepCompensation(true, 10)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				BufferedImage front = new PDFRenderer(imposedDocument).renderImage(0);
				// Bleed still fills outer edges and the top/bottom edges (no vertical creep).
				assertColorEquals(front, 2, 300, Color.RED);
				assertColorEquals(front, 789, 300, Color.RED);
				assertColorEquals(front, 200, 56, Color.RED);
				assertColorEquals(front, 200, 556, Color.RED);
				assertColorEquals(front, 350, 300, Color.RED);
				assertColorEquals(front, 440, 300, Color.RED);
				// Bleed is suppressed on the fold-facing edges vacated by creep.
				assertColorEquals(front, 360, 300, Color.WHITE);
				assertColorEquals(front, 430, 300, Color.WHITE);
			}
		}
	}

	@Test
	public void bleedDoesNotApplyToFourUpCreepCorners() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				addFullBleedPage(sourceDocument);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(4)
					.folioSections(4)
					.bleed(true, 10)
					.creepCompensation(true, 10)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				BufferedImage front = new PDFRenderer(imposedDocument).renderImage(0);
				// Top-left cell (outermost nest): creep pushes left and up, so bottom-right corner has no bleed.
				assertColorEquals(front, 2, 600, Color.RED);
				assertColorEquals(front, 350, 400, Color.RED);
				assertColorEquals(front, 200, 350, Color.RED);
				assertColorEquals(front, 360, 400, Color.WHITE);
				assertColorEquals(front, 200, 330, Color.WHITE);
				assertColorEquals(front, 370, 330, Color.WHITE);
			}
		}
	}

	@Test
	public void bleedStillCoversAllEdgesWithoutCreep() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 4; page++) {
				addFullBleedPage(sourceDocument);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(2)
					.folioSections(1)
					.bleed(true, 10)
					.build();

			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				BufferedImage front = new PDFRenderer(imposedDocument).renderImage(0);
				assertColorEquals(front, 392, 300, Color.RED);
				assertColorEquals(front, 400, 300, Color.RED);
			}
		}
	}

	@Test(expected = IllegalArgumentException.class)
	public void rejectsEmptySourceDocuments() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			PdfImposer.createImposedDocument(sourceDocument,
					ImpositionSettings.builder().sheetSize(792, 612).build());
		}
	}

	@Test(expected = IllegalArgumentException.class)
	public void rejectsNullImpositionSettings() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			PdfImposer.createImposedDocument(sourceDocument, null);
		}
	}

	@Test(expected = IOException.class)
	public void rejectsPagesWithInvalidDimensionsInTwoUp() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			PDPage page = new PDPage(new PDRectangle(0, 0, 0, 0));
			sourceDocument.addPage(page);
			PdfImposer.createTwoUpDocument(sourceDocument);
		}
	}

	@Test(expected = IOException.class)
	public void rejectsBleedLargerThanTheImposedCell() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(200, 200)
					.pagesPerSheet(2)
					.folioSections(1)
					.bleed(true, 100)
					.build();
			PdfImposer.createImposedDocument(sourceDocument, settings);
		}
	}

	@Test(expected = IOException.class)
	public void rejectSettingsLeavingNoPrintableArea() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(200, 200)
					.margins(100, 100, 100, 100)
					.build();
			PdfImposer.createImposedDocument(sourceDocument, settings);
		}
	}

	@Test
	public void supportsTopAndLeftGripperEdgesWithRegistrationMarks() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			for (ImpositionSettings.GripperEdge edge : new ImpositionSettings.GripperEdge[] {
					ImpositionSettings.GripperEdge.TOP, ImpositionSettings.GripperEdge.LEFT}) {
				ImpositionSettings settings = ImpositionSettings.builder()
						.sheetSize(792, 612)
						.pagesPerSheet(2)
						.folioSections(1)
						.registrationMarks(true)
						.gripper(true, 30, edge)
						.build();
				try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
					BufferedImage sheet = new PDFRenderer(imposedDocument).renderImage(0);
					assertTrue(sheet.getWidth() > 0);
				}
			}
		}
	}

	@Test
	public void skipsUnusedFourUpSectionOnPartialFolio() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			addColorPage(sourceDocument, Color.RED, false);
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(4)
					.folioSections(1)
					.collationMarks(true)
					.build();
			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				assertEquals(2, imposedDocument.getNumberOfPages());
			}
		}
	}

	@Test
	public void drawsFourUpCollationMarksWithoutCreepCompensation() throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 5; page++) {
				addColorPage(sourceDocument, Color.RED, false);
			}
			ImpositionSettings settings = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(4)
					.folioSections(3)
					.collationMarks(true)
					.creepCompensation(false, 0.284)
					.build();
			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				BufferedImage sheet = new PDFRenderer(imposedDocument).renderImage(0);
				assertTrue(sheet.getWidth() > 0);
			}
		}
	}

	private void assertCreepOffsets(int pagesPerSheet, int folioSections, int outputPageIndex,
			double[][] expectedDx, double[][] expectedDy) throws Exception {
		assertCreepOffsets(pagesPerSheet, folioSections, outputPageIndex, expectedDx, expectedDy, false);
	}

	private void assertCreepOffsets(int pagesPerSheet, int folioSections, int outputPageIndex,
			double[][] expectedDx, double[][] expectedDy, boolean invertedBack) throws Exception {
		try (PDDocument sourceDocument = new PDDocument()) {
			for (int page = 0; page < 16; page++) {
				addCenteredMarkerPage(sourceDocument);
			}
			ImpositionSettings.Builder base = ImpositionSettings.builder()
					.sheetSize(792, 612)
					.pagesPerSheet(pagesPerSheet)
					.folioSections(folioSections)
					.invertedBack(invertedBack);
			BufferedImage plain;
			BufferedImage withCreep;
			try (PDDocument plainDocument = PdfImposer.createImposedDocument(sourceDocument, base.build());
					PDDocument creepDocument = PdfImposer.createImposedDocument(sourceDocument,
							base.creepCompensation(true, 10).build())) {
				plain = new PDFRenderer(plainDocument).renderImage(outputPageIndex);
				withCreep = new PDFRenderer(creepDocument).renderImage(outputPageIndex);
			}
			int rows = expectedDy.length;
			int columns = expectedDx[0].length;
			for (int row = 0; row < rows; row++) {
				for (int column = 0; column < columns; column++) {
					double[] before = redMarkerCenter(plain, column, row, columns, rows);
					double[] after = redMarkerCenter(withCreep, column, row, columns, rows);
					assertEquals("creep dx at column " + column + ", row " + row,
							expectedDx[row][column], after[0] - before[0], 1.0);
					assertEquals("creep dy at column " + column + ", row " + row,
							expectedDy[row][column], after[1] - before[1], 1.0);
				}
			}
		}
	}

	private double[] redMarkerCenter(BufferedImage image, int column, int row, int columns, int rows) {
		int cellX = column * image.getWidth() / columns;
		int cellY = row * image.getHeight() / rows;
		int cellWidth = (column + 1) * image.getWidth() / columns - cellX;
		int cellHeight = (row + 1) * image.getHeight() / rows - cellY;
		double sumX = 0;
		double sumY = 0;
		int count = 0;
		for (int y = cellY; y < cellY + cellHeight; y++) {
			for (int x = cellX; x < cellX + cellWidth; x++) {
				Color color = new Color(image.getRGB(x, y));
				if (color.getRed() > 200 && color.getGreen() < 50 && color.getBlue() < 50) {
					sumX += x + 0.5;
					sumY += y + 0.5;
					count++;
				}
			}
		}
		assertTrue("Expected a red marker in column " + column + ", row " + row, count > 0);
		return new double[] {sumX / count, sumY / count};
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

	private void addFullBleedPage(PDDocument document) throws IOException {
		PDPage page = new PDPage(PDRectangle.LETTER);
		document.addPage(page);
		try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
			contentStream.setNonStrokingColor(Color.RED);
			// Extend artwork beyond the page box so bleed expansion reveals it.
			contentStream.addRect(-100, -100, 812, 992);
			contentStream.fill();
		}
	}

	private void addCenteredMarkerPage(PDDocument document) throws IOException {
		PDPage page = new PDPage(PDRectangle.LETTER);
		document.addPage(page);
		try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
			contentStream.setNonStrokingColor(Color.RED);
			// Inset from the page edges so creep shifts never push the marker outside the cell clip.
			contentStream.addRect(250, 450, 60, 60);
			contentStream.fill();
		}
	}

	private void addTopLeftMarkerPage(PDDocument document) throws IOException {
		PDPage page = new PDPage(PDRectangle.LETTER);
		document.addPage(page);
		try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
			contentStream.setNonStrokingColor(Color.RED);
			contentStream.addRect(0, page.getMediaBox().getHeight() - 100, 100, 100);
			contentStream.fill();
		}
	}

	private Color foldingOrderColor(int pageIndex) {
		return new Color(30 + (pageIndex & 3) * 60, 30 + ((pageIndex >> 2) & 3) * 60,
				30 + ((pageIndex >> 4) & 3) * 60);
	}

	private void assertFoldOrder(BufferedImage image, int[] expectedPageNumbers, int columns, int rows) {
		assertEquals(columns * rows, expectedPageNumbers.length);
		for (int slot = 0; slot < expectedPageNumbers.length; slot++) {
			int column = slot % columns;
			int row = slot / columns;
			int x = (int) ((column + 0.5) * image.getWidth() / columns);
			int y = (int) ((row + 0.5) * image.getHeight() / rows);
			Color expected = expectedPageNumbers[slot] == 0
					? Color.WHITE : foldingOrderColor(expectedPageNumbers[slot] - 1);
			assertColorMatches(image, x, y, expected);
		}
	}

	private void assertColorMatches(BufferedImage image, int x, int y, Color expected) {
		Color actual = new Color(image.getRGB(x, y));
		assertColorEquals(actual, expected);
	}

	private void assertColorEquals(BufferedImage image, int x, int y, Color expected) {
		assertColorEquals(new Color(image.getRGB(x, y)), expected);
	}

	private void assertColorEquals(Color actual, Color expected) {
		assertTrue("Expected " + expected + " but got " + actual,
				Math.abs(actual.getRed() - expected.getRed()) < 16
						&& Math.abs(actual.getGreen() - expected.getGreen()) < 16
						&& Math.abs(actual.getBlue() - expected.getBlue()) < 16);
	}

	private double[] blackBarCenter(BufferedImage image, int yMin, int yMax) {
		return blackBarCenter(image, 0, image.getWidth(), yMin, yMax);
	}

	private double[] blackBarCenter(BufferedImage image, int xMin, int xMax, int yMin, int yMax) {
		double sumX = 0;
		double sumY = 0;
		int count = 0;
		for (int y = yMin; y < Math.min(yMax, image.getHeight()); y++) {
			for (int x = xMin; x < Math.min(xMax, image.getWidth()); x++) {
				Color color = new Color(image.getRGB(x, y));
				if (color.getRed() < 60 && color.getGreen() < 60 && color.getBlue() < 60) {
					sumX += x;
					sumY += y;
					count++;
				}
			}
		}
		assertTrue("Expected a black collation bar in x [" + xMin + ", " + xMax + "), y ["
				+ yMin + ", " + yMax + ")", count > 0);
		return new double[] {sumX / count, sumY / count};
	}

	private void assertNoBlackPixels(BufferedImage image, int xMin, int xMax, int yMin, int yMax) {
		for (int y = yMin; y < Math.min(yMax, image.getHeight()); y++) {
			for (int x = xMin; x < Math.min(xMax, image.getWidth()); x++) {
				Color color = new Color(image.getRGB(x, y));
				assertFalse("Unexpected black collation bar at (" + x + ", " + y + ")",
						color.getRed() < 60 && color.getGreen() < 60 && color.getBlue() < 60);
			}
		}
	}
}