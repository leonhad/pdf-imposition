package com.github.leonhad.pdfimposition.forms;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.event.MouseWheelEvent;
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

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.SwingConstants;
import javax.swing.WindowConstants;

import lombok.extern.java.Log;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import com.github.leonhad.pdfimposition.PdfImposer;

@Log
public class MainForm extends JFrame {

	private static final double MIN_ZOOM = 0.25;
	private static final double MAX_ZOOM = 4.0;

	private final JPanel pagesView = new JPanel();
	private final JScrollPane pageScrollPane = new JScrollPane(pagesView);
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
	private final JButton saveTwoUpButton = new JButton("Save 2-up PDF");

	private int currentPage;
	private double zoomFactor = 1.0;
	private volatile int renderVersion;
	private volatile boolean disposed;
	private boolean savingTwoUp;
	private Path sourcePath;
	private PDDocument document;
	private PDFRenderer renderer;

	public MainForm(String[] args) {
		setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

		setTitle("PDF Imposition");
		setLayout(new BorderLayout());
		addPropertyChangeListener("graphicsConfiguration", event -> {
			if (document != null && !pageViews.isEmpty()) {
				rerenderVisiblePages();
			}
		});

		pagesView.setLayout(new BoxLayout(pagesView, BoxLayout.Y_AXIS));
		pageScrollPane.setPreferredSize(new Dimension(800, 700));
		pageScrollPane.getViewport().addMouseWheelListener(this::handleZoomWheel);
		pageScrollPane.getViewport().addChangeListener(event -> updateCurrentPageFromViewport());
		add(pageScrollPane, BorderLayout.CENTER);

		JPanel navigation = new JPanel(new FlowLayout());
		previousButton.addActionListener(event -> showPage(currentPage - 1));
		nextButton.addActionListener(event -> showPage(currentPage + 1));
		previousButton.setEnabled(false);
		nextButton.setEnabled(false);
		zoomOutButton.setEnabled(false);
		zoomInButton.setEnabled(false);
		fitPageButton.setEnabled(false);
		saveTwoUpButton.setEnabled(false);
		zoomOutButton.setToolTipText("Zoom out");
		zoomInButton.setToolTipText("Zoom in");
		zoomOutButton.addActionListener(event -> setZoomFactor(zoomFactor - 0.25));
		zoomInButton.addActionListener(event -> setZoomFactor(zoomFactor + 0.25));
		fitPageButton.addActionListener(event -> fitPageToViewport());
		saveTwoUpButton.addActionListener(event -> chooseTwoUpOutput());
		navigation.add(previousButton);
		navigation.add(pageNumber);
		navigation.add(nextButton);
		navigation.add(fitPageButton);
		navigation.add(saveTwoUpButton);
		navigation.add(zoomOutButton);
		navigation.add(zoomPercentage);
		navigation.add(zoomInButton);
		add(navigation, BorderLayout.SOUTH);

		if (args == null || args.length == 0 || args[0].isBlank()) {
			showError("Please provide the path to a PDF file.");
			return;
		}

		try {
			sourcePath = Path.of(args[0]).toAbsolutePath().normalize();
			document = Loader.loadPDF(new RandomAccessReadBufferedFile(args[0]));
			renderer = new PDFRenderer(document);
			if (document.getNumberOfPages() == 0) {
				pagesView.add(new JLabel("The PDF has no pages", SwingConstants.CENTER));
				pageNumber.setText("No pages");
			} else {
				createPageViews();
				showPage(0);
				requestPageRender(0);
			}

			setLocationRelativeTo(null);
		} catch (Exception e) {
			log.log(Level.SEVERE, e.getMessage(), e);
			showError(e.getMessage());
		}

		setMinimumSize(new Dimension(300, 400));
		pack();
		setLocationRelativeTo(null);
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
			return;
		}

		pageNumber.setText("Page " + (currentPage + 1) + " of " + document.getNumberOfPages());
		previousButton.setEnabled(currentPage > 0);
		nextButton.setEnabled(currentPage < document.getNumberOfPages() - 1);
		zoomPercentage.setText(Math.round(zoomFactor * 100) + "%");
		zoomOutButton.setEnabled(zoomFactor > MIN_ZOOM);
		zoomInButton.setEnabled(zoomFactor < MAX_ZOOM);
		fitPageButton.setEnabled(!pageViews.isEmpty());
		saveTwoUpButton.setEnabled(!pageViews.isEmpty() && !savingTwoUp);
	}

	private void handleZoomWheel(MouseWheelEvent event) {
		if (event.isControlDown()) {
			setZoomFactor(zoomFactor + (event.getWheelRotation() < 0 ? 0.25 : -0.25));
			event.consume();
		}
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

	private void chooseTwoUpOutput() {
		JFileChooser chooser = new JFileChooser();
		String sourceName = sourcePath.getFileName().toString();
		int extensionIndex = sourceName.lastIndexOf('.');
		if (extensionIndex > 0) {
			sourceName = sourceName.substring(0, extensionIndex);
		}
		chooser.setSelectedFile(sourcePath.resolveSibling(sourceName + "-2-up.pdf").toFile());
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

		saveTwoUpPdf(outputFile);
	}

	private void saveTwoUpPdf(File outputFile) {
		savingTwoUp = true;
		saveTwoUpButton.setText("Saving...");
		updatePageControls();
		PDDocument sourceDocument = document;
		renderExecutor.execute(() -> {
			Exception failure = null;
			try (PDDocument imposedDocument = PdfImposer.createTwoUpDocument(sourceDocument)) {
				imposedDocument.save(outputFile);
			} catch (Exception e) {
				failure = e;
			}

			Exception saveFailure = failure;
			SwingUtilities.invokeLater(() -> {
				savingTwoUp = false;
				saveTwoUpButton.setText("Save 2-up PDF");
				updatePageControls();
				if (disposed) {
					return;
				}
				if (saveFailure != null) {
					log.log(Level.SEVERE, saveFailure.getMessage(), saveFailure);
					showError(saveFailure.getMessage());
				} else {
					JOptionPane.showMessageDialog(this, "Saved 2-up PDF to " + outputFile,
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
				renderExecutor.execute(() -> {
					try {
						documentToClose.close();
					} catch (IOException e) {
						log.log(Level.WARNING, e.getMessage(), e);
					}
				});
				renderExecutor.shutdown();
			} else {
				renderExecutor.shutdownNow();
			}
		}
		super.dispose();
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
