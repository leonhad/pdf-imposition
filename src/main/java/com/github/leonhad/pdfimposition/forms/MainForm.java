package com.github.leonhad.pdfimposition.forms;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Rectangle;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.awt.event.MouseWheelEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingConstants;
import javax.swing.WindowConstants;
import javax.swing.filechooser.FileNameExtensionFilter;

import lombok.extern.java.Log;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.printing.PDFPageable;
import org.apache.pdfbox.rendering.PDFRenderer;

import com.github.leonhad.pdfimposition.imposition.ImpositionLayout;
import com.github.leonhad.pdfimposition.imposition.ImpositionSettings;
import com.github.leonhad.pdfimposition.imposition.PdfImposer;

@Log
public class MainForm extends JFrame {

	private static final double MIN_ZOOM = 0.25;
	private static final double MAX_ZOOM = 4.0;

	private final JPanel pagesView = new JPanel();
	private final JScrollPane pageScrollPane = new JScrollPane(pagesView);
	private final JTabbedPane contentTabs = new JTabbedPane();
	private final List<JLabel> pageViews = new ArrayList<>();
	private final Map<Integer, Integer> renderingPages = new HashMap<>();

	private final ExecutorService renderExecutor = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "pdf-page-renderer");
		thread.setDaemon(true);
		return thread;
	});

	private final JLabel pageNumber = new JLabel("No PDF loaded");
	private final JLabel zoomPercentage = new JLabel("100%");
	private final JButton previousButton = new JButton("Previous");
	private final JButton nextButton = new JButton("Next");
	private final JButton zoomOutButton = new JButton("-");
	private final JButton zoomInButton = new JButton("+");
	private final JButton fitPageButton = new JButton("Fit page");
	private final JButton saveImposedButton = new JButton("Save imposed PDF");
	private final JMenuItem printMenuItem = new JMenuItem("Print");
	private final JMenuItem printImposedMenuItem = new JMenuItem("Print imposed version");
	private final JComboBox<PaperSizeChoice> paperSize = new JComboBox<>(PaperSizeChoice.choices());
	private final JSpinner customWidthMm = new JSpinner(new SpinnerNumberModel(defaultPaperWidthMm(), 50.0, 2000.0, 1.0));
	private final JSpinner customHeightMm = new JSpinner(new SpinnerNumberModel(defaultPaperHeightMm(), 50.0, 2000.0, 1.0));
	private final JSpinner marginTopMm = millimeterSpinner(0);
	private final JSpinner marginRightMm = millimeterSpinner(0);
	private final JSpinner marginBottomMm = millimeterSpinner(0);
	private final JSpinner marginLeftMm = millimeterSpinner(0);
	private final JPanel pagesPerSheet = new JPanel();
	private final JRadioButton pagesPerSheet2 = new JRadioButton("2 pages", true);
	private final JRadioButton pagesPerSheet4 = new JRadioButton("4 pages");
	private final JRadioButton pagesPerSheet8 = new JRadioButton("8 pages");
	private final JSpinner folioSections = new JSpinner(new SpinnerNumberModel(4, 1, 32, 1));
	private final JComboBox<String> backOrientation = new JComboBox<>(new String[] {"Normal", "Inverted (rotated 180°)"});
	private final JCheckBox equalFlyleaves = new JCheckBox("Keep equal flyleaves", true);
	private final JCheckBox foldingGuides = new JCheckBox("Add folding guides");
	private final JCheckBox bleedEnabled = new JCheckBox("Include bleed");
	private final JSpinner bleedMm = millimeterSpinner(5.0);
	private final JCheckBox gripperEnabled = new JCheckBox("Reserve gripper zone");
	private final JComboBox<ImpositionSettings.GripperEdge> gripperEdge = new JComboBox<>(
			ImpositionSettings.GripperEdge.values());
	private final JSpinner gripperWidthMm = millimeterSpinner(15.0);
	private final JCheckBox registrationMarks = new JCheckBox("Registration marks and color bars");
	private final JCheckBox collationMarks = new JCheckBox("Collation marks");
	private final JCheckBox creepEnabled = new JCheckBox("Creep compensation");
	private final JSpinner creepPerSheetMm = millimeterSpinner(0.1);

	private int currentPage;
	private double zoomFactor = 1.0;
	private boolean fitToPagePending;
	private volatile int renderVersion;
	private volatile boolean disposed;
	private boolean savingImposed;
	private boolean printingImposed;

	private PaperSizeChoice previousPaperSize;
	private Path sourcePath;
	private PDDocument document;
	private PDFRenderer renderer;

	public MainForm(String[] args) {
		setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

		setTitle("PDF Imposition");
		setLayout(new BorderLayout());
		setJMenuBar(createMenuBar());
		initializePaperControls();
		addPropertyChangeListener("graphicsConfiguration", event -> {
			if (document != null && !pageViews.isEmpty()) {
				rerenderVisiblePages();
			}
		});

		pagesView.setLayout(new BoxLayout(pagesView, BoxLayout.Y_AXIS));
		pageScrollPane.setPreferredSize(new Dimension(800, 700));
		pageScrollPane.getVerticalScrollBar().setUnitIncrement(16);
		pageScrollPane.getViewport().addMouseWheelListener(this::handleZoomWheel);
		pageScrollPane.getViewport().addChangeListener(event -> updateCurrentPageFromViewport());
		contentTabs.addTab("PDF file name", pageScrollPane);
		bindPageNavigation(contentTabs, KeyEvent.VK_LEFT, -1);
		bindPageNavigation(contentTabs, KeyEvent.VK_UP, -1);
		bindPageNavigation(contentTabs, KeyEvent.VK_PAGE_UP, -1);
		bindPageNavigation(contentTabs, KeyEvent.VK_RIGHT, 1);
		bindPageNavigation(contentTabs, KeyEvent.VK_DOWN, 1);
		bindPageNavigation(contentTabs, KeyEvent.VK_PAGE_DOWN, 1);
		JScrollPane optionsScrollPane = new JScrollPane(createOptionsPanel());
		optionsScrollPane.setPreferredSize(new Dimension(450, 700));
		contentTabs.addTab("Options", optionsScrollPane);
		add(contentTabs, BorderLayout.CENTER);

		JPanel navigation = new JPanel(new FlowLayout());
		previousButton.addActionListener(event -> showPage(currentPage - 1));
		nextButton.addActionListener(event -> showPage(currentPage + 1));
		previousButton.setEnabled(false);
		nextButton.setEnabled(false);
		zoomOutButton.setEnabled(false);
		zoomInButton.setEnabled(false);
		fitPageButton.setEnabled(false);
		saveImposedButton.setEnabled(false);
		zoomOutButton.setToolTipText("Zoom out");
		zoomInButton.setToolTipText("Zoom in");
		zoomOutButton.addActionListener(event -> setZoomFactor(zoomFactor - 0.25));
		zoomInButton.addActionListener(event -> setZoomFactor(zoomFactor + 0.25));
		fitPageButton.addActionListener(event -> fitPageToViewport());
		saveImposedButton.addActionListener(event -> chooseImposedOutput());
		navigation.add(previousButton);
		navigation.add(pageNumber);
		navigation.add(nextButton);
		navigation.add(fitPageButton);
		navigation.add(saveImposedButton);
		navigation.add(zoomOutButton);
		navigation.add(zoomPercentage);
		navigation.add(zoomInButton);
		add(navigation, BorderLayout.SOUTH);

		if (args != null && args.length > 0 && !args[0].isBlank()) {
			loadPdf(args[0]);
		}

		setMinimumSize(new Dimension(700, 400));
		pack();
		setLocationRelativeTo(null);
	}

	private JMenuBar createMenuBar() {
		JMenu fileMenu = new JMenu("File");
		JMenuItem openMenuItem = new JMenuItem("Open");
		openMenuItem.addActionListener(event -> choosePdfToOpen());
		printMenuItem.setEnabled(false);
		printMenuItem.addActionListener(event -> printPdf());
		printImposedMenuItem.setEnabled(false);
		printImposedMenuItem.addActionListener(event -> printImposedPdf());
		JMenuItem exitMenuItem = new JMenuItem("Exit");
		exitMenuItem.addActionListener(event -> dispose());
		fileMenu.add(openMenuItem);
		fileMenu.add(printMenuItem);
		fileMenu.add(printImposedMenuItem);
		fileMenu.addSeparator();
		fileMenu.add(exitMenuItem);

		JMenuBar menuBar = new JMenuBar();
		menuBar.add(fileMenu);
		return menuBar;
	}

	private void choosePdfToOpen() {
		JFileChooser chooser = new JFileChooser();
		chooser.setFileFilter(new FileNameExtensionFilter("PDF files", "pdf"));
		if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
			loadPdf(chooser.getSelectedFile().getPath());
		}
	}

	private void loadPdf(String path) {
		Path openedPath;
		PDDocument openedDocument;
		try {
			openedPath = Path.of(path).toAbsolutePath().normalize();
			openedDocument = Loader.loadPDF(new RandomAccessReadBufferedFile(openedPath.toString()));
		} catch (Exception e) {
			log.log(Level.SEVERE, e.getMessage(), e);
			showError(e.getMessage());
			return;
		}

		PDDocument previousDocument = document;
		renderVersion++;
		renderingPages.clear();
		document = openedDocument;
		renderer = new PDFRenderer(openedDocument);
		sourcePath = openedPath;
		currentPage = 0;
		zoomFactor = 1.0;
		fitToPagePending = true;
		pagesView.removeAll();
		pageViews.clear();
		pageScrollPane.getViewport().setViewPosition(new Point(0, 0));
		Path fileName = sourcePath.getFileName();
		contentTabs.setTitleAt(0, fileName == null ? sourcePath.toString() : fileName.toString());
		if (openedDocument.getNumberOfPages() == 0) {
			pagesView.add(new JLabel("The PDF has no pages", SwingConstants.CENTER));
			pageNumber.setText("No pages");
		} else {
			createPageViews();
			showPage(0);
			requestPageRender(0);
		}
		pagesView.revalidate();
		pagesView.repaint();
		updatePageControls();

		if (previousDocument != null) {
			closeDocumentInBackground(previousDocument);
		}
	}

	private void printPdf() {
		if (document == null || document.getNumberOfPages() == 0) {
			return;
		}

		PDDocument documentToPrint = document;
		PrinterJob printerJob = PrinterJob.getPrinterJob();
		printerJob.setPageable(new PDFPageable(documentToPrint));
		if (!printerJob.printDialog()) {
			return;
		}

		renderExecutor.execute(() -> {
			try {
				printerJob.print();
			} catch (PrinterException e) {
				log.log(Level.SEVERE, e.getMessage(), e);
				SwingUtilities.invokeLater(() -> {
					if (!disposed) {
						showError(e.getMessage());
					}
				});
			}
		});
	}

	private void printImposedPdf() {
		if (document == null || document.getNumberOfPages() == 0 || printingImposed) {
			return;
		}

		ImpositionSettings settings = createImpositionSettings();
		PDDocument sourceDocument = document;
		printingImposed = true;
		updatePageControls();
		renderExecutor.execute(() -> {
			PDDocument imposedDocument = null;
			Exception failure = null;
			try {
				imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings);
			} catch (Exception e) {
				failure = e;
			}

			PDDocument documentToPrint = imposedDocument;
			Exception imposeFailure = failure;
			SwingUtilities.invokeLater(() -> showImposedPrintDialog(documentToPrint, imposeFailure));
		});
	}

	private void showImposedPrintDialog(PDDocument imposedDocument, Exception imposeFailure) {
		if (imposeFailure != null) {
			finishImposedPrint(imposeFailure);
			return;
		}
		if (disposed) {
			closeImposedDocument(imposedDocument);
			finishImposedPrint(null);
			return;
		}

		PrinterJob printerJob;
		try {
			printerJob = PrinterJob.getPrinterJob();
			printerJob.setPageable(new PDFPageable(imposedDocument));
			if (!printerJob.printDialog()) {
				closeImposedDocument(imposedDocument);
				finishImposedPrint(null);
				return;
			}
		} catch (Exception e) {
			closeImposedDocument(imposedDocument);
			finishImposedPrint(e);
			return;
		}

		renderExecutor.execute(() -> {
			Exception failure = null;
			try {
				printerJob.print();
			} catch (Exception e) {
				failure = e;
			} finally {
				try {
					imposedDocument.close();
				} catch (IOException e) {
					if (failure == null) {
						failure = e;
					} else {
						failure.addSuppressed(e);
					}
				}
			}

			Exception printFailure = failure;
			SwingUtilities.invokeLater(() -> finishImposedPrint(printFailure));
		});
	}

	private void closeImposedDocument(PDDocument imposedDocument) {
		if (imposedDocument == null) {
			return;
		}
		if (disposed || renderExecutor.isShutdown()) {
			try {
				imposedDocument.close();
			} catch (IOException e) {
				log.log(Level.WARNING, e.getMessage(), e);
			}
		} else {
			closeDocumentInBackground(imposedDocument);
		}
	}

	private void finishImposedPrint(Exception failure) {
		printingImposed = false;
		updatePageControls();
		if (failure != null) {
			log.log(Level.SEVERE, failure.getMessage(), failure);
			if (!disposed) {
				showError(failure.getMessage());
			}
		}
	}

	private void closeDocumentInBackground(PDDocument documentToClose) {
		renderExecutor.execute(() -> {
			try {
				documentToClose.close();
			} catch (IOException e) {
				log.log(Level.WARNING, e.getMessage(), e);
			}
		});
	}

	private void bindPageNavigation(JTabbedPane contentTabs, int keyCode, int pageDelta) {
		KeyStroke keyStroke = KeyStroke.getKeyStroke(keyCode, 0);
		bindPageNavigation(contentTabs, keyStroke, pageDelta, JComponent.WHEN_FOCUSED);
		bindPageNavigation(contentTabs, keyStroke, pageDelta,
				JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
		getRootPane().registerKeyboardAction(event -> {
			if (contentTabs.getSelectedComponent() == pageScrollPane) {
				showPage(currentPage + pageDelta);
			}
		}, keyStroke, JComponent.WHEN_IN_FOCUSED_WINDOW);
	}

	private void bindPageNavigation(JTabbedPane contentTabs, KeyStroke keyStroke, int pageDelta, int condition) {
		Object previousActionKey = contentTabs.getInputMap(condition).get(keyStroke);
		Action previousAction = previousActionKey == null ? null : contentTabs.getActionMap().get(previousActionKey);
		contentTabs.registerKeyboardAction(event -> {
			if (contentTabs.getSelectedComponent() == pageScrollPane) {
				showPage(currentPage + pageDelta);
			} else if (previousAction != null) {
				previousAction.actionPerformed(event);
			}
		}, keyStroke, condition);
	}

	private void initializePaperControls() {
		PaperSizeChoice defaultPaper = PaperSizeChoice.defaultForLocale();
		paperSize.setSelectedItem(defaultPaper);
		previousPaperSize = defaultPaper;
		pagesPerSheet.setLayout(new BoxLayout(pagesPerSheet, BoxLayout.Y_AXIS));
		ButtonGroup pagesPerSheetGroup = new ButtonGroup();
		addPagesPerSheetOption(pagesPerSheetGroup, pagesPerSheet2, 2);
		addPagesPerSheetOption(pagesPerSheetGroup, pagesPerSheet4, 4);
		addPagesPerSheetOption(pagesPerSheetGroup, pagesPerSheet8, 8);
		paperSize.addActionListener(event -> {
			PaperSizeChoice selected = (PaperSizeChoice) paperSize.getSelectedItem();
			if (selected == null) {
				return;
			}
			if (selected.custom && previousPaperSize != null && !previousPaperSize.custom) {
				customWidthMm.setValue(previousPaperSize.widthMm);
				customHeightMm.setValue(previousPaperSize.heightMm);
			}
			previousPaperSize = selected;
			updateCustomPaperControls();
		});
		bleedEnabled.addActionListener(event -> bleedMm.setEnabled(bleedEnabled.isSelected()));
		gripperEnabled.addActionListener(event -> {
			gripperEdge.setEnabled(gripperEnabled.isSelected());
			gripperWidthMm.setEnabled(gripperEnabled.isSelected());
		});
		creepEnabled.addActionListener(event -> creepPerSheetMm.setEnabled(creepEnabled.isSelected()));
		bleedMm.setEnabled(false);
		gripperEdge.setEnabled(false);
		gripperWidthMm.setEnabled(false);
		creepPerSheetMm.setEnabled(false);
		updateCustomPaperControls();
	}

	private void addPagesPerSheetOption(ButtonGroup group, JRadioButton button, int pageCount) {
		group.add(button);
		JPanel option = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		option.setAlignmentX(Component.LEFT_ALIGNMENT);
		option.add(button);
		option.add(new FoldingOrderDiagram(pageCount));
		pagesPerSheet.add(option);
	}

	private JPanel createOptionsPanel() {
		JPanel options = new JPanel();
		options.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));

		JPanel paperPanel = createOptionGroup("Press sheet");
		addOptionRow(paperPanel, "Size", paperSize);
		JPanel customSize = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		customSize.add(new JLabel("W"));
		customSize.add(customWidthMm);
		customSize.add(new JLabel("H"));
		customSize.add(customHeightMm);
		addOptionRow(paperPanel, "Custom (mm)", customSize);
		options.add(paperPanel);

		JPanel marginsPanel = createOptionGroup("External margins (mm)");
		addOptionRow(marginsPanel, "Top", marginTopMm);
		addOptionRow(marginsPanel, "Right", marginRightMm);
		addOptionRow(marginsPanel, "Bottom", marginBottomMm);
		addOptionRow(marginsPanel, "Left", marginLeftMm);
		options.add(marginsPanel);

		JPanel layoutPanel = createOptionGroup("Layout");
		addOptionRow(layoutPanel, "Pages per sheet", pagesPerSheet);
		addOptionRow(layoutPanel, "Sections per folio", folioSections);
		addOptionRow(layoutPanel, "Back side", backOrientation);
		addOptionRow(layoutPanel, "", equalFlyleaves);
		options.add(layoutPanel);

		JPanel finishingPanel = createOptionGroup("Press and finishing");
		addOptionRow(finishingPanel, "", foldingGuides);
		addOptionRow(finishingPanel, "", bleedEnabled);
		addOptionRow(finishingPanel, "Bleed amount (mm)", bleedMm);
		addOptionRow(finishingPanel, "", gripperEnabled);
		addOptionRow(finishingPanel, "Gripper edge", gripperEdge);
		addOptionRow(finishingPanel, "Gripper width (mm)", gripperWidthMm);
		addOptionRow(finishingPanel, "", registrationMarks);
		addOptionRow(finishingPanel, "", collationMarks);
		addOptionRow(finishingPanel, "", creepEnabled);
		addOptionRow(finishingPanel, "Creep per sheet (mm)", creepPerSheetMm);
		options.add(finishingPanel);

		equalFlyleaves.setToolTipText(
				"Split the empty pages needed to complete the last folio equally between the start and the end of the book.");
		foldingGuides.setToolTipText("Draw guide lines between imposed page positions.");
		pagesPerSheet.setToolTipText("Pages per printed side; diagrams show front and back page numbers after imposition.");
		bleedEnabled.setToolTipText("Extend source page bleed to the edge of each imposed position.");
		gripperEnabled.setToolTipText("Keep all page content clear of the press gripper edge.");
		registrationMarks.setToolTipText("Add registration crosses and CMYK color bars in reserved sheet margins.");
		collationMarks.setToolTipText(
				"Add stepped bars at the creep-opened section divisions to identify each folio/signature.");
		creepEnabled.setToolTipText("Offset pages progressively within each folio section to compensate for fold creep.");
		return options;
	}

	private JPanel createOptionGroup(String title) {
		JPanel panel = new JPanel(new GridBagLayout());
		panel.setBorder(BorderFactory.createTitledBorder(title));
		return panel;
	}

	private void addOptionRow(JPanel panel, String label, JComponent component) {
		int row = panel.getComponentCount() / 2;
		GridBagConstraints labelConstraints = new GridBagConstraints();
		labelConstraints.gridx = 0;
		labelConstraints.gridy = row;
		labelConstraints.anchor = GridBagConstraints.WEST;
		labelConstraints.insets = new Insets(2, 0, 2, 8);
		panel.add(new JLabel(label), labelConstraints);

		GridBagConstraints componentConstraints = new GridBagConstraints();
		componentConstraints.gridx = 1;
		componentConstraints.gridy = row;
		componentConstraints.anchor = GridBagConstraints.WEST;
		// Absorb leftover horizontal space in the control column so labels and controls
		// stay left-aligned at their preferred sizes instead of being pushed to the centre.
		componentConstraints.weightx = 1.0;
		componentConstraints.insets = new Insets(2, 0, 2, 0);
		component.setAlignmentX(Component.LEFT_ALIGNMENT);
		panel.add(component, componentConstraints);
	}

	private void updateCustomPaperControls() {
		boolean custom = paperSize.getSelectedItem() instanceof PaperSizeChoice
				&& ((PaperSizeChoice) paperSize.getSelectedItem()).custom;
		customWidthMm.setEnabled(custom);
		customHeightMm.setEnabled(custom);
	}

	private ImpositionSettings createImpositionSettings() {
		PaperSizeChoice selected = (PaperSizeChoice) paperSize.getSelectedItem();
		double widthMm = selected.custom ? spinnerValue(customWidthMm) : selected.widthMm;
		double heightMm = selected.custom ? spinnerValue(customHeightMm) : selected.heightMm;
		return ImpositionSettings.builder()
				.sheetSize(millimetersToPoints(widthMm), millimetersToPoints(heightMm))
				.pagesPerSheet(selectedPagesPerSheet())
				.folioSections((Integer) folioSections.getValue())
				.margins(millimetersToPoints(spinnerValue(marginTopMm)),
						millimetersToPoints(spinnerValue(marginRightMm)),
						millimetersToPoints(spinnerValue(marginBottomMm)),
						millimetersToPoints(spinnerValue(marginLeftMm)))
				.invertedBack(backOrientation.getSelectedIndex() == 1)
				.equalFlyleaves(equalFlyleaves.isSelected())
				.foldingGuides(foldingGuides.isSelected())
				.bleed(bleedEnabled.isSelected(), millimetersToPoints(spinnerValue(bleedMm)))
				.gripper(gripperEnabled.isSelected(), millimetersToPoints(spinnerValue(gripperWidthMm)),
						(ImpositionSettings.GripperEdge) gripperEdge.getSelectedItem())
				.registrationMarks(registrationMarks.isSelected())
				.collationMarks(collationMarks.isSelected())
				.creepCompensation(creepEnabled.isSelected(), millimetersToPoints(spinnerValue(creepPerSheetMm)))
				.build();
	}

	private int selectedPagesPerSheet() {
		if (pagesPerSheet4.isSelected()) {
			return 4;
		}
		if (pagesPerSheet8.isSelected()) {
			return 8;
		}
		return 2;
	}

	private static JSpinner millimeterSpinner(double value) {
		JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, 0.0, 500.0, 0.5));
		spinner.setPreferredSize(new Dimension(75, 25));
		return spinner;
	}

	private static double spinnerValue(JSpinner spinner) {
		return ((Number) spinner.getValue()).doubleValue();
	}

	private static double millimetersToPoints(double millimeters) {
		return millimeters * 72 / 25.4;
	}

	private static double defaultPaperWidthMm() {
		return PaperSizeChoice.defaultForLocale().widthMm;
	}

	private static double defaultPaperHeightMm() {
		return PaperSizeChoice.defaultForLocale().heightMm;
	}

	private void showPage(int pageIndex) {
		if (document == null || pageIndex < 0 || pageIndex >= pageViews.size()) {
			return;
		}

		currentPage = pageIndex;
		JLabel pageView = pageViews.get(pageIndex);
		pageView.scrollRectToVisible(new Rectangle(0, 0, pageView.getWidth(), pageView.getHeight()));
		requestPageRender(pageIndex);
		updatePageControls();
	}

	private void createPageViews() {
		pagesView.removeAll();
		pageViews.clear();
		for (int pageIndex = 0; pageIndex < document.getNumberOfPages(); pageIndex++) {
			JLabel pageView = new JLabel("", SwingConstants.CENTER);
			pageView.setBorder(BorderFactory.createEmptyBorder(8, 8, 16, 8));
			pageView.setAlignmentX(Component.CENTER_ALIGNMENT);
			pageView.addMouseWheelListener(this::handleZoomWheel);
			pageViews.add(pageView);
			pagesView.add(pageView);
		}
		updatePageViewSizes();
	}

	private void requestPageRender(int pageIndex) {
		if (disposed || document == null || pageIndex < 0 || pageIndex >= pageViews.size()) {
			return;
		}

		JLabel pageView = pageViews.get(pageIndex);
		if (pageView.getIcon() != null || renderingPages.getOrDefault(pageIndex, -1) == renderVersion) {
			return;
		}

		int version = renderVersion;
		double scale = getDisplayScale();
		double zoom = zoomFactor;
		PDFRenderer currentRenderer = renderer;
		renderingPages.put(pageIndex, version);
		pageView.setText("Loading page " + (pageIndex + 1) + "...");
		renderExecutor.execute(() -> {
			BufferedImage image = null;
			Exception failure = null;
			try {
				if (!disposed && version == renderVersion) {
					image = currentRenderer.renderImageWithDPI(pageIndex, (float) (100 * scale * zoom));
				}
			} catch (Exception e) {
				failure = e;
			}

			BufferedImage renderedImage = image;
			Exception renderFailure = failure;
			SwingUtilities.invokeLater(() -> {
				if (renderingPages.getOrDefault(pageIndex, -1) == version) {
					renderingPages.remove(pageIndex);
				}
				if (disposed || document == null || version != renderVersion) {
					return;
				}

				if (renderFailure != null) {
					log.log(Level.SEVERE, renderFailure.getMessage(), renderFailure);
					pageView.setText("Unable to render page " + (pageIndex + 1));
					showError(renderFailure.getMessage());
					return;
				}

				pageView.setText(null);
				pageView.setIcon(new HiDpiImageIcon(renderedImage, scale));
				pagesView.revalidate();
				pagesView.repaint();
				updatePageControls();
				fitPageToViewportWhenReady();
			});
		});
	}

	private void requestVisiblePages() {
		if (document == null || pageViews.isEmpty()) {
			return;
		}

		Rectangle visibleArea = pageScrollPane.getViewport().getViewRect();
		boolean requestedPage = false;
		for (int pageIndex = 0; pageIndex < pageViews.size(); pageIndex++) {
			if (pageViews.get(pageIndex).getBounds().intersects(visibleArea)) {
				requestPageRender(pageIndex);
				requestedPage = true;
			}
		}
		if (!requestedPage) {
			requestPageRender(currentPage);
		}
	}

	private void rerenderVisiblePages() {
		renderVersion++;
		renderingPages.clear();
		for (JLabel pageView : pageViews) {
			pageView.setIcon(null);
			pageView.setText("");
		}
		updatePageViewSizes();
		pagesView.revalidate();
		pagesView.repaint();
		requestPageRender(currentPage);
		SwingUtilities.invokeLater(this::requestVisiblePages);
	}

	private void updateCurrentPageFromViewport() {
		if (pageViews.isEmpty()) {
			return;
		}

		Rectangle visibleArea = pageScrollPane.getViewport().getViewRect();
		int firstVisiblePage = -1;
		for (int pageIndex = 0; pageIndex < pageViews.size(); pageIndex++) {
			if (pageViews.get(pageIndex).getBounds().intersects(visibleArea)) {
				if (firstVisiblePage < 0) {
					firstVisiblePage = pageIndex;
				}
				requestPageRender(pageIndex);
			}
		}
		if (firstVisiblePage >= 0) {
			currentPage = firstVisiblePage;
			updatePageControls();
		}
	}

	private void updatePageControls() {
		if (document == null || document.getNumberOfPages() == 0) {
			if (document == null) {
				pageNumber.setText("No PDF loaded");
			} else {
				pageNumber.setText("No pages");
			}
			previousButton.setEnabled(false);
			nextButton.setEnabled(false);
			zoomOutButton.setEnabled(false);
			zoomInButton.setEnabled(false);
			fitPageButton.setEnabled(false);
			saveImposedButton.setEnabled(false);
			printMenuItem.setEnabled(false);
			printImposedMenuItem.setEnabled(false);
			return;
		}

		pageNumber.setText("Page " + (currentPage + 1) + " of " + document.getNumberOfPages());
		previousButton.setEnabled(currentPage > 0);
		nextButton.setEnabled(currentPage < document.getNumberOfPages() - 1);
		zoomPercentage.setText(Math.round(zoomFactor * 100) + "%");
		zoomOutButton.setEnabled(zoomFactor > MIN_ZOOM);
		zoomInButton.setEnabled(zoomFactor < MAX_ZOOM);
		fitPageButton.setEnabled(!pageViews.isEmpty());
		saveImposedButton.setEnabled(!pageViews.isEmpty() && !savingImposed);
		printMenuItem.setEnabled(true);
		printImposedMenuItem.setEnabled(!printingImposed);
	}

	private void handleZoomWheel(MouseWheelEvent event) {
		if (event.isControlDown()) {
			setZoomFactor(zoomFactor + (event.getWheelRotation() < 0 ? 0.25 : -0.25));
		} else {
			int unitsToScroll = event.getUnitsToScroll();
			int unitIncrement = pageScrollPane.getVerticalScrollBar().getUnitIncrement(event.getWheelRotation());
			pageScrollPane.getVerticalScrollBar().setValue(
					pageScrollPane.getVerticalScrollBar().getValue() + unitsToScroll * unitIncrement);
		}
		event.consume();
	}

	private void setZoomFactor(double zoomFactor) {
		double updatedZoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoomFactor));
		if (this.zoomFactor == updatedZoom) {
			return;
		}

		this.zoomFactor = updatedZoom;
		if (document != null) {
			int pageToKeepVisible = currentPage;
			rerenderVisiblePages();
			SwingUtilities.invokeLater(() -> showPage(pageToKeepVisible));
		}
	}

	private void fitPageToViewport() {
		if (currentPage >= pageViews.size() || pageViews.get(currentPage).getIcon() == null) {
			return;
		}

		JLabel pageView = pageViews.get(currentPage);
		Dimension viewportSize = pageScrollPane.getViewport().getExtentSize();
		Dimension insets = new Dimension(pageView.getInsets().left + pageView.getInsets().right,
				pageView.getInsets().top + pageView.getInsets().bottom);
		int availableWidth = viewportSize.width - insets.width;
		int availableHeight = viewportSize.height - insets.height;
		if (availableWidth <= 0 || availableHeight <= 0) {
			return;
		}

		double widthScale = (double) availableWidth / pageView.getIcon().getIconWidth();
		double heightScale = (double) availableHeight / pageView.getIcon().getIconHeight();
		setZoomFactor(zoomFactor * Math.min(widthScale, heightScale));
	}

	private void fitPageToViewportWhenReady() {
		if (!fitToPagePending) {
			return;
		}
		if (currentPage >= pageViews.size() || pageViews.get(currentPage).getIcon() == null) {
			return;
		}
		fitToPagePending = false;
		SwingUtilities.invokeLater(this::fitPageToViewport);
	}

	private void chooseImposedOutput() {
		JFileChooser chooser = new JFileChooser();
		String sourceName = sourcePath.getFileName().toString();
		int extensionIndex = sourceName.lastIndexOf('.');
		if (extensionIndex > 0) {
			sourceName = sourceName.substring(0, extensionIndex);
		}
		chooser.setSelectedFile(sourcePath.resolveSibling(sourceName + "-imposed.pdf").toFile());
		if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}

		File outputFile = chooser.getSelectedFile();
		if (!outputFile.getName().toLowerCase(Locale.ROOT).endsWith(".pdf")) {
			outputFile = new File(outputFile.getPath() + ".pdf");
		}

		Path outputPath = outputFile.toPath().toAbsolutePath().normalize();
		boolean sameAsSource = outputPath.equals(sourcePath);
		try {
			if (!sameAsSource && Files.exists(outputPath)) {
				sameAsSource = Files.isSameFile(outputPath, sourcePath);
			}
		} catch (IOException e) {
			showError(e.getMessage());
			return;
		}
		if (sameAsSource) {
			showError("Choose a different file so the loaded PDF is not overwritten.");
			return;
		}
		if (Files.exists(outputPath) && JOptionPane.showConfirmDialog(this,
				"Replace the existing file?", getTitle(), JOptionPane.YES_NO_OPTION,
				JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
			return;
		}

		saveImposedPdf(outputFile);
	}

	private void saveImposedPdf(File outputFile) {
		ImpositionSettings settings = createImpositionSettings();
		savingImposed = true;
		saveImposedButton.setText("Saving...");
		updatePageControls();
		PDDocument sourceDocument = document;
		renderExecutor.execute(() -> {
			Exception failure = null;
			try (PDDocument imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings)) {
				imposedDocument.save(outputFile);
			} catch (Exception e) {
				failure = e;
			}

			Exception saveFailure = failure;
			SwingUtilities.invokeLater(() -> {
				savingImposed = false;
				saveImposedButton.setText("Save imposed PDF");
				updatePageControls();
				if (disposed) {
					return;
				}
				if (saveFailure != null) {
					log.log(Level.SEVERE, saveFailure.getMessage(), saveFailure);
					showError(saveFailure.getMessage());
				} else {
					JOptionPane.showMessageDialog(this, "Saved imposed PDF to " + outputFile,
							getTitle(), JOptionPane.INFORMATION_MESSAGE);
				}
			});
		});
	}

	private void updatePageViewSizes() {
		if (document == null) {
			return;
		}

		for (int pageIndex = 0; pageIndex < pageViews.size(); pageIndex++) {
			var page = document.getPage(pageIndex);
			double pageWidth = page.getCropBox().getWidth();
			double pageHeight = page.getCropBox().getHeight();
			if (page.getRotation() == 90 || page.getRotation() == 270) {
				double temp = pageWidth;
				pageWidth = pageHeight;
				pageHeight = temp;
			}

			JLabel pageView = pageViews.get(pageIndex);
			int insetWidth = pageView.getInsets().left + pageView.getInsets().right;
			int insetHeight = pageView.getInsets().top + pageView.getInsets().bottom;
			int width = (int) Math.round(pageWidth * 100 / 72 * zoomFactor);
			int height = (int) Math.round(pageHeight * 100 / 72 * zoomFactor);
			pageView.setPreferredSize(new Dimension(width + insetWidth, height + insetHeight));
		}
	}


	private double getDisplayScale() {
		if (getGraphicsConfiguration() == null) {
			return 1.0;
		}
		AffineTransform transform = getGraphicsConfiguration().getDefaultTransform();
		return Math.max(1.0, Math.max(transform.getScaleX(), transform.getScaleY()));
	}

	private void showError(String message) {
		JOptionPane.showMessageDialog(this, message, getTitle(), JOptionPane.ERROR_MESSAGE);
	}

	@Override
	public void dispose() {
		if (!disposed) {
			disposed = true;
			renderVersion++;
			renderingPages.clear();
			if (document != null) {
				PDDocument documentToClose = document;
				closeDocumentInBackground(documentToClose);
				renderExecutor.shutdown();
			} else {
				renderExecutor.shutdownNow();
			}
		}
		super.dispose();
	}

	private static class FoldingOrderDiagram extends JPanel {
		private int pageCount = 2;

		private FoldingOrderDiagram(int pageCount) {
			this.pageCount = pageCount;
			setOpaque(false);
			setPreferredSize(new Dimension(166, 50));
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
			Graphics2D g = (Graphics2D) graphics.create();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

			int gap = 6;
			int sideWidth = (getWidth() - 8 - gap) / 2;
			int sideHeight = getHeight() - 8;
			drawSide(g, 4, 4, sideWidth, sideHeight, "Front",
					ImpositionLayout.getOneSheetFrontPageOrder(pageCount));
			drawSide(g, 4 + sideWidth + gap, 4, sideWidth, sideHeight, "Back",
					ImpositionLayout.getOneSheetBackPageOrder(pageCount));
			g.dispose();
		}

		private void drawSide(Graphics2D g, int x, int y, int width, int height, String side, int[] pageOrder) {
			g.setFont(getFont().deriveFont(Font.BOLD, 8f));
			FontMetrics headingMetrics = g.getFontMetrics();
			g.setColor(new Color(35, 65, 95));
			g.drawString(side, x + (width - headingMetrics.stringWidth(side)) / 2,
					y + headingMetrics.getAscent());

			int gridY = y + headingMetrics.getHeight() + 1;
			int gridHeight = height - headingMetrics.getHeight() - 2;
			int columns = pageCount <= 4 ? 2 : 4;
			int rows = pageCount / columns;
			g.setColor(new Color(250, 252, 255));
			g.fillRoundRect(x, gridY, width, gridHeight, 4, 4);
			g.setColor(new Color(105, 125, 145));
			g.drawRoundRect(x, gridY, width, gridHeight, 4, 4);
			for (int column = 1; column < columns; column++) {
				int lineX = x + column * width / columns;
				g.drawLine(lineX, gridY, lineX, gridY + gridHeight);
			}
			for (int row = 1; row < rows; row++) {
				int lineY = gridY + row * gridHeight / rows;
				g.drawLine(x, lineY, x + width, lineY);
			}

			g.setFont(getFont().deriveFont(Font.BOLD, pageCount >= 8 ? 7f : 8f));
			FontMetrics metrics = g.getFontMetrics();
			g.setColor(new Color(35, 65, 95));
			for (int slot = 0; slot < pageCount; slot++) {
				int row = slot / columns;
				int column = slot % columns;
				String number = Integer.toString(pageOrder[slot]);
				int centerX = x + column * width / columns + width / (2 * columns);
				int centerY = gridY + row * gridHeight / rows + gridHeight / (2 * rows);
				g.drawString(number, centerX - metrics.stringWidth(number) / 2,
						centerY + (metrics.getAscent() - metrics.getDescent()) / 2);
			}
		}
	}

	private static class PaperSizeChoice {
		private final String name;
		private final double widthMm;
		private final double heightMm;
		private final boolean custom;

		private PaperSizeChoice(String name, double widthMm, double heightMm) {
			this(name, widthMm, heightMm, false);
		}

		private PaperSizeChoice(String name, double widthMm, double heightMm, boolean custom) {
			this.name = name;
			this.widthMm = widthMm;
			this.heightMm = heightMm;
			this.custom = custom;
		}

		private static PaperSizeChoice[] choices() {
			return new PaperSizeChoice[] {
					new PaperSizeChoice("A3", 297, 420),
					new PaperSizeChoice("A4", 210, 297),
					new PaperSizeChoice("A5", 148, 210),
					new PaperSizeChoice("B4", 250, 353),
					new PaperSizeChoice("B5", 176, 250),
					new PaperSizeChoice("ANSI E (34 x 44 in)", 863.6, 1117.6),
					new PaperSizeChoice("Letter", 215.9, 279.4),
					new PaperSizeChoice("Legal", 215.9, 355.6),
					new PaperSizeChoice("Executive", 184.15, 266.7),
					new PaperSizeChoice("Custom", 0, 0, true)
			};
		}

		private static PaperSizeChoice defaultForLocale() {
			String country = Locale.getDefault().getCountry();
			if ("US".equalsIgnoreCase(country) || "CA".equalsIgnoreCase(country)) {
				return new PaperSizeChoice("Letter", 215.9, 279.4);
			}
			return new PaperSizeChoice("A4", 210, 297);
		}

		@Override
		public String toString() {
			return name;
		}
	}

	private static class HiDpiImageIcon extends ImageIcon {
		private final int logicalWidth;
		private final int logicalHeight;

		private HiDpiImageIcon(BufferedImage image, double scale) {
			super(image);
			logicalWidth = (int) Math.round(image.getWidth() / scale);
			logicalHeight = (int) Math.round(image.getHeight() / scale);
		}

		@Override
		public int getIconWidth() {
			return logicalWidth;
		}

		@Override
		public int getIconHeight() {
			return logicalHeight;
		}

		@Override
		public synchronized void paintIcon(Component component, Graphics graphics, int x, int y) {
			graphics.drawImage(getImage(), x, y, logicalWidth, logicalHeight, component);
		}
	}
}
