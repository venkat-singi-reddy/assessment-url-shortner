# Block list for destinations

Set `app.blocked-hosts` (or the environment variable `APP_BLOCKED_HOSTS`) to a comma-separated list and
restart:

```
APP_BLOCKED_HOSTS=evil.example,phish.example
```

A host on the list also blocks its subdomains. New links and edits to it are refused. Existing links to
it stop redirecting but are kept, so removing the host from the list restores them.

The service does not follow redirects, so a blocked site behind another shortener is not recognized.
