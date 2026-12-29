package com.github.leonhad.pdfimposition.imposition;

import java.util.Locale;

public final class ImpositionSettings {
	public enum GripperEdge {
		TOP,
		RIGHT,
		BOTTOM,
		LEFT;

		@Override
		public String toString() {
			String name = name();
			return Character.toUpperCase(name.charAt(0)) + name.substring(1).toLowerCase(Locale.ROOT);
		}
	}

	private final double sheetWidth;
	private final double sheetHeight;
	private final int pagesPerSheet;
	private final int folioSections;
	private final double marginTop;
	private final double marginRight;
	private final double marginBottom;
	private final double marginLeft;
	private final boolean invertedBack;
	private final boolean equalFlyleaves;
	private final boolean foldingGuides;
	private final boolean bleedEnabled;
	private final double bleed;
	private final boolean gripperEnabled;
	private final double gripperWidth;
	private final GripperEdge gripperEdge;
	private final boolean registrationMarks;
	private final boolean collationMarks;
	private final boolean creepCompensation;
	private final double creepPerSheet;

	private ImpositionSettings(Builder builder) {
		if (builder.sheetWidth <= 0 || builder.sheetHeight <= 0
				|| !Double.isFinite(builder.sheetWidth) || !Double.isFinite(builder.sheetHeight)) {
			throw new IllegalArgumentException("Sheet dimensions must be finite and greater than zero.");
		}
		if (builder.pagesPerSheet != 2 && builder.pagesPerSheet != 4 && builder.pagesPerSheet != 8) {
			throw new IllegalArgumentException("Pages per sheet must be 2, 4, or 8.");
		}
		if (builder.folioSections < 1 || builder.folioSections > 32) {
			throw new IllegalArgumentException("Folio sections must be between 1 and 32.");
		}
		if (!isNonNegativeFinite(builder.marginTop) || !isNonNegativeFinite(builder.marginRight)
				|| !isNonNegativeFinite(builder.marginBottom) || !isNonNegativeFinite(builder.marginLeft)
				|| !isNonNegativeFinite(builder.bleed) || !isNonNegativeFinite(builder.gripperWidth)
				|| !isNonNegativeFinite(builder.creepPerSheet)) {
			throw new IllegalArgumentException("Margins, bleed, gripper, and creep must be finite and non-negative.");
		}
		if (builder.gripperEdge == null) {
			throw new IllegalArgumentException("A gripper edge must be selected.");
		}
		sheetWidth = builder.sheetWidth;
		sheetHeight = builder.sheetHeight;
		pagesPerSheet = builder.pagesPerSheet;
		folioSections = builder.folioSections;
		marginTop = builder.marginTop;
		marginRight = builder.marginRight;
		marginBottom = builder.marginBottom;
		marginLeft = builder.marginLeft;
		invertedBack = builder.invertedBack;
		equalFlyleaves = builder.equalFlyleaves;
		foldingGuides = builder.foldingGuides;
		bleedEnabled = builder.bleedEnabled;
		bleed = builder.bleed;
		gripperEnabled = builder.gripperEnabled;
		gripperWidth = builder.gripperWidth;
		gripperEdge = builder.gripperEdge;
		registrationMarks = builder.registrationMarks;
		collationMarks = builder.collationMarks;
		creepCompensation = builder.creepCompensation;
		creepPerSheet = builder.creepPerSheet;
	}

	private static boolean isNonNegativeFinite(double value) {
		return Double.isFinite(value) && value >= 0;
	}

	public static Builder builder() {
		return new Builder();
	}

	public double getSheetWidth() {
		return sheetWidth;
	}

	public double getSheetHeight() {
		return sheetHeight;
	}

	public int getPagesPerSheet() {
		return pagesPerSheet;
	}

	public int getFolioSections() {
		return folioSections;
	}

	public double getMarginTop() {
		return marginTop;
	}

	public double getMarginRight() {
		return marginRight;
	}

	public double getMarginBottom() {
		return marginBottom;
	}

	public double getMarginLeft() {
		return marginLeft;
	}

	public boolean isInvertedBack() {
		return invertedBack;
	}

	public boolean isEqualFlyleaves() {
		return equalFlyleaves;
	}

	public boolean isFoldingGuides() {
		return foldingGuides;
	}

	public boolean isBleedEnabled() {
		return bleedEnabled;
	}

	public double getBleed() {
		return bleed;
	}

	public boolean isGripperEnabled() {
		return gripperEnabled;
	}

	public double getGripperWidth() {
		return gripperWidth;
	}

	public GripperEdge getGripperEdge() {
		return gripperEdge;
	}

	public boolean isRegistrationMarks() {
		return registrationMarks;
	}

	public boolean isCollationMarks() {
		return collationMarks;
	}

	public boolean isCreepCompensation() {
		return creepCompensation;
	}

	public double getCreepPerSheet() {
		return creepPerSheet;
	}

	public static final class Builder {
		private double sheetWidth = 792;
		private double sheetHeight = 612;
		private int pagesPerSheet = 2;
		private int folioSections = 4;
		private double marginTop;
		private double marginRight;
		private double marginBottom;
		private double marginLeft;
		private boolean invertedBack;
		private boolean equalFlyleaves = true;
		private boolean foldingGuides;
		private boolean bleedEnabled;
		private double bleed = 8.504;
		private boolean gripperEnabled;
		private double gripperWidth = 42.52;
		private GripperEdge gripperEdge = GripperEdge.BOTTOM;
		private boolean registrationMarks;
		private boolean collationMarks;
		private boolean creepCompensation;
		private double creepPerSheet = 0.284;

		private Builder() {
		}

		public Builder sheetSize(double width, double height) {
			sheetWidth = width;
			sheetHeight = height;
			return this;
		}

		public Builder pagesPerSheet(int pages) {
			pagesPerSheet = pages;
			return this;
		}

		public Builder folioSections(int sections) {
			folioSections = sections;
			return this;
		}

		public Builder margins(double top, double right, double bottom, double left) {
			marginTop = top;
			marginRight = right;
			marginBottom = bottom;
			marginLeft = left;
			return this;
		}

		public Builder invertedBack(boolean inverted) {
			invertedBack = inverted;
			return this;
		}

		public Builder equalFlyleaves(boolean enabled) {
			equalFlyleaves = enabled;
			return this;
		}

		public Builder foldingGuides(boolean enabled) {
			foldingGuides = enabled;
			return this;
		}

		public Builder bleed(boolean enabled, double amount) {
			bleedEnabled = enabled;
			bleed = amount;
			return this;
		}

		public Builder gripper(boolean enabled, double width, GripperEdge edge) {
			gripperEnabled = enabled;
			gripperWidth = width;
			gripperEdge = edge;
			return this;
		}

		public Builder registrationMarks(boolean enabled) {
			registrationMarks = enabled;
			return this;
		}

		public Builder collationMarks(boolean enabled) {
			collationMarks = enabled;
			return this;
		}

		public Builder creepCompensation(boolean enabled, double amountPerSheet) {
			creepCompensation = enabled;
			creepPerSheet = amountPerSheet;
			return this;
		}

		public ImpositionSettings build() {
			return new ImpositionSettings(this);
		}
	}
}