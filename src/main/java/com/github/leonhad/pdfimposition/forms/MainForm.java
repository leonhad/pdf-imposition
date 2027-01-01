package com.github.leonhad.pdfimposition.forms;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Taskbar;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.Pageable;
import java.awt.print.Printable;
import java.awt.print.PrinterAbortException;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.logging.Level;

import javax.imageio.ImageIO;
import javax.print.PrintService;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.GrayFilter;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.Scrollable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.filechooser.FileNameExtensionFilter;

import lombok.extern.java.Log;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.printing.Orientation;
import org.apache.pdfbox.printing.PDFPageable;
import org.apache.pdfbox.rendering.PDFRenderer;

import com.github.leonhad.pdfimposition.exception.PrintDialogException;
import com.github.leonhad.pdfimposition.imposition.ImpositionLayout;
import com.github.leonhad.pdfimposition.imposition.ImpositionSettings;
import com.github.leonhad.pdfimposition.imposition.PdfImposer;
import com.github.leonhad.pdfimposition.project.ImpositionProjectFile;

@Log
public class MainForm extends JFrame {

	private static final String BASE_TITLE = "PDF Imposition";
	private static final double MIN_ZOOM = 0.25;
	private static final double MAX_ZOOM = 4.0;
	private static final double MAX_RENDER_DIMENSION = 2048.0;
	private static final long MAX_RENDER_CACHE_BYTES = 64L * 1024 * 1024;
	private static final int MAX_BACKGROUND_QUEUE_SIZE = 16;

	private final JPanel pagesView = new PageCanvas();
	private final JScrollPane pageScrollPane = new JScrollPane(pagesView);
	private final Map<Integer, Integer> renderingPages = new HashMap<>();
	private final Map<Integer, PageImage> renderedPageCache = new HashMap<>();
	private final Map<Integer, Long> renderedPageOrder = new HashMap<>();
	private final Map<Integer, String> pageMessages = new HashMap<>();
	private int[] pageTops = new int[0];
	private int pageCanvasWidth;
	private long renderedPageCacheBytes;
	private long renderedPageOrderCounter;

	private final transient ThreadPoolExecutor renderExecutor = new ThreadPoolExecutor(1, 1, 0,
			TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(MAX_BACKGROUND_QUEUE_SIZE), runnable -> {
				Thread thread = new Thread(runnable, "pdf-page-renderer");
				thread.setDaemon(true);
				return thread;
			});
	private final transient ReentrantReadWriteLock documentLock = new ReentrantReadWriteLock();

	private final JLabel pageNumber = new JLabel("No PDF loaded");
	private final JTextField pageNumberField = new JTextField(4);
	private final JLabel zoomPercentage = new JLabel("100%");
	private final JButton previousButton = new JButton("Previous");
	private final JButton nextButton = new JButton("Next");
	private final JButton zoomOutButton = new JButton();
	private final JButton zoomInButton = new JButton();
	private final JButton zoom100Button = new JButton();
	private final JButton fitPageButton = new JButton();
	private final JButton fitWidthButton = new JButton();
	private final JButton saveImposedButton = new JButton();
	private final JButton printImposedButton = new JButton();
	private final JToggleButton previewImposedButton = new JToggleButton();
	private final JDialog printProgressDialog = new JDialog(this, "Printing", true);
	private final JProgressBar printProgressBar = new JProgressBar();
	private final JLabel printProgressStatus = new JLabel("Printing...");
	private final JButton cancelPrintButton = new JButton("Cancel");
	private final JMenuItem saveProjectMenuItem = new JMenuItem("Save project...");
	private final JMenuItem saveMenuItem = new JMenuItem("Save");
	private final JMenuItem printImposedMenuItem = new JMenuItem("Print");
	private final JMenuItem zoomInMenuItem = new JMenuItem("Zoom in");
	private final JMenuItem zoomOutMenuItem = new JMenuItem("Zoom out");
	private final JMenuItem zoom100MenuItem = new JMenuItem("100% zoom");
	private final JMenuItem fitPageMenuItem = new JMenuItem("Fit page");
	private final JMenuItem fitWidthMenuItem = new JMenuItem("Fit width");
	private final JCheckBoxMenuItem previewImposedMenuItem = new JCheckBoxMenuItem("Preview imposed file");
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
	private final AtomicInteger renderVersion = new AtomicInteger();
	private volatile boolean disposed;
	private boolean savingImposed;
	private boolean printingImposed;
	private boolean generatingPreview;
	private boolean applyingProjectSettings;
	private final AtomicInteger previewRequestVersion = new AtomicInteger();
	private transient Future<?> previewTask;
	private final AtomicBoolean cancelPrintRequested = new AtomicBoolean();
	private final AtomicReference<PrinterJob> activePrintJob = new AtomicReference<>();
	private final transient PrintSettings printSettings = new PrintSettings();

	private transient Path sourcePath;
	private transient PDDocument document;
	private transient PDFRenderer renderer;
	private transient PDDocument previewDocument;
	private transient PDFRenderer previewRenderer;
	private transient PDDocument viewedDocument;
	private transient PDFRenderer viewedRenderer;

	public MainForm(String[] args) {
		setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

		setTitle(BASE_TITLE);
		Image applicationIcon = loadApplicationIcon();
		if (applicationIcon != null) {
			setIconImage(applicationIcon);
			if (Taskbar.isTaskbarSupported()) {
				try {
					Taskbar.getTaskbar().setIconImage(applicationIcon);
				} catch (RuntimeException e) {
					log.log(Level.FINE, "Unable to set taskbar icon", e);
				}
			}
		}
		setLayout(new BorderLayout());
		setJMenuBar(createMenuBar());
		add(createToolBar(), BorderLayout.NORTH);
		initializePaperControls();
		createPrintProgressDialog();
		addPropertyChangeListener("graphicsConfiguration", event -> {
			if (viewedDocument != null && viewedDocument.getNumberOfPages() > 0) {
				rerenderVisiblePages();
			}
		});

		pageScrollPane.setPreferredSize(new Dimension(850, 460));
		pageScrollPane.setMinimumSize(new Dimension(200, 120));
		pageScrollPane.getVerticalScrollBar().setUnitIncrement(16);
		pageScrollPane.getViewport().addMouseWheelListener(this::handleZoomWheel);
		pagesView.addMouseWheelListener(this::handleZoomWheel);
		pageScrollPane.getViewport().addChangeListener(event -> updateCurrentPageFromViewport());
		bindPageNavigation(KeyEvent.VK_LEFT, -1);
		bindPageNavigation(KeyEvent.VK_UP, -1);
		bindPageNavigation(KeyEvent.VK_PAGE_UP, -1);
		bindPageNavigation(KeyEvent.VK_RIGHT, 1);
		bindPageNavigation(KeyEvent.VK_DOWN, 1);
		bindPageNavigation(KeyEvent.VK_PAGE_DOWN, 1);

		JPanel navigation = new JPanel(new FlowLayout());
		previousButton.addActionListener(event -> showPage(currentPage - 1, true));
		nextButton.addActionListener(event -> showPage(currentPage + 1, true));
		pageNumberField.setHorizontalAlignment(SwingConstants.CENTER);
		pageNumberField.setEnabled(false);
		pageNumberField.addActionListener(event -> showPageFromField());
		previousButton.setEnabled(false);
		nextButton.setEnabled(false);
		zoomOutButton.setEnabled(false);
		zoomInButton.setEnabled(false);
		zoom100Button.setEnabled(false);
		fitPageButton.setEnabled(false);
		fitWidthButton.setEnabled(false);
		saveImposedButton.setEnabled(false);
		printImposedButton.setEnabled(false);
		previewImposedButton.setEnabled(false);
		configureButtonIcon(saveImposedButton, createSaveIcon());
		saveImposedButton.setToolTipText("Save imposed PDF");
		configureButtonIcon(printImposedButton, createPrintIcon());
		printImposedButton.setToolTipText("Print imposed version");
		configureButtonIcon(previewImposedButton, createPreviewIcon());
		previewImposedButton.setToolTipText("Preview imposed file");
		configureButtonIcon(zoomOutButton, createZoomOutIcon());
		zoomOutButton.setToolTipText("Zoom out");
		configureButtonIcon(zoomInButton, createZoomInIcon());
		zoomInButton.setToolTipText("Zoom in");
		configureButtonIcon(zoom100Button, createZoom100Icon());
		zoom100Button.setToolTipText("100% zoom");
		configureButtonIcon(fitPageButton, createFitPageIcon());
		fitPageButton.setToolTipText("Fit page");
		configureButtonIcon(fitWidthButton, createFitWidthIcon());
		fitWidthButton.setToolTipText("Fit width");
		zoomOutButton.addActionListener(event -> setZoomFactor(zoomFactor - 0.25));
		zoomInButton.addActionListener(event -> setZoomFactor(zoomFactor + 0.25));
		zoom100Button.addActionListener(event -> setZoomFactor(1.0));
		fitPageButton.addActionListener(event -> fitPageToViewport());
		fitWidthButton.addActionListener(event -> fitWidthToViewport());
		saveImposedButton.addActionListener(event -> chooseImposedOutput());
		printImposedButton.addActionListener(event -> printImposedPdf());
		previewImposedButton.addActionListener(event -> toggleImposedPreview());
		navigation.add(previousButton);
		navigation.add(new JLabel("Page"));
		navigation.add(pageNumberField);
		navigation.add(pageNumber);
		navigation.add(nextButton);

		JPanel viewerPanel = new JPanel(new BorderLayout());
		viewerPanel.add(pageScrollPane, BorderLayout.CENTER);
		viewerPanel.add(navigation, BorderLayout.SOUTH);

		JPanel optionsPanel = createOptionsPanel();
		// Keep the options at their natural packed size instead of stretching to fill
		// the window; only the PDF viewer should grow.
		JPanel optionsWrapper = new JPanel(new BorderLayout());
		optionsWrapper.add(optionsPanel, BorderLayout.NORTH);
		JScrollPane optionsScrollPane = new JScrollPane(optionsWrapper);
		optionsScrollPane.setBorder(BorderFactory.createEmptyBorder());
		optionsScrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		optionsScrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
		Dimension optionsPreferred = optionsPanel.getPreferredSize();
		Insets insets = optionsScrollPane.getInsets();
		Dimension optionsSize = new Dimension(optionsPreferred.width + insets.left + insets.right,
				optionsPreferred.height + insets.top + insets.bottom);
		optionsScrollPane.setPreferredSize(optionsSize);
		optionsScrollPane.setMinimumSize(optionsSize);
		optionsScrollPane.setMaximumSize(new Dimension(Integer.MAX_VALUE, optionsSize.height));

		JPanel content = new JPanel();
		content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
		viewerPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
		optionsScrollPane.setAlignmentX(Component.LEFT_ALIGNMENT);
		content.add(viewerPanel);
		content.add(optionsScrollPane);
		add(content, BorderLayout.CENTER);

		if (args != null && args.length > 0 && !args[0].isBlank()) {
			String startupPath = args[0];
			if (startupPath.toLowerCase(Locale.ROOT).endsWith(".ipp")) {
				loadProject(Path.of(startupPath));
			} else {
				loadPdf(startupPath);
			}
		}

		pack();
		setLocationRelativeTo(null);
	}

