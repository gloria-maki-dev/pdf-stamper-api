package com.example.pdfstamper.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.example.pdfstamper.error.GlobalExceptionHandler;
import com.example.pdfstamper.service.PdfStampService;
import com.example.pdfstamper.support.TestPdfFactory;

// The service is mocked: the real one has no honest way to raise an unforeseen failure.
@WebMvcTest(PdfStampController.class)
@Import(GlobalExceptionHandler.class)
class PdfStampInternalErrorTest {

    private static final String INTERNAL_DETAIL =
            "NullPointerException in com.example.internal.Secret.line42";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PdfStampService pdfStampService;

    @Test
    @DisplayName("an unexpected failure returns 500 without leaking internal details")
    void unexpectedFailureReturns500WithoutDetails() throws Exception {
        given(pdfStampService.stamp(any(), any()))
                .willThrow(new IllegalStateException(INTERNAL_DETAIL));

        MockMultipartFile file = new MockMultipartFile(
                "file", "document.pdf", MediaType.APPLICATION_PDF_VALUE,
                TestPdfFactory.pdfWithPages(1));

        String body = mockMvc.perform(multipart("/api/pdf/stamp")
                        .file(file)
                        .param("text", "Stamp"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.error").value("Internal Server Error"))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.timestamp").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body)
                .doesNotContain(INTERNAL_DETAIL)
                .doesNotContain("IllegalStateException")
                .doesNotContain("com.example")
                .doesNotContain("at java.");
    }
}
