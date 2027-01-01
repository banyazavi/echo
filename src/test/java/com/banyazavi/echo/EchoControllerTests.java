package com.banyazavi.echo;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// On Kubernetes, Spring Boot rewrites requests from forwarded headers unless told not to
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = "spring.main.cloud-platform=kubernetes")
@Timeout(10)
class EchoControllerTests {

  private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
      .build();

  @Autowired
  private JsonMapper jsonMapper;

  @LocalServerPort
  private int port;

  @Test
  void hasExactlyTheDocumentedFields() throws Exception {
    JsonNode response = send(request("/"));

    assertThat(response.propertyNames()).containsExactly("method", "path", "query",
        "queryParameters", "protocol", "remoteAddress", "headers", "body");
    assertThat(response.get("body").propertyNames()).containsExactly("size", "encoding", "content");
    assertThat(response.get("method").asString()).isEqualTo("GET");
    assertThat(response.get("query").isNull()).isTrue();
    assertThat(response.get("queryParameters").isEmpty()).isTrue();
    assertThat(response.get("protocol").asString()).isEqualTo("HTTP/1.1");
    assertThat(response.get("remoteAddress").asString()).isEqualTo("127.0.0.1");
    assertBody(response, 0, "utf-8", "");
  }

  @Test
  void showsPathAndQueryAsReceived() throws Exception {
    JsonNode response = send(request("/a%20b/%2520?x=1&x=%26&%ED%95%9C=a+b&flag"));

    assertThat(response.get("path").asString()).isEqualTo("/a%20b/%2520");
    assertThat(response.get("query").asString()).isEqualTo("x=1&x=%26&%ED%95%9C=a+b&flag");
    assertThat(response.get("queryParameters").toString()).isEqualTo(
        "{\"x\":[\"1\",\"&\"],\"한\":[\"a b\"],\"flag\":[\"\"]}");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/a%2Fb", "/a%5Cb", "//a//b", "/a/../b", "/a;v=1/b", "/error"})
  void showsUnusualPaths(String path) throws Exception {
    assertThat(send(request(path)).get("path").asString()).isEqualTo(path);
  }

  @ParameterizedTest
  @ValueSource(strings = {"OPTIONS", "TRACE", "PROPFIND", "CUSTOM"})
  void showsUnusualMethods(String method) throws Exception {
    assertThat(send(request("/").method(method, BodyPublishers.noBody())).get("method").asString())
        .isEqualTo(method);
  }

  @Test
  void showsLargeHeaders() throws Exception {
    String value = "x".repeat(30_000);
    assertThat(send(request("/").header("X-Large", value)).at("/headers/X-Large/0").asString())
        .isEqualTo(value);
  }

  @Test
  void showsRepeatedAndForwardedHeaders() throws Exception {
    JsonNode response = send(request("/").header("X-Test", "1").header("X-Test", "2")
        .header("X-Forwarded-For", "203.0.113.7"));

    assertThat(response.at("/headers/X-Test").toString()).isEqualTo("[\"1\",\"2\"]");
    assertThat(response.at("/headers/X-Forwarded-For").toString()).isEqualTo("[\"203.0.113.7\"]");
    assertThat(response.get("remoteAddress").asString()).isEqualTo("127.0.0.1");
  }

  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
  void keepsFormFieldsInBody(String method) throws Exception {
    JsonNode response = send(request("/?q=1").header("Content-Type",
        "application/x-www-form-urlencoded").method(method, BodyPublishers.ofString("a=1&b=2")));

    assertThat(response.get("queryParameters").toString()).isEqualTo("{\"q\":[\"1\"]}");
    assertBody(response, 7, "utf-8", "a=1&b=2");
  }

  @Test
  void showsMultipartBodyAsReceived() throws Exception {
    String body = "--b\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n1\r\n--b--\r\n";

    JsonNode response = send(request("/").header("Content-Type", "multipart/form-data; boundary=b")
        .POST(BodyPublishers.ofString(body)));

    assertBody(response, body.length(), "utf-8", body);
  }

  @Test
  void encodesBinaryBodyAsBase64() throws Exception {
    byte[] body = {(byte) 0xff, 0, 1, (byte) 0x80};

    assertBody(post(BodyPublishers.ofByteArray(body)), 4, "base64",
        Base64.getEncoder().encodeToString(body));
  }

  @Test
  void cutsLargeBodyButReportsItsSize() throws Exception {
    // 3 bytes per character, so the limit falls inside a character
    JsonNode response = post(BodyPublishers.ofString("한".repeat(100_000)));

    assertBody(response, 300_000, "utf-8",
        "한".repeat(EchoController.MAX_BODY_CONTENT_BYTES / 3));
  }

  @ParameterizedTest
  @ValueSource(strings = {"text/plain", "image/*", "not a media type"})
  void ignoresAcceptHeader(String accept) throws Exception {
    assertThat(send(request("/").header("Accept", accept)).at("/headers/Accept/0").asString())
        .isEqualTo(accept);
  }

  @Test
  void returnsRequestedStatus() throws Exception {
    HttpResponse<String> unavailable = exchange(request("/a").header("X-Echo-Status", "503"));
    assertThat(unavailable.statusCode()).isEqualTo(503);
    assertThat(jsonMapper.readTree(unavailable.body()).get("path").asString()).isEqualTo("/a");

    HttpResponse<String> noContent = exchange(request("/").header("X-Echo-Status", "204"));
    assertThat(noContent.statusCode()).isEqualTo(204);
    assertThat(noContent.body()).isEmpty();
  }

  @Test
  void waitsForRequestedDelay() throws Exception {
    long start = System.nanoTime();
    send(request("/").header("X-Echo-Delay", "300ms"));
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofMillis(300),
        Duration.ofSeconds(5));
  }

  @ParameterizedTest
  @CsvSource({"X-Echo-Status, 100", "X-Echo-Status, 600", "X-Echo-Status, abc",
      "X-Echo-Delay, soon", "X-Echo-Delay, -1s", "X-Echo-Delay, 6m"})
  void rejectsInvalidInstruction(String header, String value) throws Exception {
    HttpResponse<String> response = exchange(request("/").header(header, value));
    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.body()).startsWith("{\"error\":\"" + header + " must be");
  }

  private static void assertBody(JsonNode response, long size, String encoding, String content) {
    assertThat(response.at("/body/size").asLong()).isEqualTo(size);
    assertThat(response.at("/body/encoding").asString()).isEqualTo(encoding);
    assertThat(response.at("/body/content").asString()).isEqualTo(content);
  }

  private JsonNode post(BodyPublisher body) throws Exception {
    return send(request("/").POST(body));
  }

  private JsonNode send(HttpRequest.Builder request) throws Exception {
    HttpResponse<String> response = exchange(request);
    assertThat(response.statusCode()).isEqualTo(200);
    return jsonMapper.readTree(response.body());
  }

  private HttpResponse<String> exchange(HttpRequest.Builder request) throws Exception {
    return client.send(request.build(), BodyHandlers.ofString());
  }

  private HttpRequest.Builder request(String uri) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + uri));
  }
}
