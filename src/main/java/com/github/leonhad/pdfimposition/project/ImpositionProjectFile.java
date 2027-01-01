package com.github.leonhad.pdfimposition.project;

import java.io.IOException;
import java.nio.file.Path;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import com.github.leonhad.pdfimposition.imposition.ImpositionSettings;

public final class ImpositionProjectFile {
	private static final String ROOT_ELEMENT = "pdfImpositionProject";
	private static final String VERSION = "1";

	private ImpositionProjectFile() {
	}

	public record Project(String pdfPath, ImpositionSettings settings) {
		public Project {
			pdfPath = validateRelativePdfPath(pdfPath);
			if (settings == null) {
				throw new IllegalArgumentException("Project settings are required.");
			}
		}
	}

	public static void write(Path projectPath, Path pdfPath, ImpositionSettings settings) throws IOException {
		Path absoluteProjectPath = projectPath.toAbsolutePath().normalize();
		Path projectDirectory = absoluteProjectPath.getParent();
		if (projectDirectory == null) {
			throw new IOException("The project file must have a parent directory.");
		}
		Path relativePdfPath;
		try {
			relativePdfPath = projectDirectory.relativize(pdfPath.toAbsolutePath().normalize());
		} catch (IllegalArgumentException e) {
			throw new IOException("The project file and PDF must be on the same filesystem volume.", e);
		}

		try {
			Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
			Element root = document.createElement(ROOT_ELEMENT);
			root.setAttribute("version", VERSION);
			document.appendChild(root);

			Element pdf = document.createElement("pdf");
			pdf.setAttribute("path", relativePdfPath.toString().replace('\\', '/'));
			root.appendChild(pdf);

			Element options = document.createElement("options");
			writeSettings(options, settings);
			root.appendChild(options);

			var transformerFactory = TransformerFactory.newInstance();
			transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
			var transformer = transformerFactory.newTransformer();
			transformer.setOutputProperty("encoding", "UTF-8");
			transformer.setOutputProperty("indent", "yes");
			transformer.transform(new DOMSource(document), new StreamResult(absoluteProjectPath.toFile()));
		} catch (ParserConfigurationException | TransformerException e) {
			throw new IOException("Unable to write the project file.", e);
		}
	}

	public static Project read(Path projectPath) throws IOException {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);
			Document document = factory.newDocumentBuilder().parse(projectPath.toFile());
			Element root = document.getDocumentElement();
			if (!ROOT_ELEMENT.equals(root.getTagName()) || !VERSION.equals(root.getAttribute("version"))) {
				throw new IOException("Unsupported project file format.");
			}

