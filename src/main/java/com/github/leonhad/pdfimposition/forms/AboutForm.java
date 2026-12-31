package com.github.leonhad.pdfimposition.forms;

import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Font;
import java.awt.Component;
import java.awt.Frame;
import java.awt.GraphicsConfiguration;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;

import com.github.leonhad.pdfimposition.utils.Constants;

public class AboutForm extends JDialog {

    public AboutForm(Frame owner) {
        super(owner);
        setResizable(false);

        setTitle("About");

        BufferedImage appIcon = loadIcon("/images/icon.png");
        if (appIcon != null) {
            setIconImage(appIcon);
        }

        var panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        var image = new JLabel();
        boolean hidpi = displayScale(owner != null ? owner : this) > 1.0;
        BufferedImage aboutIcon = loadIcon(hidpi ? "/images/icon-128x128.png" : "/images/icon-64x64.png");
        if (aboutIcon != null) {
            // Use the pre-sized 64x64 / 128x128 assets at 64x64 logical size.
            image.setIcon(new MainForm.HiDpiImageIcon(aboutIcon, hidpi ? 2.0 : 1.0));
        }
        addCentered(panel, image, 0, false);

        var title = new JLabel(Constants.TITLE);
        title.setFont(new Font(title.getFont().getName(), Font.BOLD, title.getFont().getSize() * 2));
        addCentered(panel, title, 1, false);

        addCentered(panel, new JLabel("Version " + Constants.VERSION), 2, true);

        var hyperlink = new JLabel("https://github.com/leonhad/pdf-imposition");
        hyperlink.setForeground(Color.BLUE.darker());
        hyperlink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        hyperlink.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                try {
                    Desktop.getDesktop().browse(new URI("https://github.com/leonhad/pdf-imposition"));
                } catch (IOException | URISyntaxException e1) {
                    // Not used.
                }
            }
        });

        addCentered(panel, hyperlink, 3, false);

        addCentered(panel, new JLabel("Licence: MIT License"), 4, true);

        var okButton = new JButton("OK");
        okButton.addActionListener(e -> dispose());
        addCentered(panel, okButton, 5, true);

        okButton.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    dispose();
                }
            }
        });

        this.setContentPane(panel);
        setVisible(true);
        pack();

        setLocationRelativeTo(owner);
    }

    private static double displayScale(Component component) {
        GraphicsConfiguration gc = component != null ? component.getGraphicsConfiguration() : null;
        double scale = gc != null ? gc.getDefaultTransform().getScaleX() : 1.0;
        // On macOS Retina the scaling applies to the off-screen buffer, so the
        // graphics configuration transform may still report 1.0.
        Object macScale = Toolkit.getDefaultToolkit().getDesktopProperty("apple.awt.contentScaleFactor");
        if (macScale instanceof Number) {
            scale = Math.max(scale, ((Number) macScale).doubleValue());
        }
        return scale;
    }

    private static BufferedImage loadIcon(String path) {
        try {
            return ImageIO.read(MainForm.class.getResource(path));
        } catch (IOException e) {
            return null;
        }
    }

    private static void addCentered(JPanel panel, Component component, int row, boolean gapBelow) {
        var constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = row;
        constraints.anchor = GridBagConstraints.CENTER;
        constraints.insets = new Insets(0, 0, gapBelow ? 10 : 0, 0);
        panel.add(component, constraints);
    }
}
