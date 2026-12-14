# ExpiryGuard

ExpiryGuard is a native Android application for tracking the expiration dates of everyday products, such as food, medications and cosmetics, so they can be used before they expire. It was developed in Java with XML layouts for the CS 526 Mobile Application Programming course.

Repository: `https://github.com/KhoKhoo/ExpiryGuard.git`

## 1. Project Overview

Users create an account, record products with a category, an expiration date and an optional photo, and see at a glance which products are safe, expiring soon or expired. A daily notification reminds the user about products that need attention.

The application stores its data on the device in SQLite. When the project is built with a Firebase configuration file, it also uses Firebase Authentication and Cloud Firestore so that an account's products are available on several devices (see [Application Modes](#4-application-modes-local-and-cloud)).


## Visual design (Warm Paper)

The interface uses a "Warm Paper" look: cream background, dark brown text, one terracotta accent, thin lines instead of boxes and the Lora serif font for headings, product names and numbers.

- Colors: `app/src/main/res/values/colors.xml`
- Text, button and field styles: `app/src/main/res/values/themes.xml`
- Shapes and lines: `app/src/main/res/drawable/bg_*.xml`
- Font files: `app/src/main/res/font/` (Lora, SIL Open Font License 1.1)

## 2. Features

### Accounts
- Sign up and log in with an email address and a password. The session is kept until the user logs out.
- Password fields have a show/hide (eye) icon; passwords are hidden by default.
- In cloud mode: email verification is required before login, the verification email can be resent, and **Forgot password?** sends a password reset email. The reset response is the same whether or not an account exists, so the app does not reveal registered addresses.
- Each account sees only its own products and its own settings.

### Home screen
- Three status cards, **Safe**, **Expiring soon** and **Expired**, show the number of products in each status. Tapping a card filters the list by that status.
- Filter by category and sort by *Soonest to expire*, *Latest to expire*, *Name A to Z* or *Name Z to A*.
- Search by product name (not case-sensitive), combined with the active filters and sort order.
- A clear (✕) button empties the search field. A clear-filters icon beside Category and Sort appears while a status or category filter is active; it removes the filters and keeps the sort order.
- Each product shows its category icon; products with an attached photo have a small photo badge on the icon. Tapping the icon opens the photo.
- Empty-list messages distinguish an empty inventory ("No products yet. Tap Add product to start.") from a search or filter with no results ("No matching products found."). In cloud mode, while the sync has not completed (for example when offline), an empty list shows "Your products will appear here once the cloud sync completes." instead of reporting an empty inventory.

### Adding and editing products
- Each product has a name, a category and an expiration date. Categories: Food & beverages, Cosmetics, Medications, Skin care and Other. Each category has its own icon color, distinct from the status colors.
- The category is chosen from a dropdown. A new product starts with no category selected and cannot be saved until one is chosen.
- **Expiration dates (intentional rule):** a product cannot be added with a date that has already passed; today and later dates are allowed. When editing, a newly chosen date must also be today or later, but an expired product can still be edited without changing its date. Products become **Expired** automatically when their date passes and can still be viewed and deleted.
- Optional photo from the camera or the gallery. A photo can be replaced or removed; the previously saved photo is only deleted after the product is saved without it.
- Leaving the form with unsaved changes (Back, the back arrow or Cancel) asks for confirmation ("Discard changes?"). Without changes, the screen simply closes.

### Product details
- Shows the status, the number of days left, the category, the expiration date and the photo.
- Tapping the photo opens a full-screen viewer with pinch-to-zoom, double-tap zoom and drag.
- Edit and Delete actions; deleting asks for confirmation.

