package com.github.leonhad.pdfimposition.forms;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.logging.Level;

import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.WindowConstants;

import lombok.extern.java.Log;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;

@Log
public class MainForm extends JFrame {

	private static final double MIN_ZOOM = 0.25;
	private static final double MAX_ZOOM = 4.0;

	private final JLabel pageView = new JLabel("Open a PDF file to view pages", SwingConstants.CENTER);
	private final JScrollPane pageScrollPane = new JScrollPane(pageView);
	private final JLabel pageNumber = new JLabel("No PDF loaded");
	private final JLabel zoomPercentage = new JLabel("100%");
	private final JButton previousButton = new JButton("Previous");
	private final JButton nextButton = new JButton("Next");
	private final JButton zoomOutButton = new JButton("-");
	private final JButton zoomInButton = new JButton("+");
	private final JButton fitPageButton = new JButton("Fit page");

	private int currentPage;
	private double zoomFactor = 1.0;
	private PDDocument document;
	private PDFRenderer renderer;

	public MainForm(String[] args) {
		setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

		setTitle("PDF Imposition");
		setLayout(new BorderLayout());
		addPropertyChangeListener("graphicsConfiguration", event -> {
			if (document != null) {
				showPage(currentPage);
			}
		});

		pageView.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		pageView.addMouseWheelListener(this::handleZoomWheel);
		pageScrollPane.getViewport().addMouseWheelListener(this::handleZoomWheel);
		pageScrollPane.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
			@Override
			public void componentResized(java.awt.event.ComponentEvent event) {
				resizePageViewToContentHeight();
			}
		});
		add(pageScrollPane, BorderLayout.CENTER);

		JPanel navigation = new JPanel(new FlowLayout());
		previousButton.addActionListener(event -> showPage(currentPage - 1));
		nextButton.addActionListener(event -> showPage(currentPage + 1));
		previousButton.setEnabled(false);
		nextButton.setEnabled(false);
		zoomOutButton.setEnabled(false);
		zoomInButton.setEnabled(false);
		fitPageButton.setEnabled(false);
		zoomOutButton.setToolTipText("Zoom out");
		zoomInButton.setToolTipText("Zoom in");
		zoomOutButton.addActionListener(event -> setZoomFactor(zoomFactor - 0.25));
		zoomInButton.addActionListener(event -> setZoomFactor(zoomFactor + 0.25));
		fitPageButton.addActionListener(event -> fitPageToViewport());
		navigation.add(previousButton);
		navigation.add(pageNumber);
		navigation.add(nextButton);
		navigation.add(fitPageButton);
		navigation.add(zoomOutButton);
		navigation.add(zoomPercentage);
		navigation.add(zoomInButton);
		add(navigation, BorderLayout.SOUTH);

		if (args == null || args.length == 0 || args[0].isBlank()) {
			showError("Please provide the path to a PDF file.");
			return;
		}

		try {
			document = Loader.loadPDF(new RandomAccessReadBufferedFile(args[0]));
			renderer = new PDFRenderer(document);
			if (document.getNumberOfPages() == 0) {
				pageView.setText("The PDF has no pages");
				pageNumber.setText("No pages");
			} else {
				showPage(0);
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
		if (document == null || pageIndex < 0 || pageIndex >= document.getNumberOfPages()) {
			return;
		}

		try {
			double scale = getDisplayScale();
			BufferedImage image = renderer.renderImageWithDPI(pageIndex, (float) (100 * scale * zoomFactor));
			pageView.setIcon(new HiDpiImageIcon(image, scale));
			pageView.setText(null);
			resizePageViewToContentHeight();
			zoomPercentage.setText(Math.round(zoomFactor * 100) + "%");
			zoomOutButton.setEnabled(zoomFactor > MIN_ZOOM);
			zoomInButton.setEnabled(zoomFactor < MAX_ZOOM);
			fitPageButton.setEnabled(true);
			currentPage = pageIndex;
			pageNumber.setText("Page " + (currentPage + 1) + " of " + document.getNumberOfPages());
			previousButton.setEnabled(currentPage > 0);
			nextButton.setEnabled(currentPage < document.getNumberOfPages() - 1);
		} catch (IOException e) {
			log.log(Level.SEVERE, e.getMessage(), e);
			showError(e.getMessage());
		}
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
			showPage(currentPage);
		}
	}

	private void fitPageToViewport() {
		if (pageView.getIcon() == null) {
			return;
		}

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

	private void resizePageViewToContentHeight() {
		if (pageView.getIcon() == null) {
			return;
		}

		Dimension viewportSize = pageScrollPane.getViewport().getExtentSize();
		Dimension insets = new Dimension(pageView.getInsets().left + pageView.getInsets().right,
				pageView.getInsets().top + pageView.getInsets().bottom);
		Dimension preferredSize = new Dimension(Math.max(pageView.getIcon().getIconWidth() + insets.width,
				viewportSize.width),
				Math.max(pageView.getIcon().getIconHeight() + insets.height, viewportSize.height));
		if (!preferredSize.equals(pageView.getPreferredSize())) {
			pageView.setPreferredSize(preferredSize);
			pageView.revalidate();
		}
	}

	private double getDisplayScale() {
		AffineTransform transform = getGraphicsConfiguration().getDefaultTransform();
		return Math.max(1.0, Math.max(transform.getScaleX(), transform.getScaleY()));
	}

	private void showError(String message) {
		JOptionPane.showMessageDialog(this, message, getTitle(), JOptionPane.ERROR_MESSAGE);
	}

	@Override
	public void dispose() {
		if (document != null) {
			try {
				document.close();
			} catch (IOException e) {
				log.log(Level.WARNING, e.getMessage(), e);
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
