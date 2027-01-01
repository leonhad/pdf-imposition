package com.github.leonhad.pdfimposition.project;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Test;

import com.github.leonhad.pdfimposition.imposition.ImpositionSettings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ImpositionProjectFileTest {

	@Test
	public void writesRelativePdfPathAndRoundTripsEveryOption() throws Exception {
		String identifier = "imposition-project-test-" + System.nanoTime();
		Path projectPath = Path.of("target", identifier + ".ipp").toAbsolutePath();
		Path pdfPath = projectPath.resolveSibling(identifier + " source.pdf");
		ImpositionSettings expected = ImpositionSettings.builder()
				.sheetSize(910.25, 640.5)
				.pagesPerSheet(8)
				.folioSections(7)
				.margins(1.25, 2.5, 3.75, 4.0)
				.invertedBack(true)
				.equalFlyleaves(false)
				.foldingGuides(true)
				.bleed(true, 12.5)
				.gripper(true, 22.75, ImpositionSettings.GripperEdge.LEFT)
				.registrationMarks(true)
				.collationMarks(true)
				.creepCompensation(true, 0.75)
				.build();
		try {
			ImpositionProjectFile.write(projectPath, pdfPath, expected);

			String xml = Files.readString(projectPath);
			assertTrue(xml.contains("path=\"" + pdfPath.getFileName() + "\""));
			assertFalse(xml.contains(pdfPath.toString()));
			ImpositionProjectFile.Project actual = ImpositionProjectFile.read(projectPath);
			assertEquals(pdfPath.getFileName().toString(), actual.pdfPath());
			assertSettingsEqual(expected, actual.settings());
		} finally {
			Files.deleteIfExists(projectPath);
		}
	}

	@Test
	public void rejectsUnsupportedProjectVersion() throws Exception {
		Path projectPath = Path.of("target", "imposition-project-invalid-" + System.nanoTime() + ".ipp");
		try {
			Files.writeString(projectPath,
					"<pdfImpositionProject version=\"2\"><pdf path=\"source.pdf\"/><options/></pdfImpositionProject>");
			try {
				ImpositionProjectFile.read(projectPath);
				fail("Expected an unsupported project version to be rejected");
			} catch (IOException expected) {
				assertTrue(expected.getMessage().contains("Unsupported project"));
			}
		} finally {
			Files.deleteIfExists(projectPath);
		}
	}

	@Test
	public void rejectsPdfPathThatEscapesProjectDirectory() throws Exception {
		Path projectPath = Path.of("target", "imposition-project-traversal-" + System.nanoTime() + ".ipp");
		try {
			Files.writeString(projectPath,
					"<pdfImpositionProject version=\"1\"><pdf path=\"../secret.pdf\"/><options"
							+ " sheetWidth=\"792.0\" sheetHeight=\"612.0\" pagesPerSheet=\"2\" folioSections=\"4\""
							+ " marginTop=\"0.0\" marginRight=\"0.0\" marginBottom=\"0.0\" marginLeft=\"0.0\""
							+ " invertedBack=\"false\" equalFlyleaves=\"true\" foldingGuides=\"false\""
							+ " bleedEnabled=\"false\" bleed=\"8.504\" gripperEnabled=\"false\" gripperWidth=\"42.52\""
							+ " gripperEdge=\"BOTTOM\" registrationMarks=\"false\" collationMarks=\"false\""
							+ " creepCompensation=\"false\" creepPerSheet=\"0.284\"/></pdfImpositionProject>");
			try {
				ImpositionProjectFile.read(projectPath);
				fail("Expected a traversing PDF path to be rejected");
			} catch (IOException expected) {
				assertTrue(expected.getCause() instanceof IllegalArgumentException);
			}
		} finally {
			Files.deleteIfExists(projectPath);
		}
	}

	private static void assertSettingsEqual(ImpositionSettings expected, ImpositionSettings actual) {
		assertEquals(expected.getSheetWidth(), actual.getSheetWidth(), 0.0);
		assertEquals(expected.getSheetHeight(), actual.getSheetHeight(), 0.0);
		assertEquals(expected.getPagesPerSheet(), actual.getPagesPerSheet());
		assertEquals(expected.getFolioSections(), actual.getFolioSections());
		assertEquals(expected.getMarginTop(), actual.getMarginTop(), 0.0);
		assertEquals(expected.getMarginRight(), actual.getMarginRight(), 0.0);
		assertEquals(expected.getMarginBottom(), actual.getMarginBottom(), 0.0);
		assertEquals(expected.getMarginLeft(), actual.getMarginLeft(), 0.0);
		assertEquals(expected.isInvertedBack(), actual.isInvertedBack());
		assertEquals(expected.isEqualFlyleaves(), actual.isEqualFlyleaves());
		assertEquals(expected.isFoldingGuides(), actual.isFoldingGuides());
		assertEquals(expected.isBleedEnabled(), actual.isBleedEnabled());
		assertEquals(expected.getBleed(), actual.getBleed(), 0.0);
		assertEquals(expected.isGripperEnabled(), actual.isGripperEnabled());
		assertEquals(expected.getGripperWidth(), actual.getGripperWidth(), 0.0);
		assertEquals(expected.getGripperEdge(), actual.getGripperEdge());
		assertEquals(expected.isRegistrationMarks(), actual.isRegistrationMarks());
		assertEquals(expected.isCollationMarks(), actual.isCollationMarks());
		assertEquals(expected.isCreepCompensation(), actual.isCreepCompensation());
		assertEquals(expected.getCreepPerSheet(), actual.getCreepPerSheet(), 0.0);
	}
}
