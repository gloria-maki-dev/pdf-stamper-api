package com.example.pdfstamper;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.util.unit.DataSize;

// No property overrides here, so a careless edit to application.yaml cannot go unnoticed.
@SpringBootTest
class MultipartConfigurationTest {

    @Autowired
    private MultipartProperties multipartProperties;

    @Autowired
    private ServerProperties serverProperties;

    @Test
    @DisplayName("the shipped upload limit is 10 MB per file and per request")
    void shippedUploadLimitIsTenMegabytes() {
        assertThat(multipartProperties.getMaxFileSize()).isEqualTo(DataSize.ofMegabytes(10));
        assertThat(multipartProperties.getMaxRequestSize()).isEqualTo(DataSize.ofMegabytes(10));
    }

    @Test
    @DisplayName("Tomcat is configured to swallow the whole aborted upload")
    void tomcatSwallowsTheAbortedUpload() {
        // -1 means no limit, which is what lets the 413 reach the client.
        assertThat(serverProperties.getTomcat().getMaxSwallowSize())
                .isNotNull()
                .satisfies(size -> assertThat(size.toBytes()).isEqualTo(-1L));
    }
}
