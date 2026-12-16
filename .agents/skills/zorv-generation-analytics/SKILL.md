---
name: zorv-generation-analytics
description: Implement or review visual-generation spreadsheet events, accepted submission timing and original debit evidence.
---
# Visual generation analytics

- face_swap_gen_submit represents accepted video task creation. Emit after createVisualGenerationTask returns, not before the HTTP request and not after terminal generation. Keep card_id/card_type/source and original request correlation.
- consume_coin is the validated original task.debitSnapshot.chargedAmount, including zero. Do not use catalog quotedDiamondCost, task diamond_cost without an original debit triple, cached balance or wallet differences as actual spending. When the creation response omits the valid snapshot, keep the accepted-submit event but omit unknown consume_coin; never invent zero. This conditional backend-data gap remains explicit.
- Use original task identity plus event type and frozen owner for shared queue dedupe so idempotent response replay cannot duplicate submission. Terminal results retain their separate task-terminal keys. Do not derive global coin consumption from submit or duplicate terminal coin totals.
- Observation errors must not prevent the successfully created task from being retained/polled/presented. Preserve all generation requests, idempotency keys, permission/coin checks, task tracking and retries; no image-only flow emits video submit.
- Tests cover actual vs quoted cost, explicit zero, absent snapshot, successful creation/replay dedupe, original owner and telemetry exceptions. Run mandatory project unit/dev-build/lint gate; distinguish local checks from real backend/platform collection acceptance.
