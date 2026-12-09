package com.example.pdfstamper.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import com.example.pdfstamper.error.GlobalExceptionHandler;
import com.example.pdfstamper.service.PdfStampService;
import com.example.pdfstamper.support.TestPdfFactory;

// Real service and real handler: covers the full exception-to-response translation.
@WebMvcTest(PdfStampController.class)
@Import({PdfStampService.class, GlobalExceptionHandler.class})
class PdfStampErrorHandlingTest {

    private static final String PATH = "/api/pdf/stamp";

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("empty file -> 400 with a clear message")
    void emptyFile() throws Exception {
        MockMultipartFile empty = new MockMultipartFile(
                "file", "empty.pdf", MediaType.APPLICATION_PDF_VALUE, new byte[0]);

        mockMvc.perform(multipart(PATH).file(empty).param("text", "Stamp"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value(containsString("empty")))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("invalid PDF -> 400 with a clear message")
    void invalidPdf() throws Exception {
        MockMultipartFile notAPdf = new MockMultipartFile(
                "file", "fake.pdf", MediaType.APPLICATION_PDF_VALUE,
                TestPdfFactory.bytesThatAreNotPdf());

        mockMvc.perform(multipart(PATH).file(notAPdf).param("text", "Stamp"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message")
                        .value("The file is not a valid PDF or is damaged."))
                .andExpect(jsonPath("$.message").value(not(containsString("offset"))))
                .andExpect(jsonPath("$.message").value(not(containsString("End-of-File"))));
    }

    @Test
    @DisplayName("truncated PDF -> 400")
    void truncatedPdf() throws Exception {
        MockMultipartFile truncated = new MockMultipartFile(
                "file", "broken.pdf", MediaType.APPLICATION_PDF_VALUE,
                TestPdfFactory.truncatedPdf());

        mockMvc.perform(multipart(PATH).file(truncated).param("text", "Stamp"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("blank text -> 400 with a clear message")
    void blankText() throws Exception {
        mockMvc.perform(multipart(PATH).file(validPdf()).param("text", "    "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("empty")));
    }

    @Test
    @DisplayName("unsupported characters -> 400 naming the character")
    void unsupportedCharacters() throws Exception {
        mockMvc.perform(multipart(PATH).file(validPdf()).param("text", "Stamp 日本語"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("Helvetica")))
                .andExpect(jsonPath("$.message").value(containsString("日")));
    }

    @Test
    @DisplayName("line break in the stamp -> 400")
    void lineBreakInTheStamp() throws Exception {
        mockMvc.perform(multipart(PATH).file(validPdf()).param("text", "line1\nline2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("line break")));
    }

    @Test
    @DisplayName("missing 'file' field -> 400 naming the field")
    void missingFileField() throws Exception {
        mockMvc.perform(multipart(PATH).param("text", "Stamp"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("file")));
    }

    @Test
    @DisplayName("missing 'text' field -> 400 naming the field")
    void missingTextField() throws Exception {
        mockMvc.perform(multipart(PATH).file(validPdf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("text")));
    }

    @Test
    @DisplayName("with Accept: application/pdf the error still arrives as 400 JSON, not 406")
    void errorWithAcceptApplicationPdf() throws Exception {
        MockMultipartFile notAPdf = new MockMultipartFile(
                "file", "fake.pdf", MediaType.APPLICATION_PDF_VALUE,
                TestPdfFactory.bytesThatAreNotPdf());

        mockMvc.perform(multipart(PATH)
                        .file(notAPdf)
                        .param("text", "Stamp")
                        .accept(MediaType.APPLICATION_PDF))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    @DisplayName("with a very restrictive Accept the error also arrives as JSON")
    void errorWithRestrictiveAccept() throws Exception {
        mockMvc.perform(multipart(PATH)
                        .file(validPdf())
                        .param("text", "   ")
                        .accept(MediaType.IMAGE_PNG))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("a non-multipart content type stays 415, it does not become 500")
    void unsupportedContentType() throws Exception {
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));
    }

    private static MockMultipartFile validPdf() throws Exception {
        return new MockMultipartFile("file", "document.pdf",
                MediaType.APPLICATION_PDF_VALUE, TestPdfFactory.pdfWithPages(1));
    }
}
