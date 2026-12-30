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
- Word/Excel previews need internet access to cdnjs. PDFs must be downloaded.
- Each GitHub build is signed with a new debug key: uninstall the old one before installing (you sign in again).
