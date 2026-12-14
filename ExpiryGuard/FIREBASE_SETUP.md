# Enable cloud accounts and synchronization (optional)

**Do not use Firestore test mode or publish permissive rules.** The ZIP contains no Firebase project, credentials or config file. The local mode is available without a Firebase account; the Firebase SDK dependencies are still resolved by Gradle. Firebase Authentication and Firestore are not Google ML Kit.

## 1. Team setup (Kholod or another designated project owner)

1. Open https://console.firebase.google.com/ and create one team Firebase project. Analytics is optional and not needed.
2. Register an Android app with the exact package name `com.expiryguard.app`.
3. Download the generated `google-services.json` and put it in **`app/google-services.json`**. Do not create a dummy config. This path is ignored by Git; share the same configuration privately with the other team members (never distribute service account private keys). Each team member can obtain it from the project if granted access.
4. In **Authentication → Sign-in method**, enable **Email/Password** (not email-link sign-in). Review the verification and password reset templates and authorized domains. Firebase sends the actual messages.
5. Create a **Cloud Firestore Standard edition** database in production/locked mode. Choose its region according to your project requirements. In Firestore → Rules, replace the default rules with the contents of the supplied `firestore.rules`, then Publish. Access is restricted to a verified Firebase user whose UID matches the document path. Do not enable unrestricted reads or writes.
6. Optional but recommended: deploy the supplied `firestore.indexes.json` via the Firebase CLI (`firebase deploy --only firestore:rules,firestore:indexes --project YOUR_PROJECT_ID`) to exempt the compressed photo field from single-field indexes. This is not required for basic sync. Always check which Firebase project is selected before deploying; the supplied rules deny other collections, so use a dedicated team project.
7. Review Firebase quotas and billing settings. A small classroom project may fit no-cost quotas; usage is not guaranteed free. No Firebase Storage bucket or paid ML service is required by this implementation.
8. Sync Gradle and run in Android Studio. The app no longer shows an account-mode label. Instead, cloud mode is active when the Login screen shows a **Forgot password?** link and the Sign Up screen asks you to verify your email. If **Forgot password?** is missing, the app is in local mode: check the location of `google-services.json`, then sync and rebuild. Do not manually add the Google Services plugin again; the project already applies it when the file exists.
9. Create a new test account, verify email, then log in. Test using two devices/emulators and the same Firebase project, as described in TEST_CHECKLIST.md.

## 2. How the cloud implementation works

- Authentication: Firebase Email/Password, email verification before entry, resend verification for an authenticated unverified account, and Firebase password-reset email. Firebase owns cloud passwords; SQLite stores only an account UID and display identity in cloud mode.
- Firestore path: `users/{firebaseUid}/products/{remoteId}`. Every product contains `name`, `category`, `expiry_date`, and `photo` (null or a compressed JPEG Blob up to 200,000 bytes). The image copy is downsampled to at most 1280 pixels on the longest edge before compression. Original gallery files are not modified, but cloud copies are not full-resolution originals. Removing a photo in the app saves `photo` as null.
- SQLite: `expiryguard_cloud.db` caches confirmed products per local user ID, mapped to the Firebase UID. Stable remote IDs keep the same local row during updates. Only confirmed server snapshots replace cached rows; an empty offline Firestore cache cannot erase SQLite records.
- Cloud add/edit/delete use server transactions. These require internet access. Existing cached products can be viewed offline after a successful cloud login on the device. Changes made offline are not queued by this app.
- The Home screen starts a realtime listener while visible. Returning to Home refreshes it; the app does not maintain a continuous background listener when closed. Daily expiry alarms use the last SQLite cache. Notification settings stay on each device and are scoped by account. Concurrent product edits are last successful write wins (no field-by-field conflict UI).
- Cloud photos are cached in app-private files. After a successful sync, save or delete, cached photos of the signed-in account that no product uses any more are deleted; other accounts' caches are left alone. Clearing app data removes local caches, not cloud products.
- Local mode continues to use `expiryguard.db`. Local and cloud preference files are separate. Existing local credentials and products are retained locally, **not** automatically transferred or merged into Firebase. Create a new cloud account and re-enter products if you want them online. Switching back to a local build restores access to the existing local database on the same installation. Do not uninstall or clear app data if you want to retain those local products.

## 3. Official documentation

- https://firebase.google.com/docs/android/setup
- https://firebase.google.com/docs/auth/android/password-auth
- https://firebase.google.com/docs/auth/android/manage-users
- https://firebase.google.com/docs/firestore/query-data/listen
- https://firebase.google.com/docs/firestore/security/rules-structure
- https://firebase.google.com/docs/firestore/quotas
