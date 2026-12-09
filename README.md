# Install Guard

Blocks every app install (Play Store and APK files) until the correct PIN is entered.
Uses Android's Device Owner policy, so it cannot be bypassed from Settings.

## Build
1. Open this folder in Android Studio (Koala or newer). Let Gradle sync.
2. Build > Build APK(s), or run it on a connected phone.

## One-time setup on the phone
Device Owner can only be set when the phone has no accounts signed in.

1. Remove all Google/other accounts (or factory reset the phone).
2. Install the app (`adb install app-debug.apk`).
3. Enable Developer options > USB debugging.
4. Run on your computer:

       adb shell dpm set-device-owner com.example.installguard/.AdminReceiver

5. Open Install Guard, create a PIN. Installs are now blocked.
6. Add your Google account back if you wish.

## Use
- "Allow installs for 10 minutes" asks for the PIN, then re-blocks automatically.
- Re-blocks after every reboot.
- The app cannot be uninstalled while protection is on.
- "Remove protection completely" (PIN required) undoes everything.

## If you forget the PIN
Factory reset the phone. Keep the PIN safe.

## Block games and websites
- "Block games and apps": tick "Block all games automatically" (suspends every app that
  declares itself a game) and/or tick individual apps. Suspended apps are greyed out and
  cannot be opened. The list is re-applied after every re-block, so games installed during
  an unblock window are caught.
- "Block websites":
  - Domains typed here are blocked in Chrome (incognito is disabled too).
  - For ALL browsers, make a free NextDNS config, block the Gaming category (and any sites),
    and paste its hostname (e.g. abc123.dns.nextdns.io) as the Private DNS. The app then locks
    Private DNS and VPN settings so they cannot be changed.
  - Other browsers (Samsung Internet, Firefox) are not covered by the Chrome list. Block them
    in "Block games and apps" or rely on the DNS filter.

## Activity log (7 days)
- Records every app that is opened, when, and for how long. Older than 7 days is deleted.
- Needs Usage access, once: open "Activity log" in the app and allow it, or from a computer run:

      adb shell appops set com.example.installguard GET_USAGE_STATS allow

- The app collects in the background every 15 minutes and after reboot.
- Websites: Android does not let an app read other apps' browsing. Use the NextDNS log
  (Settings > Logs, retention 1 week). It lists every domain from every browser and app.
