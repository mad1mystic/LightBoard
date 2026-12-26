# MysticLight ClipSync: security details (Stage 3 only)

Companion to `CLIPSYNC_SPEC.md`. Read it only when you reach Stage 3. The working rules in the main spec section 0 apply here too (no new dependencies, no logging of keys or clip text, report unverified items honestly). Where the two files overlap on framing and message types, the main spec wins.

Purpose: `Identity` (device keys) and `Channel` (handshake plus protected frames) as described in main spec section 4.

## A. Wire encryption (framing and message types: main spec section 4 wins)

Frame = `u32 big-endian length` + payload. Max payload 131072 bytes; reject larger BEFORE allocating.

Handshake frames are plain. After the handshake every frame payload is `AES-256-GCM(ciphertext||tag)`:
- separate key per direction (a2b, b2a)
- nonce = 4 zero bytes || u64 big-endian counter, starting at 0, strictly +1 per frame
- receiver rejects any counter that is not exactly the expected next value and closes the session
- AAD = the 4-byte length

Inner plaintext = `type(1) || body`:
- `0x01 CLIP`: id(8 random) || ts(8, ms) || UTF-8 text (rest of the frame; max 100,000 bytes)
- `0x02 ACK`: id(8)

Primitives: SHA-256, HMAC-SHA256, AES-GCM, ECDH P-256 (`KeyPairGenerator` "EC" with secp256r1, `KeyAgreement` "ECDH"), ECDSA P-256 (`SHA256withECDSA`), `SecureRandom`. HKDF is not in the framework: implement RFC 5869 with HMAC-SHA256 (about 20 lines) or reuse an existing one. Compare MACs with `MessageDigest.isEqual`. Validate peer EC public keys (must parse via `KeyFactory`, on-curve; reject otherwise).

## B. Device keys (SSH `authorized_keys` model; user flow is in main spec section 5)

Each phone has its own identity key pair. You copy a phone's PUBLIC key to the other phone, like adding a key to `authorized_keys`. A public key is not secret, so any channel (chat app, Termux, email) is fine as long as the text arrives unchanged.

- Identity: ECDSA P-256 (`KeyPairGenerator` "EC", secp256r1, `SHA256withECDSA`). Prefer an AndroidKeyStore key used for signing only (private key never leaves the Keystore). If the Keystore refuses it on a device, fall back to a private key sealed with the existing Keystore sealing code (file `sync.id`) and report which path was used. Never export or back up the private key.
- Key text: `mlk1-` + Base64 URL-safe, no padding, of the 65-byte uncompressed public point (about 93 characters, one line). Also show a fingerprint: first 8 bytes of SHA-256 of those 65 bytes as hex, grouped like `ab12-cd34-ef56-7890`.
- "Copy my key": puts the key text on the clipboard. That clip is flagged: never recorded in history, never synced, cleared after 60 s if the clipboard still holds it.
- "Add device from clipboard": the keyboard reads the clipboard (allowed, it is the default IME), validates prefix, length, Base64 and that the point is on the curve, shows the fingerprint, and asks Confirm. On confirm it stores the peer public key in app-private storage and clears the clipboard if it still holds the key text.
- Do it on both phones (A adds B's key, B adds A's key). Sync starts only once each has the other's key.
- Exactly one peer at a time. Adding another key asks for confirmation and replaces the old one. "Remove device" deletes the peer key and the pending queue.
- Over an untrusted channel, compare the fingerprint on both phones (show a hint in the UI). A key swapped in transit would allow impersonation, so the fingerprint check is the control. List this as an open item in the final report.
- Malformed keys are rejected with a short message and nothing is stored. This step involves no network traffic.

## C. Session handshake

Each side holds its own key pair and the peer's public key. A = the side that connected, B = the side that accepted. Every session uses a fresh ephemeral ECDH exchange authenticated by signatures:
1. A to B: `ver(1) || eA_pub(65, uncompressed) || nonceA(16)`
2. B to A: `ver(1) || eB_pub(65) || nonceB(16) || sigLenB(1) || sigB`, sigB = ECDSA_B("mc-B" || A_msg || B_msg_without_sig)
3. A to B: `sigLenA(1) || sigA`, sigA = ECDSA_A("mc-A" || A_msg || B_msg_full)
4. Each side verifies the peer signature with the stored peer public key. Failure closes the connection silently, with no error detail on the wire.
5. Z = ECDH(eA, eB). PRK = HKDF-Extract(salt = nonceA||nonceB, ikm = Z). a2b = Expand(PRK, "mc a2b" || SHA-256(idPubA) || SHA-256(idPubB), 32); b2a = same with "mc b2a". idPub = the identity public keys.

Fresh ephemeral keys every session give forward secrecy. Strangers' devices that find the service simply fail step 4.

## D. NSD name tag

`mc-` + first 6 bytes (hex) of SHA-256("mc nsd" || the smaller device public key || the larger one, compared bytewise). Both phones compute the same name once each has the other's key.

## E. Tests for this stage (JVM, no device)

- HKDF against the RFC 5869 Appendix A vectors
- AES-GCM round trip; flipped bit fails; wrong counter rejected; replayed frame rejected
- no plaintext on the wire: serialize a CLIP frame and assert the clip text bytes do not appear in the output
- key text: round trip; bad prefix, wrong length, bad Base64 and off-curve point are rejected; fingerprint is deterministic
- handshake: valid keys succeed; wrong or swapped peer key fails; tampered transcript fails; replayed handshake fails
- the "Copy my key" text never reaches history or an outbound frame

## F. Security checklist for this stage (report each as "implemented, unverified" until the main spec section 11 device tests pass)

- device keys: private key in the Keystore (or sealed fallback), never exported or backed up; peer key validated (on-curve) before storing; one peer only
- handshake: mutual signatures over a fresh ephemeral ECDH, session keys bound to both identities
- constant-time MAC compare, frame/size caps, strictly increasing counters

Size gate: Stage 3 must keep the cumulative total at or under +45 KB and the release APK at or under 500,000 bytes. If it does not fit, STOP and report the top size contributors instead of cutting features.