	private JToolBar createToolBar() {
		JToolBar toolBar = new JToolBar();
		toolBar.setFloatable(false);
		toolBar.add(saveImposedButton);
		toolBar.add(printImposedButton);
		toolBar.add(previewImposedButton);
		toolBar.addSeparator();
		toolBar.add(zoomOutButton);
		toolBar.add(zoomPercentage);
		toolBar.add(zoomInButton);
		toolBar.add(zoom100Button);
		toolBar.addSeparator();
		toolBar.add(fitPageButton);
		toolBar.add(fitWidthButton);
		return toolBar;
	}

	private JMenuBar createMenuBar() {
		JMenuBar menuBar = new JMenuBar();
		boolean macOs = isMacOs();
		JMenuItem aboutMenuItem = new JMenuItem(macOs ? "About " + getTitle() : "About");
		aboutMenuItem.addActionListener(event -> new AboutForm(this));
		if (!macOs) {
			aboutMenuItem.setMnemonic(KeyEvent.VK_A);
			aboutMenuItem.setAccelerator(KeyStroke.getKeyStroke("F1"));
		}
		if (macOs) {
			// macOS puts About and Quit in the application menu, not in File/Help.
			JMenu appMenu = new JMenu(getTitle());
			appMenu.add(aboutMenuItem);
			if (!registerMacPreferencesHandler()) {
				JMenuItem settingsMenuItem = new JMenuItem("Preferences");
				settingsMenuItem.addActionListener(event -> showPrintSettings());
				appMenu.add(settingsMenuItem);
			}
			appMenu.addSeparator();
			JMenuItem quitMenuItem = new JMenuItem("Quit " + getTitle());
			setMenuShortcut(quitMenuItem, KeyEvent.VK_Q);
			quitMenuItem.addActionListener(event -> dispose());
			appMenu.add(quitMenuItem);
			menuBar.add(appMenu);
		}

		JMenu fileMenu = new JMenu("File");
		JMenuItem openMenuItem = new JMenuItem("Open PDF...");
		setMenuShortcut(openMenuItem, KeyEvent.VK_O);
		openMenuItem.addActionListener(event -> choosePdfToOpen());
		JMenuItem openProjectMenuItem = new JMenuItem("Open project...");
		openProjectMenuItem.addActionListener(event -> chooseProjectToOpen());
		saveProjectMenuItem.setEnabled(false);
		saveProjectMenuItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S,
				Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() | KeyEvent.SHIFT_DOWN_MASK));
		saveProjectMenuItem.addActionListener(event -> chooseProjectToSave());
		saveMenuItem.setText("Save imposed PDF...");
		saveMenuItem.setEnabled(false);
		setMenuShortcut(saveMenuItem, KeyEvent.VK_S);
		saveMenuItem.addActionListener(event -> chooseImposedOutput());
		printImposedMenuItem.setEnabled(false);
		setMenuShortcut(printImposedMenuItem, KeyEvent.VK_P);
		printImposedMenuItem.addActionListener(event -> printImposedPdf());
		fileMenu.add(openMenuItem);
		fileMenu.add(openProjectMenuItem);
		fileMenu.addSeparator();
		fileMenu.add(saveProjectMenuItem);
		fileMenu.add(saveMenuItem);
		fileMenu.add(printImposedMenuItem);
		if (!macOs) {
			fileMenu.addSeparator();
			JMenuItem settingsMenuItem = new JMenuItem("Settings");
			settingsMenuItem.addActionListener(event -> showPrintSettings());
			fileMenu.add(settingsMenuItem);
			fileMenu.addSeparator();
			JMenuItem exitMenuItem = new JMenuItem("Exit");
			exitMenuItem.addActionListener(event -> dispose());
			fileMenu.add(exitMenuItem);
		}

		JMenu viewMenu = new JMenu("View");
		zoomInMenuItem.setEnabled(false);
		setMenuShortcut(zoomInMenuItem, KeyEvent.VK_EQUALS);
		zoomInMenuItem.addActionListener(event -> setZoomFactor(zoomFactor + 0.25));
		zoomOutMenuItem.setEnabled(false);
		setMenuShortcut(zoomOutMenuItem, KeyEvent.VK_MINUS);
		zoomOutMenuItem.addActionListener(event -> setZoomFactor(zoomFactor - 0.25));
		zoom100MenuItem.setEnabled(false);
		setMenuShortcut(zoom100MenuItem, KeyEvent.VK_0);
		zoom100MenuItem.addActionListener(event -> setZoomFactor(1.0));
		fitPageMenuItem.setEnabled(false);
		fitPageMenuItem.addActionListener(event -> fitPageToViewport());
		fitWidthMenuItem.setEnabled(false);
		fitWidthMenuItem.addActionListener(event -> fitWidthToViewport());
		previewImposedMenuItem.setEnabled(false);
		previewImposedMenuItem.addActionListener(event -> toggleImposedPreview());
		viewMenu.add(zoomInMenuItem);
		viewMenu.add(zoomOutMenuItem);
		viewMenu.add(zoom100MenuItem);
		viewMenu.addSeparator();
		viewMenu.add(fitPageMenuItem);
		viewMenu.add(fitWidthMenuItem);
		viewMenu.addSeparator();
		viewMenu.add(previewImposedMenuItem);

		menuBar.add(fileMenu);
		menuBar.add(viewMenu);
		if (!macOs) {
			JMenu helpMenu = new JMenu("Help");
			helpMenu.setMnemonic(KeyEvent.VK_H);
			helpMenu.add(aboutMenuItem);
			menuBar.add(Box.createHorizontalGlue());
			menuBar.add(helpMenu);
		}

		return menuBar;
	}

	private static boolean isMacOs() {
		return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
	}

	private boolean registerMacPreferencesHandler() {
		if (!Desktop.isDesktopSupported()) {
			return false;
		}
		Desktop desktop = Desktop.getDesktop();
		if (!desktop.isSupported(Desktop.Action.APP_PREFERENCES)) {
			return false;
		}
		desktop.setPreferencesHandler(event -> showPrintSettings());
		return true;
	}

	private void showPrintSettings() {
		new PrintSettingsDialog(this, printSettings).setVisible(true);
	}

	private static void setMenuShortcut(JMenuItem item, int keyCode) {
		// Ctrl on Windows/Linux, Cmd on macOS.
		item.setAccelerator(KeyStroke.getKeyStroke(keyCode,
				Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));
	}

	static Image loadApplicationIcon() {
		try (InputStream stream = MainForm.class.getResourceAsStream("/images/icon.png")) {
			if (stream == null) {
				return null;
			}
			return ImageIO.read(stream);
		} catch (IOException e) {
			log.log(Level.WARNING, "Unable to load application icon", e);
			return null;
		}
	}

	private void choosePdfToOpen() {
		JFileChooser chooser = new JFileChooser();
		chooser.setFileFilter(new FileNameExtensionFilter("PDF files", "pdf"));
		if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
			loadPdf(chooser.getSelectedFile().getPath());
		}
	}

	private boolean loadPdf(String path) {
		Path openedPath;
		PDDocument openedDocument;
		try {
			openedPath = Path.of(path).toAbsolutePath().normalize();
			openedDocument = Loader.loadPDF(new RandomAccessReadBufferedFile(openedPath.toString()));
		} catch (Exception e) {
			log.log(Level.SEVERE, e.getMessage(), e);
			showError(e.getMessage());
			return false;
		}

		PDDocument previousDocument;
		PDDocument previousPreview;
		documentLock.writeLock().lock();
		try {
			previousDocument = document;
			previousPreview = previewDocument;
			previewRequestVersion.incrementAndGet();
			generatingPreview = false;
			document = openedDocument;
			renderer = new PDFRenderer(openedDocument);
			previewDocument = null;
			previewRenderer = null;
			viewedDocument = document;
			viewedRenderer = renderer;
			sourcePath = openedPath;
		} finally {
			documentLock.writeLock().unlock();
		}
		Path fileName = sourcePath.getFileName();
		displayViewedDocument(fileName == null ? sourcePath.toString() : fileName.toString());
		// Imposed preview is enabled by default when a PDF is opened.
		generateImposedPreview(false);

		if (previousDocument != null) {
			closeDocumentInBackground(previousDocument);
		}
		if (previousPreview != null) {
			closeImposedDocument(previousPreview);
		}
		return true;
	}

	private void chooseProjectToOpen() {
		JFileChooser chooser = new JFileChooser();
		chooser.setFileFilter(new FileNameExtensionFilter("Imposition projects (*.ipp)", "ipp"));
		if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
			loadProject(chooser.getSelectedFile().toPath());
		}
	}

	private void chooseProjectToSave() {
		if (sourcePath == null) {
			return;
		}
		JFileChooser chooser = new JFileChooser();
		chooser.setFileFilter(new FileNameExtensionFilter("Imposition projects (*.ipp)", "ipp"));
		String sourceName = sourcePath.getFileName().toString();
		int extensionIndex = sourceName.lastIndexOf('.');
		if (extensionIndex > 0) {
			sourceName = sourceName.substring(0, extensionIndex);
		}
		chooser.setSelectedFile(sourcePath.resolveSibling(sourceName + ".ipp").toFile());
		if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}

		Path projectPath = ensureProjectExtension(chooser.getSelectedFile().toPath());
		if (Files.exists(projectPath) && JOptionPane.showConfirmDialog(this,
				"Replace the existing project file?", getTitle(), JOptionPane.YES_NO_OPTION,
				JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
			return;
		}
		saveProject(projectPath);
	}

	private static Path ensureProjectExtension(Path projectPath) {
		String name = projectPath.getFileName().toString();
		if (name.toLowerCase(Locale.ROOT).endsWith(".ipp")) {
			return projectPath;
		}
		return projectPath.resolveSibling(name + ".ipp");
	}

	private void loadProject(Path projectPath) {
		ImpositionProjectFile.Project project;
		Path sourcePdfPath;
		try {
			project = ImpositionProjectFile.read(projectPath);
			Path projectDirectory = projectPath.toAbsolutePath().normalize().getParent();
			if (projectDirectory == null) {
				showError("The project file must have a parent directory.");
				return;
			}
			sourcePdfPath = projectDirectory.resolve(project.pdfPath()).normalize();
			if (!sourcePdfPath.startsWith(projectDirectory)) {
				showError("The project PDF must be inside the project directory.");
				return;
			}
			if (!Files.isRegularFile(sourcePdfPath)) {
				showError("The project PDF could not be found: " + sourcePdfPath);
				return;
			}
		} catch (IOException | RuntimeException e) {
			log.log(Level.SEVERE, e.getMessage(), e);
			showError(e.getMessage());
			return;
		}

		if (loadPdf(sourcePdfPath.toString())) {
			applyProjectSettings(project.settings());
		}
	}

	private void saveProject(Path projectPath) {
		if (sourcePath == null) {
			return;
		}
		try {
			ImpositionProjectFile.write(ensureProjectExtension(projectPath), sourcePath, createImpositionSettings());
		} catch (IOException | RuntimeException e) {
			log.log(Level.SEVERE, e.getMessage(), e);
			showError(e.getMessage());
		}
	}

	private void applyProjectSettings(ImpositionSettings settings) {
		applyingProjectSettings = true;
		try {
			double widthMm = pointsToMillimeters(settings.getSheetWidth());
			double heightMm = pointsToMillimeters(settings.getSheetHeight());
			PaperSizeChoice paperChoice = findPaperSizeChoice(widthMm, heightMm);
			paperSize.setSelectedItem(paperChoice);
			customWidthMm.setValue(widthMm);
			customHeightMm.setValue(heightMm);
			if (settings.getPagesPerSheet() == 4) {
				pagesPerSheet4.setSelected(true);
			} else if (settings.getPagesPerSheet() == 8) {
				pagesPerSheet8.setSelected(true);
			} else {
				pagesPerSheet2.setSelected(true);
			}
			folioSections.setValue(settings.getFolioSections());
			marginTopMm.setValue(pointsToMillimeters(settings.getMarginTop()));
			marginRightMm.setValue(pointsToMillimeters(settings.getMarginRight()));
			marginBottomMm.setValue(pointsToMillimeters(settings.getMarginBottom()));
			marginLeftMm.setValue(pointsToMillimeters(settings.getMarginLeft()));
			backOrientation.setSelectedIndex(settings.isInvertedBack() ? 1 : 0);
			equalFlyleaves.setSelected(settings.isEqualFlyleaves());
			foldingGuides.setSelected(settings.isFoldingGuides());
			bleedEnabled.setSelected(settings.isBleedEnabled());
			bleedMm.setValue(pointsToMillimeters(settings.getBleed()));
			gripperEnabled.setSelected(settings.isGripperEnabled());
			gripperEdge.setSelectedItem(settings.getGripperEdge());
			gripperWidthMm.setValue(pointsToMillimeters(settings.getGripperWidth()));
			registrationMarks.setSelected(settings.isRegistrationMarks());
			collationMarks.setSelected(settings.isCollationMarks());
			creepEnabled.setSelected(settings.isCreepCompensation());
			creepPerSheetMm.setValue(pointsToMillimeters(settings.getCreepPerSheet()));
			updateCustomPaperControls();
			bleedMm.setEnabled(settings.isBleedEnabled());
			gripperEdge.setEnabled(settings.isGripperEnabled());
			gripperWidthMm.setEnabled(settings.isGripperEnabled());
			creepPerSheetMm.setEnabled(settings.isCreepCompensation());
		} finally {
			applyingProjectSettings = false;
		}
		refreshImposedPreviewIfActive();
	}

	private PaperSizeChoice findPaperSizeChoice(double widthMm, double heightMm) {
		PaperSizeChoice customChoice = null;
		for (int index = 0; index < paperSize.getItemCount(); index++) {
			PaperSizeChoice choice = paperSize.getItemAt(index);
			if (choice.custom) {
				customChoice = choice;
			} else if (Math.abs(choice.widthMm - widthMm) < 0.0001
					&& Math.abs(choice.heightMm - heightMm) < 0.0001) {
				return choice;
			}
		}
		return customChoice;
	}

	private static double pointsToMillimeters(double points) {
		return points * 25.4 / 72;
	}

	private void displayViewedDocument(String tabTitle) {
		displayViewedDocument(tabTitle, false, 0, 1.0);
	}

	private void displayViewedDocument(String tabTitle, boolean preserveView, int pageToKeep, double zoomToKeep) {
		renderVersion.incrementAndGet();
		clearRenderState();
		int targetPage = 0;
		double targetZoom = 1.0;
		boolean fitToPage = true;
		if (preserveView && viewedDocument != null && viewedDocument.getNumberOfPages() > 0) {
			targetPage = Math.clamp(pageToKeep, 0, viewedDocument.getNumberOfPages() - 1);
			targetZoom = Math.clamp(zoomToKeep, MIN_ZOOM, MAX_ZOOM);
			fitToPage = false;
		}
		currentPage = targetPage;
		zoomFactor = targetZoom;
		fitToPagePending = fitToPage;
		pagesView.removeAll();
		pageMessages.clear();
		pageScrollPane.getViewport().setViewPosition(new Point(0, 0));
		setTitle(BASE_TITLE + " - " + tabTitle);
		if (viewedDocument.getNumberOfPages() == 0) {
			updatePageViewSizes();
			pageMessages.put(-1, "The PDF has no pages");
			pageNumber.setText("No pages");
		} else {
			createPageViews();
			showPage(targetPage, true);
			requestPageRender(targetPage);
		}
		pagesView.revalidate();
		pagesView.repaint();
		updatePageControls();
	}

	private void toggleImposedPreview() {
		if (document == null || document.getNumberOfPages() == 0) {
			updatePageControls();
			return;
		}
		if (previewDocument != null || generatingPreview) {
			closeImposedPreview();
			return;
		}
		generateImposedPreview(false);
	}

	private void generateImposedPreview(boolean preserveView) {
		if (document == null || document.getNumberOfPages() == 0) {
			return;
		}
		ImpositionSettings settings = createImpositionSettings();
		PDDocument sourceDocument = document;
		final int requestVersion = previewRequestVersion.incrementAndGet();
		cancelPreviewTask();
		final int pageToKeep = currentPage;
		final double zoomToKeep = zoomFactor;
		generatingPreview = true;
		updatePageControls();
		try {
			previewTask = renderExecutor.submit(() -> {
				PDDocument imposedDocument = null;
				Exception failure = null;
				try {
					imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings,
							() -> disposed || requestVersion != previewRequestVersion.get()
									|| Thread.currentThread().isInterrupted());
				} catch (java.util.concurrent.CancellationException e) {
					return;
				} catch (Exception e) {
					failure = e;
				}

				PDDocument preview = imposedDocument;
				Exception imposeFailure = failure;
				SwingUtilities.invokeLater(() -> showImposedPreview(preview, imposeFailure, requestVersion,
						preserveView, pageToKeep, zoomToKeep));
			});
		} catch (RejectedExecutionException e) {
			generatingPreview = false;
			updatePageControls();
			log.log(Level.WARNING, "Background queue is full; imposed preview was not started.", e);
		}
	}

	private void cancelPreviewTask() {
		Future<?> task = previewTask;
		previewTask = null;
		if (task == null) {
			return;
		}
		task.cancel(true);
		if (task instanceof Runnable runnable) {
			renderExecutor.remove(runnable);
		}
	}

	private void showImposedPreview(PDDocument imposedDocument, Exception imposeFailure, int requestVersion,
									boolean preserveView, int pageToKeep, double zoomToKeep) {
		if (requestVersion != previewRequestVersion.get()) {
			closeImposedDocument(imposedDocument);
			return;
		}
		previewTask = null;
		generatingPreview = false;
		if (imposeFailure != null) {
			closeImposedDocument(imposedDocument);
			updatePageControls();
			if (!disposed) {
				log.log(Level.SEVERE, imposeFailure.getMessage(), imposeFailure);
				showError(imposeFailure.getMessage());
			}
			return;
		}
		if (disposed || !previewImposedButton.isSelected()) {
			closeImposedDocument(imposedDocument);
			updatePageControls();
			return;
		}

		PDDocument oldPreview;
		documentLock.writeLock().lock();
		try {
			oldPreview = previewDocument;
			previewDocument = imposedDocument;
			previewRenderer = new PDFRenderer(previewDocument);
			viewedDocument = previewDocument;
			viewedRenderer = previewRenderer;
		} finally {
			documentLock.writeLock().unlock();
		}
		Path fileName = sourcePath == null ? null : sourcePath.getFileName();
		String baseName;
		if (fileName != null) {
			baseName = fileName.toString();
		} else if (sourcePath != null) {
			baseName = sourcePath.toString();
		} else {
			baseName = "PDF";
		}
		displayViewedDocument("Imposed preview - " + baseName, preserveView, pageToKeep, zoomToKeep);
		if (oldPreview != null) {
			closeImposedDocument(oldPreview);
		}
	}

	private void closeImposedPreview() {
		previewRequestVersion.incrementAndGet();
		cancelPreviewTask();
		generatingPreview = false;
		PDDocument oldPreview;
		documentLock.writeLock().lock();
		try {
			oldPreview = previewDocument;
			previewDocument = null;
			previewRenderer = null;
			viewedDocument = document;
			viewedRenderer = renderer;
		} finally {
			documentLock.writeLock().unlock();
		}
		Path fileName = Optional.ofNullable(sourcePath).map(Path::getFileName).orElse(null);
		displayViewedDocument(Optional.ofNullable(fileName).map(Path::toString).orElseGet(() -> Optional.ofNullable(sourcePath).map(Path::toString).orElse(null)),
				false, 0, 1.0);
		closeImposedDocument(oldPreview);
	}

	private void refreshImposedPreviewIfActive() {
		if (disposed || applyingProjectSettings || document == null || !previewImposedButton.isSelected()) {
			return;
		}
		generateImposedPreview(previewDocument != null);
	}

	private void createPrintProgressDialog() {
		printProgressDialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
		printProgressBar.setPreferredSize(new Dimension(260, 22));
		printProgressBar.setStringPainted(true);
		JPanel progressPanel = new JPanel(new BorderLayout(8, 10));
		progressPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
		progressPanel.add(printProgressStatus, BorderLayout.NORTH);
		progressPanel.add(printProgressBar, BorderLayout.CENTER);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
		cancelPrintButton.addActionListener(event -> cancelPrint());
		buttons.add(cancelPrintButton);
		progressPanel.add(buttons, BorderLayout.SOUTH);
		printProgressDialog.setContentPane(progressPanel);
		printProgressDialog.pack();
	}

	private void showPrintProgressDialog(int pageCount) {
		if (disposed || !printingImposed || cancelPrintRequested.get()) {
			return;
		}
		printProgressBar.setIndeterminate(false);
		printProgressBar.setMinimum(0);
		printProgressBar.setMaximum(Math.max(1, pageCount));
		printProgressBar.setValue(0);
		printProgressStatus.setText("Printing page 1 of " + pageCount + "...");
		cancelPrintButton.setEnabled(true);
		printProgressDialog.setLocationRelativeTo(this);
		printProgressDialog.setVisible(true);
	}

	private void cancelPrint() {
		cancelPrintRequested.set(true);
		cancelPrintButton.setEnabled(false);
		printProgressStatus.setText("Cancelling print...");
		PrinterJob printerJob = activePrintJob.get();
		if (printerJob != null) {
			printerJob.cancel();
		}
	}

	private Pageable createPrintProgressPageable(Pageable delegate, int pageCount) {
		return new Pageable() {
			@Override
			public int getNumberOfPages() {
				return delegate.getNumberOfPages();
			}

			@Override
			public PageFormat getPageFormat(int pageIndex) {
				return delegate.getPageFormat(pageIndex);
			}

			@Override
			public Printable getPrintable(int pageIndex) {
				Printable printable = delegate.getPrintable(pageIndex);
				return (graphics, pageFormat, index) -> {
					if (cancelPrintRequested.get() || disposed) {
						throw new PrinterAbortException();
					}
					SwingUtilities.invokeLater(() -> {
						if (!disposed && printingImposed) {
							printProgressBar.setValue(Math.min(pageCount, index + 1));
							printProgressStatus.setText("Printing page " + (index + 1)
									+ " of " + pageCount + "...");
						}
					});
					return printable.print(graphics, pageFormat, index);
				};
			}
		};
	}

	private void printImposedPdf() {
		if (document == null || document.getNumberOfPages() == 0 || printingImposed) {
			return;
		}

		ImpositionSettings settings = createImpositionSettings();
		PDDocument sourceDocument = document;
		cancelPrintRequested.set(false);
		printingImposed = true;
		updatePageControls();
		try {
			renderExecutor.execute(() -> printImposedDocument(sourceDocument, settings));
		} catch (RuntimeException e) {
			finishImposedPrint(e);
		}
	}

	private void printImposedDocument(PDDocument sourceDocument, ImpositionSettings settings) {
		PDDocument imposedDocument = null;
		Throwable failure = null;
		try {
			imposedDocument = PdfImposer.createImposedDocument(sourceDocument, settings);
			if (cancelPrintRequested.get() || disposed) {
				return;
			}
			PrinterJob printerJob = PrinterJob.getPrinterJob();
			configurePrinter(printerJob);
			PDFPageable pageable = new PDFPageable(imposedDocument, Orientation.AUTO,
					false, (float) printSettings.getDpi(), true);
			printerJob.setPageable(pageable);
			if (!showPrintDialog(printerJob) || cancelPrintRequested.get() || disposed) {
				return;
			}

			int pageCount = imposedDocument.getNumberOfPages();
			activePrintJob.set(printerJob);
			SwingUtilities.invokeLater(() -> showPrintProgressDialog(pageCount));
			printerJob.setPageable(createPrintProgressPageable(pageable, pageCount));
			printerJob.print();
		} catch (Exception e) {
			if (!(e instanceof PrinterAbortException) && !cancelPrintRequested.get()) {
				failure = e;
			}
		} finally {
			activePrintJob.set(null);
			failure = closePrintDocument(imposedDocument, failure, cancelPrintRequested.get());
			Throwable printFailure = failure;
			SwingUtilities.invokeLater(() -> finishImposedPrint(printFailure));
		}
	}

	private void configurePrinter(PrinterJob printerJob) {
		String selectedPrinterName = printSettings.getPrinterName();
		if (selectedPrinterName == null) {
			return;
		}
		for (PrintService printService : PrinterJob.lookupPrintServices()) {
			if (selectedPrinterName.equals(printService.getName())) {
				try {
					printerJob.setPrintService(printService);
				} catch (PrinterException e) {
					log.log(Level.WARNING, "Unable to select printer " + selectedPrinterName, e);
				}
				return;
			}
		}
		log.warning("Saved printer " + selectedPrinterName + " is unavailable; using the system default.");
	}

	static boolean showPrintDialog(PrinterJob printerJob) throws PrintDialogException {
		boolean[] approved = {false};
		Exception[] dialogFailure = {null};
		try {
			SwingUtilities.invokeAndWait(() -> {
				try {
					approved[0] = printerJob.printDialog();
				} catch (RuntimeException e) {
					dialogFailure[0] = e;
				}
			});
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			dialogFailure[0] = e;
		} catch (InvocationTargetException e) {
			Throwable cause = e.getCause();
			dialogFailure[0] = cause instanceof Exception exception ? exception : e;
		}
		if (dialogFailure[0] != null) {
			throw new PrintDialogException(dialogFailure[0]);
		}
		return approved[0];
	}

	static Throwable closePrintDocument(PDDocument imposedDocument, Throwable failure,
										boolean cancelled) {
		if (imposedDocument == null) {
			return failure;
		}
		try {
			imposedDocument.close();
		} catch (IOException e) {
			if (failure == null) {
				return cancelled ? null : e;
			}
			failure.addSuppressed(e);
		}
		return failure;
	}

	private void closeImposedDocument(PDDocument imposedDocument) {
		closeDocumentInBackground(imposedDocument);
	}

	private void finishImposedPrint(Throwable failure) {
		printingImposed = false;
		activePrintJob.set(null);
		printProgressDialog.dispose();
		updatePageControls();
		boolean cancelled = cancelPrintRequested.get();
		if (failure != null && !cancelled) {
			String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
			log.log(Level.SEVERE, message, failure);
			if (!disposed) {
				showError(message);
			}
		}
	}

	private void closeDocumentInBackground(PDDocument documentToClose) {
		if (documentToClose == null) {
			return;
		}
		if (disposed || renderExecutor.isShutdown()) {
			closeDocument(documentToClose);
			return;
		}
		try {
			renderExecutor.execute(() -> closeDocument(documentToClose));
		} catch (RejectedExecutionException e) {
			deferDocumentClose(documentToClose);
		}
	}

	private void deferDocumentClose(PDDocument documentToClose) {
		AtomicBoolean closed = new AtomicBoolean();
		Runnable closeTask = () -> {
			if (closed.compareAndSet(false, true)) {
				closeDocument(documentToClose);
			}
		};
		Thread closer = new Thread(() -> {
			boolean submitted = false;
			while (!closed.get()) {
				if (renderExecutor.isTerminated()) {
					closeTask.run();
					return;
				}
				if (renderExecutor.isShutdown()) {
					try {
						renderExecutor.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
					} catch (InterruptedException interrupted) {
						Thread.currentThread().interrupt();
					}
					closeTask.run();
					return;
				}
				if (!submitted) {
					try {
						renderExecutor.execute(closeTask);
						submitted = true;
					} catch (RejectedExecutionException ignored) {
						// Retry once the bounded queue has room.
					}
				}
				try {
					Thread.sleep(25);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					return;
				}
			}
		}, "pdf-document-close");
		closer.setDaemon(true);
		closer.start();
	}

	private void bindPageNavigation(int keyCode, int pageDelta) {
		KeyStroke keyStroke = KeyStroke.getKeyStroke(keyCode, 0);
		pageScrollPane.registerKeyboardAction(event -> showPage(currentPage + pageDelta, true),
				keyStroke, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
		getRootPane().registerKeyboardAction(event -> showPage(currentPage + pageDelta, true),
				keyStroke, JComponent.WHEN_IN_FOCUSED_WINDOW);
	}

	private void initializePaperControls() {
		PaperSizeChoice defaultPaper = PaperSizeChoice.defaultForLocale();
		paperSize.setSelectedItem(defaultPaper);
		AtomicReference<PaperSizeChoice> previousPaperSize = new AtomicReference<>(defaultPaper);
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
			PaperSizeChoice previous = previousPaperSize.get();
			if (selected.custom && previous != null && !previous.custom) {
				customWidthMm.setValue(previous.widthMm);
				customHeightMm.setValue(previous.heightMm);
			}
			previousPaperSize.set(selected);
			updateCustomPaperControls();
			refreshImposedPreviewIfActive();
		});
		customWidthMm.addChangeListener(event -> refreshImposedPreviewIfActive());
		customHeightMm.addChangeListener(event -> refreshImposedPreviewIfActive());
		marginTopMm.addChangeListener(event -> refreshImposedPreviewIfActive());
		marginRightMm.addChangeListener(event -> refreshImposedPreviewIfActive());
		marginBottomMm.addChangeListener(event -> refreshImposedPreviewIfActive());
		marginLeftMm.addChangeListener(event -> refreshImposedPreviewIfActive());
		folioSections.addChangeListener(event -> refreshImposedPreviewIfActive());
		backOrientation.addActionListener(event -> refreshImposedPreviewIfActive());
		equalFlyleaves.addActionListener(event -> refreshImposedPreviewIfActive());
		foldingGuides.addActionListener(event -> refreshImposedPreviewIfActive());
		bleedEnabled.addActionListener(event -> {
			bleedMm.setEnabled(bleedEnabled.isSelected());
			refreshImposedPreviewIfActive();
		});
		bleedMm.addChangeListener(event -> refreshImposedPreviewIfActive());
		gripperEnabled.addActionListener(event -> {
			gripperEdge.setEnabled(gripperEnabled.isSelected());
			gripperWidthMm.setEnabled(gripperEnabled.isSelected());
			refreshImposedPreviewIfActive();
		});
		gripperEdge.addActionListener(event -> refreshImposedPreviewIfActive());
		gripperWidthMm.addChangeListener(event -> refreshImposedPreviewIfActive());
		registrationMarks.addActionListener(event -> refreshImposedPreviewIfActive());
		collationMarks.addActionListener(event -> refreshImposedPreviewIfActive());
		creepEnabled.addActionListener(event -> {
			creepPerSheetMm.setEnabled(creepEnabled.isSelected());
			refreshImposedPreviewIfActive();
		});
		creepPerSheetMm.addChangeListener(event -> refreshImposedPreviewIfActive());
		pagesPerSheet2.addActionListener(event -> refreshImposedPreviewIfActive());
		pagesPerSheet4.addActionListener(event -> refreshImposedPreviewIfActive());
		pagesPerSheet8.addActionListener(event -> refreshImposedPreviewIfActive());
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
		JPanel options = new JPanel(new GridBagLayout());
		options.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

		JPanel paperPanel = createOptionGroup("Press sheet");
		addOptionRow(paperPanel, "Size", paperSize);
		JPanel customSize = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		customSize.add(new JLabel("W"));
		customSize.add(customWidthMm);
		customSize.add(new JLabel("H"));
		customSize.add(customHeightMm);
		addOptionRow(paperPanel, "Custom (mm)", customSize);

		JPanel marginsPanel = createOptionGroup("External margins (mm)");
		addOptionRow(marginsPanel, 0, 0, "Top", marginTopMm);
		addOptionRow(marginsPanel, 1, 0, "Right", marginRightMm);
		addOptionRow(marginsPanel, 0, 1, "Bottom", marginBottomMm);
		addOptionRow(marginsPanel, 1, 1, "Left", marginLeftMm);

		JPanel layoutPanel = createOptionGroup("Layout");
		addOptionRow(layoutPanel, "Pages per sheet", pagesPerSheet);
		addOptionRow(layoutPanel, "Sections per folio", folioSections);
		addOptionRow(layoutPanel, "Back side", backOrientation);
		addOptionRow(layoutPanel, "", equalFlyleaves);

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

		addOptionGroup(options, paperPanel, 0, 0);
		addOptionGroup(options, marginsPanel, 1, 0);
		addOptionGroup(options, layoutPanel, 0, 1);
		addOptionGroup(options, finishingPanel, 1, 1);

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

	private static void addOptionGroup(JPanel options, JPanel group, int column, int row) {
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = column;
		constraints.gridy = row;
		constraints.weightx = 0.5;
		constraints.anchor = GridBagConstraints.NORTHWEST;
		constraints.fill = GridBagConstraints.BOTH;
		constraints.insets = new Insets(0, column == 0 ? 0 : 8, 8, column == 0 ? 8 : 0);
		options.add(group, constraints);
	}

	private JPanel createOptionGroup(String title) {
		JPanel panel = new JPanel(new GridBagLayout());
		panel.setBorder(BorderFactory.createTitledBorder(title));
		return panel;
	}

	private void addOptionRow(JPanel panel, String label, JComponent component) {
		addOptionRow(panel, 0, panel.getComponentCount() / 2, label, component);
	}

	private void addOptionRow(JPanel panel, int column, int row, String label, JComponent component) {
		GridBagConstraints labelConstraints = new GridBagConstraints();
		labelConstraints.gridx = column * 2;
		labelConstraints.gridy = row;
		labelConstraints.anchor = GridBagConstraints.WEST;
		labelConstraints.insets = new Insets(2, column == 0 ? 0 : 12, 2, 8);
		panel.add(new JLabel(label), labelConstraints);

		GridBagConstraints componentConstraints = new GridBagConstraints();
		componentConstraints.gridx = column * 2 + 1;
		componentConstraints.gridy = row;
		componentConstraints.anchor = GridBagConstraints.WEST;
		// Absorb leftover horizontal space in the control columns so labels and controls
		// stay left-aligned at their preferred sizes instead of being pushed to the centre.
		componentConstraints.weightx = 1.0;
		componentConstraints.insets = new Insets(2, 0, 2, column == 0 ? 8 : 0);
		component.setAlignmentX(Component.LEFT_ALIGNMENT);
		panel.add(component, componentConstraints);
	}

	private void updateCustomPaperControls() {
		boolean custom = paperSize.getSelectedItem() instanceof PaperSizeChoice selected && selected.custom;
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

	private static void configureButtonIcon(AbstractButton button, ImageIcon icon) {
		button.setIcon(icon);
		// Swing's default disabled icon wraps the raw 64x64 image in a plain ImageIcon,
		// losing HiDpiImageIcon's logical size and clipping the icon inside the button.
		button.setDisabledIcon(new HiDpiImageIcon(
				GrayFilter.createDisabledImage(icon.getImage()), 2.0));
	}

	private static ImageIcon createSaveIcon() {
		BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(70, 120, 190));
		g.fillRoundRect(8, 4, 48, 56, 8, 8);
		g.setColor(Color.WHITE);
		g.fillRoundRect(18, 8, 26, 16, 4, 4);
		g.setColor(new Color(220, 230, 245));
		g.fillRoundRect(16, 34, 32, 22, 4, 4);
		g.setColor(new Color(70, 120, 190));
		g.fillRect(36, 12, 4, 8);
		g.dispose();
		return new HiDpiImageIcon(image, 2.0);
	}

	private static ImageIcon createZoomOutIcon() {
		BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(60, 60, 60));
		g.setStroke(new java.awt.BasicStroke(4f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.drawOval(8, 8, 36, 36);
		g.drawLine(40, 40, 56, 56);
		g.drawLine(18, 26, 34, 26);
		g.dispose();
		return new HiDpiImageIcon(image, 2.0);
	}

	private static ImageIcon createZoomInIcon() {
		BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(60, 60, 60));
		g.setStroke(new java.awt.BasicStroke(4f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.drawOval(8, 8, 36, 36);
		g.drawLine(40, 40, 56, 56);
		g.drawLine(18, 26, 34, 26);
		g.drawLine(26, 18, 26, 34);
		g.dispose();
		return new HiDpiImageIcon(image, 2.0);
	}

	private static ImageIcon createFitPageIcon() {
		BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(60, 60, 60));
		g.setStroke(new java.awt.BasicStroke(4f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.drawRoundRect(16, 12, 32, 40, 4, 4);
		g.drawLine(4, 32, 12, 32);
		g.drawLine(52, 32, 60, 32);
		g.drawLine(32, 4, 32, 8);
		g.drawLine(32, 56, 32, 60);
		g.drawLine(6, 26, 6, 38);
		g.drawLine(58, 26, 58, 38);
		g.drawLine(26, 6, 38, 6);
		g.drawLine(26, 58, 38, 58);
		g.dispose();
		return new HiDpiImageIcon(image, 2.0);
	}

	private static ImageIcon createFitWidthIcon() {
		BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(60, 60, 60));
		g.setStroke(new java.awt.BasicStroke(4f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.drawRoundRect(14, 16, 36, 32, 4, 4);
		g.drawLine(4, 32, 12, 32);
		g.drawLine(10, 26, 4, 32);
		g.drawLine(4, 32, 10, 38);
		g.drawLine(52, 32, 60, 32);
		g.drawLine(54, 26, 60, 32);
		g.drawLine(60, 32, 54, 38);
		g.dispose();
		return new HiDpiImageIcon(image, 2.0);
	}

	private static ImageIcon createPrintIcon() {
		BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(60, 60, 60));
		g.setStroke(new java.awt.BasicStroke(3.5f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.fillRoundRect(18, 4, 28, 20, 3, 3);
		g.drawRoundRect(10, 22, 44, 24, 5, 5);
		g.setColor(new Color(220, 230, 245));
		g.fillRect(16, 30, 32, 14);
		g.setColor(new Color(60, 60, 60));
		g.setStroke(new java.awt.BasicStroke(3.5f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.drawRoundRect(16, 40, 32, 20, 3, 3);
		g.drawLine(46, 30, 46, 35);
		g.dispose();
		return new HiDpiImageIcon(image, 2.0);
	}

	private static ImageIcon createPreviewIcon() {
		BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(60, 60, 60));
		g.setStroke(new java.awt.BasicStroke(3.5f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.drawLine(4, 32, 16, 20);
		g.drawLine(4, 32, 16, 44);
		g.drawLine(60, 32, 48, 20);
		g.drawLine(60, 32, 48, 44);
		g.drawArc(14, 14, 36, 36, 200, 140);
		g.drawArc(14, 14, 36, 36, 20, 140);
		g.setColor(new Color(70, 120, 190));
		g.fillOval(25, 23, 14, 18);
		g.setColor(Color.WHITE);
		g.fillOval(29, 26, 4, 5);
		g.dispose();
		return new HiDpiImageIcon(image, 2.0);
	}

	private static ImageIcon createZoom100Icon() {
		BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(60, 60, 60));
		g.setStroke(new java.awt.BasicStroke(4f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
		g.drawOval(8, 8, 36, 36);
		g.drawLine(40, 40, 56, 56);
		g.setFont(g.getFont().deriveFont(Font.BOLD, 18f));
		FontMetrics metrics = g.getFontMetrics();
		String label = "1:1";
		g.drawString(label, 26 - metrics.stringWidth(label) / 2, 26 + (metrics.getAscent() - metrics.getDescent()) / 2);
		g.dispose();
		return new HiDpiImageIcon(image, 2.0);
	}

	private static double defaultPaperWidthMm() {
		return PaperSizeChoice.defaultForLocale().widthMm;
	}

	private static double defaultPaperHeightMm() {
		return PaperSizeChoice.defaultForLocale().heightMm;
	}

	private void showPage(int pageIndex) {
		showPage(pageIndex, false);
	}

	private void showPage(int pageIndex, boolean scrollToTop) {
		if (viewedDocument == null || pageIndex < 0 || pageIndex >= viewedDocument.getNumberOfPages()) {
			return;
		}

		currentPage = pageIndex;
		if (scrollToTop) {
			int pageTop = getPageTop(pageIndex);
			SwingUtilities.invokeLater(() -> pageScrollPane.getVerticalScrollBar().setValue(pageTop));
		}
		requestPageRender(pageIndex);
		updatePageControls();
	}

	private void showPageFromField() {
		if (viewedDocument == null || viewedDocument.getNumberOfPages() == 0) {
			return;
		}
		String text = pageNumberField.getText() == null ? "" : pageNumberField.getText().trim();
		try {
			int page = Integer.parseInt(text);
			if (page < 1 || page > viewedDocument.getNumberOfPages()) {
				pageNumberField.setText(String.valueOf(currentPage + 1));
				return;
			}
			showPage(page - 1, true);
		} catch (NumberFormatException e) {
			pageNumberField.setText(String.valueOf(currentPage + 1));
		}
	}

	private void createPageViews() {
		pagesView.removeAll();
		pageMessages.clear();
		updatePageViewSizes();
	}

	private void requestPageRender(int pageIndex) {
		if (disposed || viewedDocument == null || pageIndex < 0
				|| pageIndex >= viewedDocument.getNumberOfPages()) {
			return;
		}

		double scale = getDisplayScale();
		double zoom = zoomFactor;
		PageImage cached = renderedPageCache.get(pageIndex);
		if (cached != null && cached.matches(scale, zoom)) {
			renderedPageOrder.put(pageIndex, ++renderedPageOrderCounter);
			pageMessages.remove(pageIndex);
			pagesView.repaint();
			return;
		}
		if (pageMessages.getOrDefault(pageIndex, "").startsWith("Unable to render page ")) {
			return;
		}

		int version = renderVersion.get();
		if (renderingPages.getOrDefault(pageIndex, -1) == version) {
			return;
		}

		PDFRenderer currentRenderer = viewedRenderer;
		renderingPages.put(pageIndex, version);
		pageMessages.put(pageIndex, "Loading page " + (pageIndex + 1) + "...");
		pagesView.repaint();
		try {
			renderExecutor.execute(() -> renderPage(pageIndex, version, scale, zoom, currentRenderer));
		} catch (RejectedExecutionException e) {
			renderingPages.remove(pageIndex, version);
			pageMessages.remove(pageIndex);
		}
	}

	private void renderPage(int pageIndex, int version, double scale, double zoom,
							PDFRenderer currentRenderer) {
		BufferedImage image = null;
		Exception failure = null;
		try {
			if (!disposed && version == renderVersion.get()) {
				documentLock.readLock().lock();
				try {
					if (!disposed && version == renderVersion.get() && currentRenderer == viewedRenderer
							&& viewedDocument != null) {
						float dpi = calculateRenderDpi(pageIndex, scale, zoom);
						image = currentRenderer.renderImageWithDPI(pageIndex, dpi);
					}
				} finally {
					documentLock.readLock().unlock();
				}
			}
		} catch (Exception e) {
			failure = e;
		}

		BufferedImage renderedImage = image;
		Exception renderFailure = failure;
		SwingUtilities.invokeLater(() -> {
			applyRenderedPage(pageIndex, version, scale, zoom, renderedImage, renderFailure);
			if (!disposed) {
				requestVisiblePages();
			}
		});
	}

	private void applyRenderedPage(int pageIndex, int version, double scale, double zoom,
								   BufferedImage renderedImage, Exception renderFailure) {
		if (renderingPages.getOrDefault(pageIndex, -1) == version) {
			renderingPages.remove(pageIndex);
		}
		if (disposed || viewedDocument == null || version != renderVersion.get()) {
			return;
		}
		if (pageIndex < 0 || viewedDocument == null || pageIndex >= viewedDocument.getNumberOfPages()) {
			return;
		}

		if (renderFailure != null) {
			log.log(Level.SEVERE, renderFailure.getMessage(), renderFailure);
			pageMessages.put(pageIndex, "Unable to render page " + (pageIndex + 1));
			pagesView.repaint();
			showError(renderFailure.getMessage());
			return;
		}
		if (renderedImage == null) {
			return;
		}

		PageImage pageImage = new PageImage(new HiDpiImageIcon(renderedImage, scale), scale, zoom,
				(long) renderedImage.getWidth() * renderedImage.getHeight() * 4);
		PageImage previousImage = renderedPageCache.put(pageIndex, pageImage);
		if (previousImage != null) {
			renderedPageCacheBytes -= previousImage.byteSize();
		}
		renderedPageCacheBytes += pageImage.byteSize();
		renderedPageOrder.put(pageIndex, ++renderedPageOrderCounter);
		pageMessages.remove(pageIndex);
		evictRenderedPages();
		pagesView.revalidate();
		pagesView.repaint();
		updatePageControls();
		fitPageToViewportWhenReady();
	}

	private void requestVisiblePages() {
		if (viewedDocument == null || viewedDocument.getNumberOfPages() == 0) {
			return;
		}

		Rectangle visibleArea = pageScrollPane.getViewport().getViewRect();
		int[] visiblePages = getVisiblePageRange(visibleArea);
		for (int pageIndex = visiblePages[0]; pageIndex <= visiblePages[1]; pageIndex++) {
			requestPageRender(pageIndex);
		}
		if (visiblePages[0] < 0) {
			requestPageRender(currentPage);
		}
		evictRenderedPages();
	}

	private void rerenderVisiblePages() {
		renderVersion.incrementAndGet();
		clearRenderState();
		pageMessages.clear();
		updatePageViewSizes();
		pagesView.revalidate();
		pagesView.repaint();
		requestPageRender(currentPage);
		SwingUtilities.invokeLater(this::requestVisiblePages);
	}

	private void updateCurrentPageFromViewport() {
		if (viewedDocument == null || viewedDocument.getNumberOfPages() == 0) {
			return;
		}

		Rectangle visibleArea = pageScrollPane.getViewport().getViewRect();
		int[] visiblePages = getVisiblePageRange(visibleArea);
		int firstVisiblePage = visiblePages[0];
		if (firstVisiblePage >= 0) {
			for (int pageIndex = visiblePages[0]; pageIndex <= visiblePages[1]; pageIndex++) {
				requestPageRender(pageIndex);
			}
		}
		if (firstVisiblePage >= 0) {
			currentPage = firstVisiblePage;
			updatePageControls();
		}
		evictRenderedPages();
	}

	private void clearRenderState() {
		renderingPages.clear();
		renderedPageCache.clear();
		renderedPageOrder.clear();
		renderedPageCacheBytes = 0;
		renderedPageOrderCounter = 0;
		pagesView.repaint();
	}

	private float calculateRenderDpi(int pageIndex, double scale, double zoom) {
		if (viewedDocument != null && pageIndex >= 0 && pageIndex < viewedDocument.getNumberOfPages()) {
			var page = viewedDocument.getPage(pageIndex);
			return calculateRenderDpi(page.getCropBox().getWidth(), page.getCropBox().getHeight(),
					page.getRotation(), page.getUserUnit(), scale, zoom);
		}
		return (float) Math.clamp(100 * scale * zoom, 24.0, 600.0);
	}

	static float calculateRenderDpi(double width, double height, int rotation, double scale, double zoom) {
		return calculateRenderDpi(width, height, rotation, 1, scale, zoom);
	}

	static float calculateRenderDpi(double width, double height, int rotation, double userUnit,
									 double scale, double zoom) {
		if (rotation == 90 || rotation == 270) {
			double temp = width;
			width = height;
			height = temp;
		}
		double dpi = Math.clamp(100 * scale * zoom, 24.0, 600.0);
		double maxDimension = Math.max(width, height) * userUnit;
		if (Double.isFinite(maxDimension) && maxDimension > 0) {
			dpi = Math.min(dpi, MAX_RENDER_DIMENSION * 72.0 / maxDimension);
		}
		return (float) dpi;
	}

	private void evictRenderedPages() {
		if (renderedPageCacheBytes <= MAX_RENDER_CACHE_BYTES) {
			return;
		}
		Rectangle visibleArea = pageScrollPane.getViewport().getViewRect();
		while (renderedPageCacheBytes > MAX_RENDER_CACHE_BYTES && !renderedPageCache.isEmpty()) {
			int candidate = findOldestCachedPage(visibleArea, true);
			if (candidate < 0) {
				candidate = findOldestCachedPage(visibleArea, false);
			}
			if (candidate < 0) {
				return;
			}
			PageImage removed = renderedPageCache.remove(candidate);
			renderedPageCacheBytes -= removed.byteSize();
			renderedPageOrder.remove(candidate);
			pageMessages.put(candidate, "Page " + (candidate + 1));
		}
		pagesView.repaint();
	}

	private int findOldestCachedPage(Rectangle visibleArea, boolean skipVisible) {
		int candidate = -1;
		long oldest = Long.MAX_VALUE;
		for (Integer pageIndex : renderedPageCache.keySet()) {
			if (skipVisible && (pageIndex == currentPage || isPageVisible(pageIndex, visibleArea))) {
				continue;
			}
			long order = renderedPageOrder.getOrDefault(pageIndex, Long.MIN_VALUE);
			if (order < oldest) {
				oldest = order;
				candidate = pageIndex;
			}
		}
		return candidate;
	}

	private boolean isPageVisible(int pageIndex, Rectangle visibleArea) {
		if (pageIndex < 0 || pageIndex + 1 >= pageTops.length) {
			return false;
		}
		return new Rectangle(0, pageTops[pageIndex], Math.max(1, pageCanvasWidth),
				Math.max(1, pageTops[pageIndex + 1] - pageTops[pageIndex])).intersects(visibleArea);
	}

	private void updatePageControls() {
		boolean hasSource = document != null && document.getNumberOfPages() > 0;
		boolean hasView = viewedDocument != null && viewedDocument.getNumberOfPages() > 0;
		if (!hasView) {
			pageNumber.setText(viewedDocument == null ? "No PDF loaded" : "No pages");
			pageNumberField.setText("");
			pageNumberField.setEnabled(false);
			previousButton.setEnabled(false);
			nextButton.setEnabled(false);
			zoomOutButton.setEnabled(false);
			zoomInButton.setEnabled(false);
			zoom100Button.setEnabled(false);
			zoomInMenuItem.setEnabled(false);
			zoomOutMenuItem.setEnabled(false);
			zoom100MenuItem.setEnabled(false);
			fitPageMenuItem.setEnabled(false);
			fitWidthMenuItem.setEnabled(false);
			fitPageButton.setEnabled(false);
			saveImposedButton.setEnabled(false);
			saveMenuItem.setEnabled(false);
			saveProjectMenuItem.setEnabled(sourcePath != null);
			printImposedButton.setEnabled(false);
			printImposedMenuItem.setEnabled(false);
			previewImposedButton.setEnabled(false);
			previewImposedMenuItem.setEnabled(false);
			previewImposedButton.setSelected(false);
			previewImposedMenuItem.setSelected(false);
			return;
		}

		pageNumberField.setEnabled(true);
		if (!pageNumberField.hasFocus()) {
			pageNumberField.setText(String.valueOf(currentPage + 1));
		}
		pageNumber.setText("of " + viewedDocument.getNumberOfPages());
		previousButton.setEnabled(currentPage > 0);
		nextButton.setEnabled(currentPage < viewedDocument.getNumberOfPages() - 1);
		zoomPercentage.setText(Math.round(zoomFactor * 100) + "%");
		zoomOutButton.setEnabled(zoomFactor > MIN_ZOOM);
		zoomInButton.setEnabled(zoomFactor < MAX_ZOOM);
		zoom100Button.setEnabled(zoomFactor != 1.0);
		fitPageButton.setEnabled(hasView);
		fitWidthButton.setEnabled(hasView);
		zoomOutMenuItem.setEnabled(zoomOutButton.isEnabled());
		zoomInMenuItem.setEnabled(zoomInButton.isEnabled());
		zoom100MenuItem.setEnabled(zoom100Button.isEnabled());
		fitPageMenuItem.setEnabled(fitPageButton.isEnabled());
		fitWidthMenuItem.setEnabled(fitWidthButton.isEnabled());
		boolean canSave = hasSource && !savingImposed;
		saveImposedButton.setEnabled(canSave);
		saveMenuItem.setEnabled(canSave);
		saveProjectMenuItem.setEnabled(sourcePath != null);
		printImposedButton.setEnabled(hasSource && !printingImposed);
		printImposedMenuItem.setEnabled(hasSource && !printingImposed);
		previewImposedButton.setEnabled(hasSource);
		previewImposedMenuItem.setEnabled(hasSource);
		boolean previewActive = previewDocument != null || generatingPreview;
		previewImposedButton.setSelected(previewActive);
		previewImposedMenuItem.setSelected(previewActive);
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
		double updatedZoom = Math.clamp(zoomFactor, MIN_ZOOM, MAX_ZOOM);
		if (this.zoomFactor == updatedZoom) {
			return;
		}

		this.zoomFactor = updatedZoom;
		if (viewedDocument != null) {
			int pageToKeepVisible = currentPage;
			rerenderVisiblePages();
			SwingUtilities.invokeLater(() -> showPage(pageToKeepVisible));
		}
	}

	private void fitPageToViewport() {
		PageImage pageImage = renderedPageCache.get(currentPage);
		if (viewedDocument == null || pageImage == null) {
			return;
		}

		Dimension viewportSize = pageScrollPane.getViewport().getExtentSize();
		Dimension insets = new Dimension(16, 24);
		int availableWidth = viewportSize.width - insets.width;
		int availableHeight = viewportSize.height - insets.height;
		if (availableWidth <= 0 || availableHeight <= 0) {
			return;
		}

		double widthScale = (double) availableWidth / pageImage.icon().getIconWidth();
		double heightScale = (double) availableHeight / pageImage.icon().getIconHeight();
		setZoomFactor(zoomFactor * Math.min(widthScale, heightScale));
	}

	private void fitWidthToViewport() {
		PageImage pageImage = renderedPageCache.get(currentPage);
		if (viewedDocument == null || pageImage == null) {
			return;
		}

		int availableWidth = pageScrollPane.getViewport().getExtentSize().width
				- 16;
		if (availableWidth <= 0) {
			return;
		}

		double widthScale = (double) availableWidth / pageImage.icon().getIconWidth();
		setZoomFactor(zoomFactor * widthScale);
	}

	private void fitPageToViewportWhenReady() {
		if (!fitToPagePending) {
			return;
		}
		if (!renderedPageCache.containsKey(currentPage)) {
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
		updatePageControls();
		PDDocument sourceDocument = document;
		try {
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
		} catch (RejectedExecutionException e) {
			savingImposed = false;
			updatePageControls();
			showError("Background processing is busy. Please try saving again shortly.");
		}
	}

	private void updatePageViewSizes() {
		if (viewedDocument == null) {
			pageTops = new int[0];
			pageCanvasWidth = 0;
			return;
		}

		int pageCount = viewedDocument.getNumberOfPages();
		pageTops = new int[pageCount + 1];
		pageCanvasWidth = 1;
		for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
			PageDisplaySize size = getPageDisplaySize(pageIndex);
			pageCanvasWidth = Math.max(pageCanvasWidth, size.width() + 16);
			long nextTop = (long) pageTops[pageIndex] + size.height() + 24L;
			pageTops[pageIndex + 1] = (int) Math.min(Integer.MAX_VALUE, nextTop);
		}
		pagesView.revalidate();
		pagesView.repaint();
	}

	private PageDisplaySize getPageDisplaySize(int pageIndex) {
		var page = viewedDocument.getPage(pageIndex);
		double width = page.getCropBox().getWidth() * page.getUserUnit();
		double height = page.getCropBox().getHeight() * page.getUserUnit();
		if (page.getRotation() == 90 || page.getRotation() == 270) {
			double temp = width;
			width = height;
			height = temp;
		}
		return new PageDisplaySize(toDisplayDimension(width), toDisplayDimension(height));
	}

	private int toDisplayDimension(double points) {
		double pixels = points * 100 / 72 * zoomFactor;
		if (Double.isNaN(pixels) || pixels <= 0) {
			return 1;
		}
		if (pixels >= Integer.MAX_VALUE - 32.0) {
			return Integer.MAX_VALUE - 32;
		}
		return Math.max(1, (int) Math.round(pixels));
	}

	private int getPageTop(int pageIndex) {
		if (pageIndex < 0 || pageIndex + 1 >= pageTops.length) {
			return 0;
		}
		return pageTops[pageIndex];
	}

	private int[] getVisiblePageRange(Rectangle visibleArea) {
		int pageCount = pageTops.length - 1;
		if (pageCount <= 0 || visibleArea == null || visibleArea.height <= 0) {
			return new int[] {-1, -1};
		}
		int top = Math.max(0, visibleArea.y);
		long requestedBottom = (long) visibleArea.y + visibleArea.height;
		int bottom = (int) Math.min(pageTops[pageCount], requestedBottom);
		if (bottom <= top) {
			return new int[] {-1, -1};
		}
		int low = 0;
		int high = pageCount;
		while (low < high) {
			int middle = (low + high) >>> 1;
			if (pageTops[middle + 1] <= top) {
				low = middle + 1;
			} else {
				high = middle;
			}
		}
		int first = low;
		int last = first - 1;
		while (last + 1 < pageCount && pageTops[last + 1] < bottom) {
			last++;
		}
		return first < pageCount && last >= first ? new int[] {first, last} : new int[] {-1, -1};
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
			renderVersion.incrementAndGet();
			previewRequestVersion.incrementAndGet();
			cancelPreviewTask();
			clearRenderState();
			PDDocument documentToClose;
			PDDocument previewToClose;
			documentLock.writeLock().lock();
			try {
				documentToClose = document;
				previewToClose = previewDocument;
				document = null;
				viewedDocument = null;
				renderer = null;
				viewedRenderer = null;
				previewDocument = null;
				previewRenderer = null;
			} finally {
				documentLock.writeLock().unlock();
			}
			renderExecutor.shutdown();
			try {
				if (!renderExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
					renderExecutor.shutdownNow();
					renderExecutor.awaitTermination(5, TimeUnit.SECONDS);
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				renderExecutor.shutdownNow();
			}
			if (renderExecutor.isTerminated()) {
				closeDocument(documentToClose);
				closeDocument(previewToClose);
			} else {
				deferDocumentClose(documentToClose);
				deferDocumentClose(previewToClose);
			}
		}
		super.dispose();
	}

	private void closeDocument(PDDocument documentToClose) {
		if (documentToClose == null) {
			return;
		}
		try {
			documentToClose.close();
		} catch (IOException e) {
			log.log(Level.WARNING, e.getMessage(), e);
		}
	}

	private record PageImage(HiDpiImageIcon icon, double scale, double zoom, long byteSize) {
		private boolean matches(double requestedScale, double requestedZoom) {
			return Double.compare(scale, requestedScale) == 0 && Double.compare(zoom, requestedZoom) == 0;
		}
	}

	private record PageDisplaySize(int width, int height) {
	}

	private final class PageCanvas extends JPanel implements Scrollable {
		@Override
		public Dimension getPreferredSize() {
			return new Dimension(pageCanvasWidth, pageTops == null || pageTops.length == 0
					? 1 : Math.max(1, pageTops[pageTops.length - 1]));
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
			if (viewedDocument == null || viewedDocument.getNumberOfPages() == 0) {
				paintCenteredMessage(graphics, pageMessages.get(-1), getWidth() / 2, Math.max(20, getHeight() / 2));
				return;
			}

			Rectangle clip = graphics.getClipBounds();
			int[] visiblePages = getVisiblePageRange(clip);
			for (int pageIndex = visiblePages[0]; pageIndex >= 0 && pageIndex <= visiblePages[1]; pageIndex++) {
				int pageTop = getPageTop(pageIndex);
				if (pageTop > Integer.MAX_VALUE - 32) {
					continue;
				}
				PageDisplaySize size = getPageDisplaySize(pageIndex);
				PageImage image = renderedPageCache.get(pageIndex);
				if (image != null) {
					int iconX = (getWidth() - size.width()) / 2 + 8
							+ (size.width() - image.icon().getIconWidth()) / 2;
					int iconY = pageTop + 8 + (size.height() - image.icon().getIconHeight()) / 2;
					image.icon().paintIcon(this, graphics, iconX, iconY);
				} else {
					String message = pageMessages.get(pageIndex);
					if (message != null) {
						paintCenteredMessage(graphics, message, getWidth() / 2,
								pageTop + 8 + size.height() / 2);
					}
				}
			}
		}

		private void paintCenteredMessage(Graphics graphics, String message, int centerX, int centerY) {
			if (message == null) {
				return;
			}
			FontMetrics metrics = graphics.getFontMetrics();
			graphics.setColor(getForeground());
			graphics.drawString(message, centerX - metrics.stringWidth(message) / 2,
					centerY + (metrics.getAscent() - metrics.getDescent()) / 2);
		}

		@Override
		public Dimension getPreferredScrollableViewportSize() {
			return new Dimension(850, 460);
		}

		@Override
		public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
			return orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
		}

		@Override
		public boolean getScrollableTracksViewportWidth() {
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight() {
			return false;
		}
	}

	private static class FoldingOrderDiagram extends JPanel {
		private final int pageCount;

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
			drawSide(g, 4, sideWidth, sideHeight, "Front", ImpositionLayout.getOneSheetFrontPageOrder(pageCount));
			drawSide(g, 4 + sideWidth + gap, sideWidth, sideHeight, "Back", ImpositionLayout.getOneSheetBackPageOrder(pageCount));
			g.dispose();
		}

		private void drawSide(Graphics2D g, int x, int width, int height, String side, int[] pageOrder) {
			g.setFont(getFont().deriveFont(Font.BOLD, 8f));
			FontMetrics headingMetrics = g.getFontMetrics();
			g.setColor(new Color(35, 65, 95));
			g.drawString(side, x + (width - headingMetrics.stringWidth(side)) / 2, 4 + headingMetrics.getAscent());

			int gridY = 4 + headingMetrics.getHeight() + 1;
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

	static class HiDpiImageIcon extends ImageIcon {
		private final int logicalWidth;
		private final int logicalHeight;

		HiDpiImageIcon(Image image, double scale) {
			super(image);
			logicalWidth = (int) Math.round(image.getWidth(null) / scale);
			logicalHeight = (int) Math.round(image.getHeight(null) / scale);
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
			var g2 = (Graphics2D) graphics.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
				g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.drawImage(getImage(), x, y, logicalWidth, logicalHeight, component);
			} finally {
				g2.dispose();
			}
		}
	}
}
