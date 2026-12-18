# Stock Market for Android

A standalone phone version of the F&O Trade Picks with buy / sell zones and exit alerts. It logs in to Angel One with
your own SmartAPI keys and runs the same rules as the Mac app on the phone during market hours. It does not need the Mac.

Signals only. The app never places orders and is not a recommendation to buy or sell.

The Mac dashboard this is based on: [stock-tracker](https://github.com/saketdix-app/stock-tracker).

## Install

Every push to `main` is built and tested by GitHub Actions and published under
[Releases](https://github.com/saketdix-app/stock-tracker-mobile/releases/latest). On the phone, open that page,
download `StockMarket-*.apk`, open it and allow "install unknown apps" for your browser.

To build it yourself (Android Studio's JDK is used; no other setup needed):
```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug
```
The APK is `app/build/outputs/apk/debug/app-debug.apk`. Get it onto the phone in one of two ways:
- **USB:** turn on Developer options and USB debugging on the phone, plug it in, then
  `~/Library/Android/sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk`
- **File:** copy the APK to the phone (Google Drive, email to yourself, or USB file transfer), open it, and allow
  "install unknown apps" for the app you opened it with.

## First run

1. **Settings tab:** enter the SmartAPI key, client code, MPIN and TOTP secret (the same values as `ANGEL_*` in `.env`),
   tap **Save keys**, then **Test login**.
2. **Status tab:** tap **Allow background running** and **Allow alarms**, so the app can start itself at 09:10 and keep
   running with the screen off.
3. Allow notifications when Android asks.

From then on it starts at 09:10 IST on weekdays and stops at 15:40. **Start** / **Stop** at the top run it by hand (a
start outside market hours runs for 30 minutes).

## Keys and privacy

- Keys are encrypted with AES-256-GCM using a key held in the Android Keystore (it can't be exported from the phone).
  Only the ciphertext is stored, in app-private storage.
- Backups are off for the app, so keys never go to Google Drive or a new phone.
- Keys are sent only to Angel One's login API. Saved values are never shown again; **Delete saved keys** removes them.

## Screens

- **Home:** NIFTY 50, BANK NIFTY, FIN NIFTY and India VIX; market mood (F&O stocks up vs down); today's top F&O signals; biggest movers; buy / sell zone counts.
- **F&O:** Buy, Sell, Active (in zone) and Closed (exited today) lists, filtered by sector, minimum score or Ready only. Each card has entry, stop, target, 2R, R:R, lot, risk per lot, OI build-up, futures vs spot and HOLD / EXIT with P&L. Tap a card for the 15m chart with entry / stop / target lines, MACD, RSI, the reasons, the score breakdown and the exit rules.
- **Smart:** picks from the two rules that held up in backtests, instead of the threshold settings.
  **Leaders** ranks all stocks by 12-month momentum skipping the last month (top 20 beat the average NIFTY 500
  stock in 5 of 7 years from 2020; buy side only). **Intraday** is the opening-range list made at 09:30: the 20 F&O
  stocks with the most unusual first-candle volume, in that candle's direction, stop at its other end, exit 15:15
  (experimental, about +0.07% a trade after costs in a 44-day test). Every intraday pick and its result is saved on the
  phone and shown under **Record**. 15m history now loads 21 days, for 14 sessions of opening volumes.
- **Stocks:** intraday and swing signals across NIFTY 500 and your watchlist. Intraday: 20-day breakout / breakdown on 1.5x volume, new 52-week high / low, a 2% gap held vs VWAP, or a 15m MACD / RSI 60-40 cross (F&O stocks), with momentum of at least ±25; stop half the 20-day average range, target 2R. Swing: daily MACD or RSI 60 / 40 cross today, or a breakout on volume, on the right side of the 50 DMA; stop 1.5x the average range, target 2R.
- **Search:** any NSE stock by symbol or name. The stock page has price, day and 52-week ranges, VWAP, volume vs the 20-day average, a 15m / 1h / 1D / 1W chart with SMA 20 / 50 / 200, MACD and RSI, levels (previous day high / low, 20-day high / low, moving averages), futures and OI for F&O stocks, and any signal. Tap ☆ to add it to the watchlist (saved on the phone); watchlist stocks are tracked every minute and alert you when they get a signal.
- **Momentum:** NIFTY 50, NIFTY 500 or a sector: value, breadth, weekly rotation quadrant vs NIFTY 50, top gainers / losers, and every member ranked by the momentum score (same formula as the Mac app's Stock Momentum page) as a list or heatmap, with F&O signals marked.
- **Settings** (gear icon): keys, demo data, alerts, thresholds, light / dark theme, phone setup and errors.

Pull down on Home or F&O to refresh prices now. Turn on **Demo data** in Settings to try every screen with made-up prices and no keys.

## What it does

| | |
|---|---|
| Prices, VWAP, volume, futures OI, NIFTY, India VIX | Angel One quotes, refreshed every 15 seconds (Settings) |
| 15m candles, daily history | Angel One history API, loaded once at start (about 8 minutes for all F&O stocks at Angel's rate limit) |
| Previous-day futures OI | NSE F&O bhavcopy (Angel's OI history as fallback) |
| F&O ban list | NSE |
| Score, Ready / Watch / Avoid, stop, target, 2R | Same rules and weights as Trade Picks on the Mac (`live/picks.py` in stock-tracker) |
| Buy / sell zone and exits | Same exit rules: stop with breakeven at 1R and +1R at 2R, target, 15m MACD back through 0, 15:15 time exit |
| NIFTY 500, NIFTY 50 and sector members | NSE index lists, once a day |
| NIFTY 500 prices | Angel One quotes, once a minute; daily history loads after the F&O candles (a few more minutes) and is cached for the day |
| Notifications | New buy / sell zone stock, and every exit. Shorts can be switched off |

Differences from the Mac app:
- Sector rotation is weekly RS-Ratio / RS-Momentum vs NIFTY 50 (same maths as `live/rotation.py`), from Angel One index history; sectors come from NSE's index lists.
- The NSE event calendar (results, board meetings) isn't checked.
- Prices refresh every 15 seconds instead of tick by tick.

## Code

`app/src/main/java/com/saket/stockmarket/`:

| File | What it holds |
|---|---|
| `Store.kt` | Encrypted keys and settings |
| `Angel.kt` | SmartAPI client and TOTP |
| `Data.kt` | Instrument list and NSE files |
| `Indicators.kt` | MACD, RSI, ATR, relative volume |
| `Engine.kt` | Picks, zones and exits |
| `Service.kt` | Background service, notifications, 09:10 alarm |
| `MainActivity.kt` | Screens |

Unit tests (`./gradlew testDebugUnitTest`) check TOTP against RFC 6238 and MACD / RSI / the "crossed 0 today" rule
against the Python code's output.

## Updating the app

**In the app:** Settings → App updates → **Check for updates**, then **Download and install**. The app also checks
GitHub every 6 hours when it opens and shows "Update available" over the tabs. It downloads the APK from this
repository's latest release and opens Android's installer; your keys and settings stay. The first time, Android asks
you to allow "Install unknown apps" for Stock Market.

**One-time setup: a permanent signing key.** Android installs an update over the app only if both are signed with the
same key. Without a key in the repository's secrets, each GitHub build is signed with a new temporary key, so every
update needs an uninstall first. Run this once on your Mac:

```bash
bash scripts/setup-signing.sh
```

It makes a key in `~/.stockmarket-signing` (outside the repo), saves it as the repository secrets
**ANDROID_KEYSTORE_B64**, **ANDROID_KEYSTORE_PASSWORD** and **ANDROID_KEY_ALIAS**, and starts a build. Then uninstall
the app one last time and install that build. From then on, every update installs over the app. Back up
`~/.stockmarket-signing`: if the key is lost, the next update needs one more uninstall.
