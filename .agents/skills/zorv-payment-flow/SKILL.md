---
name: zorv-payment-flow
description: Diagnose or change Zorv diamond checkout, Play purchase evidence, backend fulfillment and unresolved-order presentation.
---
# Diamond checkout confirmation

- Keep single purchase owner, original order/amount/idempotency, account/epoch guards and success/revenue dedupe. Payment success requires authoritative paid+fulfilled; SDK purchase or consume alone never means diamonds credited.
- Returning from Play is a lifecycle fact, not missing-result evidence. Do not mark a normal active checkout unconfirmed after a fixed 1.5s grace. Resume may query the captured original order read-only; retain existing bounded missing-callback timeout and explicit failure/cancellation/recovery paths.
- Preserve explicit receipt evidence separately from CoinPurchaseStatus.AWAITING_FULFILLMENT: cancellation after SDK launch may also use that status. Set store-purchase-confirmed evidence only for a real PURCHASED result; SDK launch accepted/BUSY/coroutine cancellation do not prove purchase.
- SERVICE backend-owned receipt confirmation moves the original engine record to AWAITING_FULFILLMENT before pending/status lookup, clears transient unconfirmed flags, persists that state and cannot be downgraded by late return timers or transient pending/network results. Keep real Play PENDING separate.
- Display confirmation-in-progress for this proven purchased current order, then success only when backend fulfillment is confirmed. Genuine historical unknown/recovered orders stay checkable and block duplicate purchases; never hide arbitrary errors using unrelated same-epoch purchase state.
- Telemetry cannot release busy ownership or repeat purchase/consume/fulfillment. Do not create new orders or open checkout from lifecycle/status checks.
- Regression tests: delayed successful callback/fulfillment beyond 1.5s; pending/network response after PURCHASED; late unknown timer; restart; actual Play pending; explicit cancellation; lost callback timeout; invalidated owner; historical unknown still blocks new amount. Run targeted core/app tests, full mandated checks and emulator UI regressions without triggering real purchases.

- Actual tracked PURCHASED recovery may propagate proof only to an exact current-user official diamond order; generic recharge notifications never imply receipt evidence and unknown IDs cannot fall back to lend proof to other orders. Lifecycle queries allow launched/uncertain/awaiting stages only, leaving READY/CLOSED/released untouched.
- Preserve visibility for late old-order results with publish guards; completion of an original Service attempt checks its captured purchase revision as well as epoch. Keep UI historical-unknown protections independent of unrelated Coin state evidence.
- See `docs/钻石支付确认状态修复说明.md` for the local regression contract and separation from real payment acceptance.
