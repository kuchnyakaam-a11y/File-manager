FILE ARRANGER - Android app
===========================

WHAT IT DOES
1) Arrange: everything goes into ONE folder "Sorted" inside the folder you sort:
     Download/Sorted/Photos/People/2026/12-December/IMG_1.jpg
     Download/Sorted/PDF/2025/03-March/APO.pdf
     Download/Sorted/Duplicates/   (exact extra copies - safe to delete)
   Each new sort adds new files into the same Sorted folder.
   Files still downloading / empty are skipped. Preview first, Undo if needed.
   Daily auto-sort: switch ON, pick time and folders; a notification tells what was sorted.

2) Sort work photos - AUTOMATIC:
   Tap "Auto-sort all". For each photo the app guesses work type, which work, and stage:
   - same place (GPS within 50 m) as a work already sorted -> same work, sorted by itself
   - otherwise it looks at the photo (offline image recognition) and compares with
     photos you sorted before. It LEARNS: sort ~3-5 photos of each type by hand first.
   - Before/During/After guessed from the date
   Sure -> moved automatically.  Not sure -> shown to you with its guess:
   tap "Correct" or tap the right work type. Every answer makes it smarter.
   (Edit types > "Forget learning" clears what it learned.)

   Manual details: you tap
     a) work type (Check Dam, Crate Wall, Drain, Plantation, Retaining Wall, Other Work)
     b) stage: Before / During / After
   BEFORE-AFTER MATCHING: the app reads the GPS location saved in the photo.
   If an earlier photo of the same work type was taken within 50 m, it is the
   same structure, so the new photo gets the SAME code automatically:
     Check Dam/CheckDam-003 Kasol Nala/CheckDam-003_1-Before_2026-10-03.jpg
     Check Dam/CheckDam-003 Kasol Nala/CheckDam-003_2-During_2026-11-15.jpg
     Check Dam/CheckDam-003 Kasol Nala/CheckDam-003_3-After_2026-12-07.jpg
   If no match (or photo has no GPS) it asks you to pick the work or make a new one
   (you can type a site name like "Kasol Nala").
   TIP: keep camera "Save location" ON when taking site photos.
   Date comes from the camera's "date taken"; if missing, the file date.
   "Edit types" lets you add your own (e.g. Spur, Gabion, Nursery).
   "Back" undoes the last photo.

3) Clean & Compress: Scan finds duplicates, old APKs, big files, empty folders; tick and delete.
   Compress whole folder (originals never changed):
   - Make one ZIP file -> saved next to the folder, e.g. Check Dam_2026-12-08_0015.zip
   - Smaller photos (Medium ~300 KB / Small ~100 KB) -> copies go to "<folder>_compressed",
     same subfolders and names; date taken and GPS are kept. PDFs etc. are copied as they are.

HOW TO BUILD AND INSTALL (one time, on a computer)
1. Install Android Studio (free): https://developer.android.com/studio
2. Unzip this folder. In Android Studio: File > Open > choose the FileArranger folder.
   Wait for it to finish "Gradle sync" (it downloads what it needs).
3. On your phone: Settings > About phone > tap "Build number" 7 times
   (turns on Developer options), then Developer options > turn on USB debugging.
4. Connect the phone with a USB cable, press the green Run button.
   OR: Build > Build APK(s), then copy app-debug.apk to the phone and install it.

FIRST RUN
The app asks for "All files access" - turn it on, otherwise it can't move files.
