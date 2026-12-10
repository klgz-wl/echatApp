---
name: template-preview-playback
description: Unify Home and Video template cards, native preview buffering and lifecycle ownership.
---

- Home and Video templates share HomeFeaturedCard presentation, including rounded frame, VIP and in-card use action. Video preserves its own generation source, pagination, ordering and circular navigation; it does not route generation through Home.
- Both surfaces reuse HomeTemplateVideoBuffer and TemplatePreviewImage. Only the current card owns a decoder. Buffer current media first, allow the next item after first frame or a bounded 3-second startup timeout; no concurrent byte-prefix prefetch for Video.
- Buffer windows use stable page/media keys and actual pager positions, including circular boundaries; keep at most current and next sources. Images never enter video buffering. Clear sources on pause/background and release on disposal; account/catalog replacement must not reuse stale media.
- Keep poster, loading, error/retry, crop and looping behavior shared. Preserve generation availability and template exposure facts. Verify circular next targets, MIME filtering, lifecycle cleanup, current-only native ownership and dev regression gate. Instrumentation runs on emulators only.

- Video uses the same full-width, system-inset-aware outer column as Home, with default ZorvBrandHeader padding and fullBleed bottom navigation. HomeFeaturedCard alone owns the 16dp horizontal/8dp vertical frame inset; never add another outer card inset or unconditional spacers. Pagination status overlays the content so it does not shrink the player.

- Loading, failure and empty Video states must also use HomeFeedCardFrame, with identical bounds to ready cards. Do not leave the legacy square placeholder or a duplicate status row above the pager; retry/error content stays inside the shared frame. Verify transitions from empty/loading/error to ready.


- Video entry triggers a catalog refresh. Refresh start must preserve retained templates and pagination until an accepted response replaces them; otherwise a cached player is created, destroyed by list clearing, then recreated after network. Clear prior errors/loading flags without clearing content. First load still shows placeholder; refresh failure preserves content/page/hasMore. Account/attribution reset keeps its existing explicit clearing boundaries. Test refresh start plus failure and successful replacement.
