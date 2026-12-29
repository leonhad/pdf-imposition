package com.github.leonhad.pdfimposition.imposition;

import lombok.experimental.UtilityClass;

@UtilityClass
public final class ImpositionLayout {

	public static int getFolioPageIndex(int folioStart, int pagesPerFolio, int pagesPerSide,
			int sheetInFolio, int side, int slot) {
		int[] grid = getStandardGrid(pagesPerSide);
		return getFolioPageIndex(folioStart, pagesPerFolio, pagesPerSide,
				sheetInFolio, side, slot, grid[0], grid[1]);
	}

	public static int getFolioPageIndex(int folioStart, int pagesPerFolio, int pagesPerSide,
			int sheetInFolio, int side, int slot, int columns, int rows) {
		if (pagesPerSide == 8) {
			return getEightUpPageIndex(folioStart, pagesPerFolio, sheetInFolio, side, slot, columns, rows);
		}
		SectionPosition position = getSectionPosition(pagesPerSide, columns, rows, slot);
		int sectionCount = getSectionCount(pagesPerSide);
		int nestLevel = sheetInFolio * sectionCount + position.sectionIndex;
		int effectiveSide = side;
		int column = slot % columns;
		if (pagesPerSide == 4 && column == columns - 1) {
			// 4-up: right column is swapped front/back for landscape sheet imposition.
			effectiveSide = 1 - side;
		}
		return getSectionPageIndex(folioStart, pagesPerFolio, pagesPerSide, position.sectionIndex,
				nestLevel, effectiveSide, position.slotInSection);
	}

	/**
	 * Fixed 8-up (4x2) booklet layout.
	 * Front: [5,12,9,8, 4,13,16,1]  Back: [6,11,10,7, 3,14,15,2] (1-based within a 16-page folio).
	 * Top row is intended to be rotated 180 degrees when rendered.
	 */
	private static int getEightUpPageIndex(int folioStart, int pagesPerFolio, int sheetInFolio,
			int side, int slot, int columns, int rows) {
		if (columns != 4 || rows != 2 || slot < 0 || slot >= 8 || (side != 0 && side != 1)) {
			throw new IllegalArgumentException("8-up layout requires a 4x2 grid and a valid side and slot.");
		}
		int[] nestBySlot = {2, 2, 3, 3, 1, 1, 0, 0};
		// kind: 0=low1, 1=low2, 2=high1, 3=high2
		int[] kindFront = {0, 3, 2, 1, 1, 2, 3, 0};
		int[] kindBack = {1, 2, 3, 0, 0, 3, 2, 1};
		boolean[] frontUseBackSide = {false, false, true, true, true, true, false, false};
		boolean[] backUseBackSide = {true, true, false, false, false, false, true, true};
		int nestLevel = sheetInFolio * 4 + nestBySlot[slot];
		int kind = side == 0 ? kindFront[slot] : kindBack[slot];
		boolean useBackSidePage = side == 0 ? frontUseBackSide[slot] : backUseBackSide[slot];
		int pageSide = useBackSidePage ? 1 : 0;
		return getNestedPageIndexByKind(folioStart, pagesPerFolio, nestLevel, pageSide, kind);
	}

	public static int getNestedPageIndexByKind(int folioStart, int pagesPerFolio, int nestLevel,
			int side, int kind) {
		int low1 = folioStart + 2 * nestLevel;
		int low2 = folioStart + 2 * nestLevel + 1;
		int high1 = folioStart + pagesPerFolio - 2 - 2 * nestLevel;
		int high2 = folioStart + pagesPerFolio - 1 - 2 * nestLevel;
		switch (kind) {
			case 0:
				return low1;
			case 1:
				return low2;
			case 2:
				return high1;
			case 3:
				return high2;
			default:
				throw new IllegalArgumentException("Unknown page kind.");
		}
	}

	/**
	 * Computes a source page index for a 4-page section slot within a nested saddle-stitch
	 * folio/signature. The whole folio is imposed as one nested signature: nest level 0 is the
	 * outermost sheet (contains first and last pages), and inner levels nest toward the fold.
	 *
	 * @param folioStart    zero-based index of the first page in the folio
	 * @param pagesPerFolio total page capacity of the folio (must be a multiple of 4)
	 * @param nestLevel     nesting level within the folio (0 = outermost)
	 * @param side          0 for front, 1 for back
	 * @param slotInSection slot within the 2-up spread (0 = left, 1 = right)
	 */
	public static int getSectionPageIndex(int folioStart, int pagesPerFolio, int slotsPerSide,
			int nestLevel, int side, int slotInSection) {
		if (slotsPerSide != 2 || slotInSection < 0 || slotInSection >= slotsPerSide
				|| (side != 0 && side != 1)) {
			throw new IllegalArgumentException("Each section must have two pages per side and a valid side and slot.");
		}
		return getNestedPageIndex(folioStart, pagesPerFolio, nestLevel, side, slotInSection);
	}

