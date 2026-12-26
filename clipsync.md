# MysticLight ClipSync: build spec for opencode

Repo: github.com/mad1mystic/LightBoard (fork of anlocky/LightBoard, app id com.mysticlight.keyboard).
Read this whole file first. Then follow section 0 exactly.

## 0. Working rules (non-negotiable)

1. Do not read the whole repo. Use grep to find only what a stage needs. Save tokens.
2. Work on branch `clipsync`. One commit per stage.
3. NO new dependencies of any kind: no Gradle deps, no native libs, no assets, no extra fonts. Use only Android/Java framework APIs.
4. Do NOT change minSdk or targetSdk. (If targetSdk is ever raised to 37+, LAN access needs the ACCESS_LOCAL_NETWORK runtime permission. Out of scope.)
5. Never log clipboard text, private keys, key text or nonces. No `Log.*` of any of them.
6. If the code contradicts an assumption in this file, STOP and report. Do not improvise around it.
7. Never write "done", "secure" or "closed". Security items are reported as "implemented, unverified" until section 11 device tests pass.
8. After every stage print: release APK size in bytes, delta vs baseline, unit tests pass/fail, open questions. Continue only if the stage size gate (section 9) holds.
9. Match the existing code style, language (Java or Kotlin) and UI patterns. Do not refactor unrelated code.
10. Build with the repo's existing CI workflow or `gradle assembleRelease` if the local toolchain works. Do not set up new tooling.

## 1. Goal

A. Encrypted two-way clipboard sync between exactly TWO Android phones on the same Wi-Fi/LAN. Copy on one, it appears on the other, both directions.
B. Copied links are auto-sorted by site into separate Markdown files in a shared folder (github.md, youtube.md, ...).
C. Release APK stays under 500,000 bytes (baseline is about 450 KB, so about 50 KB of headroom). No bloat.

Non-goals (v1): images or files, more than two devices, internet/relay sync, cloud, accounts, QR pairing, background foreground-service, translations beyond English.

## 2. Stage 0: recon (no code changes)

Find and report, briefly:
- language, minSdk, targetSdk, R8/minify/shrinkResources settings in the release build
- where clipboard changes are detected and where history entries are recorded (the existing filters for password-like strings, password fields, incognito must stay in front of anything we send)
- the existing Keystore sealing code used for encrypted clipboard history (we reuse it to store the sync key)
- the existing PBKDF2/HKDF/AES-GCM helpers (reuse, do not duplicate)
- the settings screen structure (where a "Sync" section fits) and its custom-drawn UI components
- baseline: size in bytes of the release APK built from the branch head BEFORE changes (use the same artifact type the 450 KB figure refers to), plus classes.dex size

## 3. Architecture

- One class set in a new package `sync`: `Wire` (framing + crypto), `Identity` (device keys), `Peer` (NSD + sockets), `Linker` (URL sorter + md writer). Keep them small.
- Runs only while the keyboard service is alive. No foreground service, no WakeLock, no polling timers, no WorkManager.
- One background executor thread for network. One TCP session at a time. Socket timeouts: connect 3 s, read 10 s.
- Peer discovery: `NsdManager`, service type `_mysticclip._tcp`. NSD quirks to handle: serialize `resolveService` calls (concurrent calls fail with FAILURE_ALREADY_ACTIVE); stop discovery after connect or after 15 s.
- NSD instance name: `mc-` + 6 bytes hex of SHA-256("mc nsd" || the smaller identity public key || the larger one, compared bytewise), so both phones compute the same name once each has the other's key. Never put the device name or any secret in the name or TXT records.
- LAN-only guard (code-enforced, since Android cannot enforce it once INTERNET is declared): every outgoing connect and every accepted connection MUST be rejected unless the peer address is private: IPv4 10/8, 172.16/12, 192.168/16, 169.254/16; IPv6 fe80::/10, fc00::/7; IPv4-mapped IPv6 judged by the embedded IPv4. Loopback only in unit tests.

## 4. Wire format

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

## 5. Device keys (SSH `authorized_keys` model)

Each phone has its own identity key pair. You copy a phone's PUBLIC key to the other phone, like adding a key to `authorized_keys`. A public key is not secret, so any channel (chat app, Termux, email) is fine as long as the text arrives unchanged.

