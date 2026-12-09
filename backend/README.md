# PDF Stamper

A small Spring Boot service with a single endpoint: it takes a PDF and a
line of text, writes that text at the bottom of **every** page, and returns
the modified PDF as a download. The original page content is preserved.

Built with Java 17, Spring Boot 3.5.16 and Apache PDFBox 3.0.8. No
database, no persistence, no extra layers.

---

## Requirements

| | |
|---|---|
| JDK | **17** (tested with Temurin 17.0.8.1) |
| Maven | not required — the Maven Wrapper is included |

The build **enforces JDK 17** through `maven-enforcer-plugin` and fails fast
with a clear message otherwise, instead of producing a confusing error
later on.

> **If `mvn` on your `PATH` runs on a different JDK**, point `JAVA_HOME` at
> a JDK 17 before building. On macOS with Homebrew Maven this is common,
> because Maven picks up the newest installed JDK when `JAVA_HOME` is unset:
>
> ```bash
> export JAVA_HOME=$(/usr/libexec/java_home -v 17)
> ```

---

## Quick start

```bash
# run the test suite
./mvnw test

# build the executable jar
./mvnw clean package

# run it
java -jar target/pdf-stamper-0.0.1-SNAPSHOT.jar

# or run without packaging
./mvnw spring-boot:run
```

The service listens on <http://localhost:8080>.

---

## API

### `POST /api/pdf/stamp`

Stamps `text` at the bottom centre of every page of `file`.

**Request** — `multipart/form-data`

| Field | Type | Required | Description |
|---|---|---|---|
| `file` | file | yes | The source PDF |
| `text` | text | yes | The stamp text. One line, Latin characters only |

**Successful response** — `200 OK`

| Header | Value |
|---|---|
| `Content-Type` | `application/pdf` |
| `Content-Disposition` | `attachment; filename="stamped-<original name>.pdf"` |
| `Content-Length` | size of the returned PDF |
| `Cache-Control` | `no-store` |

The body is the stamped PDF.

---

## Examples

### Stamp a PDF and save the result

```bash
curl -X POST http://localhost:8080/api/pdf/stamp \
  -F "file=@document.pdf" \
  -F "text=Stamped by Gloria - 2026-12-08" \
  -o stamped.pdf
```

### Let curl use the filename the server suggests

```bash
curl -X POST http://localhost:8080/api/pdf/stamp \
  -F "file=@document.pdf" \
  -F "text=CONFIDENTIAL" \
  -OJ
# writes stamped-document.pdf
```

### Inspect the response headers

```bash
curl -X POST http://localhost:8080/api/pdf/stamp \
  -F "file=@document.pdf" \
  -F "text=Draft" \
  -o stamped.pdf -D -
```

### See an error response

```bash
curl -X POST http://localhost:8080/api/pdf/stamp \
  -F "file=@document.pdf" \
  -F "text=   "
```

```json
{
  "timestamp": "2026-12-08T14:17:00.406896Z",
  "status": 400,
  "error": "Bad Request",
  "message": "The stamp text cannot be empty or contain only whitespace."
}
```

---

## Error responses

Every error — ours and the ones Spring raises — comes back with the **same
JSON shape** and `Content-Type: application/json`:

```json
{
  "timestamp": "<ISO-8601 instant>",
  "status": 400,
  "error": "Bad Request",
  "message": "<human-readable description>"
}
```

| Situation | Status | `message` |
|---|---|---|
| Empty file | `400` | `The file sent in the 'file' field is empty.` |
| Not a PDF, or a damaged/truncated one | `400` | `The file is not a valid PDF or is damaged.` |
| Encrypted PDF without the password | `400` | same as above |
| Blank stamp text | `400` | `The stamp text cannot be empty or contain only whitespace.` |
| Stamp text with line breaks | `400` | `The stamp text cannot contain line breaks.` |
| Stamp text with unrepresentable characters | `400` | `The stamp text contains characters that the Helvetica font (WinAnsi encoding) cannot represent: '日' (U+65E5), ... Use Latin characters only.` |
| `file` field missing | `400` | `Missing required field 'file' in the multipart form.` |
| `text` field missing | `400` | `Missing required field 'text' in the multipart form.` |
| Malformed multipart body | `400` | `The request is not a valid multipart/form-data form.` |
| Upload above the size limit | `413` | `Maximum upload size exceeded` |
| Wrong `Content-Type` | `415` | `Content-Type '...' is not supported.` |
| Wrong HTTP method | `405` | `Method '...' is not supported.` |
| Unexpected internal failure | `500` | `Internal error while processing the request. ...` |

