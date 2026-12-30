# Findings since the first tests

Additions and corrections to `Epson-L4150-test-results.md`.

## 25 December 2026

Read-only checks from the PC; nothing was printed.

- **MAC address:** SNMP `1.3.6.1.2.1.2.2.1.6.1` returns 6 bytes that match the address Windows sees. It is the printer's only network interface.
- **Model name:** `1.3.6.1.2.1.25.3.2.1.3.1` returns `EPSON L4150 Series`.
- **Page counter:** 8864, idle, no errors.

From the driver source (1.7.17) and the five print files:

- **`setn` is missing from section 8 of the test results.** It follows every `sttp` and holds the number of pages left after this one (2, 1, 0). It is one byte.
- `endp` carries 0 after every page, including between pages.
- Each `dsnd` is one row. A fully white row is left out, which is why a blank page is only 226 bytes.
- The date in the job header is always 1900-01-01 01:01:01, fixed in the driver. The app sends the same.
- All plain paper qualities use 360 x 360 dpi: 2892 x 4125 pixels with 42-pixel (3 mm) margins.
- **Draft is not offered for plain paper** in the L4150 profile, only Standard and High. The driver code has a Draft value (0). Untested on the printer.
- None of the five files contains an uncompressed row, so that part of the encoder is checked against the source code only.

### Milestone 1 result

The test page sent from the phone (a phone with Android 16) printed correctly, confirmed by the user on paper.

### Drawing PDFs (milestone 2)

Checked on an Android 17 emulator with a fake printer, by decoding the data the app sent.

- Android's own `PdfRenderer` left out handwriting, text boxes and highlights in the test PDF, but drew the form field.
- PDFium, bundled with the app through PdfiumAndroidKt 2.0.3, draws handwriting, text boxes and highlights but leaves out form fields. That library does not expose PDFium's form functions.
- The app therefore draws with PDFium and, for files with a form on Android 15 or later, adds the fields from `PdfRenderer`.
- The library ignores rotation when drawing, so landscape pages are drawn upright in strips and the pixels are turned.

### Milestone 2 result

Confirmed by the user on paper with version 0.2 on a phone with Android 16:

- A multi-page PDF, pages `1-2` in reverse order and colour.
- A photo.
- A PDF shared from another app, printed in Draft and in Normal. Whether Draft looked different from Normal is still to be confirmed.

### Status and background printing (milestone 3)

Read from the printer without printing:

- One SNMP request can ask for all four status values together.
- **The printer can stay silent for about 4 seconds**, then answer in 20 to 30 ms, probably because its Wi-Fi was resting. The app shows Offline only after at least 4 misses in a row over 8 seconds.
- Page counter: 8872 after the milestone 2 tests.

Checked with a fake printer and an Android 17 emulator, not yet on the L4150:

- A job carries on after the app is swiped away, and with the screen off in deep sleep.
- Cancel from the app and from the notification closes the page and the job properly.
- **Cancel while out of paper has to wait.** The printer takes no data then, so the command in progress cannot be finished. The app keeps the cancel and completes it once data flows again. Dropping the connection instead would leave the printer with half a command.
- A job with blank pages is treated as finished after 8 seconds of idle, because blank pages are not counted.
- If the printer stops answering for 2 minutes, the job ends with a message to check which pages came out.

### Cancel at full speed: first result on the L4150

The user printed 3 pages twice with version 0.3 and pressed Cancel, once at 50% and once right after the start. **All 3 pages came out both times** (page counter 8872 to 8878).

- The likely cause is that the printer takes in several pages ahead of the paper, so nothing was left to hold back. A fake printer that takes everything at once gives the same result. The amount it can hold is not measured yet.
- Version 0.3 also reported "Printing was cancelled" although everything had printed. That was wrong.
- From 0.3.1 on, each page is sent only after the page counter shows the one before it on paper. With the fake printer, cancelling on page 1 of 3 gives 1 sheet and on page 2 gives 2, with about half a second between pages. Not yet confirmed on the L4150.
- A page that was already sent still comes out. Stopping in the middle of a page needs the data spread over the page, and for that the buffer and printing speed have to be measured.
- The connection now stays open during the whole job. Untested: whether the printer closes it by itself during a long wait, for example for paper.

