package com.example.pdfstamper.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Service;

import com.example.pdfstamper.error.InvalidPdfException;
import com.example.pdfstamper.error.InvalidStampTextException;

@Service
public class PdfStampService {

    private static final float FONT_SIZE = 10f;

    private static final float BOTTOM_MARGIN = 24f;

    private static final int MAX_CHARACTERS_IN_MESSAGE = 5;

    // Parser detail is logged as the exception cause, never returned to the client.
    private static final String INVALID_PDF_MESSAGE =
            "The file is not a valid PDF or is damaged.";

    public byte[] stamp(byte[] pdfContent, String text) {
        // A PDFont is registered in the document being stamped, so it cannot be shared.
        PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

        String validatedText = validateText(text, font);

        if (pdfContent == null || pdfContent.length == 0) {
            throw new InvalidPdfException("The uploaded PDF is empty.");
        }

        try (PDDocument document = Loader.loadPDF(pdfContent);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            for (PDPage page : document.getPages()) {
                stampPage(document, page, validatedText, font);
            }

            document.save(output);
            return output.toByteArray();

        } catch (IOException e) {
            // PDFBox reports not-a-PDF, truncated and encrypted-without-password alike.
            throw new InvalidPdfException(INVALID_PDF_MESSAGE, e);
        }
    }

    private void stampPage(PDDocument document, PDPage page, String text, PDFont font)
            throws IOException {

        // CropBox rather than a fixed size, for pages of differing dimensions.
        PDRectangle area = page.getCropBox();

        float textWidth = font.getStringWidth(text) / 1000f * FONT_SIZE;
        float x = area.getLowerLeftX() + (area.getWidth() - textWidth) / 2f;
        float y = area.getLowerLeftY() + BOTTOM_MARGIN;

        // APPEND adds a content stream instead of replacing the page's, preserving the original.
        // resetContext wraps it in q/Q so graphics state is neither inherited nor leaked.
        try (PDPageContentStream content = new PDPageContentStream(
                document, page, PDPageContentStream.AppendMode.APPEND, true, true)) {

            content.beginText();
            content.setFont(font, FONT_SIZE);
            content.setNonStrokingColor(0f, 0f, 0f);
            content.newLineAtOffset(x, y);
            content.showText(text);
            content.endText();
        }
    }

    private String validateText(String text, PDFont font) {
        if (text == null || text.isBlank()) {
            throw new InvalidStampTextException(
                    "The stamp text cannot be empty or contain only whitespace.");
        }

        if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            throw new InvalidStampTextException(
                    "The stamp text cannot contain line breaks.");
        }

        Set<String> unsupported = unsupportedCharacters(text, font);
        if (!unsupported.isEmpty()) {
            throw new InvalidStampTextException(
                    "The stamp text contains characters that the Helvetica font "
                            + "(WinAnsi encoding) cannot represent: "
                            + summarize(unsupported)
                            + ". Use Latin characters only.");
        }

        return text;
    }

    private Set<String> unsupportedCharacters(String text, PDFont font) {
        Set<String> unsupported = new LinkedHashSet<>();

        text.codePoints().forEach(codePoint -> {
            String character = new String(Character.toChars(codePoint));
            try {
                // Throws when the character is absent from the encoding.
                font.getStringWidth(character);
            } catch (IllegalArgumentException | IOException e) {
                unsupported.add(character);
            }
        });

        return unsupported;
    }

    private String summarize(Set<String> unsupported) {
        String listed = unsupported.stream()
                .limit(MAX_CHARACTERS_IN_MESSAGE)
                .map(character -> String.format("'%s' (U+%04X)", character, character.codePointAt(0)))
                .collect(Collectors.joining(", "));

        int remaining = unsupported.size() - MAX_CHARACTERS_IN_MESSAGE;
        return remaining > 0 ? listed + " and " + remaining + " more" : listed;
    }
}
