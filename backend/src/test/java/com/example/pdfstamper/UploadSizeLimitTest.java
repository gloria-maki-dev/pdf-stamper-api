package com.example.pdfstamper;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import com.example.pdfstamper.support.TestPdfFactory;

// Needs a real container: Tomcat enforces multipart limits while parsing the body, which
// MockMvc never does. Limits are lowered here; MultipartConfigurationTest asserts the real ones.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.servlet.multipart.max-file-size=8KB",
                "spring.servlet.multipart.max-request-size=16KB"
        })
class UploadSizeLimitTest {

    private static final String PATH = "/api/pdf/stamp";

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    @DisplayName("a file above the limit is rejected with HTTP 413 and a JSON body")
    void rejectsFileAboveTheLimit() {
        byte[] tooBig = new byte[64 * 1024];

        ResponseEntity<String> response = post(tooBig, "big.pdf", "Stamp");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(response.getHeaders().getContentType())
                .isNotNull()
                .satisfies(type -> assertThat(type.isCompatibleWith(MediaType.APPLICATION_JSON)).isTrue());
        assertThat(response.getBody())
                .contains("\"status\":413")
                .contains("\"message\"");
    }

    @Test
    @DisplayName("a multi-megabyte body receives the 413 instead of a dropped connection")
    void rejectsVeryLargeBodyWithoutDroppingTheConnection() {
        // Measured: this body passes Tomcat's 2MB swallow default, but forcing
        // max-swallow-size=1KB makes it fail with "Broken pipe" and no HTTP status.
        byte[] hugeBody = new byte[3 * 1024 * 1024];

        ResponseEntity<String> response = post(hugeBody, "huge.pdf", "Stamp");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(response.getBody()).contains("\"status\":413");
    }

    @Test
    @DisplayName("a total request above max-request-size is rejected with HTTP 413")
    void rejectsRequestAboveTheTotalLimit() {
        // The file stays under max-file-size; the text field pushes the request over the total.
        byte[] smallFile = new byte[4 * 1024];
        String hugeText = "x".repeat(32 * 1024);

        ResponseEntity<String> response = post(smallFile, "small.pdf", hugeText);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
    }

    @Test
    @DisplayName("a file under the limit is still processed normally")
    void acceptsFileUnderTheLimit() throws Exception {
        byte[] smallPdf = TestPdfFactory.pdfWithPages(1);

        ResponseEntity<byte[]> response = restTemplate.postForEntity(
                PATH, request(smallPdf, "small.pdf", "Stamp"), byte[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(response.getBody()).isNotEmpty();
    }

    private ResponseEntity<String> post(byte[] content, String filename, String text) {
        return restTemplate.postForEntity(PATH, request(content, filename, text), String.class);
    }

    private HttpEntity<MultiValueMap<String, Object>> request(
            byte[] content, String filename, String text) {

        // Without a filename the part is sent as a plain field rather than a file.
        ByteArrayResource filePart = new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        };

        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", filePart);
        form.add("text", text);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        return new HttpEntity<>(form, headers);
    }
}