### Milestone 3 on the L4150, version 0.3.1

Confirmed by the user on paper:

- **Cancel on page 1 of 3 stops the other pages.** Sending page by page works.
- A 3-page job finished after the app was swiped away.

A paper jam happened by chance during the cancelled job. The app only showed "Cancelling" until it was cleared.

- **The jammed page was not counted**: the counter went from 8878 to 8881, for one jammed and three good pages.
- What the printer reported during the jam is unknown, because the app hid it while cancelling. The printer has no alert table and no display text to read (checked over SNMP), so the status values are the only source.
- From 0.3.2 on, problems are also named while cancelling, together with the printer's raw code (device-printer-flags). If nothing moves for 150 seconds, or the printer is neither idle nor printing for 15 seconds, the app asks to check the printer.
- After a jam the job goes on although a page is missing in the count, and the result says that a page may be missing.
- Ink levels are reported as unknown (-2), so the app cannot show them.

### Cancelling partway down a page, version 0.3.x

The user reports that **a quick Cancel does stop partway down a page, and a later one lets the page come out in full**. That fits a printer that takes in the rest of a page while it prints it. The buffer itself was not measured: the user chose a setting instead (see below), so the 2-sheet measurement was dropped.

### Milestone 4, version 0.4

Decided with the user:

- **Settings > When I cancel, stop:** *Midway* stops sending at once, *After the full page* sends the page that has begun to its end. Neither sends another page.
- **Double sided** is long-edge duplex by hand: all fronts, a prompt to turn the stack over, then all backs. The backs are a job of their own, so the printer is idle in between. An odd last sheet is taken out before the backs. With several copies, an empty back in the middle of the stack is sent as a blank page, so that every sheet keeps its partner.

Read from the L4150 without printing: one SNMP request for six values (the four status values, the name and the MAC address) is answered in about 50 ms, after the usual silence of a few seconds.

Checked with a fake printer and an Android 17 emulator, not yet on the L4150:

- First-time search, and finding the printer again by its MAC address when its IP address has changed, both on the home screen and when printing at once.
- Another device at the old address is not mistaken for the printer.
- The backs are still offered after the app's process was ended, and after the same file was shared into the app again.
- A jam during the fronts gives a warning to check the sheets before the backs.

**To be confirmed on paper:** the turning instructions (blank sides facing the user, top of the pages down). They follow from the order and direction in which the pages leave the printer; no L4150 guide was found that spells them out.

### Version 0.4 on the L4150

Confirmed by the user on paper: double-sided printing (**the turning instructions and the page order are right**), cancelling after the full page, the printer search and the design.

### Version 0.5: scanning

Decided with the user: an odd last sheet gets a blank back instead of being taken out, the running job can be shown as a row or as a page, and scans go to `Downloads/Scans`.

Measured on the L4150 (TCP 1865, ESC/I-2, JPEG quality 90, whole A4 page). Times are until the scan was over:

| Scan | Time | Picture | Size |
|---|---|---|---|
| Colour 200 dpi | 23.7 s | 1648 x 2338 | 0.5 MB |
| Colour 300 dpi | 28.4 s | 2480 x 3507 | 1.3 MB |
| Colour 400 dpi | 113.5 and 115.2 s | 3304 x 4676 | 2.6 MB |
| Colour 600 dpi | 114.8 s | 4960 x 7014 | 6.6 MB |
| Grey 200 dpi | 9 to 11 s | 1648 x 2338 | 0.5 MB |
| Grey 600 dpi | 19.9 s | 4960 x 7014 | 7.2 MB |

- **Colour at 400 and 600 dpi takes about 2 minutes**, and both take the same time. 400 is not among the main resolutions the scanner lists, so it probably scans at 600 and scales down. The app says so before the scan.
- **The scanner is busy for 1 to 4 seconds after each scan** and answers the settings with `#nrdBUSY`. The app tries again every second, for up to 20 seconds.
- The data can have 2 to 12 stray bytes after the end of the picture. The app cuts them off.
- Cancelling with `CAN` works: at 300 dpi the scan was over after 5.9 seconds, and the next one was accepted.
- While scanning, the printer status over SNMP stays Ready.
- Two pages in a row were scanned with the app on an emulator.