**A `400` does not expose parser internals either.** When PDFBox rejects a
document it reports exactly what it choked on, for example
`Error: End-of-File, expected line at offset 13`. That detail is attached to
the exception as its cause and written to the server log, but it is left out
of the response: it would disclose which library the service uses and how it
failed, without helping the caller, whose file is simply unusable either way.
Two assertions pin this down.

**A `500` never exposes internals.** The full exception and its stack trace
go to the server log; the client receives only the generic message above.
There is a test that actively asserts the response body contains neither
the exception message, nor class names, nor a stack trace.

**Errors reach you even with a restrictive `Accept` header.** A client
sending `Accept: application/pdf` still receives the JSON error rather than
a `406 Not Acceptable`. The endpoint deliberately does not declare
`produces`, and the error handler sets `Content-Type: application/json`
explicitly, which makes Spring skip content negotiation.

---

## Upload size limit

Configured in `src/main/resources/application.yaml`:

```yaml
spring:
  servlet:
    multipart:
      max-file-size: 10MB      # per file
      max-request-size: 10MB   # whole request: file + text fields
server:
  tomcat:
    max-swallow-size: -1
```

Tomcat enforces these limits **while it parses the request body**, before
any application code runs, so an oversized upload is never read into the
heap. Exceeding a limit raises `MaxUploadSizeExceededException`, which the
global handler turns into `413 Payload Too Large` with the usual JSON body.

`max-swallow-size: -1` is what makes that 413 actually reach the client.
Once Tomcat rejects an upload it stops processing it, but the client is
normally still sending the rest of the body; Tomcat keeps reading and
discarding ("swallowing") that remainder so the connection stays usable for
the response. The default caps this at 2 MB, and `-1` removes the cap.
Measured: with `server.tomcat.max-swallow-size=1KB`, an oversized upload of
a few megabytes fails with `java.io.IOException: Broken pipe` and **no HTTP
status at all** instead of a 413.

To change the limit, edit `application.yaml`.
`MultipartConfigurationTest` asserts the shipped values, so a careless edit
will not pass unnoticed.

---

## Temporary files and data retention

**Uploads do touch the disk, and that is Spring/Tomcat's doing, not ours.**
Spring Boot ships `spring.servlet.multipart.file-size-threshold=0B`, which
means the servlet container streams every file part into a temporary file
from the first byte rather than buffering it in memory.

Measured on this project: pointing
`spring.servlet.multipart.location` at a watched directory and uploading a
9 MB file, two temporary files appear while the request is in flight —

```
upload_6b627fbe_1b7b_49e2_8464_661df1185b37_00000000.tmp
upload_6b627fbe_1b7b_49e2_8464_661df1185b37_00000001.tmp
```

— one per multipart part, and the directory is **empty again as soon as the
request completes**. Tomcat deletes them when it recycles the request.

What this application guarantees is narrower and more precise:

- It **keeps no permanent copy** of any uploaded or produced PDF. There is
  no upload directory, no database, no cache, no logging of file contents.
- It never writes a file of its own. Stamping happens on a `byte[]` in
  memory and the result is streamed straight into the HTTP response.
- Every `PDDocument` and `PDPageContentStream` is closed through
  try-with-resources, including when stamping fails halfway. Two tests
  assert the close happens on both the success and the failure path.
- The temporary files the container creates are managed and removed by the
  container, within the lifetime of a single request.

### About `Cache-Control: no-store`

The success response carries `Cache-Control: no-store`. This instructs
**HTTP caches** — proxies, CDNs and the browser's own cache — not to store
a copy of the response.

It is not a restriction on the user: it does not prevent, and is not meant
to prevent, downloading the PDF or saving it anywhere. Delivering the file
to the user is the whole point of the endpoint.

---

## Project structure

```
src/main/java/com/example/pdfstamper/
├── PdfStamperApplication.java          # entry point
├── controller/
│   └── PdfStampController.java         # HTTP only: multipart in, download out
├── service/
│   └── PdfStampService.java            # all PDFBox logic; byte[] in, byte[] out
└── error/
    ├── InvalidPdfException.java        # domain exception -> 400
    ├── InvalidStampTextException.java  # domain exception -> 400
    ├── ApiError.java                   # the single JSON error body
    └── GlobalExceptionHandler.java     # @RestControllerAdvice

src/main/resources/
└── application.yaml                    # port and upload limits

src/test/java/com/example/pdfstamper/
├── MultipartConfigurationTest.java     # asserts the shipped limits
├── UploadSizeLimitTest.java            # real server: the 413
├── controller/
│   ├── PdfStampControllerTest.java     # happy path through MockMvc
│   ├── PdfStampErrorHandlingTest.java  # every 4xx path
│   └── PdfStampInternalErrorTest.java  # the 500 leaks nothing
├── service/
│   └── PdfStampServiceTest.java        # the stamping logic
└── support/
    └── TestPdfFactory.java             # builds real PDFs in memory
```

