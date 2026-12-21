# How clicks are counted

A click is a `GET` request for a working short link from a visitor that does not identify itself as a
bot. Search crawlers and link previews are still redirected.

**Release note:** click numbers can drop from the release date on, because bots are no longer counted.
Clicks stored earlier are unchanged, so do not compare periods across that date.

A visitor without a `User-Agent` header counts as a person. Bots that pretend to be a browser are not
detected.
