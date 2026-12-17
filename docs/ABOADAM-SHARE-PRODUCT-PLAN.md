# AboAdam Share — Product & Engineering Plan

## Product vision

AboAdam Share is one standalone Android application for:
1. Fast, private, local-network file transfer between phones and Android TV / Fire TV.
2. Sending complete folders and installed applications (including split APK sets where Android permits).
3. A media download center for supported public URLs, with video/audio selection, quality selection where available, queues, and background progress.
4. A responsive interface with dedicated phone and 10-foot TV navigation modes.

The app must be useful without a cloud account. Cloud features, if added later, are optional coordination features and must never be required for local transfer.

## Repository baseline (inspected)

- Existing implementation is Java / Android Gradle Plugin.
- Existing application ID and namespace: `com.aboezzat.share`.
- Existing code includes a browser, media detection/extraction adapters, casting to the AboEzzat Receiver endpoint, and a local HTTP file server.
- Existing local Receiver control uses TCP port 8081; local file serving currently uses port 8082.
- Existing minimum SDK is 23 and compile SDK is 34.
- The current app is primarily a browser/media sender, not yet a complete peer-to-peer file transfer product.

## Compatibility and migration rules

- Keep `applicationId com.aboezzat.share` and the current signing identity unless a separately planned migration proves safe. Changing either can break updates.
- Keep existing Receiver integration operational while adding the new transfer engine.
- Do not rename Java package paths in the first foundation change.
- Keep existing ports and protocol behavior until compatibility tests pass. New transfer services must use a separately versioned protocol and must not silently repurpose Receiver ports.
- Do not add large native binaries or media runtimes without measuring APK size and ABI impact.
- Use feature modules/packages and interfaces so transfer and downloader engines can evolve independently.

## Target architecture

### A. App shell and adaptive UI
- Brand: AboAdam Share / أبو آدم شير.
- Main destinations: Send, Receive, Video Download, Audio Download, Transfers, Files, Settings.
- Phone mode: touch-first responsive layouts.
- TV mode: landscape 10-foot layout, D-pad focus states, large targets, QR pairing, no touch-only flows.
- Arabic RTL and English localization; respect system theme and offer light/dark themes.
- Accessible labels, scalable text, and reduced-motion support.

### B. Device discovery and secure transfer
- Discovery on the same LAN, with explicit pairing/approval before accepting transfers.
- Encrypted transport and authenticated device identity; do not trust a device merely because it is on the same Wi-Fi.
- Transfer manifest with safe filenames, relative folder paths, file sizes, hashes, and protocol version.
- Multi-file and recursive folder transfer preserving directory structure.
- Resume support using verified chunk offsets; verify final file hash.
- Queue, pause, resume, cancel, retry, speed, ETA, and per-file progress.
- Handle Android scoped storage using Storage Access Framework and MediaStore.
- Export installed apps only where Android permissions and package visibility allow; support base APK plus split APKs and metadata. Clearly report apps that cannot be exported.
- Never expose transfer endpoints to the public internet by default.

### C. Downloader engine
- Separate downloader interface from UI and transfer engine.
- Support direct media URLs and vetted extractor backends for supported public platforms.
- Present only formats actually returned by the extractor: video with audio, video-only, audio-only, and available quality/containers.
- For adaptive streams, select compatible audio/video representations and merge only when a tested local backend supports the codecs/container.
- MP3 is a conversion target, not a promise that every source has MP3 available; conversion capability and licensing/runtime footprint must be evaluated.
- Queue, background execution, notifications, retry, pause/resume when supported, storage destination, and detailed diagnostics.
- Respect site access controls, DRM, login requirements, copyright, and platform terms. No DRM circumvention or authentication bypass.
- Treat extractor updates and site support as best-effort; never claim universal compatibility.

### D. Local playback and Receiver compatibility
- Preserve existing AboEzzat/AboAdam Receiver URL handoff until the Receiver protocol is deliberately versioned.
- Add a capability handshake before offering advanced playback or transfer options.
- Send only required request headers; never forward cookies or authorization tokens by default.
- Redact secrets from logs and validate schemes, hostnames, and header names.

### E. Operations and quality
- CI builds debug APKs on every pull request and release APKs only from tagged/release workflows.
- Automated unit tests for manifests, path validation, hashing, chunk/resume state, and format selection.
- Instrumentation tests for Android storage, foreground/background behavior, and TV D-pad navigation.
- Test on at least two Android phones and one Android TV / Fire TV device before declaring a feature complete.
- Include a single diagnostics export for transfer, discovery, downloader, and Receiver integration.
- Measure APK size, startup time, memory, battery, and transfer throughput for every major release.

## Open-source reference evaluation

- LocalSend: primary reference for cross-platform local transfer UX, discovery, and protocol design. Study its license and protocol; do not copy code without complying with its license.
- TrebleShot: historical reference for Android-specific folder/app sharing workflows; archived status means it is not the default implementation base.
- Seal / yt-dlp: reference for downloader UX and extractor coverage. Review GPL obligations, Android runtime requirements, native dependencies, and distribution implications before embedding or adapting code.
- SnapNet: secondary reference for Android yt-dlp integration and media processing; verify current maintenance and exact license before reuse.
- KDE Connect: reference for trusted device pairing and companion features.

No third-party source code is to be copied into this repository until its exact license, notices, dependency chain, and compatibility have been reviewed.

## Delivery phases and acceptance gates

### Phase 0 — Foundation
- Confirm repository rename and branch strategy.
- Record current package, signing, ports, Receiver contract, build workflow, and baseline APK size.
- Add this product plan and keep existing main branch stable.
- Build the untouched baseline before functional changes.

### Phase 1 — Product shell
- Apply AboAdam Share branding in user-visible strings, launcher assets, README, and release metadata.
- Build adaptive phone/TV navigation and the main destinations.
- Preserve browser/casting features while moving them behind clear destinations.
- Acceptance: clean CI build; install/update compatibility verified; TV remote can navigate every primary action.

### Phase 2 — Transfer MVP
- Implement device discovery, pairing, receive approval, and a versioned transfer protocol.
- Support single and multiple files, progress, cancel, and integrity verification.
- Acceptance: phone-to-phone and phone-to-TV transfer on local Wi-Fi with internet disabled.

### Phase 3 — Advanced transfer
- Add recursive folders, resume, queues, app export including split APKs, history, and background behavior.
- Acceptance: interruption/restart tests, large files, nested folders, and TV receive flow.

### Phase 4 — Downloader MVP
- Add direct URL downloads and a pluggable extractor backend.
- Add format chooser, video/audio modes, MP3 conversion only where supported, queue, progress, and diagnostics.
- Acceptance: documented test matrix of supported sources and formats; no false-success states.

### Phase 5 — Hardening and release
- Security review, license notices, performance and size review, accessibility, localization, regression suite.
- Release only after phone and TV acceptance tests pass.

## Current status

- Repository inspected at the default branch.
- Foundation branch created: `abo-adam-share-foundation`.
- No application source behavior or package ID has been changed in this foundation step.
- Next: verify the renamed repository path, inspect the manifest and build workflow, then update branding and establish a reproducible baseline build.
