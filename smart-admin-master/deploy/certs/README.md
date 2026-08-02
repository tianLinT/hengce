# HTTPS certificate files

Place the production certificate files here on the server only:

- `fullchain.pem`: certificate plus intermediate certificate chain
- `private.key`: matching private key

The certificate must cover both `hengce.cloud` and `www.hengce.cloud`. These
files are ignored by Git and must never be included in a release package or
shared with other people.
