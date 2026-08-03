# HTTPS certificates

The production server expects these files in `/opt/hengce-quant/deploy/certs`:

- `fullchain.pem`: server certificate followed by intermediate certificates
- `private.key`: matching private key

Never commit certificate or private-key files to Git.
