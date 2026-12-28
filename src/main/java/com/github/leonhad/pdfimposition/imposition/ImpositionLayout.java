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
		SectionPosition position = getSectionPosition(pagesPerSide, columns, rows, slot);
		int sectionPageCapacity = pagesPerFolio / getSectionCount(pagesPerSide);
		int sectionStart = folioStart + position.sectionIndex * sectionPageCapacity;
		return getSectionPageIndex(sectionStart, sectionPageCapacity, pagesPerSide, position.sectionIndex,
				sheetInFolio, side, position.slotInSection);
	}

	public static int getSectionPageIndex(int sectionStart, int sectionPageCapacity, int slotsPerSide,
			int sheetInSection, int side, int slotInSection) {
		if (slotsPerSide != 2 || slotInSection < 0 || slotInSection >= slotsPerSide
				|| (side != 0 && side != 1)) {
			throw new IllegalArgumentException("Each section must have two pages per side and a valid side and slot.");
		}

		int sheetPageOffset = sheetInSection * 2;
		if (side == 0) {
			return slotInSection == 0
					? sectionStart + sectionPageCapacity - 1 - sheetPageOffset
					: sectionStart + sheetPageOffset;
		}
		return slotInSection == 0
				? sectionStart + sectionPageCapacity - 2 - sheetPageOffset
				: sectionStart + sheetPageOffset + 1;
	}

	public static int getSectionPageIndex(int sectionStart, int sectionPageCapacity, int pagesPerSide,
			int sectionIndex, int sheetInSection, int side, int slotInSection) {
		int sectionCount = getSectionCount(pagesPerSide);
		if (sectionIndex < 0 || sectionIndex >= sectionCount) {
			throw new IllegalArgumentException("The section index must belong to the selected page layout.");
		}
		int defaultPageIndex = getSectionPageIndex(sectionStart, sectionPageCapacity,
				pagesPerSide / sectionCount, sheetInSection, side, slotInSection);
		if (pagesPerSide != 4) {
			return defaultPageIndex;
		}

		if (sectionIndex == 0 && side == 1) {
			return getSectionPageIndex(sectionStart, sectionPageCapacity, pagesPerSide / sectionCount,
					sheetInSection, side, 1 - slotInSection);
		}
		int sheetPageOffset = sheetInSection * 2;
		if (sectionIndex == 0 && side == 0) {
			return slotInSection == 0
					? sectionStart + sheetPageOffset
					: sectionStart + sectionPageCapacity - 1 - sheetPageOffset;
		}
		return defaultPageIndex;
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
			boolean splitAcross = columns > rows;
			if (splitAcross && columns % 2 == 0 || rows % 2 != 0) {
				sectionsAcross = 2;
				sectionsDown = 1;
			} else {
				sectionsAcross = 1;
				sectionsDown = 2;
			}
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
		return new SectionPosition(sectionIndex, localRow * sectionWidth + localColumn);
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