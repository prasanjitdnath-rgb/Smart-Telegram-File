# Smart Telegram File: guide
## Build the APK on GitHub
1. Create a new **private** repository.
2. Unzip, then push everything including the hidden `.github` folder:
   `git init && git add . && git commit -m v1 && git branch -M main && git remote add origin <repo-url> && git push -u origin main`
3. Open **Actions > Build APK**. When it turns green, download the **SmartTelegramFile** artifact, unzip it and install the APK.

## First launch
1. Enter the API ID and API hash from my.telegram.org.
2. Enter your phone number, the login code, and your two-step password if asked.
3. Tap **Settings** and pick Saved Messages, a private channel or a group. Create the channel or group in Telegram first.

## Use
Upload, browse by category, search, tap to view. Swipe left/right on photos. Downloads go to the phone's Downloads folder.

## Limits
- Android 10+, 64-bit ARM. 2 GB per file (4 GB with Premium).
- Keep the app open during big transfers. Uploads need free space equal to the file.
- In groups, everyone in the group sees the files; deleting needs permission.
- Word/Excel previews need internet access to cdnjs. PDFs open in another app.

## Version 3.0
- Release APK, signed with `app/signing.p12` (installs over 2.0). Keep the repository private.
- To publish a GitHub Release: `git tag v3.0 && git push origin v3.0`
- Long-press a file to select several, then download or delete.
- Menu > Open with another app: PDF, Office files, APK (allow installs when asked), MKV. This saves a copy to Downloads first.
- Photos: pinch or double-tap to zoom. Videos: double-tap to skip 10 s; the next video plays automatically.
- **Load older files** fetches 1,000 more messages per chat.

## Test before relying on it
Sign in, upload, play and seek a large video, download, open a PDF, multi-select delete (with a test file), turn off the network and reopen.
