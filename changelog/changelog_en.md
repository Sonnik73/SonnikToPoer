# What's new in SonnikToPower

## 1.66
- Open My gym in Inventory to add a preacher bench. If you already have the full 1.65 preset, only the new bench will appear
- Added preacher hammer curls and barbell preacher curls. Search for “preacher bench” to see both alongside the dumbbell preacher curl
- Your dumbbell preacher curl keeps its history and place in templates. It still works with an adjustable bench

## 1.65
- Open My gym in Inventory to select equipment, including a 16 kg kettlebell and 5, 10 and 20 kg bags. Enter barbell, plate and dumbbell weights per set
- 32 new exercises include technique cues and rep ranges. Filter by My gym to see exercises for your equipment
- Choose a rope, straight bar or curved bar for high pulley exercises. Each set saves the attachment and the weight

## 1.64
- 60 new gym exercises include technique cues, target muscles and rep ranges
- Filter by machines, cables, Smith machine or assisted machine while building a workout. Search by familiar gym names in English or Russian
- For assisted pull-ups and dips, enter the assistance shown on the stack. The app subtracts it from your body weight

## 1.63
- Statistics now has separate overview and exercise tabs. The health tab appears when watch data is available. Tap a metric to switch charts
- Search exercises by name and open a chart for the same period you selected in Statistics
- Workout cards show your previous result and target on separate lines. History, measurements, exercise and equipment lists, and settings have clearer layouts

## 1.62
- Redrawn front and back views show individual muscle heads, tendons and joints
- Open the full-screen map. Double-tap an area or pinch out to zoom, then select a muscle to check recovery or weekly volume
- Select muscles by name using TalkBack actions. Updated illustrations in measurements, the widget and the weekly summary

## 1.61
- Open the calendar in History to select a day and compare the current month with the same portion of last month
- Set goals for monthly workouts, exercise results, body weight and measurements. Your backups now include goals
- View overall statistics and exercise charts for the past 90 days

## 1.60
- Enable app lock in Settings. Android checks your device credentials or supported biometrics
- Save a password-protected backup as a .stp file. Lost passwords cannot be recovered. Plain JSON and automatic backups remain unencrypted
- Preview and copy a diagnostic report without log entries in About
- Use TalkBack actions to move between chart values and hear their dates

## 1.59
- Settings explain where data is stored and how to remove backups
- Disconnect Garmin and erase watch data without deleting workouts. Clearing workout metrics including manual entries is optional
- Android Auto Backup is disabled. Save a JSON file or set up backups in the app before changing phones
- Statistic icons no longer cover large numbers
- Autosave pauses on conflict. Recover the previous copy in Settings
- Charts only count completed workouts

## 1.58
- Start your first workout from scratch, use a ready-made template or restore your log from a file
- Resume at the top of the home screen with the exercise name and set count. You can discard an empty workout
- Choose a silhouette on the muscle map. Timer notifications are requested after the first set
- Readiness shows the date and update time. You can turn off advice

## 1.57
- Review the backup date, workout count and measurements before restoring. Undo the last restore on this phone
- Unreadable or unsupported backups are no longer connected for automatic writes
- Weekly counts and overall statistics include completed workouts with logged sets or watch data
- Sync respects the wait requested by Garmin even when it exceeds 24 hours

## 1.56
- The sync button in Garmin settings now works past the daily request limit and during the pause after Garmin’s refusal — fresh data no longer waits until tomorrow
- Right after a refusal it retries no more than once a minute, each next refusal doubles the wait; a deadline named by Garmin itself is kept
- When the limit is used up or Garmin asks to wait, the button reads “Sync anyway”, and the message explains why it did not work

## 1.55
- New “Watch data” home screen widget: readiness, sleep, resting heart rate, steps, stress, Body Battery and HRV at a glance
- Same look and background transparency as the muscle widget; resizable, and tapping it opens the daily metrics
- The widget appears in the widget list after the first sync with the watch; both widgets now have their own names in the list

