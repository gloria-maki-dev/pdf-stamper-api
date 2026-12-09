package com.example.pdfstamper.controller;

import java.io.IOException;
import java.util.Locale;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.example.pdfstamper.error.InvalidPdfException;
import com.example.pdfstamper.service.PdfStampService;

@RestController
@RequestMapping("/api/pdf")
public class PdfStampController {

    private static final String DEFAULT_FILENAME = "stamped.pdf";

    private static final String PREFIX = "stamped-";

    private final PdfStampService pdfStampService;

    public PdfStampController(PdfStampService pdfStampService) {
        this.pdfStampService = pdfStampService;
    }

    // produces is left undeclared: pinning application/pdf would turn the JSON error into
    // a 406 for clients sending Accept: application/pdf.
    @PostMapping(path = "/stamp", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<byte[]> stamp(
            @RequestPart("file") MultipartFile file,
            @RequestParam("text") String text) throws IOException {

        if (file.isEmpty()) {
            throw new InvalidPdfException("The file sent in the 'file' field is empty.");
        }

        byte[] stampedPdf = pdfStampService.stamp(file.getBytes(), text);

        ContentDisposition download = ContentDisposition.attachment()
                .filename(outputFilename(file.getOriginalFilename()))
                .build();

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(stampedPdf.length)
                .header("Content-Disposition", download.toString())
                // Keeps the PDF out of HTTP caches; it does not restrict the downloaded file.
                .cacheControl(CacheControl.noStore())
                .body(stampedPdf);
    }

    // The client-supplied filename is untrusted: it could carry path components, or break
    // the Content-Disposition header with a quote or a line break.
    private String outputFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return DEFAULT_FILENAME;
        }

        String base = originalFilename.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1);

        String sanitized = base.replaceAll("[^A-Za-z0-9._-]", "_");

        // Guards against names that reduce to "", "." or ".."
        sanitized = sanitized.replaceAll("^[._]+", "");
        if (sanitized.isBlank()) {
            return DEFAULT_FILENAME;
        }

        if (!sanitized.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            sanitized = sanitized + ".pdf";
        }

        return PREFIX + sanitized;
    }
}