Checked with a fake scanner and printer on an Android 17 emulator: scanner in use, error, lost connection, stop at the printer, cancel, app in the background, 600 dpi, reorder, rotate, crop, rescan, delete, PDF and JPEG in `Downloads/Scans`, share, a double-sided job started in 0.4 and finished in 0.5, tablet, landscape, large text and dark mode.

### Version 0.5 on the L4150, and 1.0

Confirmed by the user with version 0.5: scans of 2 or 3 pages, moving, rotating and cropping a page and saving it as a PDF in `Downloads/Scans`, scanning again after a cancelled scan, and a 3-page double-sided job with a blank last back and the print page on.

Version 1.0 has the same features. It is a release build, signed with the same key as before.

Not reported by the user as tried on the L4150, and so tested only with the fake printer: page choices such as `1-3,7`, Odd and Even, several copies, Cancel from the notification, running out of paper and going on after loading it, the Offline message, and Busy during a job from the PC.

Version 1.0.1 adds the licence texts and Settings > Licences. Printing and scanning are unchanged. The PDFium in PdfiumAndroidKt 2.0.3 is build 6322 of February 2024: the arm64 file is identical to the one in the public `chromium/6322` build of pdfium-binaries.

## 1.0.2: a current PDFium

- PdfiumAndroidKt 2.0.3 brings PDFium 6322 of February 2024, without the security fixes since then. The build now takes PDFium 8230 of December 2026 from pdfium-binaries, checks its SHA-256 and packs it instead. To update it, change `pdfiumBuild` in `gradle/libs.versions.toml`, the four checksums in `app/build.gradle.kts` and the licence texts in `app/src/main/assets/licenses/PDFium.txt`.
- All functions PdfiumAndroidKt calls are still there with compatible parameters, except `operator delete(void*, unsigned)`, which only its 32-bit libraries call. The build points that call to `operator delete(void*)`. This was checked in the files, but not run: the emulator has no 32-bit support.
- Checked with 360 PDFs, most of them PDFium's own test files, drawn at print size by the 1.0.1 and the 1.0.2 APK: 300 are identical to the pixel. Among the others the new version shows pictures, notes and colours that the old one missed, and one file that crashed the old version now opens. Three malformed or specially protected test files that the old version drew are now refused with a message.
- Pages are now drawn at their exact height instead of one rounded down to whole points. On A4 this moves the bottom of the page by up to 4 dots (0.3 mm).

## 1.5.0: searchable text

**PDF writer.** The app's own `PdfWriter` was extended instead of adding PdfBox-Android. It writes straight to the file at any size, keeps the scanner's JPEG data, and needed only a text layer and one small font. The library would have added a second way of writing PDFs that holds the document in memory.

- The text is written with a font made for the purpose. All its characters share one shape, and a table says which character each number stands for, so any character can be saved.
- **The shape must not be empty.** PDFium, which Chrome and Android use, marks found text as high as its shape is. With empty shapes the mark was a thin line. The shape is now as high as the text but has no area, so it cannot be painted.
- A page without text is written as in 1.0.2.
- **Arabic is written as it stands on the paper**, from left to right, letters and words. Programs turn it round themselves. Written in the order it is read, PDFium, MuPDF and Xpdf all gave it back in reverse. Several Latin words in a row within an Arabic line come out of PDFium in reverse order ("law second Newton"). Each word is still found.
- **Arabic words carry the mark `/ReversedChars`**, as in PDFs from Chrome and Edge. It says that the letters are stored from left to right. It changes nothing in PDFium, MuPDF, Xpdf and Google Drive, which copied Arabic correctly without it too. The viewer in Samsung's My Files scrambles copied Arabic on a Galaxy S24 Ultra, while Google Drive on the same phone copies it correctly. Storing the letters in reading order, or the word as `ActualText`, broke copying in PDFium and MuPDF.