## 1.54
- Garmin sync is gentler with the server’s limits: requests are paced and stay within a daily allowance, while sleep, HRV and history are fetched every 6 hours
- On “too many requests” the app now waits an hour or longer (previously 15 minutes); settings show the next attempt time
- Fitness age is read in the form the server actually sends — previously it stayed empty with a warning

## 1.53
- All Garmin watch data, not just workouts: daily metrics, heart rate and Body Battery through the day, sleep, HRV, stress, oxygen, breathing, water, weight and fitness age
- New “Daily metrics” screen behind the “Readiness” card: flip through the days
- Watch activities count toward the weekly load; a year of history is fetched and recent days are re-read

## 1.52
- Garmin watches sync over the official Garmin Connect API (GitHub build, your own key from Garmin settings)
- Workouts get heart rate, duration and calories from the watch; a “Readiness” card on the home screen uses sleep, resting heart rate and stress
- The workout screen shows the heart-rate chart, zones and recovery after sets; statistics add “Sleep and recovery” and weekly heart-rate load

## 1.51
- The “Per week” tile label is shorter now — no two-line wrap, stat rows stay even

## 1.50
- Clearer statistics: the Workouts, Sets and Tonnage tiles now compare against the previous period — “↑ +3” or “↓ 12 %”
- “This week” and “This month” tiles replaced by “Per week on average” over the selected period
- Watch tiles are grouped under a “Watch data” heading; “Avg. max heart rate” renamed to “Avg peak HR”
- Exercise stats explain that the estimated maximum is calculated with the Epley formula, not a set you did

## 1.49
- The app is four times smaller — 2.2 MB instead of 8.3: R8 shrinking enabled
- Android SDK 36 and all libraries updated (Compose, Kotlin, Room)
- UI tests now run on every CI build — screen regressions surface immediately
- The “Repeat” button in history is more compact; hidden muscles in templates show “+3” instead of a trailing phrase

## 1.48
- A more detailed muscle map: hands are palms with a thumb instead of ovals, feet with toes pointing out
- Front traps run as a continuous slope from the neck to the shoulder; the neck gets sternocleidomastoid lines
- Serratus muscles follow the rib arcs at an angle; the quad’s medial head connects to the middle of the thigh

## 1.47
- New “Cyberpunk” palette: Night City neon yellow and cyan, glowing on the dark background

## 1.46
- Statistics: “41 780 kg” instead of “41780” — easier to read
- Charts: labels only on key points, no crowded “12 kg 12 kg 12 kg”
- Measurements: changes colored green or orange by direction
- Workout: more compact exercise cards, recovery hours in the menu
- History: month headers and a “Repeat” button
- Templates: the recovering-muscles list no longer breaks the card
- Set input: ± buttons for weight and reps — no keyboard

## 1.45
- Updates install from within the app: the APK downloads in the background with progress, and “Install” opens the system installer — no browser needed
- An already downloaded update is offered for install on the next app start

## 1.44
- New app icon: a tilted dumbbell on a blue gradient
- Home: a header with this week’s workouts, your week streak and a Start workout button
- Statistics: icons on the tiles, charts with gradients
- Cards with a soft shadow and rounder corners, a more visible active tab

## 1.43
- A double tap no longer creates two workouts or opens a screen twice
- A workout is finished at the time of its last set: a forgotten or reopened workout no longer skews muscle recovery
- Restoring an old backup now adds the newer exercises and muscles
- Backups also refresh after editing templates or equipment
- Before / Now: legs and arms no longer overlap the body; dialogs stay open on rotation

## 1.42
- Body measurements: a Before / Now switch — the figure shows how your girths changed since the first measurement (exaggerated to be visible), labels show cm and the change since the start

## 1.41
- Fixes: note, body weight, watch data and finishing a workout no longer overwrite each other
- Save as template and History no longer count warm-up sets
- Invalid numbers (“1.2.3”, too large) are highlighted in red instead of silently dropped
- The rest timer keeps counting after the app is unloaded or the phone restarts
- Updates download the regular build, not the F-Droid one; the widget and backup restore no longer stutter the screen