	/**
	 * Computes a source page index for a section slot within a nested saddle-stitch
	 * folio/signature. All layouts use the same nested booklet ordering as 2-up, so that
	 * sections/sheets nest within the folio by fold (saddle-stitch imposition).
	 *
	 * @param folioStart    zero-based index of the first page in the folio
	 * @param pagesPerFolio total page capacity of the folio (must be a multiple of 4)
	 * @param pagesPerSide  pages printed per side of the physical sheet (2, 4, or 8)
	 * @param sectionIndex  position of the 4-page section on the physical sheet
	 * @param nestLevel     nesting level within the folio (0 = outermost)
	 * @param side          0 for front, 1 for back
	 * @param slotInSection slot within the 2-up section (0 = left, 1 = right)
	 */
	public static int getSectionPageIndex(int folioStart, int pagesPerFolio, int pagesPerSide,
			int sectionIndex, int nestLevel, int side, int slotInSection) {
		int sectionCount = getSectionCount(pagesPerSide);
		if (sectionIndex < 0 || sectionIndex >= sectionCount) {
			throw new IllegalArgumentException("The section index must belong to the selected page layout.");
		}
		if (slotInSection < 0 || slotInSection >= 2 || (side != 0 && side != 1)) {
			throw new IllegalArgumentException("Each section must have two pages per side and a valid side and slot.");
		}
		return getNestedPageIndex(folioStart, pagesPerFolio, nestLevel, side, slotInSection);
	}

	/**
	 * Computes a source page index for a nested saddle-stitch booklet/signature.
	 * The whole folio is imposed as one nested signature: nest level 0 is the outermost
	 * sheet (contains first and last pages), and inner levels nest toward the fold.
	 */
	public static int getNestedPageIndex(int folioStart, int pagesPerFolio, int nestLevel,
			int side, int slotInSection) {
		if (slotInSection < 0 || slotInSection >= 2 || (side != 0 && side != 1)) {
			throw new IllegalArgumentException("Each section must have two pages per side and a valid side and slot.");
		}
		int low1 = folioStart + 2 * nestLevel;
		int low2 = folioStart + 2 * nestLevel + 1;
		int high1 = folioStart + pagesPerFolio - 2 - 2 * nestLevel;
		int high2 = folioStart + pagesPerFolio - 1 - 2 * nestLevel;
		if (side == 0) {
			return slotInSection == 0 ? high2 : low1;
		}
		return slotInSection == 0 ? high1 : low2;
	}

	public static int getSectionCount(int pagesPerSide) {
		switch (pagesPerSide) {
			case 2:
				return 1;
			case 4:
				return 2;
			case 8:
				return 4;
			default:
				throw new IllegalArgumentException("Pages per side must be 2, 4, or 8.");
		}
	}

	public static int getSectionIndex(int pagesPerSide, int columns, int rows, int slot) {
		return getSectionPosition(pagesPerSide, columns, rows, slot).sectionIndex;
	}

	public static int getSectionSlot(int pagesPerSide, int columns, int rows, int slot) {
		return getSectionPosition(pagesPerSide, columns, rows, slot).slotInSection;
	}

	private static SectionPosition getSectionPosition(int pagesPerSide, int columns, int rows, int slot) {
		int sectionCount = getSectionCount(pagesPerSide);
		if (columns * rows != pagesPerSide || slot < 0 || slot >= pagesPerSide) {
			throw new IllegalArgumentException("The slot must belong to a grid matching the pages per side.");
		}
		if (sectionCount == 1) {
			return new SectionPosition(0, slot);
		}

		int sectionsAcross;
		int sectionsDown;
		if (sectionCount == 2) {
			// 4-up: place each 4-page section as a vertical column (portrait-friendly on landscape sheet).
			// Left column = outermost section, right column = next section.
			sectionsAcross = 2;
			sectionsDown = 1;
		} else if (columns % 2 == 0 && rows % 2 == 0) {
			sectionsAcross = 2;
			sectionsDown = 2;
		} else if (columns % 4 == 0) {
			sectionsAcross = 4;
			sectionsDown = 1;
		} else if (rows % 4 == 0) {
			sectionsAcross = 1;
			sectionsDown = 4;
		} else {
			throw new IllegalArgumentException("The page grid cannot be divided into equal sections.");
		}

		int column = slot % columns;
		int row = slot / columns;
		int sectionWidth = columns / sectionsAcross;
		int sectionHeight = rows / sectionsDown;
		int sectionColumn = column / sectionWidth;
		int sectionRow = row / sectionHeight;
		int sectionIndex = sectionRow * sectionsAcross + sectionColumn;
		int localColumn = column % sectionWidth;
		int localRow = row % sectionHeight;
		int slotInSection;
		if (sectionCount == 2) {
			// Vertical section: top = front page 1 side (low1), bottom = front last side (high2).
			slotInSection = (localRow == 0) ? 1 : 0;
		} else {
			slotInSection = localRow * sectionWidth + localColumn;
		}
		return new SectionPosition(sectionIndex, slotInSection);
	}

	public static int[] getStandardGrid(int pagesPerSide) {
		switch (pagesPerSide) {
			case 2:
				return new int[] {2, 1};
			case 4:
				return new int[] {2, 2};
			case 8:
				return new int[] {4, 2};
			default:
				throw new IllegalArgumentException("Pages per side must be 2, 4, or 8.");
		}
	}

	public static int[] getOneSheetFrontPageOrder(int pagesPerSide) {
		return getOneSheetPageOrder(pagesPerSide, 0);
	}

	public static int[] getOneSheetBackPageOrder(int pagesPerSide) {
		return getOneSheetPageOrder(pagesPerSide, 1);
	}

	private static int[] getOneSheetPageOrder(int pagesPerSide, int side) {
		int[] pageOrder = new int[pagesPerSide];
		for (int slot = 0; slot < pagesPerSide; slot++) {
			pageOrder[slot] = getFolioPageIndex(0, pagesPerSide * 2, pagesPerSide, 0, side, slot) + 1;
		}
		return pageOrder;
	}

	private static final class SectionPosition {
		private final int sectionIndex;
		private final int slotInSection;

		private SectionPosition(int sectionIndex, int slotInSection) {
			this.sectionIndex = sectionIndex;
			this.slotInSection = slotInSection;
		}
	}
}
