# CallArchive Privacy Policy

Last updated: December 29, 2026

This policy explains what data the CallArchive Android app ("the app") uses and where that data goes.

## Summary

- The app has no server. The developer never receives your data.
- Your call history is stored on your phone and, only if you connect it, in your own Google Drive.
- Nothing is sold, shared with third parties, or used for advertising.

## Data the app uses

**Call log.** With your permission (`READ_CALL_LOG`), the app reads your phone's call log: phone numbers, contact names saved by the phone, call type, date, duration and SIM. It uses this only to build your archive.

**Notes and tags.** Notes and tags you add to calls are stored with your archive.

**Google account.** If you connect Google Drive, the app asks Google for permission to use its own hidden app folder in your Drive (scope `drive.appdata`). The app cannot see, open or change any other file in your Drive.

## Where your data is stored

- **On your phone:** in the app's private database. Uninstalling the app deletes it.
- **In your Google Drive (optional):** compressed backup files in a hidden folder that only this app can access. Google's [privacy policy](https://policies.google.com/privacy) applies to data in your Google account.
- **CSV exports:** only where you choose to save them.

## Writing to your call log

The "Restore to Phone" feature asks for `WRITE_CALL_LOG` only when you choose to use it, after you confirm twice. It writes archived calls back into your phone's own call log and nowhere else.

## Sharing

The app does not send your data to the developer or to any third party. The only network requests the app makes are to Google's sign-in and Google Drive services, for your own backup.

## Deleting your data

- **On your phone:** uninstall the app, or clear its storage in Android Settings.
- **In Google Drive:** disconnect the app in Settings, then delete its hidden data at [drive.google.com](https://drive.google.com) → Settings → Manage apps → CallArchive → Options → Delete hidden app data. You can also remove the app's access at [myaccount.google.com/permissions](https://myaccount.google.com/permissions).

## Children

The app is not directed at children under 13.

## Changes

If this policy changes, the updated version will be posted at this address with a new date.

## Contact

Open an issue at [github.com/prembhaskal/android-basic-compose](https://github.com/prembhaskal/android-basic-compose/issues).