## 1.40
- During a workout, an exercise with all planned sets done collapses into one line with its name and “3 of 3”; tap to expand, or ↑ to collapse again

## 1.39
- Body measurements: added hips, thigh and calf — dashed lines on the figure, fields in Measure now and charts in the history

## 1.38
- Body measurements: a figure on the home screen with dashed lines — biceps, forearm, chest, waist — showing the latest values and change; Measure now saves girths in cm with the date, plus a history with a chart

## 1.37
- A more feminine female muscle map: slimmer waist, wider hips, narrower shoulders, fuller chest, long hair with a bun

## 1.36
- A female muscle map: the app asks once on first launch, and you can switch in Settings → Appearance — figure, proportions and chest shape change on the maps, the widget and the share card

## 1.35
- Links to GitHub in About: star the project and leave feedback, an idea or a bug report

## 1.34
- Reproducible build for F-Droid: the F-Droid version will carry the same signature as GitHub, so you can switch between them without reinstalling

## 1.33
- F-Droid preparation: a separate build without Google services and without network access; refreshed store description and screenshots

## 1.32
- What each muscle does: on the map, “What this muscle does” for the selected one (with an Exercises button listing all exercises for it) and “How the muscles work” — all muscles in one list with descriptions

## 1.31
- New muscles on the map: brachialis, brachioradialis, serratus anterior, teres major, infraspinatus (rotator cuff) and tibialis anterior; muscles of all default exercises reviewed (updated where you have not changed them)
- A more detailed, three-dimensional muscle map: light and shade, collarbones, sternum, spine
- 20 new exercises: on the pull-up bar and for the new muscles

## 1.30
- A more compact rest timer: one row with ±15 s, the time and Skip, plus a thin progress line — more room for your sets

## 1.29
- A backup file on Google Drive without Google sign-in, as in Pin: create it via the Save to… dialog and the app keeps it updated after workouts; on a new phone your data is restored from that file

## 1.28
- Update checks, as in Pin: on start (at most every 6 hours) and with a button in Settings; the new version downloads from GitHub
- Backups on Google Drive: automatically every 12 hours if data changed, and on demand; restore from a list of backups

## 1.27
- Background transparency for the Muscle status widget: a slider in Settings from solid to fully transparent, as in Pin

## 1.26
- Appearance settings: light, dark or system theme and seven color palettes — Steel, Forest, Sunset, Amethyst, Graphite and the themed Forge and Garrison; Wallpaper on Android 12+
- Black background in the dark theme for AMOLED screens

## 1.25
- Preparing to share data with the author's other apps

## 1.24
- Fixed: the keyboard no longer stays open on the workout screen after saving a set

## 1.23
- Statistics → By exercise is sorted by the number of workouts in the selected period, most frequent first

## 1.22
- Value labels on charts: numbers above points and bars; tap or drag to see the exact value and date
- Period selection in statistics: Week, Month, Year, All — for overall and per-exercise stats

## 1.21
- Filters in the exercise list: search by name or muscle, body area (chest, back, shoulders, arms, core, legs) and equipment; a found counter and Reset

## 1.20
- GPL-3.0 license: the app is now open source and being prepared for F-Droid and IzzyOnDroid
- Version code is now fixed (1.20 → 120) instead of the build number — updates install as before

## 1.19
- Swipe left and right to switch between Workout, History, Statistics, Exercises and Inventory; Back returns to Workout

## 1.18
- How-to for all 63 default exercises: setup, movement and the main mistake to avoid. Your exercises with the same names got it automatically
- The ⓘ icon next to an exercise in a workout shows the technique; edit it in the exercise dialog

## 1.17
- Report image, CSV and backup file names include date and time: SonnikToPower-2026-10-08_14-35.png