Three production classes plus error handling. The service knows nothing
about HTTP, so it is unit-testable without Spring; the controller knows
nothing about PDFBox.

---

## Design notes

**`AppendMode.APPEND` is why the original content survives.** A PDF page
does not have "one" content stream, it has a list of them. Appending adds a
new stream at the end of that list and leaves the existing ones untouched,
so preserving the original content is a property of using the right mode
rather than something the code has to work at.

**`resetContext = true`** wraps the drawing in the `q`/`Q` operators, which
save and restore the graphics state. Without it we would inherit whatever
colour, transform or clipping path the original content left behind, and
could contaminate it in turn.

**The stamp is positioned from `page.getCropBox()`**, the visible area of
each page, not from a hard-coded A4 size. Documents whose pages differ in
size get the stamp in the right place on each one.

**The font is built per request, not shared.** A `PDFont` is registered in
the resources of the document being stamped; reusing one instance across
documents and concurrent requests would mix their internal structures.

**Unsupported characters are rejected, never silently replaced.** Helvetica
is a Standard-14 font limited to the WinAnsi (CP1252) encoding. The text is
checked code point by code point before the PDF is even opened, and the
`400` names every offending character with its Unicode code point. Accents,
`ñ`, `€`, `©` and an em dash are all inside WinAnsi and work fine; CJK,
emoji and similar do not.

**The download filename is sanitized.** `MultipartFile.getOriginalFilename()`
is client-controlled input. Copied verbatim into `Content-Disposition` it
could reflect path components (`../../etc/passwd`), break the header with a
quote, or inject headers with a line break. Only the base name survives,
filtered through an allow list of `[A-Za-z0-9._-]`, with `.pdf` enforced.

**Validation lives in exactly one place.** The stamp-text rules belong to
the service and are not duplicated in the controller. The controller makes
one transport-level check of its own (`file.isEmpty()`).

**The error handler extends `ResponseEntityExceptionHandler` on purpose.**
That base class already handles every standard Spring MVC exception with
the correct status. A bare `@ExceptionHandler(Exception.class)` would
intercept those too and turn a `415` or a `413` into a `500`; the advice
runs before Spring's own `DefaultHandlerExceptionResolver`. Inheriting keeps
the statuses right, and all we override is the response body.

---

## Tests

```bash
./mvnw test
```

40 tests, all green:

| Class | Tests | Scope |
|---|---|---|
| `PdfStampServiceTest` | 18 | stamping logic, without Spring |
| `PdfStampErrorHandlingTest` | 11 | every 4xx path and its JSON body |
| `PdfStampControllerTest` | 4 | happy path, headers, filename handling |
| `UploadSizeLimitTest` | 4 | the 413, on a real servlet container |
| `MultipartConfigurationTest` | 2 | the limits the app actually ships |
| `PdfStampInternalErrorTest` | 1 | the 500 leaks nothing |

What the suite actually verifies, rather than merely exercises:

- The stamp is present on **all three** pages of a multi-page document, and
  each page still contains its original text, extracted page by page with
  `PDFTextStripper`.
- The returned bytes **open as a PDF** — `Loader.loadPDF` on the response
  body would throw otherwise — and the page count is unchanged.
- The stamp really sits at the **foot** of the page: the test subclasses
  `PDFTextStripper` to read the `TextPosition` coordinates and asserts the
  text falls within the bottom 10% of the page.
- Empty files, non-PDF bytes, truncated PDFs, blank text (6 parameterised
  cases), line breaks and unrepresentable characters are all rejected with
  `400`.
- `PDDocument` is closed on the success path **and** when stamping throws
  halfway, verified with a Mockito spy.
- The input `byte[]` is not mutated.

`UploadSizeLimitTest` needs `webEnvironment = RANDOM_PORT` rather than
MockMvc: multipart size limits are enforced by Tomcat while it parses a
real request body, and MockMvc never parses one, so it cannot trigger them
at all.

---

## Known limitations

- **Rotated pages.** The stamp is drawn in unrotated page coordinates, so on
  a page with `/Rotate 90` it appears sideways. Handling rotation was out of
  scope for this exercise.
- **Latin characters only.** Fixed to Helvetica / WinAnsi (see above).
  Supporting other scripts means embedding a TrueType font with
  `PDType0Font`, which also enlarges the output file.
- **One line of text.** Line breaks are rejected rather than laid out.
- **Processing is in-memory**, bounded by the 10 MB upload limit. A much
  larger limit would need PDFBox's scratch-file mode instead.
- **No authentication and no rate limiting.** This is an exercise, not a
  public service.
