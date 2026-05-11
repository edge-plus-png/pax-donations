# Edge Donations Runtime Alignment

Updated: 26 Apr 2026

This note checks `edge Donations` against the shared Edge App2App runtime baseline in:

- [app2app-blueprint.md](/Volumes/PortableSSD/Projects/edge-tap/docs/app2app-blueprint.md)
- [donations-profile-and-history-blueprint.md](/Volumes/PortableSSD/Projects/pax-donations/docs/donations-profile-and-history-blueprint.md)

It is not a product-feature note.

It is a runtime checklist for:

- payment outcome handling
- local-first persistence
- terminal-to-host reporting
- background recovery
- close / Z durability
- terminal identity

## Overall read

`edge Donations` is broadly aligned on the payment-runtime side.

Strong areas already in place:

- hardened POSitive sale flow
- approved / declined / cancelled classification
- local-first donation persistence
- queued offline upload
- quiet retry behaviour
- protected close-day flow
- terminal identity separation at the config level

Main gaps still to close for full blueprint alignment:

1. sync state is still `PENDING / FAILED / SYNCED`, not `PENDING / SENT / ACKNOWLEDGED`
2. close records are operationally durable in flow, but not yet persisted as their own first-class local close entities
3. refunds are processor-led, but not yet written back into Donations local history / Ops reporting as durable refund records
4. MID / TID are still partly config-driven rather than fully runtime-learned
5. sync truth is still one combined lane, not clearly split into settings / sales / close

## Checklist

### 1. Merchant-facing payment outcome contract

Blueprint target:

- merchant-facing result should effectively land as `Approved`, `Declined`, or explicit `Cancelled`
- `Unknown` should stay internal
- known failures should not drift back into vague recovery states

Current Donations state:

- aligned

Evidence:

- [PositivePaymentCoordinator.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/service/PositivePaymentCoordinator.kt)
- [DonationProcessingViewModel.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/ui/donation/DonationProcessingViewModel.kt)

Notes:

- approved processor callbacks map to `APPROVED`
- explicit cancels map to `CANCELLED`
- known failures and timeout-style failures map to `DECLINED` or operationally failed states rather than a public `UNKNOWN`
- recovery logic is already much closer to the shared blueprint than the earlier Donations versions

### 2. Local-first persistence

Blueprint target:

- important events should be saved locally first
- live trading should not depend on Ops being reachable

Current Donations state:

- mostly aligned

Evidence:

- [DonationEntity.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/local/DonationEntity.kt)
- [DonationDao.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/local/DonationDao.kt)
- [DefaultDonationRepository.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/repository/DefaultDonationRepository.kt)
- [DonationProcessingViewModel.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/ui/donation/DonationProcessingViewModel.kt)

Notes:

- approved donation records are written locally with sync state before upload
- queued upload is already part of the normal flow
- trading does not stop just because Ops is offline

Gap:

- close-day records are not yet their own local persisted entity
- refund records are not yet saved locally as first-class transaction history entries

### 3. ACK-based outbound reporting

Blueprint target:

- terminal-to-host events should move through:
- `pending`
- `sent`
- `acknowledged`

Current Donations state:

- partially aligned

Evidence:

- [DonationSyncStatus.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/domain/model/DonationSyncStatus.kt)
- [DonationDao.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/local/DonationDao.kt)
- [QueuedBackOfficeSyncService.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/service/QueuedBackOfficeSyncService.kt)

Current model:

- `PENDING`
- `FAILED`
- `SYNCED`

Gap:

- `SYNCED` is effectively standing in for acknowledged success
- there is no separate `SENT` state
- this means Donations is reliable enough for retry, but it is not yet following the shared ACK-state model exactly

Recommended next change:

- replace `SYNCED` with `ACKNOWLEDGED`
- optionally add explicit `SENT`
- keep retry logic based on absence of acknowledgement, not “attempted upload”

### 4. Self-healing sync

Blueprint target:

- quiet background retry
- retry after meaningful events
- no noisy permanent sync loop

Current Donations state:

- aligned enough for current runtime

Evidence:

- [QueuedBackOfficeSyncService.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/service/QueuedBackOfficeSyncService.kt)
- [AdminConnectivityViewModel.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/ui/admin/AdminConnectivityViewModel.kt)

Notes:

- retries run on network regain / foreground / manual sync paths
- queued donations flush automatically
- app already keeps working offline

Gap:

- the service still presents one broad back-office sync truth rather than clearly separated lanes

