# Revlo — native Android (Kotlin + Jetpack Compose)

Native rewrite of the Expo app in `../PushUpAI`. Android only.

| Area | Built with |
|---|---|
| UI | Jetpack Compose + Material 3, Navigation Compose |
| Local data | Room (alarms, wake-ups, mission history) + DataStore (settings) |
| Alarms | `AlarmManager.setAlarmClock()` → `AlarmReceiver` → `AlarmRingService` (foreground, loops on the ALARM stream, full-screen intent) |
| Reboot | `BootReceiver` re-registers alarms after reboot / time change / update |
| Auth + backup | Supabase (`supabase-kt`): email/password, reset code, `user_data` sync |
| Missions | CameraX (push-ups, scan), step-detector sensor (walk), OpenAI via the Supabase `openai` Edge Function |

## Build

1. Install **Android Studio** (it bundles the JDK and Android SDK).
2. **File → Open** → this `RevloAndroid` folder. Let Gradle sync (first sync downloads everything).
3. Check `local.properties` has your Supabase values:
   ```
   SUPABASE_URL=https://<project-ref>.supabase.co
   SUPABASE_KEY=<publishable or legacy anon key>
   ```
4. Plug in a phone (USB debugging on) and press **Run**.

To build an APK: **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.

## How an alarm rings

1. Saving an alarm schedules its **next** occurrence with `setAlarmClock` (exact, wakes from Doze).
2. At that time `AlarmReceiver` starts `AlarmRingService`, which plays the tone in a loop at max alarm volume
   (the volume is pinned while it rings), vibrates, and posts a full-screen notification.
3. The full-screen intent opens `MainActivity` over the lock screen, which routes straight to the mission.
4. The service keeps ringing until the mission completes and calls `AlarmRingService.stop()`.
5. When it fires, a repeating alarm schedules its following occurrence; a one-time alarm turns itself off.

Settings → **Alarm reliability** checks notifications, exact alarms, full-screen permission (Android 14+),
battery optimisation, and the OEM Autostart page (Xiaomi, Vivo, Oppo, Huawei, OnePlus), and has a 10-second test alarm.

## Notes

- Same `applicationId` as the Expo build (`com.haider_oneroot.PushUpAI`). Installing over the old app only works
  if both are signed with the same key. Otherwise uninstall the old app first.
- Data is not carried over from the Expo app on the phone. Signed-in users get their alarms and wake-up history
  restored from the Supabase `user_data` backup on first sign-in.
- Supabase sessions don't carry over either, so users sign in once more.
