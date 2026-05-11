# Edge Donations Profile And History Blueprint

Updated: 6 May 2026

This note defines the Donations-specific Ops profile contract and the admin transaction-history screen.

It sits on top of the shared Edge terminal setup and App2App runtime model.

It does not change the product identity:

- `edge+ Donations` stays donation-first
- receipt wording stays donation-specific
- history stays operational/support-focused rather than retail-style

## 1. Goals

Donations needs two clear product rules:

1. receipt behaviour is controlled by Ops
2. transaction history is an admin/support tool, not a donor-facing feature

The terminal should stay simple in public use, while still giving staff and support enough operational truth to work safely.

## 2. Donations Ops Profile Contract

The Donations profile should be sent from Ops as part of the paired terminal config.

Minimum Donations profile shape:

```json
{
  "productType": "DONATIONS",
  "merchantId": "string",
  "merchantCode": "string",
  "merchantName": "string",
  "terminalAssignmentId": "string",
  "terminalName": "string",
  "locationId": "string|null",
  "locationName": "string|null",
  "campaignId": "string|null",
  "campaignName": "string|null",
  "fixedDonationAmounts": [500, 1000, 1500, 2000],
  "customAmountEnabled": true,
  "defaultDonationAmount": 500,
  "receiptSettings": {
    "customerReceiptMode": "OFF",
    "merchantReceiptMode": "OFF",
    "reprintEnabled": true
  },
  "thankYouMessage": "Thank you for your donation.",
  "permissionsProfile": {
    "refunds": "OWNER",
    "settings": "OWNER",
    "sync": "MANAGER",
    "history": "OWNER",
    "reprintReceipt": "MANAGER"
  },
  "configVersion": 1,
  "profileVersion": 1,
  "processorMid": "string|null",
  "processorTid": "string|null"
}
```

## 3. Receipt Settings Contract

Receipt behaviour must come from Ops, not from local terminal setup.

Recommended Donations receipt modes:

- `customerReceiptMode = OFF`
- `customerReceiptMode = OFFER`
- `customerReceiptMode = AUTO`
- `merchantReceiptMode = OFF`
- `merchantReceiptMode = AUTO`
- `reprintEnabled = true | false`

Meaning:

- `OFF`
  - do not offer or print a customer receipt
- `OFFER`
  - show the receipt choice after a successful donation
- `AUTO`
  - print automatically without prompting

Donations-specific rules:

- keep wording donation-specific
- do not use sales wording like tax invoice or basket receipt by default
- do not produce VAT-style receipts unless explicitly configured for a compliant use case
- receipt controls on terminal should be read-only unless the synced permissions profile explicitly allows staff access

## 4. Transaction History Purpose

Donations transaction history is an admin/support screen.

It is not a donor-facing screen and should not feel like a retail till journal.

Primary use cases:

- check whether a donation approved
- confirm whether a donation synced
- inspect a refund
- inspect an end-of-day / Z marker
- reprint supported records
- help support reconcile what happened on one terminal

## 5. Transaction History Scope

The history should show:

- approved donations
- declined or cancelled attempts where operationally useful
- approved refunds
- Z / end-of-day markers
- sync state
- timestamp
- amount where applicable
- processor reference if available
- terminal identifier where useful

The history should not:

- look like a product catalog or retail basket journal
- expose donor-sensitive detail beyond what is operationally necessary
- pretend unsynced or failed records have already reached Ops

## 6. History Screen Spec

Screen title:

- `Transaction history`

Default ordering:

- newest first

Recommended top-level filters:

- `All`
- `Donations`
- `Refunds`
- `End of day`
- `Pending sync`

Recommended row types:

### Donation row

Show:

- `Approved donation`
- amount
- time/date
- sync state
- processor reference if present

Example:

- `Approved donation`
- `£10.00`
- `06 May 2026, 04:42`
- `Pending sync`

### Refund row

Show:

- `Approved refund`
- amount
- time/date
- sync state
- processor reference if present

Example:

- `Approved refund`
- `£10.00`
- `06 May 2026, 05:12`
- `Acknowledged`

### Z / end-of-day row

Show:

- `Z-report completed`
- batch snapshot total
- transaction count
- time/date
- processor close state

Example:

- `Z-report completed`
- `£85.00 across 9 donations`
- `06 May 2026, 22:00`
- `Report complete`

### Warning row

For close exceptions, show:

- `Z-report saved not submitted`
- batch snapshot total
- transaction count
- time/date
- `Needs attention`

## 7. History Detail / Reprint Actions

Each row may expose a detail sheet or secondary actions depending on type.

Recommended actions:

- donation row
  - `Reprint receipt` when allowed
- refund row
  - `Reprint refund receipt` when allowed
- Z row
  - `Reprint batch totals`

Suggested row detail fields:

- status
- amount
- timestamp
- sync state
- processor reference
- terminal name
- processor MID/TID if support-level detail is allowed

## 8. Permissions Contract

Donations should rely on Ops role-style permissions rather than local terminal setup.

Recommended Donations permission keys:

- `refunds`
- `settings`
- `sync`
- `history`
- `reprintReceipt`

Recommended values:

- `NONE`
- `USER`
- `MANAGER`
- `OWNER`

Suggested behaviour:

- `history`
  - controls whether transaction history is visible
- `reprintReceipt`
  - controls receipt reprint actions
- `refunds`
  - controls refund access
- `settings`
  - controls terminal settings and unpair
- `sync`
  - controls manual `Sync now`

## 9. Runtime And Storage Expectations

To be fully aligned with the shared App2App blueprint, transaction history should be backed by durable local truth.

That means:

- approved donations saved locally before leaving result flow
- approved refunds saved locally as first-class refund records
- Z completions saved locally as close markers
- each history row keeps a sync state
- Ops acknowledgement updates the local sync state

Recommended sync-state direction:

- `PENDING`
- `SENT`
- `ACKNOWLEDGED`
- `FAILED`

## 10. Reporting Relationship

History is a terminal-support screen.

Ops reporting remains the cross-terminal reporting truth for:

- donation totals
- donation count
- fixed amount breakdown
- custom amount totals
- terminal/location/campaign breakdown
- since last Z
- daily totals
- pending sync warnings

The local history screen should help support explain what happened on one terminal.
It should not try to replace Ops reporting.

## 11. Build Order

Recommended implementation order:

1. finish receipt settings contract parsing from Ops
2. add `customerReceiptMode` and `merchantReceiptMode` to Donations config
3. add local refund records
4. add a dedicated transaction-history screen
5. add local close markers into that history screen
6. wire reprint actions by row type
7. upgrade sync state from `SYNCED` to proper acknowledgement semantics

## 12. Acceptance Standard

This blueprint is implemented successfully when:

- receipt behaviour on terminal matches the Donations Ops profile
- terminal does not need local receipt-mode setup
- transaction history clearly shows donations, refunds, and end-of-day markers
- reprint behaviour is permission-controlled
- pending sync is visible and honest
- the feature feels clearly like `edge+ Donations`, not a retail journal
