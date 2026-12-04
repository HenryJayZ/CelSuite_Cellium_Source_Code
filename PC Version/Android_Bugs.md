# Android_Bugs - adb forensic report (`Test Android.py`)

> This whole file is **overwritten on every run** - raw dumps (logcat / dumpsys / uiautomator / txt / xml) are deleted after packaging. Only this file + `tests/last_screenshots/` persist.

## Run

| field | value |
|---|---|
| timestamp | 20261201_235153 |
| device | `10.141.177.199:5555` - Android 13 (SDK 33) |
| package | `CelSuite.HenryJayz.Cellium` - installed vv2612.1.0 |
| source | versionName 2611.06.11, versionCode 26110611 |
| launcher | `CelSuite.HenryJayz.Cellium/com.henny.cellium.MainActivity` |
| launch method | am start |
| window | 60s, snapshots every 15s |

## Verdict - HARD CRASH - see Anomalies below

### Counters

| metric | value |
|---|---|
| log levels | V: 141 D: 154531 I: 128224 W: 234 E: 16870 F: 0 |
| anomaly lines | 351 |
| app E/F lines | 8 |
| patterns | FATAL EXCEPTION=4, ANR in=0, OutOfMemoryError=0, Permission Denial=0, tombstone=1 |

### Top error tags

| tag | E lines |
|---|---|
| `RILD` | 11178 |
| `RILC` | 2217 |
| `RILJ` | 1666 |
| `TelephonyManager` | 719 |
| `RILD2` | 659 |
| `rild` | 110 |
| `DCT-C-0` | 92 |
| `DCT-C-1` | 43 |
| `PhoneSubInfoController` | 30 |
| `Phone` | 26 |
| `RILClient` | 24 |
| `SmsDispatchersController` | 24 |

### PID timeline

```text
t+0.0  pid=18302 (after launch)
t+   2.0  pid 18302 → DEAD
t+   4.1  pid None → 18668  (appeared)
t+  12.6  pid 18668 → 19142  (restart)
t+  26.9  pid 19142 → DEAD
t+  29.2  pid None → 19428  (appeared)
t+  32.2  pid 19428 → DEAD
```

### Memory (dumpsys meminfo TOTAL)

```text
t+  15.4s  TOTAL 17026 5704 6496 737 81628 18540 9603 8936
```

### Visible UI texts (final uiautomator dump)

```text
Alarm | 06:26 | Wed, Dec 2 | Settings | Keep Notes | Cel.Arqua | Poweramp | Expand quick settings | RVX | HryFine | Expand notifications | Neko | Termux | GitHub | LocalSend | Camera | Nova | FM+++ &#128194; | Smartcash PSB | Hibernator | Shizuku
```

### Window focus (final)

```text
mCurrentFocus=Window{b7ed297 u0 com.teslacoilsw.launcher/com.teslacoilsw.launcher.NovaLauncher}
  mFocusedApp=ActivityRecord{ed111db u0 com.teslacoilsw.launcher/.NovaLauncher} t7}
```

### Battery

```text
level: 50
  temperature: 401
```

### Activity (resumed)

```text
ACTIVITY com.instagram.android/.activity.MainTabActivity 644f2b8 pid=(not running)
  ACTIVITY com.samsung.android.dialer/.DialtactsActivity f98351f pid=18917
  ACTIVITY com.google.android.googlequicksearchbox/com.google.android.apps.search.assistant.surfaces.voice.robin.main.MainActivity 35ad715 pid=26898
  ACTIVITY com.alphainventor.filemanager/.activity.MainActivity a7bdb80 pid=15570
  ACTIVITY moe.shizuku.privileged.api/moe.shizuku.manager.settings.SettingsActivity a8fef7d pid=18365
  ACTIVITY com.sec.android.app.launcher/com.android.quickstep.RecentsActivity 4c192d0 pid=11637
  ACTIVITY com.teslacoilsw.launcher/.NovaLauncher ed111db pid=27597
```

### Processes (app rows)

```text
- ConnectionRecord{82af767 u0 CR FGS CAPS DEAD CelSuite.HenryJayz.Cellium/com.henny.cellium.assistant.CelliumVoiceInteractionService:@1f5cf26}
    Process CelSuite.HenryJayz.Cellium uid 10303: last crashed +32s299ms ago
    Process CelSuite.HenryJayz.Cellium uid 10303: first crashed +32s299ms ago; crashes since then: 1
```

### Anomalies (351 lines, first 351 shown)

