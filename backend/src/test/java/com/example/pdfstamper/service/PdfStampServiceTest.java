package com.example.pdfstamper.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import com.example.pdfstamper.error.InvalidPdfException;
import com.example.pdfstamper.error.InvalidStampTextException;
import com.example.pdfstamper.support.TestPdfFactory;

class PdfStampServiceTest {

    private final PdfStampService service = new PdfStampService();

    @Test
    @DisplayName("stamps EVERY page and preserves the original content of each one")
    void stampsEveryPageAndPreservesTheContent() throws IOException {
        byte[] original = TestPdfFactory.pdfWithPages(3);
        String stamp = "Stamped by Gloria - 2026";

        byte[] stamped = service.stamp(original, stamp);

        // loadPDF would throw if the result were corrupt.
        try (PDDocument document = Loader.loadPDF(stamped)) {
            assertThat(document.getNumberOfPages())
                    .as("stamping must not add or lose pages")
                    .isEqualTo(3);

            for (int page = 1; page <= 3; page++) {
                String pageText = extractTextFrom(document, page);

                assertThat(pageText)
                        .as("the stamp must be on page %d", page)
                        .contains(stamp);

                assertThat(pageText)
                        .as("the original content of page %d must be preserved", page)
                        .contains(TestPdfFactory.originalContentOfPage(page));
            }
        }
    }