			Element pdf = childElement(root, "pdf");
			Element options = childElement(root, "options");
			return new Project(requiredAttribute(pdf, "path"), readSettings(options));
		} catch (ParserConfigurationException | SAXException | IllegalArgumentException e) {
			throw new IOException("Invalid project file: " + projectPath, e);
		}
	}

	private static String validateRelativePdfPath(String pdfPath) {
		if (pdfPath == null || pdfPath.isBlank()) {
			throw new IllegalArgumentException("The project PDF path must be relative.");
		}
		Path path = Path.of(pdfPath).normalize();
		if (path.isAbsolute() || path.getNameCount() == 0) {
			throw new IllegalArgumentException("The project PDF path must be relative.");
		}
		for (Path segment : path) {
			if ("..".equals(segment.toString())) {
				throw new IllegalArgumentException("The project PDF path must stay within the project directory.");
			}
		}
		return path.toString().replace('\\', '/');
	}

	private static void writeSettings(Element options, ImpositionSettings settings) {
		options.setAttribute("sheetWidth", Double.toString(settings.getSheetWidth()));
		options.setAttribute("sheetHeight", Double.toString(settings.getSheetHeight()));
		options.setAttribute("pagesPerSheet", Integer.toString(settings.getPagesPerSheet()));
		options.setAttribute("folioSections", Integer.toString(settings.getFolioSections()));
		options.setAttribute("marginTop", Double.toString(settings.getMarginTop()));
		options.setAttribute("marginRight", Double.toString(settings.getMarginRight()));
		options.setAttribute("marginBottom", Double.toString(settings.getMarginBottom()));
		options.setAttribute("marginLeft", Double.toString(settings.getMarginLeft()));
		options.setAttribute("invertedBack", Boolean.toString(settings.isInvertedBack()));
		options.setAttribute("equalFlyleaves", Boolean.toString(settings.isEqualFlyleaves()));
		options.setAttribute("foldingGuides", Boolean.toString(settings.isFoldingGuides()));
		options.setAttribute("bleedEnabled", Boolean.toString(settings.isBleedEnabled()));
		options.setAttribute("bleed", Double.toString(settings.getBleed()));
		options.setAttribute("gripperEnabled", Boolean.toString(settings.isGripperEnabled()));
		options.setAttribute("gripperWidth", Double.toString(settings.getGripperWidth()));
		options.setAttribute("gripperEdge", settings.getGripperEdge().name());
		options.setAttribute("registrationMarks", Boolean.toString(settings.isRegistrationMarks()));
		options.setAttribute("collationMarks", Boolean.toString(settings.isCollationMarks()));
		options.setAttribute("creepCompensation", Boolean.toString(settings.isCreepCompensation()));
		options.setAttribute("creepPerSheet", Double.toString(settings.getCreepPerSheet()));
	}

	private static ImpositionSettings readSettings(Element options) {
		return ImpositionSettings.builder()
				.sheetSize(doubleAttribute(options, "sheetWidth"), doubleAttribute(options, "sheetHeight"))
				.pagesPerSheet(intAttribute(options, "pagesPerSheet"))
				.folioSections(intAttribute(options, "folioSections"))
				.margins(doubleAttribute(options, "marginTop"), doubleAttribute(options, "marginRight"),
						doubleAttribute(options, "marginBottom"), doubleAttribute(options, "marginLeft"))
				.invertedBack(booleanAttribute(options, "invertedBack"))
				.equalFlyleaves(booleanAttribute(options, "equalFlyleaves"))
				.foldingGuides(booleanAttribute(options, "foldingGuides"))
				.bleed(booleanAttribute(options, "bleedEnabled"), doubleAttribute(options, "bleed"))
				.gripper(booleanAttribute(options, "gripperEnabled"), doubleAttribute(options, "gripperWidth"),
						ImpositionSettings.GripperEdge.valueOf(requiredAttribute(options, "gripperEdge")))
				.registrationMarks(booleanAttribute(options, "registrationMarks"))
				.collationMarks(booleanAttribute(options, "collationMarks"))
				.creepCompensation(booleanAttribute(options, "creepCompensation"),
						doubleAttribute(options, "creepPerSheet"))
				.build();
	}

	private static Element childElement(Element parent, String name) throws IOException {
		for (var child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof Element element && name.equals(element.getTagName())) {
				return element;
			}
		}
		throw new IOException("Missing project element: " + name);
	}

	private static String requiredAttribute(Element element, String name) {
		if (!element.hasAttribute(name) || element.getAttribute(name).isBlank()) {
			throw new IllegalArgumentException("Missing project attribute: " + name);
		}
		return element.getAttribute(name);
	}

	private static double doubleAttribute(Element element, String name) {
		return Double.parseDouble(requiredAttribute(element, name));
	}

	private static int intAttribute(Element element, String name) {
		return Integer.parseInt(requiredAttribute(element, name));
	}

	private static boolean booleanAttribute(Element element, String name) {
		String value = requiredAttribute(element, name);
		if (!"true".equals(value) && !"false".equals(value)) {
			throw new IllegalArgumentException("Invalid project boolean: " + name);
		}
		return Boolean.parseBoolean(value);
	}
}