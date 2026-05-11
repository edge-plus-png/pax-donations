# Connectivity Tools Blueprint

## Purpose

Give Edge terminal apps a friendlier, admin-only front door into network setup without forcing users through the full PAX settings experience first.

This is intended for:

- Donations
- Tap
- Go
- POS

## Product Shape

The app should expose a protected `Connectivity tools` screen inside admin/options.

That screen should:

- show current back-office status
- show whether Wi-Fi is connected
- show whether mobile data is connected
- show whether the terminal is online at all
- offer the fastest safe shortcuts into terminal settings
- offer a `Sync now` action

It should not try to become a full settings replacement.

## A920 Findings

Verified on the PAX A920:

- `android.settings.WIFI_SETTINGS`
  - works
  - resolves to `com.android.settings/.Settings$WifiSettingsActivity`
- `android.settings.WIRELESS_SETTINGS`
  - works
  - resolves to `com.android.settings/.Settings$WirelessSettingsActivity`
- `android.settings.APN_SETTINGS`
  - works
  - resolves to `com.android.settings/.Settings$ApnSettingsActivity`

Direct mobile-data / SIM pages were not reliably available:

- `DATA_USAGE_SETTINGS`
- `SIM_SETTINGS`
- `MOBILE_DATA_USAGE`

Those either did not resolve or fell back to a generic resolver path.

## Recommended UX

Buttons:

- `Open Wi‑Fi settings`
- `Open network settings`
- `Sync now`
- `Back`

Supporting note:

- direct mobile-data and SIM toggles are limited on this terminal
- use Wi‑Fi and network shortcuts as the supported routes

## Access Model

This screen should be:

- admin-only
- reached from the hidden admin route
- not visible in the public donation flow

For Donations specifically:

- logo tapped 20 times
- admin PIN
- admin options
- connectivity tools

## Technical Pattern

Use a small shared service to:

- observe current connectivity state with `ConnectivityManager`
- detect Wi‑Fi vs mobile transports
- check whether each settings shortcut is actually resolvable on-device
- build intents for supported shortcuts

Keep launching of intents in the Fragment/Activity layer.

Keep sync requests in the ViewModel layer.

## Reuse Guidance

This same screen pattern should work across products with only small wording changes.

Shared:

- connectivity state
- shortcut detection
- settings intents
- sync button

Product-specific:

- admin entry route
- copy
- top-bar styling
- back-office service wording