```text
12-01 16:18:46.196 16165 17438 I power_partial_wake_state: [REL,79,*gms_scheduler*/com.google.android.gms/.semanticlocationhistory.settings.OdlhTombstonesCleanupJob:com.google.android.gms]
12-01 23:52:11.510 18302 18302 E AndroidRuntime: FATAL EXCEPTION: main
12-01 23:52:11.510 18302 18302 E AndroidRuntime: Process: CelSuite.HenryJayz.Cellium, PID: 18302
12-01 23:52:11.510 18302 18302 E AndroidRuntime: java.lang.IllegalStateException: Migration didn't properly handle: sessions(com.henny.cellium.data.local.SessionEntity).
12-01 23:52:11.510 18302 18302 E AndroidRuntime:  Expected:
12-01 23:52:11.510 18302 18302 E AndroidRuntime: TableInfo {
12-01 23:52:11.510 18302 18302 E AndroidRuntime:     name = 'sessions',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:     columns = {    
12-01 23:52:11.510 18302 18302 E AndroidRuntime:         Column {
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'activeLeafId',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            type = 'TEXT',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            affinity = '2',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            notNull = 'true',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            primaryKeyPosition = '0',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            defaultValue = 'undefined'
12-01 23:52:11.510 18302 18302 E AndroidRuntime:         },
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'archived',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            type = 'INTEGER',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            affinity = '3',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'arenaModelA',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'arenaModelB',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'arenaParticipantsJson',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'arenaPersonaA',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'arenaPersonaB',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'arenaProviderA',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'arenaProviderB',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'createdAtMs',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'id',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            primaryKeyPosition = '1',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'isArena',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'isLocked',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'lastMessagePreview',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'messageCount',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'modelName',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'personaId',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'pinned',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'providerId',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'title',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'tokenCount',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'updatedAtMs',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:         }
12-01 23:52:11.510 18302 18302 E AndroidRuntime:     },
12-01 23:52:11.510 18302 18302 E AndroidRuntime:     foreignKeys = { }
12-01 23:52:11.510 18302 18302 E AndroidRuntime:     indices = { }
12-01 23:52:11.510 18302 18302 E AndroidRuntime: }
12-01 23:52:11.510 18302 18302 E AndroidRuntime:  Found:
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            defaultValue = ''''
12-01 23:52:11.510 18302 18302 E AndroidRuntime:     indices = {    
12-01 23:52:11.510 18302 18302 E AndroidRuntime:         Index {
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            name = 'idx_sessions_updated',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            unique = 'false',
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            columns = {kotlin.Unit
12-01 23:52:11.510 18302 18302 E AndroidRuntime:            orders = {kotlin.Unit
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at no2.s(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:19)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at cu2.e(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:201)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at p90.p(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:10)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at w51.onUpgrade(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:13)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at android.database.sqlite.SQLiteOpenHelper.getDatabaseLocked(SQLiteOpenHelper.java:515)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at android.database.sqlite.SQLiteOpenHelper.getWritableDatabase(SQLiteOpenHelper.java:413)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at w51.B(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:76)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at w51.p(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:24)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at x51.C(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:10)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at ic3.J(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:14)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at iu2.useConnection$room_runtime_release(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:7)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at xq3.f(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:75)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at kj.invokeSuspend(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:46)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at mm.resumeWith(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:8)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at tm0.run(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:114)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at java.util.concurrent.ThreadPoolExecutor.runWorker(ThreadPoolExecutor.java:1100)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at java.util.concurrent.ThreadPoolExecutor$Worker.run(ThreadPoolExecutor.java:624)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	at java.lang.Thread.run(Thread.java:1571)
12-01 23:52:11.510 18302 18302 E AndroidRuntime: 	Suppressed: tl0: [n93{Cancelling}@40e0ba7, Dispatchers.Main.immediate]
12-01 23:52:22.428 18668 18668 E AndroidRuntime: FATAL EXCEPTION: main
12-01 23:52:22.428 18668 18668 E AndroidRuntime: Process: CelSuite.HenryJayz.Cellium, PID: 18668
12-01 23:52:22.428 18668 18668 E AndroidRuntime: java.lang.IllegalStateException: Migration didn't properly handle: sessions(com.henny.cellium.data.local.SessionEntity).
12-01 23:52:22.428 18668 18668 E AndroidRuntime:  Expected:
12-01 23:52:22.428 18668 18668 E AndroidRuntime: TableInfo {
12-01 23:52:22.428 18668 18668 E AndroidRuntime:     name = 'sessions',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:     columns = {    
12-01 23:52:22.428 18668 18668 E AndroidRuntime:         Column {
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'activeLeafId',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            type = 'TEXT',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            affinity = '2',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            notNull = 'true',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            primaryKeyPosition = '0',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            defaultValue = 'undefined'
12-01 23:52:22.428 18668 18668 E AndroidRuntime:         },
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'archived',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            type = 'INTEGER',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            affinity = '3',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'arenaModelA',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'arenaModelB',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'arenaParticipantsJson',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'arenaPersonaA',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'arenaPersonaB',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'arenaProviderA',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'arenaProviderB',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'createdAtMs',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'id',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            primaryKeyPosition = '1',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'isArena',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'isLocked',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'lastMessagePreview',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'messageCount',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'modelName',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'personaId',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'pinned',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'providerId',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'title',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'tokenCount',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            name = 'updatedAtMs',
12-01 23:52:22.428 18668 18668 E AndroidRuntime:         }
12-01 23:52:22.428 18668 18668 E AndroidRuntime:     },
12-01 23:52:22.428 18668 18668 E AndroidRuntime:     foreignKeys = { }
12-01 23:52:22.428 18668 18668 E AndroidRuntime:     indices = { }
12-01 23:52:22.428 18668 18668 E AndroidRuntime: }
12-01 23:52:22.428 18668 18668 E AndroidRuntime:  Found:
12-01 23:52:22.428 18668 18668 E AndroidRuntime:            defaultValue = ''''
12-01 23:52:22.429 18668 18668 E AndroidRuntime:         },
12-01 23:52:22.429 18668 18668 E AndroidRuntime:         Column {
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'lastMessagePreview',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            type = 'TEXT',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            affinity = '2',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            notNull = 'true',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            primaryKeyPosition = '0',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            defaultValue = 'undefined'
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'messageCount',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            type = 'INTEGER',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            affinity = '3',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'modelName',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'personaId',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'pinned',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'providerId',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'title',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'tokenCount',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'updatedAtMs',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:         }
12-01 23:52:22.429 18668 18668 E AndroidRuntime:     },
12-01 23:52:22.429 18668 18668 E AndroidRuntime:     foreignKeys = { }
12-01 23:52:22.429 18668 18668 E AndroidRuntime:     indices = {    
12-01 23:52:22.429 18668 18668 E AndroidRuntime:         Index {
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            name = 'idx_sessions_updated',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            unique = 'false',
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            columns = {kotlin.Unit
12-01 23:52:22.429 18668 18668 E AndroidRuntime:            orders = {kotlin.Unit
12-01 23:52:22.429 18668 18668 E AndroidRuntime: }
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at no2.s(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:19)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at cu2.e(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:201)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at p90.p(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:10)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at w51.onUpgrade(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:13)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at android.database.sqlite.SQLiteOpenHelper.getDatabaseLocked(SQLiteOpenHelper.java:515)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at android.database.sqlite.SQLiteOpenHelper.getWritableDatabase(SQLiteOpenHelper.java:413)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at w51.B(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:76)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at w51.p(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:24)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at x51.C(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:10)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at ic3.J(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:14)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at iu2.useConnection$room_runtime_release(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:7)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at xq3.f(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:75)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at kj.invokeSuspend(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:46)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at mm.resumeWith(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:8)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at tm0.run(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:114)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at java.util.concurrent.ThreadPoolExecutor.runWorker(ThreadPoolExecutor.java:1100)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at java.util.concurrent.ThreadPoolExecutor$Worker.run(ThreadPoolExecutor.java:624)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	at java.lang.Thread.run(Thread.java:1571)
12-01 23:52:22.429 18668 18668 E AndroidRuntime: 	Suppressed: tl0: [n93{Cancelling}@38c4271, Dispatchers.Main.immediate]
12-01 23:52:37.669 19142 19142 E AndroidRuntime: FATAL EXCEPTION: main
12-01 23:52:37.669 19142 19142 E AndroidRuntime: Process: CelSuite.HenryJayz.Cellium, PID: 19142
12-01 23:52:37.669 19142 19142 E AndroidRuntime: java.lang.IllegalStateException: Migration didn't properly handle: sessions(com.henny.cellium.data.local.SessionEntity).
12-01 23:52:37.669 19142 19142 E AndroidRuntime:  Expected:
12-01 23:52:37.669 19142 19142 E AndroidRuntime: TableInfo {
12-01 23:52:37.669 19142 19142 E AndroidRuntime:     name = 'sessions',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:     columns = {    
12-01 23:52:37.669 19142 19142 E AndroidRuntime:         Column {
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'activeLeafId',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            type = 'TEXT',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            affinity = '2',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            notNull = 'true',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            primaryKeyPosition = '0',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            defaultValue = 'undefined'
12-01 23:52:37.669 19142 19142 E AndroidRuntime:         },
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'archived',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            type = 'INTEGER',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            affinity = '3',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'arenaModelA',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'arenaModelB',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'arenaParticipantsJson',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'arenaPersonaA',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'arenaPersonaB',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'arenaProviderA',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'arenaProviderB',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'createdAtMs',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'id',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            primaryKeyPosition = '1',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'isArena',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'isLocked',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'lastMessagePreview',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'messageCount',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'modelName',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'personaId',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'pinned',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'providerId',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'title',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'tokenCount',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            name = 'updatedAtMs',
12-01 23:52:37.669 19142 19142 E AndroidRuntime:         }
12-01 23:52:37.669 19142 19142 E AndroidRuntime:     },
12-01 23:52:37.669 19142 19142 E AndroidRuntime:     foreignKeys = { }
12-01 23:52:37.669 19142 19142 E AndroidRuntime:     indices = { }
12-01 23:52:37.669 19142 19142 E AndroidRuntime: }
12-01 23:52:37.669 19142 19142 E AndroidRuntime:  Found:
12-01 23:52:37.669 19142 19142 E AndroidRuntime:            defaultValue = ''''
12-01 23:52:37.670 19142 19142 E AndroidRuntime:         },
12-01 23:52:37.670 19142 19142 E AndroidRuntime:         Column {
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'lastMessagePreview',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            type = 'TEXT',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            affinity = '2',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            notNull = 'true',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            primaryKeyPosition = '0',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            defaultValue = 'undefined'
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'messageCount',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            type = 'INTEGER',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            affinity = '3',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'modelName',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'personaId',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'pinned',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'providerId',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'title',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'tokenCount',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'updatedAtMs',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:         }
12-01 23:52:37.670 19142 19142 E AndroidRuntime:     },
12-01 23:52:37.670 19142 19142 E AndroidRuntime:     foreignKeys = { }
12-01 23:52:37.670 19142 19142 E AndroidRuntime:     indices = {    
12-01 23:52:37.670 19142 19142 E AndroidRuntime:         Index {
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            name = 'idx_sessions_updated',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            unique = 'false',
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            columns = {kotlin.Unit
12-01 23:52:37.670 19142 19142 E AndroidRuntime:            orders = {kotlin.Unit
12-01 23:52:37.670 19142 19142 E AndroidRuntime: }
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at no2.s(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:19)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at cu2.e(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:201)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at p90.p(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:10)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at w51.onUpgrade(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:13)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at android.database.sqlite.SQLiteOpenHelper.getDatabaseLocked(SQLiteOpenHelper.java:515)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at android.database.sqlite.SQLiteOpenHelper.getWritableDatabase(SQLiteOpenHelper.java:413)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at w51.B(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:76)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at w51.p(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:24)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at x51.C(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:10)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at ic3.J(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:14)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at iu2.useConnection$room_runtime_release(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:7)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at xq3.f(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:75)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at kj.invokeSuspend(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:46)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at mm.resumeWith(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:8)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at tm0.run(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:114)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at java.util.concurrent.ThreadPoolExecutor.runWorker(ThreadPoolExecutor.java:1100)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at java.util.concurrent.ThreadPoolExecutor$Worker.run(ThreadPoolExecutor.java:624)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	at java.lang.Thread.run(Thread.java:1571)
12-01 23:52:37.670 19142 19142 E AndroidRuntime: 	Suppressed: tl0: [n93{Cancelling}@f69a4df, Dispatchers.Main.immediate]
12-01 23:52:41.178 19428 19428 E AndroidRuntime: FATAL EXCEPTION: main
12-01 23:52:41.178 19428 19428 E AndroidRuntime: Process: CelSuite.HenryJayz.Cellium, PID: 19428
12-01 23:52:41.178 19428 19428 E AndroidRuntime: java.lang.IllegalStateException: Migration didn't properly handle: sessions(com.henny.cellium.data.local.SessionEntity).
12-01 23:52:41.178 19428 19428 E AndroidRuntime:  Expected:
12-01 23:52:41.178 19428 19428 E AndroidRuntime: TableInfo {
12-01 23:52:41.178 19428 19428 E AndroidRuntime:     name = 'sessions',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:     columns = {    
12-01 23:52:41.178 19428 19428 E AndroidRuntime:         Column {
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'activeLeafId',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            type = 'TEXT',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            affinity = '2',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            notNull = 'true',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            primaryKeyPosition = '0',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            defaultValue = 'undefined'
12-01 23:52:41.178 19428 19428 E AndroidRuntime:         },
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'archived',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            type = 'INTEGER',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            affinity = '3',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'arenaModelA',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'arenaModelB',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'arenaParticipantsJson',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'arenaPersonaA',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'arenaPersonaB',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'arenaProviderA',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'arenaProviderB',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'createdAtMs',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'id',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            primaryKeyPosition = '1',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'isArena',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'isLocked',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'lastMessagePreview',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'messageCount',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'modelName',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'personaId',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'pinned',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'providerId',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'title',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'tokenCount',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            name = 'updatedAtMs',
12-01 23:52:41.178 19428 19428 E AndroidRuntime:         }
12-01 23:52:41.178 19428 19428 E AndroidRuntime:     },
12-01 23:52:41.178 19428 19428 E AndroidRuntime:     foreignKeys = { }
12-01 23:52:41.178 19428 19428 E AndroidRuntime:     indices = { }
12-01 23:52:41.178 19428 19428 E AndroidRuntime: }
12-01 23:52:41.178 19428 19428 E AndroidRuntime:  Found:
12-01 23:52:41.178 19428 19428 E AndroidRuntime:            defaultValue = ''''
12-01 23:52:41.179 19428 19428 E AndroidRuntime:         },
12-01 23:52:41.179 19428 19428 E AndroidRuntime:         Column {
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'lastMessagePreview',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            type = 'TEXT',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            affinity = '2',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            notNull = 'true',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            primaryKeyPosition = '0',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            defaultValue = 'undefined'
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'messageCount',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            type = 'INTEGER',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            affinity = '3',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'modelName',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'personaId',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'pinned',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'providerId',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'title',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'tokenCount',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'updatedAtMs',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:         }
12-01 23:52:41.179 19428 19428 E AndroidRuntime:     },
12-01 23:52:41.179 19428 19428 E AndroidRuntime:     foreignKeys = { }
12-01 23:52:41.179 19428 19428 E AndroidRuntime:     indices = {    
12-01 23:52:41.179 19428 19428 E AndroidRuntime:         Index {
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            name = 'idx_sessions_updated',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            unique = 'false',
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            columns = {kotlin.Unit
12-01 23:52:41.179 19428 19428 E AndroidRuntime:            orders = {kotlin.Unit
12-01 23:52:41.179 19428 19428 E AndroidRuntime: }
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at no2.s(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:19)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at cu2.e(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:201)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at p90.p(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:10)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at w51.onUpgrade(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:13)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at android.database.sqlite.SQLiteOpenHelper.getDatabaseLocked(SQLiteOpenHelper.java:515)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at android.database.sqlite.SQLiteOpenHelper.getWritableDatabase(SQLiteOpenHelper.java:413)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at w51.B(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:76)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at w51.p(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:24)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at x51.C(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:10)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at ic3.J(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:14)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at iu2.useConnection$room_runtime_release(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:7)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at xq3.f(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:75)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at kj.invokeSuspend(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:46)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at mm.resumeWith(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:8)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at tm0.run(r8-map-id-c7f9ffcdf095263bbb44b26d3ec903009bfd57ec40d28917e955c23725a97100:114)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at java.util.concurrent.ThreadPoolExecutor.runWorker(ThreadPoolExecutor.java:1100)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at java.util.concurrent.ThreadPoolExecutor$Worker.run(ThreadPoolExecutor.java:624)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	at java.lang.Thread.run(Thread.java:1571)
12-01 23:52:41.179 19428 19428 E AndroidRuntime: 	Suppressed: tl0: [n93{Cancelling}@cae031d, Dispatchers.Main.immediate]
```

### Screenshots (latest run)

![00_before.png](tests/last_screenshots/00_before.png)
![01_t0015.4.png](tests/last_screenshots/01_t0015.4.png)
![02_t0030.1.png](tests/last_screenshots/02_t0030.1.png)
![03_t0045.2.png](tests/last_screenshots/03_t0045.2.png)
![99_after.png](tests/last_screenshots/99_after.png)

---
*Generated by `Test Android.py` - adb only, device-IP independent. Exit codes: 0 clean · 1 warnings · 2 ANR/died · 3 crash.*
