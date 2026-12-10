# BA Buddy (Android)

App for Brand Ambassadors, working with the Odoo 18 module **ba_buddy** (author: Shobi).

- Log in with the username and PIN set in Odoo (Employee › BA Buddy tab).
- Day start / Day end: selfie + GPS (attendance).
- Today's stores (from the store assignments in Odoo).
- Store check-in: GPS + selfie, refused outside the store radius.
- Daily sales: + Add product, search, enter pieces sold; Check out sends the sales.
- Share photos (shelf, display, competitor, stock, other), stamped with store, time and GPS.
- Monthly target progress on the home screen.
- Works without signal: everything is queued and sent later, never twice.

## Build on GitHub
Upload this folder to a new repository. The workflow `.github/workflows/main.yml` builds the APK
(Actions › Build APK › Artifacts › BABuddy-apk).

## Build in Android Studio
File › Open › this folder, then Build › Build App Bundle(s) / APK(s) › Build APK(s).
