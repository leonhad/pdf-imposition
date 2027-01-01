package com.github.leonhad.pdfimposition.imposition;

import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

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
	// kind: 0=low1, 1=low2, 2=high1, 3=high2
	private static final int[] EIGHT_UP_KIND_FRONT = {0, 3, 2, 1, 1, 2, 3, 0};
	private static final int[] EIGHT_UP_KIND_BACK = {1, 2, 3, 0, 0, 3, 2, 1};
	private static final double BAR_WIDTH = 6;
	private static final double BAR_HEIGHT = 2.5;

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
			closeWithSuppressed(outputDocument, e);
			throw e;
		}
	}

	public static PDDocument createImposedDocument(PDDocument sourceDocument, ImpositionSettings settings)
			throws IOException {
		return createImposedDocument(sourceDocument, settings, () -> false);
	}

	public static PDDocument createImposedDocument(PDDocument sourceDocument, ImpositionSettings settings,
			BooleanSupplier cancelled) throws IOException {
		if (sourceDocument == null || sourceDocument.getNumberOfPages() == 0) {
			throw new IllegalArgumentException("The source PDF must contain at least one page.");
		}
		if (settings == null) {
			throw new IllegalArgumentException("Imposition settings are required.");
		}
		if (cancelled == null) {
			throw new IllegalArgumentException("A cancellation check is required.");
		}

		PDDocument outputDocument = new PDDocument();
		try {
			LayerUtility layerUtility = new LayerUtility(outputDocument);
			ImpositionPlan plan = new ImpositionPlan(sourceDocument, layerUtility, settings);
			for (int outputPageIndex = 0; outputPageIndex < plan.sheetCount * 2; outputPageIndex++) {
				if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
					throw new CancellationException("Imposed PDF generation was cancelled.");
				}
				createImposedSheet(outputDocument, plan, outputPageIndex);
			}
			return outputDocument;
		} catch (IOException | RuntimeException e) {
			closeWithSuppressed(outputDocument, e);
			throw e;
		}
	}

	private static void closeWithSuppressed(PDDocument document, Throwable failure) throws IOException {
		try {
			document.close();
		} catch (IOException closeFailure) {
			failure.addSuppressed(closeFailure);
		}
	}

	private static void createImposedSheet(PDDocument outputDocument, ImpositionPlan plan,
			int outputPageIndex) throws IOException {
		PDPage outputPage = new PDPage(new PDRectangle((float) plan.sheetWidth, (float) plan.sheetHeight));
		outputDocument.addPage(outputPage);
		SheetContext sheet = plan.sheet(outputPageIndex);

		try (PDPageContentStream contentStream = new PDPageContentStream(outputDocument, outputPage)) {
			for (int slot = 0; slot < plan.pagesPerSide; slot++) {
				int column = slot % plan.grid[0];
				int row = slot / plan.grid[0];
				drawSlot(contentStream, plan, sheet, slot, column, row);
			}
			drawSheetMarks(contentStream, plan, sheet);
		}
	}

	private static void drawSheetMarks(PDPageContentStream contentStream, ImpositionPlan plan,
			SheetContext sheet) throws IOException {
		if (plan.settings.isFoldingGuides()) {
			drawFoldingGuides(contentStream, plan.layoutArea, plan.grid[0], plan.grid[1], plan.sheetHeight);
		}
		if (plan.settings.isRegistrationMarks()) {
			drawRegistrationMarks(contentStream, plan.settings, plan.sheetWidth, plan.sheetHeight);
			drawColorBars(contentStream, plan.settings, plan.sheetWidth, plan.sheetHeight);
		}
		if (plan.settings.isCollationMarks()) {
			drawCollationMarks(contentStream, plan, sheet);
		}
	}

	private static void drawSlot(PDPageContentStream contentStream, ImpositionPlan plan,
			SheetContext sheet, int slot, int column, int row) throws IOException {
		SlotPlacement placement = resolveSlotPlacement(plan, sheet, slot, column, row);
		if (placement == null) {
			return;
		}
		int sourcePageIndex = resolveSourcePageIndex(plan, sheet, placement.paddedPageIndex());
		if (sourcePageIndex < 0 || sourcePageIndex >= plan.sourcePageCount) {
			return;
		}
		PageForm pageForm = sourcePageIndex == 0
				? plan.samplePage : importPage(plan.sourceDocument, plan.layerUtility, sourcePageIndex);
		Rectangle2D.Double cell = cellBounds(plan, column, row);
		PagePlacement placed = placePage(plan, sheet, placement, pageForm, cell);
		AffineTransform transform = createPageTransform(pageForm, placed.x(), placed.y(), placed.scale(),
				placed.rotatePage());
		drawImposedPage(contentStream, pageForm, placed.clip(), cell, transform, placed.invert());
	}

	private static SlotPlacement resolveSlotPlacement(ImpositionPlan plan, SheetContext sheet,
			int slot, int column, int row) {
		if (plan.pagesPerSide == 8) {
			return eightUpPlacement(plan, sheet, slot, row);
		}
		int sectionOnSheet = ImpositionLayout.getSectionIndex(plan.pagesPerSide,
				plan.grid[0], plan.grid[1], slot);
		int slotInSection = ImpositionLayout.getSectionSlot(plan.pagesPerSide,
				plan.grid[0], plan.grid[1], slot);
		int sectionInFolio = sheet.sheetInFolio() * plan.sectionsPerSheet + sectionOnSheet;
		if (sectionInFolio >= plan.sectionsPerFolio) {
			return null;
		}
		// Nest the whole folio as one saddle-stitch signature across sheets/sections,
		// matching 2-up booklet ordering (sectionsPerFolio controls folio size).
		boolean rightColumn = plan.pagesPerSide == 4 && column == plan.grid[0] - 1;
		int sourceSide = rightColumn ? 1 - sheet.side() : sheet.side();
		int paddedPageIndex = ImpositionLayout.getSectionPageIndex(sheet.folioStart(), plan.pagesPerFolio,
				plan.pagesPerSide, sectionOnSheet, sectionInFolio, sourceSide, slotInSection);
		return new SlotPlacement(paddedPageIndex, sectionInFolio, rightColumn);
	}

	private static SlotPlacement eightUpPlacement(ImpositionPlan plan, SheetContext sheet,
			int slot, int row) {
		// 8-up: fixed booklet layout (4x2). Top row is rotated 180°.
		// Front: [5,12,9,8, 4,13,16,1]  Back: [6,11,10,7, 3,14,15,2] (1-based, 16-page folio)
		int nestLevel = sheet.sheetInFolio() * 4 + EIGHT_UP_NEST_BY_SLOT[slot];
		if (nestLevel >= plan.sectionsPerFolio) {
			return null;
		}
		int[] kinds = sheet.side() == 0 ? EIGHT_UP_KIND_FRONT : EIGHT_UP_KIND_BACK;
		int paddedPageIndex = ImpositionLayout.getNestedPageIndexByKind(
				sheet.folioStart(), plan.pagesPerFolio, nestLevel, kinds[slot]);
		return new SlotPlacement(paddedPageIndex, nestLevel, row == 0);
	}

	private static int resolveSourcePageIndex(ImpositionPlan plan, SheetContext sheet, int paddedPageIndex) {
		boolean lastFolio = sheet.folioIndex() == plan.folioCount - 1;
		int emittedSections = lastFolio ? plan.lastFolioEmittedSections : plan.sectionsPerFolio;
		// A partial folio emits only the outermost and innermost nest levels; map
		// each folio-local slot to its ordinal in folded reading order.
		int localSlot = paddedPageIndex - sheet.folioStart();
		int ordinal = localSlot < 2 * emittedSections
				? localSlot
				: 2 * emittedSections + (localSlot - (plan.pagesPerFolio - 2 * emittedSections));
		int globalOrdinal = sheet.folioIndex() * plan.pagesPerFolio + ordinal;
		return globalOrdinal - plan.frontFlyleaves;
	}

	private static Rectangle2D.Double cellBounds(ImpositionPlan plan, int column, int row) {
		return new Rectangle2D.Double(plan.layoutArea.x + column * plan.cellWidth,
				plan.sheetHeight - plan.layoutArea.y - (row + 1) * plan.cellHeight,
				plan.cellWidth, plan.cellHeight);
	}

	private static PagePlacement placePage(ImpositionPlan plan, SheetContext sheet,
			SlotPlacement placement, PageForm pageForm, Rectangle2D.Double cell) throws IOException {
		double trimWidth = plan.cellWidth - 2 * plan.bleed;
		double trimHeight = plan.cellHeight - 2 * plan.bleed;
		if (trimWidth <= 0 || trimHeight <= 0) {
			throw new IOException("Bleed is too large for the selected sheet and page count.");
		}
		boolean rotatePage = plan.pagesPerSide == 4
				&& pageForm.bounds.getHeight() > pageForm.bounds.getWidth();
		double pageWidth = rotatePage ? pageForm.bounds.getHeight() : pageForm.bounds.getWidth();
		double pageHeight = rotatePage ? pageForm.bounds.getWidth() : pageForm.bounds.getHeight();
		double scale = Math.min(trimWidth / pageWidth, trimHeight / pageHeight);
		if (plan.bleed > 0) {
			expandFormForBleed(pageForm, plan.bleed / scale);
		}
		double x = cell.x + plan.bleed + (trimWidth - pageWidth * scale) / 2
				- (rotatePage ? 0 : pageForm.bounds.getMinX() * scale);
		double y = cell.y + plan.bleed + (trimHeight - pageHeight * scale) / 2
				- (rotatePage ? 0 : pageForm.bounds.getMinY() * scale);
		// Inverted back = 180° rotation of every back-side page; combine with
		// layout-driven 180° rotations as an additional (XOR) half-turn.
		boolean invert = placement.rotate180() ^ (sheet.side() == 1 && plan.settings.isInvertedBack());
		CreepOffset creep = computeCreepOffset(plan, cell, placement.nestLevel(), invert);
		return new PagePlacement(x + creep.dx(), y + creep.dy(), scale, invert, rotatePage,
				computeClip(plan, cell, trimWidth, trimHeight, pageWidth * scale, pageHeight * scale, creep));
	}

	private static CreepOffset computeCreepOffset(ImpositionPlan plan, Rectangle2D.Double cell,
			int nestLevel, boolean invert) {
		if (!plan.settings.isCreepCompensation()) {
			return new CreepOffset(0, 0);
		}
		// Outermost nested section (nestLevel 0) pushes out by creepPerSheet for
		// every inner layer, so successive nest levels differ by one sheet thickness.
		double creep = plan.settings.getCreepPerSheet() * (plan.sectionsPerFolio - 1 - nestLevel);
		int column = (int) Math.round((cell.x - plan.layoutArea.x) / plan.cellWidth);
		int row = (int) Math.round((plan.sheetHeight - plan.layoutArea.y - cell.y) / plan.cellHeight) - 1;
		CreepOffset offset = creepOffsetByLayout(plan, column, row, creep);
		// A 180° cell rotation is applied after the translation around the cell
		// centre, so negate the offsets to keep creep outward on the rendered sheet.
		int direction = invert ? -1 : 1;
		return new CreepOffset(direction * offset.dx(), direction * offset.dy());
	}

	private static CreepOffset creepOffsetByLayout(ImpositionPlan plan, int column, int row, double creep) {
		return switch (plan.pagesPerSide) {
			case 2 -> new CreepOffset(column < plan.grid[0] / 2.0 ? -creep : creep, 0);
			case 4 -> new CreepOffset(column < plan.grid[0] / 2.0 ? -creep : creep,
					row < plan.grid[1] / 2.0 ? creep : -creep);
			case 8 -> new CreepOffset(column % 2 == 0 ? -creep : creep, 0);
			default -> new CreepOffset(0, 0);
		};
	}

	private static Rectangle2D.Double computeClip(ImpositionPlan plan, Rectangle2D.Double cell,
			double trimWidth, double trimHeight, double drawnWidth, double drawnHeight, CreepOffset creep) {
		Rectangle2D.Double clip = new Rectangle2D.Double(cell.x, cell.y, cell.width, cell.height);
		if (plan.bleed <= 0 || (creep.dx() == 0 && creep.dy() == 0)) {
			return clip;
		}
		// Do not extend bleed into the fold-facing edges/corners vacated by creep.
		double trimLeft = cell.x + plan.bleed + (trimWidth - drawnWidth) / 2 + creep.dx();
		double trimBottom = cell.y + plan.bleed + (trimHeight - drawnHeight) / 2 + creep.dy();
		clipHorizontal(clip, cell, trimLeft, trimLeft + drawnWidth, creep.dx());
		clipVertical(clip, cell, trimBottom, trimBottom + drawnHeight, creep.dy());
		return clip;
	}

	private static void clipHorizontal(Rectangle2D.Double clip, Rectangle2D.Double cell,
			double trimLeft, double trimRight, double creepDx) {
		double cellRight = cell.x + cell.width;
		if (creepDx < 0) {
			clip.width = Math.clamp(trimRight, cell.x, cellRight) - cell.x;
		} else if (creepDx > 0) {
			double left = Math.clamp(trimLeft, cell.x, cellRight);
			clip.width = cellRight - left;
			clip.x = left;
		}
	}

	private static void clipVertical(Rectangle2D.Double clip, Rectangle2D.Double cell,
			double trimBottom, double trimTop, double creepDy) {
		double cellTop = cell.y + cell.height;
		if (creepDy > 0) {
			double bottom = Math.clamp(trimBottom, cell.y, cellTop);
			clip.height = cellTop - bottom;
			clip.y = bottom;
		} else if (creepDy < 0) {
			clip.height = Math.clamp(trimTop, cell.y, cellTop) - cell.y;
		}
	}

	private static AffineTransform createPageTransform(PageForm pageForm, double x, double y,
			double scale, boolean rotatePage) {
		AffineTransform transform = new AffineTransform();
		transform.translate(x, y);
		transform.scale(scale, scale);
		if (rotatePage) {
			transform.translate(pageForm.bounds.getMaxY(), -pageForm.bounds.getMinX());
			transform.rotate(Math.PI / 2);
		}
		return transform;
	}

	private static void drawImposedPage(PDPageContentStream contentStream, PageForm pageForm,
			Rectangle2D.Double clip, Rectangle2D.Double cell, AffineTransform transform,
			boolean inverted) throws IOException {
		if (inverted) {
			transform = rotateAroundCellCenter(cell, transform);
		}

		contentStream.saveGraphicsState();
		contentStream.addRect((float) clip.x, (float) clip.y, (float) clip.width, (float) clip.height);
		contentStream.clip();
		contentStream.transform(new Matrix(transform));
		contentStream.drawForm(pageForm.form);
		contentStream.restoreGraphicsState();
	}

	private static AffineTransform rotateAroundCellCenter(Rectangle2D.Double cell,
			AffineTransform transform) {
		AffineTransform rotation = new AffineTransform();
		rotation.translate(cell.x + cell.width / 2, cell.y + cell.height / 2);
		rotation.rotate(Math.PI);
		rotation.translate(-(cell.x + cell.width / 2), -(cell.y + cell.height / 2));
		rotation.concatenate(transform);
		return rotation;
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

	private static void drawCollationMarks(PDPageContentStream contentStream, ImpositionPlan plan,
			SheetContext sheet) throws IOException {
		// Place a bar in each creep-opened division line. Creep shifts facing page edges outward,
		// so offset each division by the creep of the adjacent section. All sheets of a folio
		// share the same mark; successive folios step along the margin to form a staircase.
		contentStream.setNonStrokingColor(Color.BLACK);
		for (Rectangle2D.Double bar : collationBars(plan, sheet)) {
			contentStream.addRect((float) bar.x, (float) bar.y, (float) bar.width, (float) bar.height);
			contentStream.fill();
		}
	}

	private static List<Rectangle2D.Double> collationBars(ImpositionPlan plan, SheetContext sheet) {
		return switch (plan.pagesPerSide) {
			case 8 -> eightUpCollationBars(plan, sheet);
			case 4 -> fourUpCollationBars(plan, sheet);
			default -> twoUpCollationBars(plan, sheet);
		};
	}

	private static double collationStep(ImpositionPlan plan) {
		double extra = Math.min(60, 8 * Math.max(0, plan.folioCount - 1));
		return plan.folioCount > 1 ? extra / (plan.folioCount - 1) : 0;
	}

	private static double clampBarX(ImpositionPlan plan, double centerX) {
		return Math.clamp(centerX - BAR_WIDTH / 2, 2, plan.sheetWidth - BAR_WIDTH - 2);
	}

	private static double clampBarY(ImpositionPlan plan, double y) {
		return Math.clamp(y, 2, plan.sheetHeight - BAR_HEIGHT - 2);
	}

	private static Rectangle2D.Double barAt(ImpositionPlan plan, double centerX, double y) {
		return new Rectangle2D.Double(clampBarX(plan, centerX), clampBarY(plan, y), BAR_WIDTH, BAR_HEIGHT);
	}

	private static List<Rectangle2D.Double> eightUpCollationBars(ImpositionPlan plan, SheetContext sheet) {
		// Four 2-page sections (top-left, top-right, bottom-left, bottom-right), each with
		// its own creep division between its two columns. Top-row marks use the top margin
		// band and bottom-row marks use the bottom margin band.
		double step = collationStep(plan);
		double topStairY = plan.layoutArea.y + plan.layoutArea.height + 4 + sheet.folioIndex() * step;
		double bottomStairY = plan.layoutArea.y - 4 - BAR_HEIGHT - sheet.folioIndex() * step;
		List<Rectangle2D.Double> bars = new ArrayList<>();
		for (int row = 0; row < plan.grid[1]; row++) {
			double stairY = row == 0 ? topStairY : bottomStairY;
			for (int column : new int[] {1, 3}) {
				int leftNest = EIGHT_UP_NEST_BY_SLOT[row * plan.grid[0] + column - 1];
				int rightNest = EIGHT_UP_NEST_BY_SLOT[row * plan.grid[0] + column];
				double creep = plan.settings.isCreepCompensation()
						? plan.settings.getCreepPerSheet()
								* Math.max(0, plan.sectionsPerFolio - 1 - Math.min(leftNest, rightNest))
						: 0;
				bars.add(barAt(plan, plan.layoutArea.x + column * plan.cellWidth + creep, stairY));
			}
		}
		return bars;
	}

	private static List<Rectangle2D.Double> fourUpCollationBars(ImpositionPlan plan, SheetContext sheet) {
		// 4-up: two sections, one on the left column and one on the right column. Each section
		// is a vertical pair (top/bottom) whose fold opens at the horizontal middle.
		int sectionsPerSheet = plan.pagesPerSide / PAGES_PER_SECTION;
		double step = collationStep(plan);
		List<Rectangle2D.Double> bars = new ArrayList<>();
		for (int column = 0; column < plan.grid[0]; column++) {
			int sectionInFolio = sheet.sheetInFolio() * sectionsPerSheet + column;
			if (sectionInFolio >= plan.sectionsPerFolio) {
				continue;
			}
			double creep = plan.settings.isCreepCompensation()
					? plan.settings.getCreepPerSheet() * (plan.sectionsPerFolio - 1 - sectionInFolio)
					: 0;
			double divisionY = plan.sheetHeight - plan.layoutArea.y - plan.cellHeight + creep;
			double centerX = column == 0
					? plan.layoutArea.x - 10 - sheet.folioIndex() * step
					: plan.layoutArea.x + plan.layoutArea.width + 10 + sheet.folioIndex() * step;
			bars.add(new Rectangle2D.Double(clampBarX(plan, centerX),
					clampBarY(plan, divisionY - BAR_HEIGHT / 2), BAR_WIDTH, BAR_HEIGHT));
		}
		return bars;
	}

	private static List<Rectangle2D.Double> twoUpCollationBars(ImpositionPlan plan, SheetContext sheet) {
		double folioCreep = plan.settings.isCreepCompensation()
				? plan.settings.getCreepPerSheet() * (plan.sectionsPerFolio - 1) : 0;
		double step = collationStep(plan);
		double topStairY = plan.layoutArea.y + plan.layoutArea.height + 4 + sheet.folioIndex() * step;
		double bottomStairY = plan.layoutArea.y - 4 - BAR_HEIGHT - sheet.folioIndex() * step;
		double stairY = collationBarsAtBottom(plan.settings) ? bottomStairY : topStairY;
		List<Rectangle2D.Double> bars = new ArrayList<>();
		for (int column = 1; column < plan.grid[0]; column++) {
			bars.add(barAt(plan, plan.layoutArea.x + column * plan.cellWidth + folioCreep, stairY));
		}
		return bars;
	}

	private static boolean collationBarsAtBottom(ImpositionSettings settings) {
		return settings.isGripperEnabled()
				&& settings.getGripperEdge() == ImpositionSettings.GripperEdge.BOTTOM;
	}

	private static void expandFormForBleed(PageForm pageForm, double amount) {
		PDRectangle box = pageForm.sourceBox;
		pageForm.form.setBBox(new PDRectangle((float) (box.getLowerLeftX() - amount),
				(float) (box.getLowerLeftY() - amount), (float) (box.getWidth() + amount * 2),
				(float) (box.getHeight() + amount * 2)));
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

	private static final class ImpositionPlan {
		private final PDDocument sourceDocument;
		private final LayerUtility layerUtility;
		private final ImpositionSettings settings;
		private final int sourcePageCount;
		private final int pagesPerSide;
		private final int sectionsPerSheet;
		private final int sectionsPerFolio;
		private final int pagesPerFolio;
		private final int sheetsPerFolio;
		private final int folioCount;
		private final int lastFolioEmittedSections;
		private final int frontFlyleaves;
		private final int sheetCount;
		private final double sheetWidth;
		private final double sheetHeight;
		private final Rectangle2D.Double layoutArea;
		private final int[] grid;
		private final double cellWidth;
		private final double cellHeight;
		private final double bleed;
		private final PageForm samplePage;

		private ImpositionPlan(PDDocument sourceDocument, LayerUtility layerUtility,
				ImpositionSettings settings) throws IOException {
			this.sourceDocument = sourceDocument;
			this.layerUtility = layerUtility;
			this.settings = settings;
			sourcePageCount = sourceDocument.getNumberOfPages();
			pagesPerSide = settings.getPagesPerSheet();
			sectionsPerSheet = ImpositionLayout.getSectionCount(pagesPerSide);
			sectionsPerFolio = settings.getFolioSections();
			pagesPerFolio = PAGES_PER_SECTION * sectionsPerFolio;
			sheetsPerFolio = (sectionsPerFolio + sectionsPerSheet - 1) / sectionsPerSheet;
			folioCount = (sourcePageCount + pagesPerFolio - 1) / pagesPerFolio;
			int lastFolioStart = (folioCount - 1) * pagesPerFolio;
			int lastFolioSheets = getFolioSheetCount(lastFolioStart);
			lastFolioEmittedSections = Math.min(sectionsPerFolio, lastFolioSheets * sectionsPerSheet);
			// Split the blank slots in the whole imposed book between its beginning and end as
			// flyleaves (with an odd count, the extra blank page goes to the end).
			int emittedPageCount = Math.toIntExact((long) (folioCount - 1) * pagesPerFolio
					+ (long) PAGES_PER_SECTION * lastFolioEmittedSections);
			frontFlyleaves = settings.isEqualFlyleaves()
					? (emittedPageCount - sourcePageCount) / 2 : 0;
			sheetCount = (folioCount - 1) * sheetsPerFolio + lastFolioSheets;
			sheetWidth = Math.max(settings.getSheetWidth(), settings.getSheetHeight());
			sheetHeight = Math.min(settings.getSheetWidth(), settings.getSheetHeight());
			layoutArea = createLayoutArea();
			samplePage = importPage(sourceDocument, layerUtility, 0);
			grid = ImpositionLayout.getStandardGrid(pagesPerSide);
			cellWidth = layoutArea.width / grid[0];
			cellHeight = layoutArea.height / grid[1];
			bleed = settings.isBleedEnabled() ? settings.getBleed() : 0;
		}

		private int getFolioSheetCount(int folioStart) {
			int pagesInFolio = (int) Math.clamp((long) sourcePageCount - folioStart, 0L,
					(long) PAGES_PER_SECTION * sectionsPerFolio);
			int sectionsInFolio = (pagesInFolio + PAGES_PER_SECTION - 1) / PAGES_PER_SECTION;
			return (sectionsInFolio + sectionsPerSheet - 1) / sectionsPerSheet;
		}

		private Rectangle2D.Double createLayoutArea() throws IOException {
			Margins margins = addMarkAndCollationBands(new Margins(settings.getMarginLeft(),
					settings.getMarginRight(), settings.getMarginBottom(), settings.getMarginTop()));
			margins = applyGripper(margins);
			double width = sheetWidth - margins.left() - margins.right();
			double height = sheetHeight - margins.bottom() - margins.top();
			if (width <= 0 || height <= 0) {
				throw new IOException("Margins and gripper leave no printable area on the selected sheet.");
			}
			return new Rectangle2D.Double(margins.left(), margins.bottom(), width, height);
		}

		private Margins addMarkAndCollationBands(Margins margins) {
			// Reserve extra space for the collation staircase on the bands that hold it.
			double collationExtra = settings.isCollationMarks()
					? Math.min(60, 8 * Math.max(0, folioCount - 1)) : 0;
			double markBand = settings.isRegistrationMarks() || settings.isCollationMarks() ? 24 : 0;
			boolean atBottom = collationBarsAtBottom(settings);
			// 8-up has sections in both rows, so both top and bottom bands step with folios.
			boolean bothVerticalBands = pagesPerSide == 8;
			boolean sideBands = pagesPerSide == 4;
			double sideExtra = markBand + (sideBands ? collationExtra : 0);
			double bottomExtra = markBand + (bothVerticalBands || (!sideBands && atBottom) ? collationExtra : 0);
			double topExtra = markBand + (bothVerticalBands || (!sideBands && !atBottom) ? collationExtra : 0);
			return new Margins(margins.left() + sideExtra, margins.right() + sideExtra,
					margins.bottom() + bottomExtra, margins.top() + topExtra);
		}

		private Margins applyGripper(Margins margins) {
			if (!settings.isGripperEnabled()) {
				return margins;
			}
			double gripper = settings.getGripperWidth();
			return switch (settings.getGripperEdge()) {
				case TOP -> new Margins(margins.left(), margins.right(), margins.bottom(), margins.top() + gripper);
				case RIGHT -> new Margins(margins.left(), margins.right() + gripper, margins.bottom(), margins.top());
				case BOTTOM -> new Margins(margins.left(), margins.right(), margins.bottom() + gripper, margins.top());
				case LEFT -> new Margins(margins.left() + gripper, margins.right(), margins.bottom(), margins.top());
			};
		}

		private SheetContext sheet(int outputPageIndex) {
			int paperSheet = outputPageIndex / 2;
			return new SheetContext(paperSheet, outputPageIndex % 2, paperSheet % sheetsPerFolio,
					paperSheet / sheetsPerFolio * pagesPerFolio, paperSheet / sheetsPerFolio);
		}
	}

	private record Margins(double left, double right, double bottom, double top) {
	}

	private record SheetContext(int paperSheet, int side, int sheetInFolio, int folioStart,
			int folioIndex) {
	}

	private record SlotPlacement(int paddedPageIndex, int nestLevel, boolean rotate180) {
	}

	private record CreepOffset(double dx, double dy) {
	}

	private record PagePlacement(double x, double y, double scale, boolean invert,
			boolean rotatePage, Rectangle2D.Double clip) {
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
