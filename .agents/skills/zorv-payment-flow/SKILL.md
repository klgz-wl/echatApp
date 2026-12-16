---
name: zorv-payment-flow
description: Diagnose or change Zorv diamond checkout, Play purchase evidence, backend fulfillment and unresolved-order presentation.
---
# Diamond checkout confirmation

- Replacing a selected amount must revoke the old order's presentation lease while renewing the still-visible purchase entry with an independent lease. Preserve the original entry validity predicate and sheet identity; never renew an already revoked/hidden entry. Otherwise clearing old-order authority silently disables Continue for the new pack.

- Live recharge ModalBottomSheet is a separate window above in-Activity checkout WebView. Suspend its modal while third-party WebView checkout is visible; preserve sheet identity, presentation lease, selection and original-order reconciliation. Resume the same sheet on checkout close/error/expiry without invoking recharge dismissal or creating another order. Verify modal absence and return-state retention with emulator UI coverage; never submit payment for layout validation.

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

- Format a recovered-order base message with its diagnostic before appending a separate amount/product summary. Never normalize the combined multiline block: that moves the code away from the relevant message. Keep both warning and original-order summary visible in UI regressions.

## Proven Play preparation failure
- OFFICIAL_READY + official_preparation_failed + officialLaunchRequiresUserAction + no SDK acceptance, no openedAt and no pending/receipt evidence proves checkout did not open. Such orders may release selection and start a new amount, including cold restore, while retaining original-order reconciliation records. A connection/product diagnostic alone on a historical accepted order is not that proof. Same-amount explicit retry may resume the original ready order. Cover Billing initialization code 3, product lookup and rejected launch; do not fake cancellation.

## Cold restore normalization and read-only query stability
- Confirmed regression: historical CREATING was classified for release before normalization to UNCERTAIN/order_unknown, leaving the first cold restore locked. Normalize current-owner diamond CREATING first, then persist release eligibility in that same restore pass; never erase original request/order identity or infer a store cancellation.
- Confirmed regression: a read-only status transport failure changed a reliably unlaunched official READY record into UNCERTAIN/network_error, re-locking amount choice. Preserve original READY preparation evidence when requires-user-action, no SDK acceptance, no pending proof and no opened timestamp establish no launch. Authoritative paid/fulfilled and access-denied responses retain priority; accepted/PENDING/PURCHASED records never borrow this protection to become replaceable.
- Regression checks must exercise first restore of old CREATING with/without create-started, READY preparation failure followed by read-only network failure, fresh new purchase identity, and accepted/pending/paid counterexamples.

- Amount selection eligibility includes restored official READY that requires explicit action and has neither SDK acceptance nor an opened timestamp, even without an error string. Current Coin BUSY/PENDING or real purchased-awaiting evidence takes precedence over replaceable UI state; an error cannot release real payment evidence.
- Under the user's unknown-diamond replacement policy, a dismissed/expired third-party checkout may detach from selection while retaining original-order reconciliation. Never release a visible checkout or an awaiting-fulfillment record. Unknown historical official CLOSED still requires original-order evidence; do not infer cancellation from closing a browser.

- Initialization failures before any checkout exists (initialized=null, no SDK acceptance/openedAt, typed initialize_failed/network_error/payment_channel_unavailable) can release selection. Auth failures remain a separate recovery path. Diagnostic labels must stay distinct; changing an amount cannot bypass authentication or actual store evidence.

- A follow-up status check after initialize-not-possible cannot invent an SDK launch when initialized is still null. Preserve INITIALIZING plus its typed preparation error for pending/transport outcomes; authoritative paid/terminal/forbidden results retain their normal precedence.

## Historical official timeout migration
- A historical official TIMED_OUT record is an unknown callback result, not evidence of Play cancellation. Loading must normalize it to UNCERTAIN with officialResultUnconfirmed=true and payment_unconfirmed when no actual officialPurchasePending evidence exists, so the first cold restore can detach selection under the replacement policy.
- Actual pending receipts retain pending protection through migration. Preserve original request/order and SDK evidence; detached known orders reconcile read-only, credit/revenue once on authoritative fulfillment and never replace a newer foreground order.

- If a current official order is OFFICIAL_READY with explicit preparation failure, no SDK acceptance, and no openedAt, a same-product retry must release that old foreground intent and create a new business order so backend routing changes (such as enabling PAYU) take effect. Same-product retry continues to resume an old order only when the checkout actually launched or there is store/payment evidence.

## Strict spreadsheet analytics override (2026-12-15)

- Only canonical spreadsheet custom payment events remain. Actual package selection UI owns coin_package_click; PurchaseRouter buy dispatch never substitutes for that click. Real launch uses coin_pay_start/subscribe_pay_start with original business pay_id.
- Results append coin_pay_result/subscribe_pay_result by original owner/pay_id/state; preserve amount and original currency, never FX-convert. SDK PURCHASED/consume and acknowledgement are receipt evidence, never authoritative fulfillment success. Subscription receipt claim/ACK remains at PURCHASED, while analytics success waits for current or historical backend fulfillment.
- PaymentEngine backend paid+fulfilled is authoritative recharge success; SDK pending/unknown after launch remains pending. Explicit cancellation may append cancel. The shared canonical projector owns global app_pay and detail totals; no extra revenue emission at these callers.
- User-confirmed operation-amount override (2026-12-15): freeze eligible base+bonus before creating the original order, persist with its owner/key, and use that snapshot only after authoritative paid+fulfilled. StoreProduct first-buy eligibility includes user purchase history; CoinProduct mapping carries that eligibility. Retry/recovery never replaces quantity with current catalog or wallet differences; legacy orders without snapshots remain unknown. If an authoritative order quantity differs, it takes precedence over the selected snapshot. Custom analytics removal never removes billing, consume/ACK, order recovery, payment client protocol receipts or ownership fences. Validate separately from real store/backend/platform acceptance.

## Exact wallet quantity enrichment

- Optional full wallet pagination may enrich a missing original diamond quantity from one exact payment_order/income/purchase transaction with a positive actual amount and matching original user. Never infer payment fulfillment from a wallet row. Persist enrichment before first success; already-reported success is never repeated or rewritten. Partial/ambiguous/foreign-owner results remain unknown. Preserve existing snapshots and fulfilled facts.

## Order trigger context
- New business orders send the entry trigger and trigger_context (module_name, page_name, optional popup_name, button_name and available real room/template/drama identifiers). Freeze this context at purchase ingress and persist it with the original order for retries; never reconstruct historical IDs from the current screen. Preserve historical storage compatibility with an optional field. Legacy checkout must forward the actual entry trigger instead of replacing it with the configured default. Validate request serialization and storage round trips; no real purchases are needed.

## Canonical payment-result error fields (2026-12-16)
- subscribe_pay_result/coin_pay_result failure facts carry error_code/error_msg. Forward authoritative safeFailureReason from backend terminal status and the controlled Billing response code/stage for definitive pre-acceptance SDK failures; never forward raw backend messages, tokens or receipt payloads.
- The canonical result boundary guarantees both error fields exist: use known controlled failure information, otherwise payment_failed with a generic readable description for a confirmed fail only. Success clears both to empty strings, so previous errors cannot leak into fulfilled success. Nonfailure states without an error use empty strings; this never changes pay_result classification.
- Preserve original pay_id/owner/once key, price/currency, pending/cancel/fulfillment rules and actual known coin quantity. Do not invent missing prices or fulfilled quantities to make a payload look complete. Tests cover official/third-party terminal failures, unknown reasons, successful retry clearing errors, pending/cancel preservation and unchanged dedupe/revenue.
