# Revlo — Play Console setup

Everything to paste into Google Play Console, in the order Play Console asks for it.

| | |
|---|---|
| Package name | `com.haidernadaf.revlo` (permanent once uploaded) |
| Upload file | `app/build/outputs/bundle/release/Revlo-v12-release.aab` |
| Images | this folder: `app-icon-512.png`, `feature-graphic.png`, `screenshot-01…06.png` |

---

## 1. Create app
Play Console → **Create app**
- App name: **Revlo – Mission Alarm Clock**
- Default language: English (United States)
- App or game: **App** · Free or paid: **Free**
- Tick both declarations → **Create app**

---

## 2. Main store listing
**App name** (max 30): `Revlo – Mission Alarm Clock`

**Short description** (max 80):
```
The alarm you can't snooze. Do push-ups, squats or maths to turn it off.
```

**Full description:**
```
Revlo is the alarm clock you can't snooze your way out of. When it rings, the only way to turn it off is to complete a mission — so by the time it stops, you're out of bed and awake.

PICK YOUR MISSION
• Push-ups — your camera counts every rep live, 10… 9… 8… alarm off.
• Squats — the same live counting, standing up.
• Walk — take a set number of steps.
• Maths — solve a few sums. No camera, no internet.
• Object scan — photograph something around you.
• Item search — look up any food or exercise.
Choose Easy, Medium or Hard for each alarm.

NO SNOOZE. NO ESCAPE.
• The alarm keeps ringing until the mission is done.
• Opening the app always takes you straight back to your mission.
• Rings over the lock screen at full volume.

WORKS OFFLINE
Push-ups, squats, walk and maths work without internet. Camera counting happens on your phone — the camera images are never uploaded.

BUILD YOUR STREAK
See your wake-up streak, how fast you turned the alarm off, and every rep and step you've done.

RELIABLE ON EVERY PHONE
Some phones stop alarm apps in the background. Revlo walks you through the exact settings for your phone — Samsung, Xiaomi, Redmi, Poco, Vivo, iQOO, Oppo, Realme, OnePlus and more — so your alarm always rings.

Set your alarm, pick a mission, and start every morning with a win.
```

**Graphics:** app icon `app-icon-512.png` · feature graphic `feature-graphic.png` · phone screenshots `screenshot-01.png` to `screenshot-06.png` in order.

**Category:** App category **Health & Fitness** · Tags: Alarm clock, Fitness, Habit tracker (pick the closest offered)

**Contact details:** email **hydarnadaf67@gmail.com** · website: your legal site's home page.

---

## 3. App content (Policy → App content)

### Privacy policy
Your legal site + `/privacy-policy`

### App access
Choose **All or some functionality is restricted** → **Add instructions**:
- Name: `Reviewer account`
- Username: *a spare email you create an account with in Revlo*
- Password: *its password*
- Any other information:
```
1. Log in with the account above.
2. Settings tab → Alarm reliability: tap Fix on each item and allow it (notifications, alarms & reminders, display over other apps, battery). Revlo blocks saving an alarm until these are on, so the alarm reliably rings.
3. Alarms tab → + → set a time 1–2 minutes ahead → Add Mission → Math (no camera needed) → Save Alarm.
4. When it rings, solve the sums to turn it off.
```
> Create this account in the app before submitting, and keep it working. Wrong or missing reviewer logins are a common reason for rejection.

### Ads
**No, my app does not contain ads.**

### Content rating
Start questionnaire → category **Utility, Productivity, Communication, or Other** → answer **No** to violence, sexual content, language, controlled substances, gambling. "Does the app share the user's location?" **No**. "Can users interact or exchange content?" **No**. Expect **Everyone / PEGI 3**.

### Target audience and content
Age groups: **13–15, 16–17, 18 and over**. Appeals to children: **No**.

### Data safety
| Question | Answer |
|---|---|
| Does your app collect or share any required user data types? | **Yes** |
| Is all user data encrypted in transit? | **Yes** |
| Do you provide a way for users to request that their data is deleted? | **Yes** — URL: legal site + `/delete-account` |

Data types (for each: **Collected = Yes, Shared = No**):

| Data type | Purpose | Required or optional |
|---|---|---|
| Personal info → **Email address** | Account management, App functionality | Required |
| Personal info → **Name** | Account management | Optional |
| Personal info → **User IDs** | Account management | Required |
| Photos and videos → **Photos** (object scan only; tick **processed ephemerally**) | App functionality | Optional |
| Health and fitness → **Fitness info** (push-ups, squats, steps) | App functionality | Optional |
| App activity → **In-app search history** (item searches) | App functionality | Optional |
| App activity → **Other actions** (alarms, mission and wake-up history) | App functionality | Required |

Why "Shared = No": Supabase, OpenAI and Resend process data **on Revlo's behalf** as service providers, which Google does not count as sharing. Push-up and squat camera frames never leave the phone, so they are not collected.

### Government apps / Financial features / Health
Not a government app · No financial features · Health apps declaration: Revlo is a fitness-tracking alarm, not a medical app → choose the fitness/activity option if asked, no medical claims.

---

## 4. Sensitive permission declarations
These forms appear after you upload the bundle (Policy → App content, or during release review).

**Exact alarms (USE_EXACT_ALARM)**
```
Revlo is an alarm clock. Its core function is to ring at the exact time the user sets, every day or once. Exact alarms are required for the alarm to ring on time.
```
→ Use case: **Alarm clock**.

**Full-screen intent (USE_FULL_SCREEN_INTENT)**
```
When an alarm rings, Revlo shows the alarm full-screen over the lock screen so the user can see it and complete their wake-up mission. This is the standard alarm clock behaviour.
```
→ Use case: **Alarm clock / alarms**.

**Foreground service — Media playback**
```
Plays the user's chosen alarm sound in a loop while the alarm is ringing, until the user completes their mission. Starts only when an alarm goes off and stops as soon as the mission is complete.
```

**Foreground service — Special use**
```
While the user has at least one alarm switched on, Revlo keeps a low-priority notification ("Revlo alarm active") so phone makers' battery managers do not stop the app and silently delete its scheduled alarms. It does no other work, uses no location, camera or network, and stops when all alarms are switched off.
```
→ Google asks for a **video link**: record your screen (YouTube unlisted or Google Drive link) showing: open Revlo → create an alarm 1 minute ahead → the "Revlo alarm active" notification → lock the phone → alarm rings over the lock screen → complete the Math mission → alarm stops.

> Risk to know: Google is strict about "special use" services. If it is rejected, tell Claude — the keep-alive service can be removed (Android's own alarm system still works; only some phone brands then need their battery setting changed, which the app already guides).

---

## 5. Closed testing (14 days for a personal account)
1. **Testing → Closed testing → Create track** (or use "Alpha").
2. **Testers:** add the same email list or Google Group you use for Glowsona AI (12+ people).
3. **Create new release** → upload `Revlo-v12-release.aab` → release name `12` → release notes:
   ```
   First test release of Revlo: mission alarms (push-ups, squats, walk, maths, scan, search), streaks, and reliability setup for every phone brand.
   ```
4. Save → Review release → **Start rollout to Closed testing**.
5. Copy the **opt-in link** and send it to testers. Ask each to: join → install from Play → finish Alarm reliability → set and complete at least one alarm in the first days.
6. Play App Signing: accept Google's default (Google manages the app signing key; your upload key is the one in `revlo-signing`).

## 6. Production
After 12+ testers have stayed opted in for 14 days, Dashboard shows **Apply for production**. Answer Google's questions about the test, submit, and wait for review. Then roll out (e.g. 20% first, then 100%).
