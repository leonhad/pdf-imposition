package com.github.leonhad.pdfimposition.imposition;

import java.awt.Color;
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
	private static final int PAGES_PER_SECTION = 4;
	private static final int[] EIGHT_UP_NEST_BY_SLOT = {2, 2, 3, 3, 1, 1, 0, 0};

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

	public static PDDocument createImposedDocument(PDDocument sourceDocument, ImpositionSettings settings)
			throws IOException {
		if (sourceDocument == null || sourceDocument.getNumberOfPages() == 0) {
			throw new IllegalArgumentException("The source PDF must contain at least one page.");
		}
		if (settings == null) {
			throw new IllegalArgumentException("Imposition settings are required.");
		}

		PDDocument outputDocument = new PDDocument();
		try {
			LayerUtility layerUtility = new LayerUtility(outputDocument);
			int sourcePageCount = sourceDocument.getNumberOfPages();
			int pagesPerSide = settings.getPagesPerSheet();
			int sectionsPerSheet = ImpositionLayout.getSectionCount(pagesPerSide);
			int sectionsPerFolio = settings.getFolioSections();
			int pagesPerFolio = PAGES_PER_SECTION * sectionsPerFolio;
			int sheetsPerFolio = (sectionsPerFolio + sectionsPerSheet - 1) / sectionsPerSheet;
			int folioCount = (sourcePageCount + pagesPerFolio - 1) / pagesPerFolio;
			int lastFolioStart = (folioCount - 1) * pagesPerFolio;
			int lastFolioPages = sourcePageCount - lastFolioStart;
			int lastFolioSheets = getFolioSheetCount(sourcePageCount, lastFolioStart,
					sectionsPerSheet, sectionsPerFolio);
			int lastFolioEmittedSections = Math.min(sectionsPerFolio, lastFolioSheets * sectionsPerSheet);
			// Split the blank slots in the whole imposed book between its beginning and end as
			// flyleaves (with an odd count, the extra blank page goes to the end).
			int emittedPageCount = (folioCount - 1) * pagesPerFolio
					+ PAGES_PER_SECTION * lastFolioEmittedSections;
			int frontFlyleaves = settings.isEqualFlyleaves()
					? (emittedPageCount - sourcePageCount) / 2 : 0;
			int sheetCount = (folioCount - 1) * sheetsPerFolio + lastFolioSheets;
			double sheetWidth = Math.max(settings.getSheetWidth(), settings.getSheetHeight());
			double sheetHeight = Math.min(settings.getSheetWidth(), settings.getSheetHeight());
			Rectangle2D.Double layoutArea = getLayoutArea(settings, sheetWidth, sheetHeight,
					folioCount, pagesPerSide);
			PageForm samplePage = importPage(sourceDocument, layerUtility, 0);
			int[] grid = ImpositionLayout.getStandardGrid(pagesPerSide);
			double cellWidth = layoutArea.width / grid[0];
			double cellHeight = layoutArea.height / grid[1];
			double bleed = settings.isBleedEnabled() ? settings.getBleed() : 0;

			for (int outputPageIndex = 0; outputPageIndex < sheetCount * 2; outputPageIndex++) {
				PDPage outputPage = new PDPage(new PDRectangle((float) sheetWidth, (float) sheetHeight));
				outputDocument.addPage(outputPage);
				int paperSheet = outputPageIndex / 2;
				int side = outputPageIndex % 2;
				int sheetInFolio = paperSheet % sheetsPerFolio;
				int folioStart = paperSheet / sheetsPerFolio * pagesPerFolio;

				try (PDPageContentStream contentStream = new PDPageContentStream(outputDocument, outputPage)) {
					for (int slot = 0; slot < pagesPerSide; slot++) {
						int column = slot % grid[0];
						int row = slot / grid[0];
						int sourceSide;
						int paddedPageIndex;
						int nestLevel;
						boolean rotate180 = false;

						if (pagesPerSide == 8) {
							// 8-up: fixed booklet layout (4x2). Top row is rotated 180°.
							// Front: [5,12,9,8, 4,13,16,1]  Back: [6,11,10,7, 3,14,15,2] (1-based, 16-page folio)
							int[] nestBySlot = EIGHT_UP_NEST_BY_SLOT;
							// kind: 0=low1,1=low2,2=high1,3=high2
							int[] kindFront = {0, 3, 2, 1, 1, 2, 3, 0};
							int[] kindBack  = {1, 2, 3, 0, 0, 3, 2, 1};
							nestLevel = sheetInFolio * 4 + nestBySlot[slot];
							if (nestLevel >= sectionsPerFolio) {
								continue;
							}
							int kind = side == 0 ? kindFront[slot] : kindBack[slot];
							paddedPageIndex = ImpositionLayout.getNestedPageIndexByKind(folioStart, pagesPerFolio,
									nestLevel, kind);
							rotate180 = row == 0; // top row rotated 180°
						} else {
							int sectionOnSheet = ImpositionLayout.getSectionIndex(pagesPerSide, grid[0], grid[1], slot);
							int slotInSection = ImpositionLayout.getSectionSlot(pagesPerSide, grid[0], grid[1], slot);
							int sectionInFolio = sheetInFolio * sectionsPerSheet + sectionOnSheet;
							if (sectionInFolio >= sectionsPerFolio) {
								continue;
							}
							// Nest the whole folio as one saddle-stitch signature across sheets/sections,
							// matching 2-up booklet ordering (sectionsPerFolio controls folio size).
							nestLevel = sectionInFolio;
							boolean rightColumn = pagesPerSide == 4 && column == grid[0] - 1;
							sourceSide = rightColumn ? (1 - side) : side;
							paddedPageIndex = ImpositionLayout.getSectionPageIndex(folioStart, pagesPerFolio,
									pagesPerSide, sectionOnSheet, nestLevel, sourceSide, slotInSection);
							rotate180 = rightColumn;
						}
						boolean lastFolio = paperSheet / sheetsPerFolio == folioCount - 1;
						int emittedSections = lastFolio ? lastFolioEmittedSections : sectionsPerFolio;
						// A partial folio emits only the outermost and innermost nest levels; map
						// each folio-local slot to its ordinal in folded reading order.
						int localSlot = paddedPageIndex - folioStart;
						int ordinal = localSlot < 2 * emittedSections
								? localSlot
								: 2 * emittedSections + (localSlot - (pagesPerFolio - 2 * emittedSections));
						int globalOrdinal = paperSheet / sheetsPerFolio * pagesPerFolio + ordinal;
						int sourcePageIndex = globalOrdinal - frontFlyleaves;
						if (sourcePageIndex < 0 || sourcePageIndex >= sourcePageCount) {
							continue;
						}
						PageForm pageForm = sourcePageIndex == 0
								? samplePage : importPage(sourceDocument, layerUtility, sourcePageIndex);
						boolean rotatePage = pagesPerSide == 4
								&& pageForm.bounds.getHeight() > pageForm.bounds.getWidth();
						double pageWidth = rotatePage ? pageForm.bounds.getHeight() : pageForm.bounds.getWidth();
						double pageHeight = rotatePage ? pageForm.bounds.getWidth() : pageForm.bounds.getHeight();
						double cellX = layoutArea.x + column * cellWidth;
						double cellY = sheetHeight - layoutArea.y - (row + 1) * cellHeight;
						double trimWidth = cellWidth - 2 * bleed;
						double trimHeight = cellHeight - 2 * bleed;
						if (trimWidth <= 0 || trimHeight <= 0) {
							throw new IOException("Bleed is too large for the selected sheet and page count.");
						}
						double scale = Math.min(trimWidth / pageWidth, trimHeight / pageHeight);
						if (bleed > 0) {
							expandFormForBleed(pageForm, bleed / scale);
						}
						double x = cellX + bleed + (trimWidth - pageWidth * scale) / 2
								- (rotatePage ? 0 : pageForm.bounds.getMinX() * scale);
						double y = cellY + bleed + (trimHeight - pageHeight * scale) / 2
								- (rotatePage ? 0 : pageForm.bounds.getMinY() * scale);
						// Inverted back = 180° rotation of every back-side page; combine with
						// layout-driven 180° rotations as an additional (XOR) half-turn.
						boolean invert = rotate180 ^ (side == 1 && settings.isInvertedBack());
						double creepDx = 0;
						double creepDy = 0;
						if (settings.isCreepCompensation()) {
							// Outermost nested section (nestLevel 0) pushes out by creepPerSheet for
							// every inner layer, so successive nest levels differ by one sheet thickness.
							double creep = settings.getCreepPerSheet() * (sectionsPerFolio - 1 - nestLevel);
							if (pagesPerSide == 2) {
								// Between left and right pages.
								creepDx = column < grid[0] / 2.0 ? -creep : creep;
							} else if (pagesPerSide == 4) {
								// Between left and right pages, and between top and bottom pages.
								creepDx = column < grid[0] / 2.0 ? -creep : creep;
								creepDy = row < grid[1] / 2.0 ? creep : -creep;
							} else {
								// Between column pairs (0,1) and (2,3), for both top and bottom rows.
								creepDx = column % 2 == 0 ? -creep : creep;
							}
							// A 180° cell rotation is applied after the translation around the cell
							// centre, so negate the offsets to keep creep outward on the rendered sheet.
							int direction = invert ? -1 : 1;
							x += direction * creepDx;
							y += direction * creepDy;
						}
						Rectangle2D.Double clip = new Rectangle2D.Double(cellX, cellY, cellWidth, cellHeight);
						if (bleed > 0 && (creepDx != 0 || creepDy != 0)) {
							// Do not extend bleed into the fold-facing edges/corners vacated by creep.
							double trimLeft = cellX + bleed + (trimWidth - pageWidth * scale) / 2 + creepDx;
							double trimBottom = cellY + bleed + (trimHeight - pageHeight * scale) / 2 + creepDy;
							double trimRight = trimLeft + pageWidth * scale;
							double trimTop = trimBottom + pageHeight * scale;
							double cellRight = cellX + cellWidth;
							double cellTop = cellY + cellHeight;
							if (creepDx < 0) {
								clip.width = Math.max(0, Math.min(cellRight, trimRight) - cellX);
							} else if (creepDx > 0) {
								double left = Math.max(cellX, trimLeft);
								clip.width = Math.max(0, cellRight - left);
								clip.x = left;
							}
							if (creepDy > 0) {
								double bottom = Math.max(cellY, trimBottom);
								clip.height = Math.max(0, cellTop - bottom);
								clip.y = bottom;
							} else if (creepDy < 0) {
								clip.height = Math.max(0, Math.min(cellTop, trimTop) - cellY);
							}
						}
						drawImposedPage(contentStream, pageForm, clip, cellX, cellY, cellWidth, cellHeight,
								x, y, scale, invert, rotatePage);
					}
					if (settings.isFoldingGuides()) {
						drawFoldingGuides(contentStream, layoutArea, grid[0], grid[1], sheetHeight);
					}
					if (settings.isRegistrationMarks()) {
						drawRegistrationMarks(contentStream, settings, sheetWidth, sheetHeight);
						drawColorBars(contentStream, settings, sheetWidth, sheetHeight);
					}
					if (settings.isCollationMarks()) {
						drawCollationMarks(contentStream, settings, layoutArea, pagesPerSide,
								sectionsPerFolio, paperSheet % sheetsPerFolio, sheetWidth, sheetHeight,
								paperSheet / sheetsPerFolio, folioCount);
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

	private static int getFolioSheetCount(int sourcePageCount, int folioStart, int sectionsPerSheet,
			int sectionsPerFolio) {
		int pagesInFolio = Math.max(0,
				Math.min(PAGES_PER_SECTION * sectionsPerFolio, sourcePageCount - folioStart));
		int sectionsInFolio = (pagesInFolio + PAGES_PER_SECTION - 1) / PAGES_PER_SECTION;
		return (sectionsInFolio + sectionsPerSheet - 1) / sectionsPerSheet;
	}

	private static boolean collationBarsAtBottom(ImpositionSettings settings) {
		return settings.isGripperEnabled()
				&& settings.getGripperEdge() == ImpositionSettings.GripperEdge.BOTTOM;
	}

	private static boolean collationMarksAtRight(ImpositionSettings settings) {
		return settings.isGripperEnabled()
				&& settings.getGripperEdge() == ImpositionSettings.GripperEdge.LEFT;
	}

	private static Rectangle2D.Double getLayoutArea(ImpositionSettings settings, double sheetWidth,
			double sheetHeight, int folioCount, int pagesPerSide) throws IOException {
		// Reserve extra space for the collation staircase on the bands that hold it.
		double collationExtra = settings.isCollationMarks()
				? Math.min(60, 8 * Math.max(0, folioCount - 1)) : 0;
		double markBand = settings.isRegistrationMarks() || settings.isCollationMarks() ? 24 : 0;
		boolean atBottom = collationBarsAtBottom(settings);
		// 8-up has sections in both rows, so both top and bottom bands step with folios.
		boolean bothVerticalBands = pagesPerSide == 8;
		boolean sideBands = pagesPerSide == 4;
		double left = settings.getMarginLeft() + markBand + (sideBands ? collationExtra : 0);
		double right = settings.getMarginRight() + markBand + (sideBands ? collationExtra : 0);
		double bottom = settings.getMarginBottom() + markBand
				+ (bothVerticalBands || (!sideBands && atBottom) ? collationExtra : 0);
		double top = settings.getMarginTop() + markBand
				+ (bothVerticalBands || (!sideBands && !atBottom) ? collationExtra : 0);
		if (settings.isGripperEnabled()) {
			switch (settings.getGripperEdge()) {
				case TOP:
				top += settings.getGripperWidth();
					break;
				case RIGHT:
				right += settings.getGripperWidth();
					break;
				case BOTTOM:
				bottom += settings.getGripperWidth();
					break;
				case LEFT:
				left += settings.getGripperWidth();
					break;
				default:
					throw new IllegalStateException("Unsupported gripper edge.");
			}
		}
		double width = sheetWidth - left - right;
		double height = sheetHeight - top - bottom;
		if (width <= 0 || height <= 0) {
			throw new IOException("Margins and gripper leave no printable area on the selected sheet.");
		}
		return new Rectangle2D.Double(left, bottom, width, height);
	}

	private static void expandFormForBleed(PageForm pageForm, double amount) {
		PDRectangle box = pageForm.sourceBox;
		pageForm.form.setBBox(new PDRectangle((float) (box.getLowerLeftX() - amount),
				(float) (box.getLowerLeftY() - amount), (float) (box.getWidth() + amount * 2),
				(float) (box.getHeight() + amount * 2)));
	}

	private static void drawImposedPage(PDPageContentStream contentStream, PageForm pageForm,
			Rectangle2D.Double clip, double cellX, double cellY, double cellWidth, double cellHeight,
			double x, double y, double scale, boolean inverted, boolean rotatePage) throws IOException {
		AffineTransform transform = new AffineTransform();
		transform.translate(x, y);
		transform.scale(scale, scale);
		if (rotatePage) {
			transform.translate(pageForm.bounds.getMaxY(), -pageForm.bounds.getMinX());
			transform.rotate(Math.PI / 2);
		}
		if (inverted) {
			AffineTransform rotation = new AffineTransform();
			rotation.translate(cellX + cellWidth / 2, cellY + cellHeight / 2);
			rotation.rotate(Math.PI);
			rotation.translate(-(cellX + cellWidth / 2), -(cellY + cellHeight / 2));
			rotation.concatenate(transform);
			transform = rotation;
		}

		contentStream.saveGraphicsState();
		contentStream.addRect((float) clip.x, (float) clip.y, (float) clip.width, (float) clip.height);
		contentStream.clip();
		contentStream.transform(new Matrix(transform));
		contentStream.drawForm(pageForm.form);
		contentStream.restoreGraphicsState();
	}

	private static void drawFoldingGuides(PDPageContentStream contentStream, Rectangle2D area,
			int columns, int rows, double sheetHeight) throws IOException {
		contentStream.setStrokingColor(new Color(120, 120, 120));
		contentStream.setLineWidth(0.35f);
		for (int column = 1; column < columns; column++) {
			double x = area.getX() + area.getWidth() * column / columns;
			contentStream.moveTo((float) x, (float) (sheetHeight - area.getY() - area.getHeight()));
			contentStream.lineTo((float) x, (float) (sheetHeight - area.getY()));
			contentStream.stroke();
		}
		for (int row = 1; row < rows; row++) {
			double y = sheetHeight - area.getY() - area.getHeight() * row / rows;
			contentStream.moveTo((float) area.getX(), (float) y);
			contentStream.lineTo((float) (area.getX() + area.getWidth()), (float) y);
			contentStream.stroke();
		}
	}

	private static void drawRegistrationMarks(PDPageContentStream contentStream, ImpositionSettings settings,
			double sheetWidth, double sheetHeight) throws IOException {
		double band = 24;
		double insetX = settings.getMarginLeft() + band / 2;
		double rightX = sheetWidth - settings.getMarginRight() - band / 2;
		double bottomY = settings.getMarginBottom() + band / 2;
		double topY = sheetHeight - settings.getMarginTop() - band / 2;
		contentStream.setStrokingColor(Color.BLACK);
		contentStream.setLineWidth(0.5f);
		ImpositionSettings.GripperEdge edge = settings.getGripperEdge();
		if (!settings.isGripperEnabled() || (edge != ImpositionSettings.GripperEdge.LEFT
				&& edge != ImpositionSettings.GripperEdge.BOTTOM)) {
			drawRegistrationCross(contentStream, insetX, bottomY);
		}
		if (!settings.isGripperEnabled() || (edge != ImpositionSettings.GripperEdge.LEFT
				&& edge != ImpositionSettings.GripperEdge.TOP)) {
			drawRegistrationCross(contentStream, insetX, topY);
		}
		if (!settings.isGripperEnabled() || (edge != ImpositionSettings.GripperEdge.RIGHT
				&& edge != ImpositionSettings.GripperEdge.BOTTOM)) {
			drawRegistrationCross(contentStream, rightX, bottomY);
		}
		if (!settings.isGripperEnabled() || (edge != ImpositionSettings.GripperEdge.RIGHT
				&& edge != ImpositionSettings.GripperEdge.TOP)) {
			drawRegistrationCross(contentStream, rightX, topY);
		}
	}

	private static void drawRegistrationCross(PDPageContentStream contentStream, double x, double y)
			throws IOException {
		contentStream.moveTo((float) (x - 4), (float) y);
		contentStream.lineTo((float) (x + 4), (float) y);
		contentStream.moveTo((float) x, (float) (y - 4));
		contentStream.lineTo((float) x, (float) (y + 4));
		contentStream.stroke();
	}

	private static void drawColorBars(PDPageContentStream contentStream, ImpositionSettings settings,
			double sheetWidth, double sheetHeight) throws IOException {
		double y = settings.getGripperEdge() == ImpositionSettings.GripperEdge.BOTTOM
				&& settings.isGripperEnabled()
				? sheetHeight - settings.getMarginTop() - 13 : settings.getMarginBottom() + 5;
		double x = sheetWidth / 2 - 28;
		Color[] colors = {Color.CYAN, Color.MAGENTA, Color.YELLOW, Color.BLACK};
		for (Color color : colors) {
			contentStream.setNonStrokingColor(color);
			contentStream.addRect((float) x, (float) y, 14, 8);
			contentStream.fill();
			x += 14;
		}
	}

	private static void drawCollationMarks(PDPageContentStream contentStream, ImpositionSettings settings,
			Rectangle2D.Double layoutArea, int pagesPerSide, int sectionsPerFolio, int sheetInFolio,
			double sheetWidth, double sheetHeight, int folioIndex, int folioCount) throws IOException {
		// Place a bar in each creep-opened division line. Creep shifts facing page edges outward,
		// so offset each division by the creep of the adjacent section. All sheets of a folio
		// share the same mark; successive folios step along the margin to form a staircase.
		int[] grid = ImpositionLayout.getStandardGrid(pagesPerSide);
		double cellWidth = layoutArea.width / grid[0];
		double cellHeight = layoutArea.height / grid[1];
		double folioCreep = settings.isCreepCompensation()
				? settings.getCreepPerSheet() * (sectionsPerFolio - 1) : 0;
		double barWidth = 6;
		double barHeight = 2.5;
		double extra = Math.min(60, 8 * Math.max(0, folioCount - 1));
		double step = folioCount > 1 ? extra / (folioCount - 1) : 0;
		double topStairY = layoutArea.y + layoutArea.height + 4 + folioIndex * step;
		double bottomStairY = layoutArea.y - 4 - barHeight - folioIndex * step;
		boolean atBottom = collationBarsAtBottom(settings);

		contentStream.setNonStrokingColor(Color.BLACK);
		if (pagesPerSide == 8) {
			// Four 2-page sections (top-left, top-right, bottom-left, bottom-right), each with
			// its own creep division between its two columns. Top-row marks use the top margin
			// band and bottom-row marks use the bottom margin band.
			for (int row = 0; row < grid[1]; row++) {
				double stairY = row == 0 ? topStairY : bottomStairY;
				for (int column : new int[] {1, 3}) {
					int leftNest = EIGHT_UP_NEST_BY_SLOT[row * grid[0] + column - 1];
					int rightNest = EIGHT_UP_NEST_BY_SLOT[row * grid[0] + column];
					double creep = settings.isCreepCompensation()
							? settings.getCreepPerSheet()
									* Math.max(0, sectionsPerFolio - 1 - Math.min(leftNest, rightNest))
							: 0;
					drawCollationBar(contentStream, layoutArea.x + column * cellWidth + creep,
							stairY, barWidth, barHeight, sheetWidth, sheetHeight);
				}
			}
		} else if (pagesPerSide == 4) {
			// 4-up: two sections, one on the left column and one on the right column. Each section
			// is a vertical pair (top/bottom) whose fold opens at the horizontal middle.
			int sectionsPerSheet = pagesPerSide / PAGES_PER_SECTION;
			for (int column = 0; column < grid[0]; column++) {
				int sectionInFolio = sheetInFolio * sectionsPerSheet + column;
				if (sectionInFolio >= sectionsPerFolio) {
					continue;
				}
				double creep = settings.isCreepCompensation()
						? settings.getCreepPerSheet() * (sectionsPerFolio - 1 - sectionInFolio)
						: 0;
				double divisionY = sheetHeight - layoutArea.y - cellHeight + creep;
				double y = Math.max(2, Math.min(sheetHeight - barHeight - 2, divisionY - barHeight / 2));
				double centerX = column == 0
						? layoutArea.x - 10 - folioIndex * step
						: layoutArea.x + layoutArea.width + 10 + folioIndex * step;
				double x = Math.max(2, Math.min(sheetWidth - barWidth - 2, centerX - barWidth / 2));
				contentStream.addRect((float) x, (float) y, (float) barWidth, (float) barHeight);
				contentStream.fill();
			}
		} else {
			double stairY = atBottom ? bottomStairY : topStairY;
			for (int column = 1; column < grid[0]; column++) {
				drawCollationBar(contentStream, layoutArea.x + column * cellWidth + folioCreep,
						stairY, barWidth, barHeight, sheetWidth, sheetHeight);
			}
		}
	}

	private static void drawCollationBar(PDPageContentStream contentStream, double centerX, double y,
			double barWidth, double barHeight, double sheetWidth, double sheetHeight) throws IOException {
		double x = Math.max(2, Math.min(sheetWidth - barWidth - 2, centerX - barWidth / 2));
		double clampedY = Math.max(2, Math.min(sheetHeight - barHeight - 2, y));
		contentStream.addRect((float) x, (float) clampedY, (float) barWidth, (float) barHeight);
		contentStream.fill();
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
		return new PageForm(form, bounds, box);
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
		private final PDRectangle sourceBox;

		private PageForm(PDFormXObject form, Rectangle2D bounds, PDRectangle sourceBox) {
			this.form = form;
			this.bounds = bounds;
			this.sourceBox = sourceBox;
		}
	}
}