## 1.16
- “Share results” on the Statistics screen: an image with your week — workouts this week, in 30 days and in total, weeks in a row, volume and kcal, muscles trained this week and the week's records. Sent via the regular Share menu to any messenger

## 1.15
- More detailed muscle map: fibers follow each muscle's shape (fanning on the chest, delts, lats and glutes, arcing along the limbs), veins on the arms, lower abdomen and calves, light tendons — kneecap, Achilles, elbow and back of the knee

## 1.14
- “Build a workout for rested muscles” button in templates: creates a template of 4–6 exercises for the longest-rested muscles, skipping exercises that load muscles still recovering; familiar exercises are preferred, compound ones come first. The template opens for editing right away

## 1.13
- 50 new exercises — at least three for every muscle group — with your equipment: dumbbells, bands, spring expander, weight vest, pull-up bar, bench. Each has main muscles and a rep range; exercises with matching names are not duplicated

## 1.12
- Readiness color on templates: a stripe from red (the workout's muscles are still recovering) to green (all recovered) and “Readiness N%”
- Templates are sorted by readiness — the best fit for today comes first

## 1.11
- New anatomical body map: shaped muscles, ab blocks, heads of the quads, hamstrings and calves, subtle volume and fibers
- Larger map on the home screen; tap a muscle to see its name and time to recovery (or weekly volume)
- The widget and the “Muscle names” guide use the new map

## 1.10
- “Muscle status” home screen widget: body map in recovery colors and time to full recovery; tap to open the app
- Export all sets to CSV for Excel and Google Sheets (Settings → Backup)

## 1.9
- “Volume, 7 days” mode on the muscle map: working sets per muscle and which muscles lack volume (target: 10–20 a week)
- Templates on the home screen show whether their muscles are ready; ready templates come first
- Notifications (Settings → Notifications): when all or selected muscles have recovered, or daily at a set time; a reminder after a break in training; quiet hours

## 1.8
- Today's target under each exercise: +1 rep over the last workout, and the next weight from your inventory at the top of the rep range
- A new set is prefilled with the target — just tap Save
- Rep range per exercise (e.g. 8–12 or 20–40) in the exercise dialog
- Estimated one-rep max (1RM) next to the record

## 1.7
- “Muscle names” guide: the ⓘ button next to the body map and in the exercise dialog — tap a muscle on the figure or a name to see where it is

## 1.6
- Smooth muscle color transition from red to green as it recovers, gradient legend
- Live countdown to recovery of each muscle (h:mm:ss) and to full recovery of all muscles

## 1.5
- Muscle status on the home screen: body front and back, red (recovering) to green (ready), gray — not trained for a long time
- “How hard was it?” after the last set of an exercise sets the recovery time (24–96 h); several exercises for one muscle extend it a bit
- Main muscles for exercises with a suggestion by name; existing exercises got their muscles automatically
- Default exercise set for a fresh install

## 1.4
- Changelog: “Settings → What's new”, plus a what's-new dialog after an update
- Refreshed calm interface: consistent colors instead of wallpaper colors, fewer borders and fills, tidier cards
- Clear version numbers: 1.4, 1.5… instead of build numbers

## 1.3
- Smartwatch data: max and average heart rate, workout time, calories burned
- Entry dialog when finishing a workout, editable later on the workout screen
- Watch summary in history, totals in statistics

## 1.2
- Rest timer after each set; −15/+15 are remembered per exercise
- Countdown notification, sound and vibration with the screen locked
- Record under each exercise and a “New record!” message
- Plateau hint with ways to increase the load (toggle in settings)

## 1.1
- Inventory tab: dumbbells, kettlebells, bars, weight vests, resistance bands
- Quick equipment pick in a set, dumbbell pairs “2 × 10 kg”, up to two bands at once
- Peak band resistance in statistics, “band assists” mode
- Settings moved to the ⚙ button

## 1.0
- First release: exercises, templates, workouts, history, statistics
- Body weight exercises, warm-up sets, progress charts
- Backup to a file, Russian and English
