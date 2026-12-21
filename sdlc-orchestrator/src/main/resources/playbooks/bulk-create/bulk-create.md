# Shorten many URLs at once

`POST /api/v1/links/bulk` takes 1 to 50 URLs:

```json
{"urls": ["https://example.com/a", "ftp://example.com/b"]}
```

The answer is `200 OK` with one result per URL, in the same order. Check every `error`, because valid
URLs are stored even when others are refused:

```json
[
  {"url": "https://example.com/a", "shortUrl": "http://localhost:8080/Ab3dE9x", "error": null},
  {"url": "ftp://example.com/b", "shortUrl": null, "error": "must start with http:// or https://"}
]
```

Sending the same request again creates new links.
