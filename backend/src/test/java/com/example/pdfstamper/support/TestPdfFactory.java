package com.example.pdfstamper.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

public final class TestPdfFactory {

    public static String originalContentOfPage(int n) {
        return "Original content of page " + n;
    }

    private TestPdfFactory() {
    }

    public static byte[] pdfWithPages(int pages) throws IOException {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            for (int i = 1; i <= pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);

                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(72, 700);
                    content.showText(originalContentOfPage(i));
                    content.endText();
                }
            }

            document.save(output);
            return output.toByteArray();
        }
    }

    public static byte[] bytesThatAreNotPdf() {
        return "This is not a PDF, it is plain text.".getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] truncatedPdf() throws IOException {
        byte[] complete = pdfWithPages(1);
        byte[] cut = new byte[complete.length / 3];
        System.arraycopy(complete, 0, cut, 0, cut.length);
        return cut;
    }
}