- Identity: ECDSA P-256 (`KeyPairGenerator` "EC", secp256r1, `SHA256withECDSA`). Prefer an AndroidKeyStore key used for signing only (private key never leaves the Keystore). If the Keystore refuses it on a device, fall back to a private key sealed with the existing Keystore sealing code (file `sync.id`) and report which path was used. Never export or back up the private key.
- Key text: `mlk1-` + Base64 URL-safe, no padding, of the 65-byte uncompressed public point (about 93 characters, one line). Also show a fingerprint: first 8 bytes of SHA-256 of those 65 bytes as hex, grouped like `ab12-cd34-ef56-7890`.
- "Copy my key": puts the key text on the clipboard. That clip is flagged: never recorded in history, never synced, cleared after 60 s if the clipboard still holds it.
- "Add device from clipboard": the keyboard reads the clipboard (allowed, it is the default IME), validates prefix, length, Base64 and that the point is on the curve, shows the fingerprint, and asks Confirm. On confirm it stores the peer public key in app-private storage and clears the clipboard if it still holds the key text.
- Do it on both phones (A adds B's key, B adds A's key). Sync starts only once each has the other's key.
- Exactly one peer at a time. Adding another key asks for confirmation and replaces the old one. "Remove device" deletes the peer key and the pending queue.
- Over an untrusted channel, compare the fingerprint on both phones (show a hint in the UI). A key swapped in transit would allow impersonation, so the fingerprint check is the control. List this as an open item in the final report.
- Malformed keys are rejected with a short message and nothing is stored. This step involves no network traffic.

## 6. Session (mutual authentication with the device keys)

Each side holds its own key pair and the peer's public key. A = the side that connected, B = the side that accepted. Every session uses a fresh ephemeral ECDH exchange authenticated by signatures:
1. A to B: `ver(1) || eA_pub(65, uncompressed) || nonceA(16)`
2. B to A: `ver(1) || eB_pub(65) || nonceB(16) || sigLenB(1) || sigB`, sigB = ECDSA_B("mc-B" || A_msg || B_msg_without_sig)
3. A to B: `sigLenA(1) || sigA`, sigA = ECDSA_A("mc-A" || A_msg || B_msg_full)
4. Each side verifies the peer signature with the stored peer public key. Failure closes the connection silently, with no error detail on the wire.
5. Z = ECDH(eA, eB). PRK = HKDF-Extract(salt = nonceA||nonceB, ikm = Z). a2b = Expand(PRK, "mc a2b" || SHA-256(idPubA) || SHA-256(idPubB), 32); b2a = same with "mc b2a". idPub = the identity public keys.

Fresh ephemeral keys every session give forward secrecy. Strangers' devices that find the service simply fail step 4.

## 7. Sync semantics

- Send trigger: the existing "new history entry from clipboard" path, AFTER the existing privacy filters. Entries received from the peer are flagged and never re-sent.
- Receive: if id is in the last-64 id ring, or text equals the current clipboard, then ACK only. Otherwise: remember the text hash (suppress the resulting clipboard-change callback), `setPrimaryClip` plain text, add to history via the existing encrypted history (flagged as synced), run `Linker`, then ACK.
- Conflicts: last arrival wins the clipboard; the history keeps both.
- Pending queue: if no session, keep up to 20 unsent entries in the existing encrypted store; send when a session opens; drop on ACK.
- Session triggers (each rate-limited to once per 30 s): new clip; keyboard shown; service start. On every session, both sides flush their queues in both directions, so a peer that was asleep catches up when it wakes.
- Idle session closes after 60 s. Do not hold sockets or discovery open otherwise.
- Clipboard read is allowed because the app is the default IME. Android only allows the default keyboard or the focused app to read the clipboard (Android 10+).

## 8. Link sorting and Markdown files

- A clip qualifies only if the trimmed text is a single token (no whitespace) starting with `http://` or `https://` and `java.net.URI` gives a non-null host. Mixed text+URL clips are not sorted in v1.
- Host normalisation: lowercase, strip one leading `www.`, `m.`, `mobile.`.
- Map (one small array in code): github.com, gist.github.com -> github.md; youtube.com, music.youtube.com, youtu.be -> youtube.md; twitter.com, x.com, t.co -> twitter.md; reddit.com, redd.it -> reddit.md; instagram.com -> instagram.md; t.me -> telegram.md; everything else -> other.md.
- Entry line: `- <url>  (yyyy-MM-dd HH:mm)`. Skip if the exact URL is already in that file.
- Each phone sorts locally (on capture and on receipt), so the files converge without syncing the files themselves.
- Folder: gear menu > "Links folder" runs `ACTION_OPEN_DOCUMENT_TREE` once, then `takePersistableUriPermission`. An IME cannot receive activity results, so launch a tiny transparent trampoline Activity (or reuse the existing settings activity) to host the picker. No broad storage permission. Android 11+ refuses the storage root and the Download folder, so the user must pick or create a subfolder (e.g. Documents/MysticLinks); show a short hint. If no folder is set, skip sorting silently.
- Write by read-modify-write with truncate (`"wt"`), not append mode, because `"wa"` is unreliable across document providers. Files are plaintext by design (user can read them in Termux).

## 9. Manifest, UI, docs, size

Manifest: add `INTERNET`; verify on a real device what NSD actually needs and add only the minimum extra permission, listing it in the report. Keep `allowBackup=false`.

