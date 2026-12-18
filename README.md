# Aurora Tonight

An Android app with a Home screen widget that shows the chance of seeing the northern lights tonight where you are.

## Install

1. Open the latest [Release](../../releases/latest) on your phone and download **AuroraTonight.apk**.
2. Open the file. If Android asks, allow your browser or Files app to install unknown apps.
3. Open **Aurora Tonight** once. It loads the forecast, and you can set your place there (Riga by default).
4. Long-press your Home screen → **Widgets** → **Aurora Tonight**, and drag it out. Resize it for more detail.

Each push to `main` builds a new APK and Release with GitHub Actions. A new build installs over the old one.

## What it shows

| Size | Shows |
| --- | --- |
| Small | Chance tonight and a verdict, over a night band that rises with the chance |
| Wide | Chance, verdict, highest Kp and cloud cover |
| Tall | Chance, verdict, highest Kp, clouds, the best hour |
| Large | All of the above, plus the hours of darkness and Kp for each 3-hour block tonight |

## Aurora % (1x1 widget)

A one-cell tile with just tonight's chance: a bold, centred number in Manrope ExtraBold with a small raised %. At 0% the tile is white. As the chance rises it fades into a soft aurora gradient, green at the bottom left through cyan to violet at the top right, and is fully coloured at 75% and above. The number stays dark at every level.

Manrope is by The Manrope Project Authors, under the SIL Open Font License (`licenses/Manrope-OFL.txt`).

## Alerts

Once a night, the app notifies you when tonight's chance first reaches your threshold (30% by default). You can change the threshold or turn alerts off (0) in the app, and **Send a test alert** checks that notifications get through. Alerts come from the hourly background check, so they can arrive up to about an hour after the forecast changes.

On Samsung and other phones with strict battery saving, set **Settings → Apps → Aurora Tonight → Battery → Unrestricted**. Otherwise the hourly check can be delayed or skipped.

## How the chance is worked out

- **Kp forecast:** [NOAA SWPC planetary K-index forecast](https://services.swpc.noaa.gov/products/noaa-planetary-k-index-forecast.json), in 3-hour blocks.
- **Clouds and darkness:** [Open-Meteo](https://open-meteo.com/) hourly `cloud_cover` and `is_day` for your coordinates.
- For each dark hour from now until dawn:
  - The place's geomagnetic latitude is compared with where the auroral oval's edge sits for that Kp (about `66.5 − 2.05 × Kp` degrees). This gives a chance for a clear, dark sky, with a soft edge because aurora is often visible low on the horizon.
  - The chance is lowered by the cloud cover. Hours that border daylight count half, because of twilight.
- The widget shows the best hour's chance. This is an estimate, not an official forecast.

The app refreshes about once an hour in the background (Android picks the exact time). Tap ↻ on the widget to refresh now.

## Lock screen

The widget is declared for the lock screen too (`keyguard`). Most Android phones don't support lock-screen widgets. Android 16 tablets and some newer devices do, and there you can add it to the lock screen.

## Build locally

You need the Android SDK and JDK 17. Then run:

```
./gradlew assembleRelease
```

The APK is signed with `app/debug.keystore`. That's a throwaway key stored in the repo so that every CI build is signed the same way. Don't use it for the Play Store.