### 5. Separate sync lanes

Blueprint target:

- separate:
- settings sync
- sales upload
- close upload

Current Donations state:

- not fully aligned

Evidence:

- [BackOfficeConnectionState.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/domain/model/BackOfficeConnectionState.kt)
- [QueuedBackOfficeSyncService.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/service/QueuedBackOfficeSyncService.kt)

Current model:

- one `BackOfficeConnectionState`
- one status enum
- one pending count

Gap:

- Donations cannot yet honestly say:
- settings retrying
- sales up to date
- close waiting

Recommended next change:

- split connection truth into:
- `settingsSyncState`
- `salesUploadState`
- `closeUploadState`

### 6. Close / Z durability

Blueprint target:

1. save close snapshot locally
2. mark pending for host acknowledgement
3. run processor close
4. upload close record to Ops
5. retry until acknowledged

Current Donations state:

- partially aligned

Evidence:

- [AdminReportViewModel.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/ui/admin/AdminReportViewModel.kt)
- [PositivePaymentCoordinator.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/service/PositivePaymentCoordinator.kt)
- [PaxReceiptPrinter.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/service/PaxReceiptPrinter.kt)

Notes:

- Donations has a protected `Close day` flow
- POSitive reconciliation can be launched
- Donations syncs and prints day totals after return

Gap:

- there is no dedicated local close record entity yet
- close upload is not yet tracked independently from general donation upload
- Ops acknowledgement of close is not yet modelled as a first-class durable record

Recommended next change:

- introduce `CloseRecord`
- store one row per close attempt/snapshot locally
- upload and acknowledge closes separately from donation sales

### 7. Terminal identity model

Blueprint target:

- keep these separate:
- merchant-facing terminal name
- assignment id
- processor MID
- processor TID
- device serial / device terminal id

Current Donations state:

- mostly aligned at the config level

Evidence:

- [PreferencesDataSource.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/local/PreferencesDataSource.kt)
- [DonationRecord.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/domain/model/DonationRecord.kt)
- [QueuedBackOfficeSyncService.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/service/QueuedBackOfficeSyncService.kt)

Notes:

- merchant code, assignment id, MID, and TID metadata are separate fields
- donation records also keep provider transaction ids

Gap:

- MID / TID are still partly maintained from pairing/config instead of being fully learned from live processor runtime callbacks / receipt parsing

Recommended next change:

- prefer runtime capture of real MID / TID after trade
- upstream them automatically to Ops
- keep manual config as fallback only

### 8. Refund runtime handling

Blueprint target:

- refunds should be durable terminal truth where supported by product
- terminal-to-host reporting should include them if the product owns them

Current Donations state:

- partially aligned

Evidence:

- [AdminReportViewModel.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/ui/admin/AdminReportViewModel.kt)
- [PositivePaymentCoordinator.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/data/service/PositivePaymentCoordinator.kt)
- [ReceiptPrinter.kt](/Volumes/PortableSSD/Projects/pax-donations/app/src/main/java/uk/edge/donations/domain/service/ReceiptPrinter.kt)

Notes:

- POSitive refund flow exists
- refund receipt printing exists

Gap:

- approved refunds are not yet saved as local donation/refund records
- refunds are not yet uploaded as durable refund events to Ops

Recommended next change:

- add local refund record persistence
- upload refund events using the same ACK model as donations

## Practical status

### Safe to say already aligned

- App2App sale runtime
- merchant-facing payment outcomes
- local-first approved-donation persistence
- offline-first queued sales upload
- self-healing retry basics
- protected close-day UX
- terminal identity separation in config

### Still worth tightening before calling it the full shared runtime

- move sync state to true ACK terminology
- add durable local close records
- add separate close upload lane
- add durable refund records
- learn MID / TID from runtime instead of relying on manual/admin values

## Recommended next order

1. add durable `CloseRecord` local storage and close upload acknowledgement
2. split sync truth into `settings / sales / close`
3. upgrade donation sync state to explicit ACK model
4. write refunds into local/Ops reporting
5. capture runtime MID / TID automatically

## Bottom line

`edge Donations` already shares the most important runtime rules from the shared App2App blueprint.

The remaining work is not “make Donations behave like Tap.”

It is:

- finish the durable host-reporting model
- finish close truth
- finish refund truth
- finish runtime identity capture

That keeps Donations donation-first at the product layer while still bringing it fully onto the shared Edge terminal runtime baseline.
