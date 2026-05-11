# Edge Donations Terminal Pairing And Sync Requirements

## Purpose

These requirements define the minimum acceptable pairing and sync experience for pilot rollout of the `edge-tap` terminal app.

The core rule is simple:

- onboarding a merchant and connecting a terminal must be easy enough to do reliably in the field

## Product Goal

The terminal should be quick to board, hard to misconfigure, and resilient once connected.

The terminal setup should feel closer to pairing a device than manually configuring an integration.

## Requirements

### 1. Merchant And Terminal Setup Must Be Simple

- A merchant should not need to type long API keys during normal setup.
- A field engineer or operator should be able to connect a terminal in a few short steps.
- The happy path should be fast enough for pilot rollout without support-heavy handholding.

### 2. Long API Keys Are Not The Normal UX

- Long static API keys may exist behind the scenes, but they should not be the main setup method on-device.
- If a secret is needed, the terminal should receive it automatically after a short pairing step.
- Manual long-key entry is acceptable only as a fallback or support path.

### 3. Pairing Should Use A Short Code Or QR Flow

- The preferred pairing model is a short-lived pairing code or QR code.
- Edge/back office should create the pairing token.
- The terminal should exchange the short token for its long-lived terminal credential.
- Pairing should clearly bind the terminal to:
  - merchant
  - location
  - terminal record

### 4. Terminal Identity Must Be Stable

- Once paired, the terminal should keep a stable identity.
- The terminal should not drift between merchants because of hardcoded or stale identifiers.
- The terminal should always know which merchant/location/terminal record it belongs to.

### 5. Sync Must Be Resilient

- Payments and sync events must queue if the connection drops.
- The app should retry automatically.
- Temporary outages should not require re-pairing.
- The app should recover cleanly after:
  - network loss
  - temporary server errors
  - terminal sleep/restart

### 6. Connection Status Must Be Clear

- The terminal UI should show whether sync is:
  - connected
  - retrying
  - offline
  - needs attention
- Staff should not need to guess whether the terminal is connected.

### 7. Support Path Must Be Safe

- If pairing fails, there should be a support-friendly recovery path.
- Reconnecting a terminal should not create duplicate merchants or duplicate terminal records.
- Resetting a broken pairing should be deliberate and traceable.

## Phase 1 Expected Flow

1. Edge admin creates merchant, location, and terminal record in the back office.
2. Back office generates a short pairing code or QR.
3. Terminal enters the code or scans the QR.
4. Terminal exchanges that for a durable terminal credential.
5. Terminal stores the credential securely.
6. Terminal syncs payments and operational state automatically.

## Non-Goals For Phase 1

- Billing
- complex self-serve merchant admin on terminal
- multi-step role management on terminal
- manual configuration as the primary user journey

## Acceptance Standard

The pilot setup is good enough when:

- a new merchant can be created quickly in the back office
- a demo terminal can be paired without typing a long secret
- the terminal stays connected without frequent manual repair
- a real payment appears in staging reliably after pairing
