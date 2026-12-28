package com.github.leonhad.pdfimposition.forms;

import java.util.logging.Level;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.WindowConstants;

import lombok.extern.java.Log;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;

@Log
public class MainForm extends JFrame {

	public MainForm(String[] args) {
		setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);

		setTitle("PDF Imposition");
		setSize(400, 600);
		setLocationRelativeTo(null);

		try (PDDocument document = Loader.loadPDF(new RandomAccessReadBufferedFile(args[0]))) {
			for (PDPage page : document.getPages()) {
				System.out.println(page.getUserUnit());
			}
		} catch (Exception e) {
			log.log(Level.SEVERE, e.getMessage(), e);
			JOptionPane.showMessageDialog(this, e.getMessage(), getTitle(), JOptionPane.ERROR_MESSAGE);
		}
	}
}
