---
name: zorv-payment-flow
description: Diagnose or change Zorv diamond checkout, Play purchase evidence, backend fulfillment and unresolved-order presentation.
---
# Diamond checkout confirmation

- Keep single purchase owner, original order/amount/idempotency, account/epoch guards and success/revenue dedupe. Payment success requires authoritative paid+fulfilled; SDK purchase or consume alone never means diamonds credited.
- Returning from Play is a lifecycle fact, not missing-result evidence. Do not mark a normal active checkout unconfirmed after a fixed 1.5s grace. Resume may query the captured original order read-only; retain existing bounded missing-callback timeout and explicit failure/cancellation/recovery paths.
- Preserve explicit receipt evidence separately from CoinPurchaseStatus.AWAITING_FULFILLMENT: cancellation after SDK launch may also use that status. Set store-purchase-confirmed evidence only for a real PURCHASED result; SDK launch accepted/BUSY/coroutine cancellation do not prove purchase.
- SERVICE backend-owned receipt confirmation moves the original engine record to AWAITING_FULFILLMENT before pending/status lookup, clears transient unconfirmed flags, persists that state and cannot be downgraded by late return timers or transient pending/network results. Keep real Play PENDING separate.
- Display confirmation-in-progress for this proven purchased current order, then success only when backend fulfillment is confirmed. Historical orders stay checkable. Eligible unconfirmed diamond orders release foreground selection under the current replacement policy below; actual pending/purchased operations remain protected. Never hide arbitrary errors using unrelated same-epoch purchase state.
- Telemetry cannot release busy ownership or repeat purchase/consume/fulfillment. Do not create new orders or open checkout from lifecycle/status checks.
- Regression tests: delayed successful callback/fulfillment beyond 1.5s; pending/network response after PURCHASED; late unknown timer; restart; actual Play pending; explicit cancellation; lost callback timeout; invalidated owner; eligible historical unknown releases selection while actual pending/purchased evidence still blocks duplicate checkout. Run targeted core/app tests, full mandated checks and emulator UI regressions without triggering real purchases.

- Actual tracked PURCHASED recovery may propagate proof only to an exact current-user official diamond order; generic recharge notifications never imply receipt evidence and unknown IDs cannot fall back to lend proof to other orders. Lifecycle queries allow launched/uncertain/awaiting stages only, leaving READY/CLOSED/released untouched.
- Preserve visibility for late old-order results with publish guards; completion of an original Service attempt checks its captured purchase revision as well as epoch. Keep UI historical-unknown protections independent of unrelated Coin state evidence.
- See `docs/钻石支付确认状态修复说明.md` for the local regression contract and separation from real payment acceptance.

## Imported execution-document payment boundary

- The user-supplied live execution document (payment section lines 279–304) explicitly preserves unknown original-order reconciliation, including no replacement for an unknown create without orderId. It permits a new purchase after explicit cancellation or reliable Play INAPP + exact backend pending + durable release evidence for historical official CLOSED orders. Do not implement blanket replacement on E-602 while claiming compliance with this contract. If a requested replacement policy conflicts, resolve the product-policy choice before changing payment admission. Preserve safe selection and explain actual original-order retry behavior.

## User-confirmed replacement override (2026-12-07)

- User explicitly overrides the imported document's unknown-order new-purchase restriction. Unknown diamond orders must not block choosing a different amount or making a fresh purchase after cold start. Clear their foreground orderKey/orderId/presentation/error/retry binding, persist selectionReleased=true and retain original records solely for reconciliation; never fake cancellation or erase receipts. Cold restore releases eligible E-602 unconfirmed intents, including explicit order_unknown creates without IDs. Preserve separately classified transport, authentication, and channel errors and orders with actual store evidence. A released record is never automatically adopted by remote recovery or rebound to a fresh purchase, even for the same package.
- Preserve actual in-flight global BUSY, real Play PENDING and proven PURCHASED/AWAITING_FULFILLMENT operation evidence. New buys have new business UUIDs; explicit original-order checks never create new orders. Released known orders poll read-only, preserve original revenue dedupe and schedule wallet refresh; late updates never overwrite a new foreground order. Restore prioritizes nonreleased active orders over storage update order.
- Test different amount and cold restart→fresh request identity, foreground old-ID clearing, unknown-create ID loss, server recovery returning released old order, late old success, and paid/pending/actual-operation guards. Apply both full recharge and live sheet. Document this override rather than claiming the original attachment allowed unknown replacement.

## Payment failure diagnostic rendering
- Full top-up and live recharge must classify failure diagnostics from the typed message resource: card/payment rejection E-601, checkout page load E-303, unknown/status/network reconciliation E-602. Do not overwrite every failure with E-602. Keep ErrorDiagnostic as the single suffix formatter, preserving exactly one suffix. Validate resource classification locally and retain the existing cardDeclineShowsCardRecoveryAction UI regression; do not install instrumentation APKs on the user's physical device.

## Regression and release gate
- This file defines the current diamond replacement policy; imported restrictions are historical context only and must never override the current policy. Subscription ownership uses its own rules, not diamond replacement.
- Every push/PR runs the named Payment regression gate. Use scripts/verify-payment.sh for focused behavior regressions plus shared core/app tests, dev assembly and lint. Hosted CI runs UI regression on an emulator only; never install test APKs on the user physical device. Missing test selection/results must fail, not silently pass.
- Preserve historical pre-selectionReleased JSON compatibility, unknown/cold-start replacement, late old success isolation, real Play PENDING/PURCHASED guards and typed error codes across full recharge/live sheet/subscription. Mutation checks must prove selected regressions fail when replacement or error-code preservation is removed, and always restore source.
- Build evidence includes Git SHA, dirty flag, variant, package/version, UTC build time and APK SHA-256. Build identity is excluded from business/attribution version contracts. Do not infer code identity from versionName or installation time.
- Main requires successful regression status and a PR; preserve unrelated branch protection settings and report unavailable permissions/plan restrictions honestly. CI artifacts and remote execution are accepted only after an actual successful hosted run.