UI lives in the keyboard's clipboard panel, not in a new screen. Tapping Clipboard or Pinned clipboard opens the clipboard list page. That page has the upstream bar (ABC, Clipboard, Clear) plus this fork's own search button, which opens a search list. Stage 0 finds that bar and the search button in the fork's code. Add a small gear (menu) icon immediately to the RIGHT of the search button, on the clipboard list page only, same size and karui neon style, without changing the bar height. Do not change ABC, Clipboard, Clear or the search behaviour. Tapping the gear opens a compact in-panel menu, drawn with the existing custom view code (no new layout libraries), containing: a status line (No device / Paired + fingerprint / last sync time), Sync on/off, Copy my key, Add device from clipboard (with fingerprint + Confirm), Remove device, Links folder (current folder name + pick). If the clipboard panel has no search button, STOP and report. English only; keep lint passing without adding 11 translations (e.g. `tools:ignore="MissingTranslation"`).

Docs (must stay truthful): update README, PRIVACY.txt, SECURITY.md. Remove the "no INTERNET permission" claims. State: INTERNET is declared only for LAN sync with one paired device; the code refuses non-private addresses; nothing leaves the local network; clipboard text sent is limited to entries that passed the existing privacy filters.

Size gates (bytes added vs baseline B; measured on the release APK after R8):
All gates are cumulative (total added since baseline):
- After Stage 1 (crypto+framing): <= +8 KB
- After Stage 2 (NSD+sockets+session): <= +18 KB
- After Stage 3 (pairing+UI): <= +32 KB
- After Stage 4 (linker+folder picker): <= +45 KB
- HARD LIMIT: release APK <= 500,000 bytes at every stage. If exceeded, STOP, list the top size contributors (dex, resources), and propose cuts. Do not remove layouts or features by yourself.
Size hygiene: avoid lambdas/streams/String.format/regex-heavy code where a plain loop works; avoid Kotlin stdlib/coroutines if the project is Java.

## 10. Unit tests (JVM, no device)

- HKDF against the RFC 5869 Appendix A vectors
- AES-GCM round trip; flipped bit fails; wrong counter rejected; replayed frame rejected
- frame over max length rejected before allocation
- no plaintext on the wire: serialize a CLIP frame and assert the clip text bytes do not appear in the output
- key text: round trip; bad prefix, wrong length, bad Base64 and off-curve point are rejected; fingerprint is deterministic
- handshake: valid keys succeed; wrong or swapped peer key fails; tampered transcript fails; replayed handshake fails
- the "Copy my key" text never reaches history or an outbound frame
- LAN guard table: accept 10.x, 172.16-31.x, 192.168.x, 169.254.x, fe80::, fc00::/fd..; reject 8.8.8.8, 172.32.x, public IPv6, IPv4-mapped public
- link classifier table: youtu.be, x.com, www.GitHub.com, m.youtube.com, `https://github.com@evil.com` (host is evil.com, so other.md), `http://`, mixed text+URL, plain text

## 11. Device tests (two phones, same Wi-Fi). Report each as pass/fail/not run

1. Copy key on A, add on B; copy key on B, add on A; both show paired with matching fingerprints.
2. Malformed or truncated key text is rejected and nothing is stored. The copied key never appears in clipboard history and is not synced.
3. Copy on A: appears on B within a few seconds; then B to A.
4. Loop check: one copy produces exactly one entry on each side.
5. Peer off or screen locked: copy on A, wake B, entry arrives (queue flush).
6. Wi-Fi off on one phone, copy, Wi-Fi on: delivered.
7. Password-like strings and password fields: never sent.
8. Link copy: right .md file on both phones, no duplicates, Termux can read the folder.
9. Remove device: peer key gone, no sync, re-adding works.
10. A third MysticLight phone on the same network (or a phone with a wrong key): handshake fails, nothing is exchanged.
11. Screen-off behaviour (Doze): observe and REPORT how long sync keeps working. Do not assume.
12. Router with client isolation (guest Wi-Fi): observe and report the failure mode.
13. Release APK size within the limit; battery: no wakelock held, no timers while idle.

## 12. Security checklist (report each as "implemented, unverified" until section 11 passes)

- LAN-only guard on connect and accept
- device keys: private key in the Keystore (or sealed fallback), never exported or backed up; peer key validated (on-curve) before storing; one peer only
- handshake: mutual signatures over a fresh ephemeral ECDH, session keys bound to both identities
- constant-time MAC compare, frame/size caps, strictly increasing counters
- no secrets or clip text in logs, NSD names or TXT records
- existing privacy filters sit in front of every send
- known accepted risks to REPORT, not hide: the stable NSD name lets someone on the LAN notice the same pair reappearing; a public key swapped in transit (if the fingerprint check is skipped) would allow impersonation; Markdown link files are plaintext in a shared folder

## 13. Stages

0 recon, 1 `Wire`+tests, 2 `Peer`+session+tests, 3 `Identity` (keys, add/remove device)+clipboard-panel UI+docs, 4 `Linker`+folder picker+tests, 5 device-test report (section 11) and final report.

Final report (short): APK size before/after, tests pass/fail, section 11 results, permissions added, open risks, anything that contradicted this spec.

Optional ONLY if size allows after Stage 4: manual IP:port entry as an mDNS fallback.
