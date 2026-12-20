# LANChat multi-network relay

An optional, single-tenant TCP relay using validated TLS. It does not retain conversations or locations. The Android Admin app must be online. Users connect with a distinct invite key; the admin key is never shared. The existing LAN protocol still works when configured for local mode.

1. Provision a public DNS hostname and a trusted TLS certificate (full chain + private key).
2. On the server set `LANCHAT_TENANT`, `LANCHAT_ADMIN_KEY`, `LANCHAT_INVITE_KEY` (two distinct high-entropy random URL-safe keys, at least 24 characters), `LANCHAT_CERT`, `LANCHAT_KEY` and optionally `LANCHAT_PORT` (default 39443).
3. Run `python3 relay.py` with a process supervisor. Open only the TLS relay port. Do not expose the admin app's plaintext LAN port to the Internet.
4. Configure the admin app using the hostname, port, tenant and admin key. Configure each user using the same hostname, port, tenant and invite key.
5. Android validates the certificate and hostname. No global discovery or location harvesting is performed. Network group names are optional labels supplied by members, not router SSIDs.

Not end-to-end encryption: the relay and admin endpoint process forwarded connections. The relay requires separate deployment; this repository does not provision a public domain or certificate. Rotate the invite key if disclosed.
