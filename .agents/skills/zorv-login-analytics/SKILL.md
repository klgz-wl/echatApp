---
name: zorv-login-analytics
description: Implement or review spreadsheet login/account submission analytics and backend registration evidence.
---
# Login analytics boundaries

- login_account_submit is deferred until the original explicit account/password authentication returns a valid session with an explicit Boolean is_new_user. true maps to account_input_type=new_user, false to exist_user; retain submit_result=ready per the spreadsheet enum. Missing/null is_new_user means no submission event. Do not report at the button or local input validation boundary.
- Read only authentication response AuthSession.isNewUser; UserProfile.isNew is the A/B side flag, not account creation. Do not infer account type from installation user_type, stored registration receipts, identity presence or cached profile.
- Emit only for interactive non-anonymous authentication, with original user and auth epoch dedupe, before login_account_verify success and before attribution activation. Startup restore/profile retries never create a new account submission fact, even when a restored session retained isNewUser=true.
- Failures/cancellation/unknown results do not invent account classification. Keep login_account_verify/login_fail/app_login result reporting intact. No passwords or account text enter telemetry; telemetry cannot affect auth, storage, attribution or retries.
- Verify true/false/absent mappings, guest exclusion, restore exclusion and field sourcing; run the project payment regression gate (unit tests/dev assembly/lint). Platform delivery and backend availability are separate acceptance steps.
