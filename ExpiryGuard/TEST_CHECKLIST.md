# Version 1.2 acceptance checklist

Use this checklist to test ExpiryGuard 1.2 before a release or after pulling changes. Build in Android Studio with the Gradle JDK set as described in the README (JDK 17–21). Run on API 26 or newer; an API 34 emulator is recommended.

## Stage A — local mode, no google-services.json

- [ ] Open the folder containing `settings.gradle` in Android Studio, sync Gradle, then **Build → Make Project** and **Run**.
- [ ] Upgrade an existing installation without uninstalling: existing accounts and products remain accessible.
- [ ] Sign up with two different local accounts. Add a product with a distinctive name and photo to account A, log out and sign in to B. A's product must not appear anywhere, including search and notifications. Switch back to A; the product must still be there.
- [ ] Add, edit and delete a product. Check the success messages and the countdown and category values. Search by name (case-insensitive) and combine it with the status tiles, category filter and sorting.
- [ ] Test portrait and landscape photos, including one taken with the camera, plus a product without a photo. On Product details, the photo box should fit the photo's shape without grey bars and show the small expand icon. A product without a photo shows its category icon instead.
- [ ] Tap the photo to open the full-screen viewer. Pinch or double-tap to zoom, drag to move, then close with the ✕ button or Back. Check the photo preview on Add/Edit.
- [ ] Set different warning days and daily times for A and B, and check that each account keeps its own settings. Send a test notification, log out, and confirm the notification disappears and alarms are cancelled.
- [ ] Confirm the sample products, status rules, filters, countdown and notification permission prompt still work.

## Stage B — cloud mode (only after FIREBASE_SETUP.md)

- [ ] Confirm cloud mode is active: the Login screen shows **Forgot password?** and the Sign Up screen says to verify your email.
- [ ] Sign up with a real test email. A verification link arrives. Before you click it, login is blocked and resending is offered. Verify, then log in. Test wrong credentials and logging in without internet.
- [ ] Use **Forgot password?** with a test account. Open the link, reset the password, log in with the new password and check the old one fails. Check that a nonexistent address gets the same generic response.
- [ ] Log in to account A on two devices. Create a product with a photo on device 1 and check that device 2 (on the Home screen) shows the same product and photo. Edit the name, date, category and photo, then delete it; both devices must agree.
- [ ] Log in to a different verified account B. A's products must not appear. In the Firebase Rules Playground or emulator, check that B cannot read or write a document under A's UID, and that unverified accounts cannot read or write their own documents. Never relax the rules to fix a permissions error.
- [ ] Turn off internet on device 2 after a successful sync. Cached products stay visible, and an offline write is rejected rather than reported as saved. Reconnect and check that changes from device 1 arrive.
- [ ] Return to Home from Settings, Add and Edit; check the sync indicator and cached data. Check notifications on logout and across accounts.
- [ ] Check that new cloud accounts start empty and that local accounts are not migrated automatically. Use test data only.

## Stage C — error handling and messages

Each case should show exactly the message given, with no raw Firebase or system error text, and buttons should be usable again afterwards.

Local mode:
- [ ] Log in with the password empty → "Please enter your password."
- [ ] Log in with a wrong password, and with an unregistered email → "Incorrect email or password." in both cases.
- [ ] Pick a non-image or corrupted file from the gallery (for example a renamed .txt or a truncated .jpg) → "Unable to process this photo. Please choose another one." and the previous photo stays.
- [ ] Open the camera and cancel → no message and no empty photo. Take a photo normally → it appears.
- [ ] With a photo already attached, open the gallery or camera and cancel, or pick a file that fails → the original photo is still shown and is saved unchanged.
- [ ] Pick a cloud-only gallery item while offline, or one whose access is revoked (for example from a file manager or a deleted Google Photos item) → "Unable to access this photo. Please choose another one."
- [ ] If the camera app returns without writing a photo (some third-party cameras do this) → "Unable to access this photo. Please choose another one." and no empty file is kept.
- [ ] Disable the camera app (Settings → Apps), then tap **Camera** → "No camera app found". If a camera app is present but refuses to start → "Unable to open the camera. Please try again."
- [ ] Disable the gallery/photos app, then tap **Gallery** → "No gallery app found". If the picker refuses to open → "Unable to open the photo gallery. Please try again."
- [ ] After leaving the Add/Edit screen without saving, check that the app's `files/photos` folder (Device Explorer) contains no new leftover images.
- [ ] Settings with notifications on: block ExpiryGuard notifications in Android settings (or turn off the "Expiry reminders" channel), return to Settings → the switch shows OFF, the status reads "Notifications are disabled. Enable them in your device settings.", the reminder time button is disabled, and the test button shows the "Notifications are off" dialog. Re-enable in Android and return → the switch is ON again and the status reads "Notifications on".
- [ ] Android 13+: deny the notification permission prompt → "Notifications are disabled. Enable them in your device settings."

