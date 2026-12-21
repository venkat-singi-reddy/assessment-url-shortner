# Default lifetime of links

A link created without `expiresAt` now expires after 90 days. The date is part of the response and can
be edited or cleared like any other expiry date.

Set `app.default-lifetime`, for example to `365d`, to change the default. Existing links are unchanged.
