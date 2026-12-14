# ExpiryGuard

> Keep track. Waste less.

ExpiryGuard is a native Android application that helps users track expiration dates for household products, reduce waste, and receive timely reminders.

Developed as a team project for **CS 526 — Mobile Application Programming** at Imam Abdulrahman Bin Faisal University.

## Features

- Account registration, login, display name editing and logout.
- Track food and beverages, medications, cosmetics, skin care products and other items.
- Classify products as **Safe**, **Expiring soon** or **Expired** based on their remaining days.
- Search by name, filter by category or status, and sort by expiry date or name.
- Add, view, edit and delete products with optional photos from the camera or gallery.
- Full-screen photo viewer with zoom.
- Configurable daily expiry reminders, warning period and test notifications.
- Local storage with SQLite and optional cloud synchronization using Firebase.

## Technologies

| Component | Technology |
| --- | --- |
| Development environment | Android Studio |
| Application logic | Java 17 |
| User interface | XML, Material Components |
| Local database | SQLite |
| Cloud authentication | Firebase Authentication |
| Cloud database | Cloud Firestore |
| Notifications | AlarmManager, BroadcastReceiver, NotificationManager |
| Preferences | SharedPreferences |
| Build system | Gradle 8.7, Android Gradle Plugin 8.5.2 |
| Android compatibility | Android 8.0+ (API 26), compile/target API 34 |

## Application modes

| Local Mode | Cloud Mode |
| --- | --- |
| Works offline; no Firebase setup needed. | Requires a Firebase configuration at build time. |
| Local accounts and salted PBKDF2 password hashes. | Email/password authentication, email verification and password reset. |
| Products stored in SQLite. | Products synchronized through Cloud Firestore; previously synchronized products remain viewable offline. |

The mode is selected at build time. Cloud product changes require connectivity, and each mode maintains separate local data.

## Project presentation and source code

- [Android Studio source code](ExpiryGuard/)
- [Project presentation (PDF)](ExpiryGuard.pdf)
- [Detailed setup instructions](ExpiryGuard/README.md)
- [Firebase setup guide](ExpiryGuard/FIREBASE_SETUP.md)

## Getting started

1. Clone this repository, then open the `ExpiryGuard/` folder in Android Studio (the folder containing `settings.gradle`).
2. Use JDK 17 or a compatible JDK and install Android SDK 34.
3. Sync Gradle and run the app on an emulator or an Android device running API 26 or above.
4. Local Mode needs no Firebase setup. For Cloud Mode, configure your own Firebase project, enable email/password authentication and Cloud Firestore, deploy the supplied security rules, and place your own `google-services.json` in the `app/` directory.

The team's Firebase configuration is intentionally not included in the public portfolio.

The bundled Lora fonts are distributed under the [SIL Open Font License 1.1](ExpiryGuard/LICENSE-Lora.txt).

## Contributors

Developed collaboratively as part of the Mobile Application Programming course at Imam Abdulrahman Bin Faisal University.

- Joory Ali Aldossary
- Kholod Alawi Alattas
- Ameera Jaber Alrashdi
- Fatimah Ameen Almomen
- Fatimah Ali Alzayer

## Future improvements

- Arabic and multilingual support.
- Barcode scanning and optical character recognition.
- Offline cloud writes and local-to-cloud migration.
- iOS or web support.
