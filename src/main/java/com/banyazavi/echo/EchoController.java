package com.banyazavi.echo;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EchoController {

  private static final Logger logger = LoggerFactory.getLogger(EchoController.class);

  /** Only this much of the body is echoed; the reported size is always the full one. */
  static final int MAX_BODY_CONTENT_BYTES = 64 * 1024;

  private static final String STATUS_HEADER = "X-Echo-Status";
  private static final String DELAY_HEADER = "X-Echo-Delay";
  private static final Duration MAX_DELAY = Duration.ofMinutes(5);

  @Value("${access.logging.enabled}")
  private boolean loggingEnabled;

  public record EchoResponse(String method, String path, String query,
                             Map<String, List<String>> queryParameters, String protocol,
                             String remoteAddress, Map<String, List<String>> headers, Body body) {

  }

  public record Body(long size, String encoding, String content) {

  }

  @RequestMapping("/**")
  public ResponseEntity<Object> echo(HttpServletRequest request)
      throws IOException, InterruptedException {
    String path = request.getRequestURI();
    String query = request.getQueryString();
    Body body = readBody(request.getInputStream());

    if (loggingEnabled) {
      logger.info("{} {}, Content {} bytes, from {}", request.getMethod(),
          query != null ? path + "?" + query : path, body.size(), extractClientIp(request));
    }

    HttpStatusCode status;
    Duration delay;
    try {
      status = parseStatus(request.getHeader(STATUS_HEADER));
      delay = parseDelay(request.getHeader(DELAY_HEADER));
    } catch (IllegalArgumentException ex) {
      return json(HttpStatus.BAD_REQUEST, Map.of("error", ex.getMessage()));
    }
    Thread.sleep(delay);

    return json(status, new EchoResponse(request.getMethod(), path, query, parseQuery(query),
        request.getProtocol(), request.getRemoteAddr(), readHeaders(request), body));
  }

  // An explicit content type skips negotiation, so that no Accept header can lead to a 406
  private static ResponseEntity<Object> json(HttpStatusCode status, Object body) {
    return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
  }

  private static HttpStatusCode parseStatus(String value) {
    if (value == null) {
      return HttpStatus.OK;
    }
    if (!value.matches("[2-5]\\d\\d")) {
      throw new IllegalArgumentException(STATUS_HEADER + " must be between 200 and 599");
    }
    return HttpStatusCode.valueOf(Integer.parseInt(value));
  }

  private static Duration parseDelay(String value) {
    if (value == null) {
      return Duration.ZERO;
    }
    Duration delay;
    try {
      delay = DurationStyle.SIMPLE.parse(value, ChronoUnit.SECONDS);
    } catch (IllegalArgumentException ex) {
      delay = null;
    }
    if (delay == null || delay.isNegative() || delay.compareTo(MAX_DELAY) > 0) {
      throw new IllegalArgumentException(
          DELAY_HEADER + " must be a duration such as 500ms or 3s, up to 5m");
    }
    return delay;
  }

  private static Map<String, List<String>> readHeaders(HttpServletRequest request) {
    Map<String, List<String>> headers = new LinkedHashMap<>();
    for (String name : Collections.list(request.getHeaderNames())) {
      headers.put(name, Collections.list(request.getHeaders(name)));
    }
    return headers;
  }

  // Not request.getParameterMap(): it mixes in form fields and consumes the body to get them
  private static Map<String, List<String>> parseQuery(String query) {
    Map<String, List<String>> parameters = new LinkedHashMap<>();
    if (query == null) {
      return parameters;
    }
    for (String pair : query.split("&")) {
      if (!pair.isEmpty()) {
        String[] parts = pair.split("=", 2);
        parameters.computeIfAbsent(decode(parts[0]), key -> new ArrayList<>())
            .add(parts.length > 1 ? decode(parts[1]) : "");
      }
    }
    return parameters;
  }

  private static String decode(String value) {
    try {
      return URLDecoder.decode(value, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException ex) {
      return value; // Malformed escape: show it as received
    }
  }

  private static Body readBody(InputStream input) throws IOException {
    byte[] bytes = input.readNBytes(MAX_BODY_CONTENT_BYTES);
    long omitted = input.transferTo(OutputStream.nullOutputStream());

    // Unlike new String(...), a decoder reports invalid input. When the body is cut, endOfInput is
    // false so that a character split at the end is dropped instead of being taken for binary.
    CharBuffer text = CharBuffer.allocate(bytes.length);
    boolean binary = StandardCharsets.UTF_8.newDecoder()
        .decode(ByteBuffer.wrap(bytes), text, omitted == 0).isError();

    return new Body(bytes.length + omitted, binary ? "base64" : "utf-8",
        binary ? Base64.getEncoder().encodeToString(bytes) : text.flip().toString());
  }

  private String extractClientIp(HttpServletRequest request) {
    String ip;
    String header = request.getHeader("X-Forwarded-For");
    if (header != null && !header.isEmpty()) {
      ip = header.split(",")[0].trim();
    } else {
      ip = request.getRemoteAddr();
    }
    return ip;
  }
}
