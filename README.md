# Flash 2.0 Image Recovery

Android app starter for Samsung Galaxy S24/S24+ and other Android devices.

## Current functions
- Select a USB folder/drive using Android's Storage Access Framework.
- Recursively scan image files exposed by Android, including accessible hidden folders.
- Copy found images to `Pictures/restored`.
- Attempt to decode and re-encode damaged images, saving separate repaired copies to `Pictures/restored`.
- Pause and resume copying or repair work.
- Explain the limitations of deleted-file recovery.

## Important limitation
Standard Android document-provider access does not expose raw unallocated USB sectors. This app therefore does **not** claim to recover files already deleted from the file system. It can copy files that still exist and are exposed by Android, and attempt limited decode/re-encode repair. For true deleted-file carving, stop using the USB drive and use a dedicated computer-based raw-disk recovery workflow.

## Build
GitHub Actions builds an unsigned debug APK when files are pushed to the main branch or the workflow is manually run. Download the `Flash-2.0-Image-Recovery-debug` artifact and install the APK on the phone.

## Pause / Resume
Copy operations pause at transfer-buffer boundaries; repair pauses between images and before saving a repaired copy. Completed files remain saved in `Pictures/restored`.
