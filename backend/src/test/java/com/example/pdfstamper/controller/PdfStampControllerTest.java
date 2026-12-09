package com.example.pdfstamper.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.example.pdfstamper.service.PdfStampService;
import com.example.pdfstamper.support.TestPdfFactory;

// The real service is imported rather than mocked, so the whole path is exercised.
@WebMvcTest(PdfStampController.class)
@Import(PdfStampService.class)
class PdfStampControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("POST /api/pdf/stamp returns the stamped PDF as a download")
    void returnsTheStampedPdfAsADownload() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "document.pdf", MediaType.APPLICATION_PDF_VALUE,
                TestPdfFactory.pdfWithPages(3));
        String stamp = "Stamped on 2026-12-08";

        MvcResult result = mockMvc.perform(multipart("/api/pdf/stamp")
                        .file(file)
                        .param("text", stamp))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"stamped-document.pdf\""))
                .andReturn();

        byte[] returned = result.getResponse().getContentAsByteArray();
        assertThat(returned).isNotEmpty();

        try (PDDocument document = Loader.loadPDF(returned)) {
            assertThat(document.getNumberOfPages()).isEqualTo(3);

            for (int page = 1; page <= 3; page++) {
                String text = extractTextFrom(document, page);
                assertThat(text)
                        .as("stamp on page %d", page)
                        .contains(stamp);
                assertThat(text)
                        .as("original content of page %d", page)
                        .contains(TestPdfFactory.originalContentOfPage(page));
            }
        }
    }

    @Test
    @DisplayName("the Content-Length header matches the actual body size")
    void declaresTheCorrectContentLength() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "report.pdf", MediaType.APPLICATION_PDF_VALUE,
                TestPdfFactory.pdfWithPages(1));

        MvcResult result = mockMvc.perform(multipart("/api/pdf/stamp")
                        .file(file)
                        .param("text", "Controlled copy"))
                .andExpect(status().isOk())
                .andReturn();

        int declared = Integer.parseInt(result.getResponse().getHeader("Content-Length"));
        assertThat(declared).isEqualTo(result.getResponse().getContentAsByteArray().length);
    }

    @Test
    @DisplayName("sanitizes the received filename: no paths and no quotes")
    void sanitizesTheReceivedFilename() throws Exception {
        MockMultipartFile malicious = new MockMultipartFile(
                "file", "../../etc/pa\"ss wd.pdf", MediaType.APPLICATION_PDF_VALUE,
                TestPdfFactory.pdfWithPages(1));

        String disposition = mockMvc.perform(multipart("/api/pdf/stamp")
                        .file(malicious)
                        .param("text", "Stamp"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getHeader("Content-Disposition");

        assertThat(disposition)
                .startsWith("attachment;")
                .doesNotContain("..")
                .doesNotContain("/")
                .doesNotContain("\\")
                .endsWith(".pdf\"");
    }

    @Test
    @DisplayName("falls back to a default name when the client sends no filename")
    void usesADefaultFilenameWhenNoneIsSent() throws Exception {
        MockMultipartFile unnamed = new MockMultipartFile(
                "file", "", MediaType.APPLICATION_PDF_VALUE, TestPdfFactory.pdfWithPages(1));

        mockMvc.perform(multipart("/api/pdf/stamp")
                        .file(unnamed)
                        .param("text", "Stamp"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"stamped.pdf\""));
    }

    private static String extractTextFrom(PDDocument document, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(document);
    }
}