Cloud mode:
- [ ] Turn on airplane mode, then log in, sign up, resend verification and send a password reset → "No internet connection. Please reconnect and try again." Buttons become usable again.
- [ ] Start a login or a product save online, then switch on airplane mode before it finishes → "Connection lost. Please check your internet connection and try again." Nothing is reported as saved, and the product is unchanged after reconnecting.
- [ ] Connect to Wi-Fi that has no internet (for example a hotspot whose mobile data is off), then save → "Connection lost. Please check your internet connection and try again." rather than a service message.
- [ ] "The cloud service is temporarily unavailable. Please try again later." can only be shown when Firebase reports a service outage while the device has a confirmed connection. It cannot be triggered on demand; if it appears during testing, note it and retry later.
- [ ] Forgot password while offline → a connection message. While online, unknown and known emails still get the same generic reply.
- [ ] Wrong password, and an email with no account → "Incorrect email or password." (the same message for both).
- [ ] Repeat wrong passwords until Firebase rate-limits the account or device → "Too many attempts. Please try again later."
- [ ] Sign up with an email that already has an account → "Unable to create your account. Please try again." (no message reveals that the account exists).
- [ ] Forgot password with an unknown and a known email while online → the same generic reset message for both.
- [ ] While offline, add, edit and delete a product → "No internet connection. Please reconnect and try again." The Save or Delete button becomes usable again and nothing is lost on screen.
- [ ] Choose a photo that cannot be compressed or read, then save → "Unable to process this photo. Please choose another one." (not a connection message).
- [ ] Delete a product on device 1, then save an edit of the same product on device 2 before it syncs → "This product is no longer available." and the Edit screen closes.
- [ ] Temporarily remove a test user's Firestore access in a separate test project (never in the shared project) → saving shows "Unable to save the product. Please try again." and deleting shows "Unable to delete the product. Please try again."

## Stage D — maintenance checks (cache, pre-check, notification status)

