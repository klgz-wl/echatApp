---
name: zorv-live-analytics
description: Implement or review Zorv live product analytics, event routing, room/private playback, Feed and replay telemetry.
---
# Live product analytics

- User-confirmed baseline is chapter 8 of the live module execution specification v1.0.5. Live product/page/Feed/room/replay/report events use PRODUCT (ThinkingData + backend only); payment view_store/click_package/initiate_pay/purchase_success remain ALL. Shared tab_click and the document's common Home/Live/Profile/Records/Purchase page views use PRODUCT; short-drama product events are also PRODUCT under its optimization contract; preserve unrelated creation events and all cash funnel events on their existing ALL routing.
- Persist event scope in the business queue; choose sinks by explicit platform identity, never class names or event-name prefixes. Freeze common identifiers and event time at ingress; retain account ownership through deferred results. A purchase-success switch suppresses only that event, never live behavior events.
- request_id is UTF-8 SHA-256 lowercase 64-character hexadecimal of the original operation key; retries keep the same digest. Whitelist scalar parameters, controlled reasons/status; no original keys, comments, tokens, grants, URLs, responses or raw errors.
- Room callbacks carry known persona_id, visit_id, room_mode and private live_session_id without overwriting common session_id. UI feature_click occurs only for accepted visible actions. HTTP success never implies real playback start.
- Attach live_playback to current native started/completed/failed callbacks; public dedupe by version/status, private durable dedupe by play instance/status. Interrupted/replaced clips do not become completed. Never add heartbeat/per-second/WS-message analytics or affect billing/recovery.
- Keep business protocol receipts and product events separate. Telemetry errors never affect operation storage, media, charging or retries. Request result statuses reflect authoritative parsed outcomes; cancellation/late account results are not failures.
- Live-sheet view_store occurs on actual presentation with entry_source=live_gift and store_surface=live_sheet and ALL scope. Reopening permits a new impression, recomposition does not. All live-sheet purchases preserve that source. Coin spending is not cash revenue.
- Feed events reflect accepted load/ACK and actual >=50% visible supported items, include real batch/index and request digests; ACK success only after accepted receipt. History/replay is read-only and never writes playback billing facts. Reports use local mode and local_completed, not fabricated server acceptance.
- Verify scope routing, parameter privacy, ownership, retry/dedupe, room/Feed/replay failure paths, real lifecycle/visibility, and unchanged payment behavior. Run dev tests/build/lint and available emulator tests. Record local checks separately from platform collection acceptance.

- Repository references: [event contract](../../../docs/reference/直播埋点规范-v1.0.5.md) and [implementation record](../../../docs/直播埋点接入说明.md). Read these when verifying event coverage and boundaries.

## Live catalog refresh and paging UX

- Normal Live grid uses pull-to-refresh and near-end automatic paging, no persistent Refresh/Load More buttons. Reuse current owner-fenced VM requests and list_load_result fields; no endpoint changes or new analytics success events.
- Initial load has centered progress; a user refresh uses top pull indicator and preserves existing cards until the first page succeeds. Pagination uses full-span footer progress. Empty content remains scrollable/pullable and offers Refresh; initial failure offers Retry. With retained content, failed refresh/paging keeps cards and shows an explicit footer Retry without auto-retry loops.
- Gate automatic paging on foreground visibility, nonempty data, hasMore, !loading and no error; remember the requested tail per visit/content generation so recomposition cannot submit duplicate requests before loading updates. A completed new page/tail permits another request; error or end waits for explicit user action. Short pages may fill the viewport through sequential loads; avoid concurrent requests and runaway repeated same-tail calls.
- Manual refresh must be accepted even while paging is finishing only according to existing loading guards; do not reset/clear user content or steal Home/other-tab scroll state. Grid state is remembered through room overlays and uses stable persona keys. Test gestures, paging threshold, busy/recomposition, empty/errors/retry and preserved header/bottom bounds.

## My menu design override

- User confirms the UI prototype has no Live Streaming History entry. Omit MeMenuEntry.LiveHistory from the visible My menu while retaining existing replay/history implementation and routing for future explicit use. Keep short-drama WatchHistory and all other existing menu entries/order unchanged. This supersedes the reference document's visible My history-entry requirement.

## Live catalog card label

- Home live cards and Live catalog cards share the same translucent rounded LIVE label with a red dot. Catalog labels sit at the top start above cover/preview/gradient, independently of optional top-end persona badges. This presentation adds no analytics or playback behavior.

## Approved spreadsheet override (2026-12-14)

The approved spreadsheet and [spreadsheet analytics contract](../spreadsheet-product-analytics/SKILL.md) supersede legacy event names and field semantics. Preserve protocol ownership and native playback facts. Unknown balances, actual debits, minute charges, server report acceptance and fulfillment returns must not be inferred from quotes or UI timers.