    @Test
    @DisplayName("works with a single-page PDF as well")
    void stampsASinglePagePdf() throws IOException {
        byte[] stamped = service.stamp(TestPdfFactory.pdfWithPages(1), "Confidential");

        try (PDDocument document = Loader.loadPDF(stamped)) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            assertThat(extractTextFrom(document, 1)).contains("Confidential");
        }
    }

    @Test
    @DisplayName("the input PDF is left untouched: stamping returns new bytes")
    void doesNotMutateTheInputBytes() throws IOException {
        byte[] original = TestPdfFactory.pdfWithPages(2);
        byte[] backup = original.clone();

        service.stamp(original, "Stamp");

        assertThat(original)
                .as("the input array must not be mutated")
                .isEqualTo(backup);
    }

    @Test
    @DisplayName("rejects bytes that are not a PDF, without echoing parser internals")
    void rejectsBytesThatAreNotPdf() {
        assertThatThrownBy(() -> service.stamp(TestPdfFactory.bytesThatAreNotPdf(), "Stamp"))
                .isInstanceOf(InvalidPdfException.class)
                .hasMessage("The file is not a valid PDF or is damaged.")
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("rejects a truncated PDF")
    void rejectsTruncatedPdf() throws IOException {
        byte[] broken = TestPdfFactory.truncatedPdf();

        assertThatThrownBy(() -> service.stamp(broken, "Stamp"))
                .isInstanceOf(InvalidPdfException.class);
    }

    @Test
    @DisplayName("rejects empty content")
    void rejectsEmptyContent() {
        assertThatThrownBy(() -> service.stamp(new byte[0], "Stamp"))
                .isInstanceOf(InvalidPdfException.class);
    }

    @ParameterizedTest(name = "blank text: [{0}]")
    @NullSource
    @ValueSource(strings = {"", " ", "      ", "\t", "\t  \t"})
    @DisplayName("rejects null, empty or whitespace-only text")
    void rejectsBlankText(String blankText) throws IOException {
        byte[] pdf = TestPdfFactory.pdfWithPages(1);

        assertThatThrownBy(() -> service.stamp(pdf, blankText))
                .isInstanceOf(InvalidStampTextException.class)
                .hasMessageContaining("empty");
    }

    @Test
    @DisplayName("rejects characters Helvetica cannot represent, without substituting them")
    void rejectsCharactersHelveticaCannotRepresent() throws IOException {
        byte[] pdf = TestPdfFactory.pdfWithPages(1);

        assertThatThrownBy(() -> service.stamp(pdf, "Stamp 日本語"))
                .isInstanceOf(InvalidStampTextException.class)
                .hasMessageContaining("Helvetica")
                .hasMessageContaining("日");
    }

    @Test
    @DisplayName("accepts accents and symbols that ARE in the WinAnsi encoding")
    void acceptsAccentsAndSymbolsFromWinAnsi() throws IOException {
        String stamp = "Reviewed — 50 € © Zoë Ångström";

        byte[] stamped = service.stamp(TestPdfFactory.pdfWithPages(1), stamp);

        try (PDDocument document = Loader.loadPDF(stamped)) {
            assertThat(extractTextFrom(document, 1)).contains(stamp);
        }
    }

    @Test
    @DisplayName("rejects line breaks in the stamp")
    void rejectsLineBreaks() throws IOException {
        byte[] pdf = TestPdfFactory.pdfWithPages(1);

        assertThatThrownBy(() -> service.stamp(pdf, "First line\nSecond line"))
                .isInstanceOf(InvalidStampTextException.class)
                .hasMessageContaining("line break");
    }

    @Test
    @DisplayName("the stamp is drawn at the FOOT of the page, not just anywhere")
    void stampIsDrawnAtTheFootOfThePage() throws IOException {
        String stamp = "Footer stamp";

        byte[] stamped = service.stamp(TestPdfFactory.pdfWithPages(2), stamp);

        try (PDDocument document = Loader.loadPDF(stamped)) {
            float pageHeight = document.getPage(0).getCropBox().getHeight();

            for (int page = 1; page <= 2; page++) {
                float distanceFromTop = textDistanceFromTop(document, page, stamp);

                assertThat(distanceFromTop)
                        .as("the stamp on page %d must fall in the bottom 10%% "
                                + "(page height: %.0f pt)", page, pageHeight)
                        .isGreaterThan(pageHeight * 0.9f);
            }
        }
    }

    @Test
    @DisplayName("closes the PDDocument on success")
    void closesTheDocumentOnSuccess() throws IOException {
        byte[] pdf = TestPdfFactory.pdfWithPages(2);
        // Built before the static mock is active, or this call would be intercepted too.
        PDDocument spy = spy(Loader.loadPDF(pdf));

        try (MockedStatic<Loader> loader = mockStatic(Loader.class)) {
            loader.when(() -> Loader.loadPDF(any(byte[].class))).thenReturn(spy);

            service.stamp(pdf, "Stamp");
        }

        verify(spy).close();
    }

    @Test
    @DisplayName("closes the PDDocument even when stamping fails halfway")
    void closesTheDocumentWhenStampingFails() throws IOException {
        byte[] pdf = TestPdfFactory.pdfWithPages(2);
        PDDocument spy = spy(Loader.loadPDF(pdf));
        doThrow(new IllegalStateException("simulated failure")).when(spy).getPages();

        try (MockedStatic<Loader> loader = mockStatic(Loader.class)) {
            loader.when(() -> Loader.loadPDF(any(byte[].class))).thenReturn(spy);

            assertThatThrownBy(() -> service.stamp(pdf, "Stamp"))
                    .isInstanceOf(IllegalStateException.class);
        }

        verify(spy).close();
    }

    private static String extractTextFrom(PDDocument document, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(document);
    }

    // A larger value means lower on the page.
    private static float textDistanceFromTop(PDDocument document, int page, String fragment)
            throws IOException {

        PositionCapturer capturer = new PositionCapturer(fragment);
        capturer.setStartPage(page);
        capturer.setEndPage(page);
        capturer.getText(document);

        return capturer.distanceFromTop()
                .orElseThrow(() -> new AssertionError(
                        "'" + fragment + "' was not found on page " + page));
    }

    // PDFTextStripper exposes coordinates only through writeString, hence the subclass.
    private static final class PositionCapturer extends PDFTextStripper {

        private final String fragment;
        private Float distanceFromTop;

        PositionCapturer(String fragment) throws IOException {
            this.fragment = fragment;
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) throws IOException {
            if (distanceFromTop == null && text.contains(fragment) && !positions.isEmpty()) {
                // getYDirAdj: origin at the top-left corner, already corrected for rotation.
                distanceFromTop = positions.get(0).getYDirAdj();
            }
            super.writeString(text, positions);
        }

        Optional<Float> distanceFromTop() {
            return Optional.ofNullable(distanceFromTop);
        }
    }
}
