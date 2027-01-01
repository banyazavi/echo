# echo
An HTTP server that answers every request with a description of it, built with Spring Boot

Useful for checking what a request looks like after it has passed through a proxy.

## Running

### Docker

```bash
docker run -d --name echo -p 8080:8080 banyazavi/echo
```

```bash
curl localhost:8080/health    # {"groups":["liveness","readiness"],"status":"UP"}
docker logs -f echo           # Follow the logs
docker rm -f echo             # Stop and remove
```

The image has a health check, so `docker ps` shows whether the server is `healthy`.

### Docker Compose

```yaml
services:
  echo:
    image: banyazavi/echo
    ports:
      - "8080:8080"
    environment:
      ACCESS_LOGGING_ENABLED: "true"
    restart: unless-stopped
```

Save it as `compose.yaml`, then:

```bash
docker compose up -d
curl localhost:8080/hello
docker compose down
```

### Building the image

```bash
docker build -t banyazavi/echo .
```

## Response

```bash
curl 'localhost:8080/a%20b?x=1&x=2' -H 'Content-Type: application/json' -d '{"k":1}'
```

```json
{
  "method": "POST",
  "path": "/a%20b",
  "query": "x=1&x=2",
  "queryParameters": { "x": ["1", "2"] },
  "protocol": "HTTP/1.1",
  "remoteAddress": "172.17.0.1",
  "headers": {
    "Host": ["localhost:8080"],
    "User-Agent": ["curl/8.18.0"],
    "Accept": ["*/*"],
    "Content-Type": ["application/json"],
    "Content-Length": ["7"]
  },
  "body": { "size": 7, "encoding": "utf-8", "content": "{\"k\":1}" }
}
```

- `path` and `query` are not decoded. `query` is `null` when there is none.
- `body.content` holds the first 64 KiB, as `base64` when it is not valid UTF-8. `body.size` is
  always the full size.
- `GET /health` is a health check and is not echoed.
- Requests that cannot be echoed get an HTML error page: `400` when malformed or when the headers
  exceed 64 KiB, `414` when the URL does, and `408` when the body stops arriving for 20 seconds.

All headers are echoed, including `Authorization` and `Cookie`.

## Simulating failures

| Request header | Description |
|---|---|
| `X-Echo-Status` | Status to answer with, from `200` to `599` |
| `X-Echo-Delay` | Time to wait before answering, such as `500ms` or `3s`, up to `5m` |

Invalid values are answered with `400` and a JSON body that contains an `error` message.

## Configuration

| Variable | Default | Description |
|---|---|---|
| `ACCESS_LOGGING_ENABLED` | `false` | Log every request. |
| `SERVER_PORT` | `8080` | Port to listen on. |

With a read-only file system (`docker run --read-only`), a writable `/tmp` is needed: add
`--tmpfs /tmp`.

## Development

Requires JDK 25.

```bash
./gradlew build
```

## License

[MIT](LICENSE)