Photo cache (cloud mode; inspect `files/photos` with Android Studio's Device Explorer):
- [ ] Replace a product's photo and save → the old `cloud_<id>_….jpg` file disappears; the new one is present.
- [ ] Delete a product with a photo → its cached file is removed.
- [ ] Change or delete a photo on device 1 → after device 2's Home screen syncs, device 2's old cached file is removed.
- [ ] Sign in as account B on the same device → account A's cached files remain. A photo picked on Add/Edit but not yet saved (`img_….jpg`) is not removed by a sync.
- [ ] Go offline after a sync → cached products and their photos still show.

Network pre-check (cloud mode):
- [ ] In airplane mode, tap Log in, Sign up, Send reset email, Resend email, Save, and Delete → "No internet connection. Please reconnect and try again." appears immediately, with no "Saving to cloud…" or "Deleting from cloud…" message, and the buttons stay usable.
- [ ] Local mode in airplane mode → login, sign-up, add, edit and delete all still work.
- [ ] Add a new product, and switch on airplane mode just as you tap Save so the result is "Connection lost". Reconnect and tap Save again → only one copy of the product exists (check Home on two devices and the Firestore console).
- [ ] Same as above, but leave the screen instead of retrying → after reconnecting, Home shows the product if the first attempt reached the server, and nothing otherwise. Never two copies.

Notification status:
- [ ] Android 13+: with permission denied, turn the switch on and deny again → the switch stays OFF and "Notifications are disabled. Enable them in your device settings." appears (never "Notifications on"). Turn it on and allow → "Notifications on".
- [ ] Turn off the "Expiry reminders" channel in Android settings, then turn the switch on → it stays OFF and the "Allow notifications" dialog offers **Open settings**, which opens the channel's settings.
- [ ] **Send a test notification** with an empty product list → a "Test notification" arrives with "Your expiration reminders are working."
- [ ] The switch, warning days and daily time are still kept per account, and the daily reminder still arrives at the chosen hour.

Daily reminder time:
- [ ] Settings shows "Daily reminder time" with "Choose when to receive expiration reminders." and the current time as HH:mm (for example 09:00).
- [ ] Tap the time, choose a time with minutes (for example 14:35), tap OK → the button shows 14:35 and "Daily reminder set for 14:35" appears.
- [ ] Open the picker and press Cancel, Back, or tap outside → the time and the scheduled reminder do not change.
- [ ] Rotate the screen while the picker is open, then tap OK → the new time is saved.
- [ ] Choose a time 2–3 minutes from now → the reminder arrives at or shortly after that time today. Choose a time that has already passed today → no reminder today; it comes tomorrow.
- [ ] Change the time twice in a row → only one reminder arrives, at the latest chosen time.
- [ ] Restart the device → the reminder still arrives at the chosen hour and minute.
- [ ] Upgrade from an older build where an hour was saved → the same hour is shown with :00, and reminders keep that hour. Accounts A and B keep separate times.
- [ ] With notifications switched off, changing the time is saved but no reminder is scheduled; switching them back on schedules it for the saved time.

## Stage E — usability (version 1.2)

Expiration dates (past dates are refused on purpose):
- [ ] Add: the date picker starts at today and does not allow earlier days. Today and future dates save.
- [ ] Add: choose today, leave the screen open past midnight, then save → "This date has passed. Choose today or a later date."
- [ ] Edit an expired product: change only the name, category or photo and save → saves, and the product is still Expired.
- [ ] Edit an expired product: choose a new date (today or later) → saves and the status updates. Earlier days cannot be chosen.
- [ ] Expired products can still be opened, viewed and deleted.

Remove photo (local and cloud mode):
- [ ] The ✕ on the photo appears only when a photo is attached.
- [ ] Remove the photo and save → the product has no photo (Details shows "None" and the category icon). In cloud mode, the second device also loses the photo and the old cached file is deleted.
- [ ] Remove the photo, then Cancel → Discard → the saved photo is still there.
- [ ] Remove the photo, save while offline (cloud mode) → no internet message; reopen the product → the photo is still there.
- [ ] Pick a new photo, then remove it → no leftover `img_….jpg` file. Rotating the screen after removing keeps the photo removed.
- [ ] Full-screen viewer, pinch and double-tap zoom still work for products with photos.

Discard changes:
- [ ] Open Add or Edit and leave with Back, the back arrow, or Cancel without changing anything → closes with no dialog.
- [ ] Change the name, category, date, or photo, then leave → "Discard changes?" with "Your unsaved changes will be lost." **Keep editing** keeps every entry; **Discard** closes without changing the saved product or deleting its saved photo.
- [ ] While a cloud save is running, Back, the back arrow and Cancel do nothing.

Password visibility:
- [ ] Login password, Sign Up password and confirm password start hidden. The eye icon shows them and the crossed-out eye hides them again; the cursor stays where it was. TalkBack reads "Show password" or "Hide password".
- [ ] Validation messages and password autofill still work.

Search and filters:
- [ ] The ✕ in the search field appears only while it has text, and tapping it shows the full list again.
- [ ] Select a status tile or a category → the clear-filters icon (crossed-out funnel) appears beside Sort. Tap it → all products show; the sort order is unchanged.
- [ ] With no products → "No products yet. Tap Add product to start." With products but no match for the search or filters → "No matching products found."

Settings:
- [ ] Tap the number of days → a 1–30 picker opens at the saved value. OK saves it; Cancel or Back keeps the old value. − stops at 1 and + stops at 30.
- [ ] Change the warning days, then return to Home → the Expiring soon count and statuses update.
- [ ] Turn notifications off → the warning-days and reminder-time rows are dimmed, and −, +, the days number and the time button do nothing; the test button stays clickable. Turn them back on → everything is enabled, and the saved days and time are unchanged.
- [ ] **Send a test notification** with an empty product list → "Test notification: Your expiration reminders are working." A real expiry reminder already shown stays (the test is a separate notification), and the daily schedule is unchanged.
- [ ] With notifications blocked in Android (permission, app, or channel) → the switch shows OFF and the test button shows the "Notifications are off" dialog instead of sending, so no success message can appear.

## Stage F — refinements from runtime testing

Category dropdown:
- [ ] Add: the category field shows "Select a category" and nothing is pre-selected. Save without choosing → "Please select a category." (the name and date are still checked too).
- [ ] Open the dropdown → exactly Food & beverages, Cosmetics, Medications, Skin care, Other. Choose one → it shows in the field and the error clears. Save → Details and Home show that category; in cloud mode, Firestore stores the same text.
- [ ] Edit an existing product → its saved category is shown and marked in the dropdown. Change it → "Discard changes?" appears on leaving; change it back → no dialog.
- [ ] Rotate the screen after choosing a category (Add and Edit) → the choice is kept.
- [ ] The expiration date field has no helper text below it and no empty gap. A past date in Add still shows "This date has passed. Choose today or a later date."; editing an expired product without changing its date still saves.

Pop-up notifications:
- [ ] Fresh install (uninstall first, or a new emulator): Android settings → ExpiryGuard → Notifications → "Expiry reminders" shows pop-up/heads-up enabled (high importance). **Send a test notification** with the screen on → it can appear as a banner at the top.
- [ ] Phone that had an earlier build installed (do not uninstall): Settings shows no pop-up message. Reminders still arrive in the notification shade; turning on pop-ups for "Expiry reminders" in Android settings makes them appear as banners.
- [ ] With Do Not Disturb on → the app does not override it (no banner unless the user's Do Not Disturb settings allow reminders).
- [ ] The test notification and a real reminder can both be shown at the same time. The daily schedule is unchanged after sending a test.

Clear filters icon:
- [ ] With no filter active → no icon; Category and Sort fill the row. With a status or category filter → a 48dp icon appears at the end of the row, and TalkBack reads "Clear filters". Long-press shows the tooltip.
- [ ] Tap it → status and category filters reset; the sort order stays. The search text and its own ✕ are unaffected.
- [ ] On a small screen (for example a 320dp-wide emulator) → Category, Sort and the icon fit on one row; long labels are shortened with "…".

## Stage G — notification switch and category colors

Use Android 13 or newer for the permission cases (uninstall first to reset the permission). On Android 12 or older there is no permission dialog: only the app/channel cases apply.

Notification switch:
- [ ] Fresh install: on first opening Home, Android asks once. **Allow** → Settings shows the switch ON with "Notifications on".
- [ ] Fresh install: **Don't allow** → Settings shows the switch OFF with "Notifications are disabled. Enable them in your device settings." The warning-days controls and the reminder time button are dimmed and disabled, and the test button opens the "Notifications are off" dialog. Reopening the app does not ask again on its own.
- [ ] With permission denied once, turn the switch on → Android's own dialog appears again. **Allow** → the switch turns ON, "Notifications on" appears, and the daily reminder is scheduled (check it arrives at the chosen time).
- [ ] Turn the switch on and choose **Don't allow**, or dismiss the dialog by tapping outside or pressing Back → the switch stays OFF.
- [ ] After Android stops asking (usually after two refusals), turn the switch on → no Android dialog; the "Allow notifications" dialog appears with **Open settings** and **Cancel**. **Cancel** keeps the switch OFF. **Open settings** opens ExpiryGuard's notification settings; allow notifications there and come back → the switch is ON and "Notifications on" appears. Come back without allowing → the switch stays OFF.
- [ ] Tap the switch quickly several times while Android's dialog is opening → only one permission dialog appears (the switch is disabled while it is shown). Rotate while the dialog is open, then answer → the result is applied correctly.
- [ ] Turn notifications off yourself → the reminder is cancelled and the switch stays OFF even after allowing notifications in Android settings (an intentional OFF is never turned back on automatically).
- [ ] Account A off, account B on → each account keeps its own setting; reminder time and warning days are unchanged after every case above.
- [ ] **Send a test notification** still works when the switch is ON, including with an empty product list.

Category colors:
- [ ] Home shows five clearly different category tiles: Food & beverages (peach/orange), Cosmetics (lavender/purple), Medications (blue — unchanged), Skin care (light teal/cyan), Other (grey/slate). None looks like the green, yellow or red status colors.
- [ ] The Details screen for a product without a photo uses the same category colors. The background behind product photos (Details and the photo dialog) is unchanged.
- [ ] Status cards and badges keep their green, amber and red meaning (their final look is checked in Stage J).

## Stage H — test button while notifications are off

- [ ] With the switch OFF, tap **Send a test notification** → the dialog "Notifications are off / Enable expiry notifications to send a test notification." appears with **Cancel** and **Enable notifications**. No notification is sent.
- [ ] **Cancel** (or Back / tapping outside) → the dialog closes; the switch, reminder time and warning days are unchanged.
- [ ] Notifications turned off by choice, Android already allowing them → **Enable notifications** → the switch turns ON, "Notifications on" appears, the reminder is scheduled, and exactly one test notification arrives.
- [ ] Android 13+, permission not granted (Android can still ask) → **Enable notifications** → Android's own dialog. **Allow** → switch ON and one test notification. **Don't allow** or dismiss → switch stays OFF and no test is sent.
- [ ] Android no longer asks → **Enable notifications** → the "Allow notifications" dialog. **Cancel** → nothing changes, no test. **Open settings**, allow, come back → switch ON and one test notification. Come back without allowing → switch OFF, no test.
- [ ] Tap the test button repeatedly → only one dialog at a time. Tap **Enable notifications** while Android's dialog is opening → only one permission request and at most one test notification.
- [ ] With the switch ON, the test button sends the test straight away, as before.

## Stage I — cloud sync status (cloud mode)

- [ ] Open Home while online → "Syncing products..." (grey, sync icon), then "Cloud synced" (green, check icon). The products appear.
- [ ] Turn on airplane mode while on Home → "No internet connection. Showing saved data." (amber, crossed-out cloud). Saved products stay visible.
- [ ] Turn airplane mode off again → the status changes to "Syncing products..." and then "Cloud synced" without leaving Home.
- [ ] Open Home already offline → the offline message appears straight away; no "Unable to sync" message appears.
- [ ] Connect to Wi-Fi that has no internet access (for example a hotspot with mobile data off) → after about 20 seconds, "Unable to sync. Please try again." (red, alert icon). Tapping it shows "Syncing products..." again.
- [ ] New cloud account, or cleared app data, opened offline → the list says "Your products will appear here once the cloud sync completes." rather than "No products yet". After a successful sync with no products → "No products yet. Tap Add product to start."
- [ ] Local mode → no sync status line is shown.

## Stage J — visual refresh

Check on a small phone (about 5 inches), a large phone and, if possible, a tablet, in portrait and landscape.

- [ ] Splash: logo, "ExpiryGuard" and "Keep track. Waste less." are centred; "Loading…" sits near the bottom; the app still opens Login or Home after the same short delay.
- [ ] Login and Sign up: the form sits in a white card; email, password and name fields show their icons; the eye button still shows and hides each password; Sign up shows "All fields are required." and asterisks on every label; error messages and red field borders still appear and clear as before. **Forgot password?** appears in cloud mode only.
- [ ] Home: logo, name and settings icon at the top, then "My products". On taller screens the tagline appears under it; on short screens it is hidden. In cloud mode the sync status appears as a small rounded label with the same messages, colours and icons as Stage I, and tapping it after an error still retries.
- [ ] Status cards: Safe (green, shield), Expiring soon (amber, clock), Expired (red, warning triangle) have the same width and height, rounded corners, a matching border and a soft shadow. The icon is at the upper left, the large count sits slightly lower beside it, and the label is centred in dark green, amber or red text in a pastel band across the bottom (no wave shape); borders use the same pastel colours. "Expiring soon" fits on one line on phones and stays readable on a small phone and with three-digit counts. Tapping a card still filters the list, the selected card shows a thicker, darker border, and the clear-filters icon still works.
- [ ] Product cards: each card shows the category icon on its category-coloured tile (Medications blue), with the small photo badge when the product has a photo, exactly as before. The category label uses the category colours. The date line reads "Expires …" with a calendar icon, and the days pill keeps its status colour. Tapping the category icon opens the photo; tapping the card shows Edit, Details and Delete as before.
- [ ] Empty states: an empty inventory shows a package icon above "No products yet. Tap Add product to start."; a search or filter with no results shows a search icon and "No matching products found."; a cloud account before its first sync shows a sync icon and the waiting message.
- [ ] The green **Add product** button is easy to reach and does not cover the last product card.
- [ ] Add/Edit: "Photo (optional)" above a rounded photo area with a camera icon; camera, gallery, replace and remove photo work; fields show their icons; **Save product** is full width with Cancel below it. All validation messages, the date rules and the unsaved-changes dialog behave as before. With the keyboard open, every field and both buttons can still be reached by scrolling.
- [ ] Details: larger photo (tap opens full screen with zoom), name, category label, status badge, and a coloured card with the remaining days ("25 days left", "Expires today", "Expired 3 days ago") in green, amber or red. Edit is green and filled; Delete is red and outlined, and still asks for confirmation.
- [ ] Settings: an Account card with the initial, name and "Logged in as …"; a Notifications card with the switch, warning days, reminder time and test button; a red **Log out** button with an icon. Every Stage G and H check still passes.
- [ ] Dialogs (delete, unsaved changes, notification permission, password reset, email verification) have rounded corners and green or red sentence-case buttons.
- [ ] With the largest system font size, no text overlaps or is cut off, and every screen can still scroll to its last control.

## Stage K — edit name and disabled reminder settings

Edit name:
- [ ] Settings → pencil icon next to the name → "Edit name" with the current name filled in, **Cancel** and **Save**. Only the name can be changed (no email or password fields).
- [ ] Clear the name, or enter only spaces, and tap **Save** → "Please enter your name." on the field; the dialog stays open and nothing is saved.
- [ ] Enter a new name and tap **Save** → "Name updated successfully."; the name and the initial change at once. **Cancel**, Back or an unchanged name → nothing changes and no message.
- [ ] Local mode: restart the app and log in again → the new name is still shown. Sign in to a second local account → its own name is unchanged.
- [ ] Cloud mode, online: save a new name → "Name updated successfully.". Restart, and also log out and in again → the new name stays (it is not replaced by the old one). On a second device signed in to the same account, open Settings while online → the new name appears.
- [ ] Cloud mode, airplane mode on: **Save** → "No internet connection. Please reconnect and try again." in the dialog, no success message, and the old name stays. Reconnect and save again → it works.
- [ ] Cloud mode, local save failing after Firebase succeeds (needs a debug build that makes the local update fail) → "Name updated online. Local sync pending."; the Account card and the Edit name dialog already show the new name. Reopen Settings → the local record is repaired and the name stays new; it never reverts to the old one.
- [ ] Cloud mode, sign out (or switch account) while a save is still running → no message appears for the other account, and its name is unchanged.
- [ ] Cloud mode, slow network: tap **Save** several times quickly → one update only; while saving, **Save**, **Cancel**, the field and Back do nothing.

Reminder settings while notifications are off:
- [ ] Switch OFF → the warning-days row (−, number, +) and the reminder-time row are dimmed and cannot be used. Home still uses the saved warning days for Expiring soon.
- [ ] Switch ON again → both rows return to normal with the same days and time as before.
- [ ] Permission denied, coming back from Android settings without allowing, switching accounts, and reopening Settings → the rows are enabled only when the switch shows ON.
- [ ] **Send a test notification** with the switch OFF still shows the "Notifications are off" dialog.

## Before pushing to GitHub

- Pull the latest changes first and do not overwrite teammates' commits.
- Commit only after a successful build and the checks above.
- Do not commit `local.properties`, build output, `.idea`, `.gradle` or `app/google-services.json`.
- Keep the Gradle wrapper files (`gradlew`, `gradlew.bat`, `gradle/wrapper/`) in the repository.