**Reading** uses models of PaddleOCR (Apache License 2.0): `PP-OCRv6_tiny_det` finds the lines, `PP-OCRv6_small_rec` reads Latin letters and `arabic_PP-OCRv5_mobile_rec` Arabic. ML Kit was tried first and worked, but its terms do not fit an APK together with Epson's GPL code.

- **ONNX Runtime stays at 1.23.2.** Version 1.32.0 for Android has a part that starts with the app and reports its use to Microsoft (`ai.onnxruntime.TelemetryInitializer`). In 1.23.2 there is no such part, no network permission and no server address. Look for it before updating.
- The Arabic model leaves out Latin words and numbers within Arabic lines. So lines are split at their gaps, and pieces that were left out or read unsurely are cut out and read again by both models. This also finds Arabic words within Latin lines.
- The tiny model for reading was as good on clean pages, but on a poor copy of 7 point print it found 204 of 364 words and the small one 329.
- The native libraries are now compressed in the APK. It has 81 MB, of which the models take 27.
- Tests on the PC do not run the models, because ONNX Runtime does not load in the Java of Android Studio on Windows (its C++ runtime is too old). `SearchablePdfTest` runs them on a device.

Checked on an Android 17 emulator and on the PC with drawn pages, among them small print of 7 points, two columns, pages on their side and upside down, cropped ones, and Arabic with English words and numbers in the same line:

| Pages | Words found | ML Kit |
|---|---|---|
| English, 300 dpi, in the app | 1350 of 1350 | 1346 |
| English, 200 dpi, in the app | 1350 of 1350 | not compared |
| Arabic and mixed, 200 dpi, in the app without a connection | 1347 of 1350 (punctuation aside) | cannot read it |

The sides of the words were off by 0.2 to 0.4 points on most pages (median). Ten pages took about 30 seconds on the emulator, with up to 285 MB of memory.

Printing the scan with and without text gave the same print data to the byte, from the simulated printer. JPEG images, and a PDF saved with **Searchable text** off, were the same files as from 1.0.2, byte for byte.

**What goes over the network.** Android's own counters for the app did not change by one byte while ten pages were read and saved. The APK has no part that reports its use. Two things that show up in Android's counters for the app are older than 1.5.0 and were the same in 1.0.2:

- About 2.9 MB received at the first start. This is the font "Noto Color Emoji Compat", which AndroidX (`EmojiCompatInitializer`) has Play services fetch.
- About 180 KB sent by the search for the printer.

The emulator's `-tcpdump` misses the Wi-Fi traffic of the apps. Use `dumpsys netstats detail` instead.

These pages are cleaner than real scans, so real ones will do worse.

## 30 December 2026: pages per sheet, ID Scan, maintenance, print service (2.0.0)

**Nothing here has been tried on the L4150 yet.** It was tested on an Android 17 emulator against a simulated printer and scanner, by decoding what the app sent.

- With 1 page per sheet, a portrait and a mixed PDF gave byte for byte the same print data as the released 1.5.0.
- The card area of ID Scan is 1128 x 760 pixels at 300 dpi (95.5 x 64.3 mm) from the scanner's origin. A simulated card of 85.6 x 54 mm came out at the right size within 2 pixels at 90 dpi.
- `NC` and `CH` follow Gutenprint's `escputil.c`; the lines are named in `core/.../escpr/Maintenance.kt`. That program also sends `VI` and a second `NC` with 0x10, which are left out here, and `JE` is added as in a print job.
- Android's print screen takes unselected pages out of the document before the app gets it.
- Print services are on by default. Android has no way for an app to ask whether its own is on.

To confirm on the printer:

1. Nozzle check, from the PC first: does exactly one sheet come out, how long does it take, and does the status say "printing" meanwhile? The app waits 20 seconds for that (90 after a cleaning) and otherwise takes the task as done.
2. Head cleaning, only when a check shows gaps.
3. ID Scan: is the scanner's origin the corner with the arrow mark, is the card complete, and does the printed card measure 85.6 x 54 mm? The area is set in one place, `CardScan.area`.
4. Two pages per sheet, double sided: do the backs read correctly after turning the stack as the app says?
5. A print from Chrome, Gmail and Gallery.