### Notifications and settings
- Once a day, at the selected reminder time, the app checks the products. A summary notification is shown only when products are expired or expiring soon; when no products need attention, no notification is shown. Android may deliver the reminder somewhat after the selected time (see [Troubleshooting](#11-troubleshooting)). Settings are stored per account:
  - **Expiry notifications** switch.
  - **Warn me before:** 1 to 30 days (default 7). Set it with the − and + buttons, or tap the number to choose a value. This value also decides which products count as *Expiring soon*; Home keeps using the saved value when notifications are off.
  - **Daily reminder time:** any hour and minute, chosen with a time picker and shown as HH:mm (default 09:00).
- **Notification permission.** The switch shows ON only when the account has notifications turned on *and* Android allows them. On Android 13 or newer, the app automatically requests notification permission when the Home screen is opened, provided the current account has notifications enabled, permission has not already been granted, and the app has not previously made its automatic request. The Android permission applies to the app on the device, not to individual accounts. Turning the switch on later shows Android's permission dialog again whenever Android allows it; if Android will no longer show it, the app offers to open Android's notification settings. If permission is denied or the dialog is dismissed, the switch stays OFF. The state is checked again whenever the user returns to Settings. An account that turned notifications off is never switched back on automatically.
- **Send a test notification** sends a fixed test message ("Your expiration reminders are working."), even when there are no products. It uses a separate notification, so it does not replace a real reminder, and it does not change the daily schedule. If notifications are off, the button shows a "Notifications are off" dialog with **Enable notifications**, which uses the same permission steps as the switch and sends one test once notifications are enabled. If Android no longer shows its permission dialog, the app offers **Open settings**; after the user allows notifications there and returns to the app, notifications are turned on and the pending test is sent automatically. If notifications are allowed in Android settings without using **Open settings**, tap **Send a test notification** again.
- While notifications are off, the warning-days buttons and the reminder time control are dimmed and disabled; their saved values are kept and come back unchanged when notifications are turned on again.
- **Account name.** The pencil icon in the Account card opens **Edit name**, where the display name can be changed (it must not be empty). In local mode the name is saved in the account's SQLite record; in cloud mode it is saved as the Firebase Authentication display name and copied to the local account record, so it is kept after a restart or the next login. Cloud mode needs an internet connection for this. If the cloud name is saved but the local copy cannot be updated, the app shows "Name updated online. Local sync pending."; the local copy is updated automatically from the cloud name the next time Settings is opened. The email address and password cannot be changed here.
- Reminders are rescheduled after the device restarts. Logging out cancels the reminder and clears posted notifications.

## 3. Technologies Used

| Area | Technology |
|---|---|
| Platform | Native Android (minimum Android 8.0, API 26) |
| Language and UI | Java; XML layouts with Material Components |
| Development environment | Android Studio |
| Build system | Gradle 8.7 (wrapper) with Android Gradle Plugin 8.5.2 |
| Local storage | SQLite (`SQLiteOpenHelper`) |
| Accounts (local mode) | Local accounts in SQLite with salted PBKDF2 password hashes |
| Accounts (cloud mode) | Firebase Authentication (email and password, email verification, password reset) |
| Cloud data (cloud mode) | Cloud Firestore with a real-time listener |
| Settings and session | SharedPreferences |
| Reminders | AlarmManager and a BroadcastReceiver |
| Photos | Camera intent with FileProvider, and the system gallery picker |

Libraries: AndroidX AppCompat, AndroidX Activity, RecyclerView, Material Components, and the Firebase Authentication and Firestore libraries (Firebase BoM).

## 4. Application Modes (Local and Cloud)

The mode is decided when the app is **built**, not inside the app:

| | Local mode | Cloud mode |
|---|---|---|
| When | `app/google-services.json` is **not** present | The team's `app/google-services.json` is present |
| Accounts | Stored on the device in SQLite | Firebase Authentication with verified email |
| Products | Stored on the device in SQLite | Stored in Cloud Firestore and mirrored to a local SQLite cache |
| Internet | Not needed | Needed to sign in, sign up, save and delete |
| Password reset | Not available | **Forgot password?** on the Login screen |
| Initial data | The first account receives 7 sample products | New accounts start empty |

**Cloud mode details:**
- Products are stored under each user's own Firestore path (`users/{uid}/products`). The security rules in [`firestore.rules`](firestore.rules) allow access only to the signed-in owner with a verified email.
- Product photos are resized and compressed before upload (longest side up to 1,280 pixels and at most 200,000 bytes), so cloud copies are smaller than the originals.
- Synchronization runs while the Home screen is open. Products synchronized earlier remain visible offline, but adding, editing and deleting require a connection; without one, the app reports the problem instead of saving.
- A status line on the Home screen shows the sync state: **Cloud synced**, **Syncing products...**, **No internet connection. Showing saved data.** (only when Android reports no internet), or **Unable to sync. Please try again.** (when a connection appears available but the sync fails or does not finish within about 20 seconds; tap the message to retry). The status updates automatically when the connection returns.
- Local and cloud accounts use separate databases. Local accounts and products are not transferred to cloud accounts.

## 5. Build Requirements

| Component | Version |
|---|---|
| Gradle (wrapper) | 8.7 (`gradle/wrapper/gradle-wrapper.properties`) |
| Android Gradle Plugin | 8.5.2 |
| Gradle JDK (the JVM that runs Gradle) | JDK 17 to JDK 21. JDK 17 is the minimum for Android Gradle Plugin 8.5, and Gradle 8.7 cannot run on JDK 22 or newer. |
| Java source / target compatibility | Java 17 |
| compileSdk / targetSdk / minSdk | 34 / 34 / 26 |

You also need:
- [Android Studio](https://developer.android.com/studio) (a recent version, for example Koala or newer) with an Android SDK installed.
- An internet connection for the first Gradle sync.
- An Android emulator or an Android phone running Android 8.0 or newer (the app does not run on iPhone).

In Android Studio, check the Gradle JDK under *Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK*. Choose the bundled **jbr-17** or **jbr-21**, or another installed JDK 17–21. When building from a terminal, `JAVA_HOME` must point to a JDK 17–21.

The project includes the Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/`), so Gradle does not need to be installed separately.

## 6. Installation and Setup

### Option A: clone from GitHub in Android Studio (recommended)

1. The repository is private. The owner must add your GitHub username under *Settings → Collaborators*; accept the invitation from the email you receive.
2. In Android Studio, choose **Get from VCS** on the Welcome screen (or **File → New → Project from Version Control**).
3. Choose **GitHub**, sign in, select **ExpiryGuard**, choose a folder and click **Clone**. Alternatively, choose **Repository URL** and paste `https://github.com/KhoKhoo/ExpiryGuard.git`.
4. Click **Trust Project** if asked, then wait for **Gradle sync** to finish (the first sync can take a few minutes).

### Option B: download a ZIP

1. On the repository page, click **Code → Download ZIP** and unzip it.
2. In Android Studio, choose **File → Open** and select the folder that directly contains `app`, `gradle`, `build.gradle` and `settings.gradle`. (A ZIP sometimes unpacks into a folder inside a folder with the same name.)
3. Click **Trust Project** and wait for Gradle sync to finish.

### Optional: build from a terminal

From the project folder, with `JAVA_HOME` set to a JDK 17–21:

- Windows: `gradlew.bat assembleDebug`
- macOS / Linux: `./gradlew assembleDebug`

The debug APK is written to `app/build/outputs/apk/debug/`.

## 7. Firebase Configuration

Cloud mode is optional. Without a Firebase file, the project builds and runs in local mode.

To enable cloud mode, follow **[FIREBASE_SETUP.md](FIREBASE_SETUP.md)**. In short: create a Firebase project, register the Android app with package name `com.expiryguard.app`, enable Email/Password sign-in, create a Firestore database, publish the rules from `firestore.rules`, and place the downloaded `google-services.json` in the `app/` folder. Then sync Gradle and rebuild.

`google-services.json` contains project-specific configuration. It is listed in `.gitignore` and must not be committed or shared publicly.

## 8. Running the Application

1. Choose a device in the toolbar:
   - **Emulator:** *Device Manager → Create device* (for example Pixel 6 with API 34). Emulators need several GB of disk space.
   - **Android phone:** enable *Developer options* (Settings → About phone → tap *Build number* 7 times), turn on *USB debugging*, connect the phone and accept the prompt.
2. Make sure the run configuration next to the Run button is **app**, then press **Run**.
3. Create an account. In local mode, the first account receives 7 sample products; in cloud mode, verify your email address before logging in.
4. On Android 13 or newer, allow notifications if prompted on the Home screen. Notifications can also be enabled later from Settings.

Test cases for both modes, including error and permission scenarios, are listed in **[TEST_CHECKLIST.md](TEST_CHECKLIST.md)**.

## 9. Project Structure

```
ExpiryGuard/
├── app/
│   ├── build.gradle                     app module configuration (SDK levels, dependencies)
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/expiryguard/app/
│       │   ├── SplashActivity           splash screen; opens Login or Home
│       │   ├── LoginActivity, SignUpActivity
│       │   │                            local or Firebase sign-in and sign-up
│       │   ├── PasswordUtils, PasswordToggle, User
│       │   ├── MainActivity             Home screen: list, search, sync status
│       │   ├── FilterFragment           status cards, category filter, sort
│       │   ├── ProductAdapter, Product  product list and model
│       │   ├── AddEditProductActivity   add and edit form
│       │   ├── ProductDetailsActivity   product details and countdown
│       │   ├── ZoomPhotoView, DialogUtils, PhotoUtils
│       │   │                            photo viewer, dialogs, photo handling
│       │   ├── SettingsActivity, SettingsFragment
│       │   ├── NotificationHelper, ExpiryReceiver
│       │   │                            reminder notifications and scheduling
│       │   ├── DatabaseHelper           SQLite database (users and products)
│       │   ├── CloudAccounts, CloudProducts
│       │   │                            Firebase Authentication and Firestore sync
│       │   ├── Prefs                    session and per-account settings
│       │   └── ExpiryUtils              days-left, status and category helpers
│       └── res/                         layouts, strings, colors, drawables
├── firestore.rules                      Cloud Firestore security rules
├── firestore.indexes.json               Firestore index configuration
├── firebase.json                        Firebase CLI configuration for Firestore rules and indexes
├── tests/check_sql.py                   SQLite schema and data-isolation check
├── FIREBASE_SETUP.md
└── TEST_CHECKLIST.md
```

## 10. Expiration Status Rules

Days left = expiration date minus today's date.

| Days left | Status |
|---|---|
| Less than 0 | Expired |
| 0 up to the warning period (default 7 days) | Expiring soon |
| More than the warning period | Safe |

The warning period is the **Warn me before** value in Settings (1 to 30 days).

## 11. Troubleshooting

| Problem | Solution |
|---|---|
| The Run button is grey or "app" is missing | The wrong folder was opened. Open the folder that contains `settings.gradle`. |
| "Unsupported class file major version", "Unsupported Java" or "requires Java 17" during sync | Set the Gradle JDK to JDK 17–21 (see [Build Requirements](#5-build-requirements)) and sync again. |
| `./gradlew: Permission denied` (macOS / Linux) | Run `chmod +x gradlew` once. |
| Gradle sync fails | Check the internet connection, then **File → Sync Project with Gradle Files**. Make sure an Android SDK is installed (*Settings → Languages & Frameworks → Android SDK*). |
| "Resource not found" or other build errors | **Build → Clean Project**, then **Build → Rebuild Project**. |
| Photos or the camera on the emulator | See [Importing Photos into the Android Emulator](#importing-photos-into-the-android-emulator) and [Using the Camera on the Android Emulator](#using-the-camera-on-the-android-emulator) below. |
| The notification switch stays OFF | Notifications are blocked for ExpiryGuard in Android. Turn the switch on and allow the request, or use **Open settings** when the app offers it. |
| Reminders do not pop up at the top of the screen | Pop-up (heads-up) display depends on Android and the user's settings. Check *Android settings → Apps → ExpiryGuard → Notifications → Expiry reminders*, and Do Not Disturb. On a device that had an older build installed, pop-ups may need to be turned on there, or the app reinstalled. |
| A reminder arrives a little later than the chosen time | Android delivers daily alarms inexactly to save battery, especially in battery-saving or Doze mode. Delivery is never earlier than the chosen time. |
| "No internet connection" in cloud mode | In cloud mode, signing in, adding, editing, deleting and synchronizing products require an internet connection. Reconnect and try again. |
| Cannot see the repository or cloning fails | Accept the collaborator invitation, and check that Android Studio is signed in to the invited GitHub account. |

### Importing Photos into the Android Emulator

The **Gallery** button opens the device's gallery (photos) app, which shows the images that Android has added to its media library. It is not a file browser.

1. Start the Android Emulator.
2. Drag an image from the computer's file explorer onto the emulator screen. The image is copied into the emulator's *Download* folder.
3. Open ExpiryGuard and tap **Gallery** on the Add or Edit Product screen.
4. Select the imported image.

If the image does not appear in the gallery, Android may not have indexed it yet. Move it into the *Pictures* folder:

1. Open the **Files** app in the emulator and go to *Downloads*.
2. Long-press the imported image and choose **Move to**.
3. Go to the device's internal storage, open *Pictures*, and move the image there.
4. Return to ExpiryGuard and tap **Gallery** again.

### Using the Camera on the Android Emulator

The **Camera** button opens the device's camera app. On the emulator, the camera depends on the virtual device's settings, which are separate from ExpiryGuard's code, so it may need configuration even when the camera works on a physical phone. The steps below follow the Android documentation ([Create and manage virtual devices](https://developer.android.com/studio/run/managing-avds), [Use the emulator camera](https://developer.android.com/studio/run/emulator-use-camera)); menu names differ slightly between Android Studio versions, and not every combination of settings has been tested with ExpiryGuard.

**Use the computer's webcam**

1. Stop the emulator.
2. In Android Studio, open **Device Manager** (*Tools → Device Manager* or *View → Tool Windows → Device Manager*).
3. Find the virtual device and choose **Edit** (the pencil icon, or *Edit* in the device's ⋮ menu).
4. Open the advanced options: the **Additional settings** tab in recent versions, or **Show Advanced Settings** in older versions.
5. Under **Camera**, set the back camera (*Back* / *Camera Back*) to **Webcam0**, or to another listed webcam.
6. Save the changes (**Finish** or **Save**).
7. Start the emulator. If the camera still does not work, use **Cold Boot** from the device's ⋮ menu in Device Manager.
8. Open ExpiryGuard, open the Add or Edit Product screen, tap **Camera**, take a photo and confirm it.

**Without a webcam**

Set the back camera to **VirtualScene** or **Emulated** instead. Both produce a software-generated image. VirtualScene shows a 3D room: hold **Shift** and use **W/A/S/D** to move, **Q/E** to move down or up, and the mouse to look around; release Shift to use the emulator normally. If VirtualScene is not offered for a system image, use Emulated.

**Common problems**

| Problem | Solution |
|---|---|
| The camera preview is black | Cold boot the emulator. Check that the webcam works in another program on the computer, or choose a different webcam in the camera setting. |
| Webcam0 is not listed, or the webcam is disabled | Connect or enable the webcam on the computer, then restart Android Studio so that it is detected. |
| Another application is using the webcam | Close programs that use the camera (for example video-call apps or browser tabs), then cold boot the emulator. |
| Windows blocks the webcam | In Windows *Settings → Privacy & security → Camera*, turn on **Camera access** and **Let desktop apps access your camera**. |
| The camera setting is missing for the virtual device | The device's hardware profile has no back camera. In the device settings, change or clone the hardware profile and enable the back-facing camera, or create a virtual device from a standard phone profile (for example Pixel 6). |
| The camera works on a phone but not on the emulator | The emulator camera is configured separately. Check the virtual device's camera setting as described above; no change to ExpiryGuard is needed. |
