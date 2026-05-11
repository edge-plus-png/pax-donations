# Edge Donations

`Edge Donations` is a standalone Android payment terminal foundation for PAX-compatible devices. It is intentionally narrow: fast amount entry, card payment flow, clear results, recent transactions, simple totals, and owner-only controls.

## What is included

- Kotlin Android app with MVVM + Repository pattern
- Clean split between `ui`, `domain`, and `data`
- Room-backed local transaction history
- DataStore-backed feature flags and owner PIN storage
- Mock `PaymentService` for local development and demos
- Explicit `PaxPositivePaymentService` seam for later POSitive / PAX hookup
- Owner-only refunds, history, totals, and settings

## Project structure

```text
app/src/main/java/uk/edge/tap/
  core/        formatting, hashing, calculator support
  data/        Room, DataStore, repository, payment/auth implementations
  domain/      models, repository interfaces, service contracts
  ui/          fragments, view models, adapters, activity host
```

## Owner mode

- Default owner PIN: `1234`
- Owner mode does not persist across app restarts in memory; it is an active session unlock
- PIN can be changed from Settings once owner mode is enabled

## Multi-merchant terminal flow

- Merchants now sign in on the terminal before taking payments
- The active merchant session scopes home state, transactions, totals, and refunds
- Each stored transaction carries merchant identity plus routing metadata (`MID` and `TID`)
- The current terminal build ships with a local merchant catalog for scaffolding:
  - `Cedar Cafe` / code `CEDAR` / PIN `2580`
  - `Riverside Deli` / code `RIVER` / PIN `4826`
  - `Market Bakery` / code `MARKT` / PIN `7319`
- Owner mode remains separate from merchant sign-in
- Future PAX integration should use the signed-in merchant's `MID` and `TID` inside `PaxPositivePaymentService`

## Feature flags

The following are toggleable in Owner Settings:

- Named payment
- Split bill
- Basic calculator

Default flags:

- Named payment: on
- Split bill: off
- Basic calculator: off

## Mock payment behaviour

The mock payment service is deterministic so support and QA can test outcomes quickly:

- Normal reference: approved
- Reference containing `DECLINE`: declined
- Reference containing `ERROR`: error
- Reference containing `UNKNOWN` or `TIMEOUT`: unknown state
- Reference containing `REAL`: routes into the PAX adapter stub

## Future PAX / POSitive integration

The integration seam lives in:

- `app/src/main/java/uk/edge/tap/data/service/PaxPositivePaymentService.kt`

The supplied POSitive materials show two likely production adapter approaches:

- App2App via `com.eft.libpositive.PosIntegrate` with result/status broadcasts
- POSitive WebLink via localhost requests to `https://localhost:8080/POSitiveWebLink/1.0.0/rest/transaction`

Reference:

- [POSitive App2App Integration](https://paxuk.gitbook.io/positive-app2app)

## Build notes

- Gradle wrapper is included
- Target toolchain is Android Gradle Plugin `8.5.2` with Kotlin `1.9.24`
- Java 17 is expected by the Gradle configuration
- On this Mac, the project builds cleanly with Android Studio's bundled JBR at `/Applications/Android Studio.app/Contents/jbr/Contents/Home`

## Quick commands

```bash
scripts/build_debug.sh
scripts/install_debug.sh <adb-serial>
scripts/payment_debug.sh prepare <adb-serial>
scripts/payment_debug.sh capture <adb-serial>
```

Examples:

```bash
scripts/install_debug.sh emulator-5554
scripts/install_debug.sh HA1TK5QL
scripts/payment_debug.sh prepare 0821081987
scripts/payment_debug.sh capture 0821081987
```

Payment debugging:

- `prepare` clears the A920 log buffers before a single controlled payment attempt
- `capture` stores a debug bundle under `debug_logs/` with:
  - full logcat
  - filtered POSitive / `Edge Donations` lines
  - crash buffer
  - current activity stack
  - package state for `uk.edge.donations.debug`, `com.eft.positive`, and `com.eft.eftp2pe`

## Local verification status

- Debug build completed successfully on April 1, 2026
- APK output: `app/build/outputs/apk/debug/app-debug.apk`
- Debug APK installed successfully on `emulator-5554`
- `adb` is available via `~/Library/Android/sdk/platform-tools/adb`
- The currently visible `adb` devices are a Lenovo tablet (`HA1TK5QL`) and an emulator (`emulator-5554`)
- The PAX A920 was not visible to `adb` during this session
- Multi-merchant terminal changes compile successfully
