# L4150 Print

An Android app that prints to and scans from an Epson L4150 over Wi-Fi. It talks straight to the printer, with no print server, plugin, account or computer in between.

This is an independent project. It is not made, endorsed or supported by Epson. "Epson" is named only to say which printer the app works with.

## Screenshots

| Home | Print | Print progress |
|---|---|---|
| ![Home screen with the printer's status, the Print and Scan buttons and recent files](docs/images/home.png) | ![Print preview with colour, pages, copies, quality and double-sided options](docs/images/print-options.png) | ![Print progress in percent with a button to cancel](docs/images/print-progress.png) |

| Scanned pages | Crop | Settings, dark |
|---|---|---|
| ![Grid of scanned pages with a place to scan the next one](docs/images/scan-pages.png) | ![Cropping a scanned page with a frame](docs/images/scan-crop.png) | ![Settings screen in the dark theme](docs/images/settings-dark.png) |

| Scan options | Selecting text in a saved scan |
|---|---|
| ![Scan page with colour, resolution and the switch for searchable text](docs/images/scan-options.png) | ![A saved scan opened in Google Drive, with a paragraph selected and highlighted in blue](docs/images/searchable-text.png) |

The pages in the screenshots are sample documents, and the printer in them is a simulated one.

## Features

**Print**

- PDFs and photos: opened in the app, shared from another app, or picked from the "Open with" list for PDFs.
- Preview, all, odd, even or chosen pages (`1-3,7`), copies, reverse order, colour or black and white, Draft or Normal.
- 2 or 4 pages on one side of a sheet.
- From other apps, through Android's own Print command.
- Double sided by hand, with a prompt when to turn the stack over.
- Prints in the background, with progress and Cancel in the app and in a notification.
- Shows a running job as a row at the side or as a page of its own.

**Scan**

- Several pages into one PDF, or one JPEG image per page, at 200, 300, 400 or 600 dpi.
- Searchable PDFs in English, Arabic and other languages with Latin letters: the text on each page is read on the phone and laid invisibly over the picture, so that it can be searched and copied.
- Automatic colour detection, or colour, greyscale, black and white.
- Rotate, crop, rescan, delete and reorder pages.
- Saves to `Downloads/Scans`, shares or prints.
- ID Scan: both sides of a card on one A4 page at real size, to print or to save.

**Printer**

- Finds the printer on the network, and finds it again when its IP address changes.
- Shows Ready, Printing, Busy, Out of paper, Offline and other problems.
- Nozzle check and head cleaning.
- Light, dark or following the system.

The app only talks to the printer on your own network and collects no data. Your pages and their text never leave the phone. When the app starts for the first time, Google Play services may download a font for emoji (about 3 MB) for it.

## Install

You need a phone or tablet with Android 8.0 or later, on the same Wi-Fi network as an Epson L4150.

1. On the device, open the [Releases page](https://github.com/LowCaffeine/L4150-Print/releases) and download `L4150-Print-v2.0.0.apk`.
2. Open the file. If Android asks, allow your browser or file app to install unknown apps. On Samsung devices, Auto Blocker (Settings > Security and privacy) has to be off during the install.
3. Open **L4150 Print**. If Android asks, allow it to find devices on your network.
4. Tap your printer in the list, or type its IP address.

## Use

**Print:** tap **Print**, choose a PDF or a photo, set the options and tap the print button. You can also share a file from another app to L4150 Print.

**Pages per sheet:** tap **Pages per sheet** on the home screen, or set it on the print screen. With 2, the pages lie side by side on a landscape sheet. With 4, they form a 2 x 2 grid, on a landscape sheet if most of the chosen pages are wider than tall. They run from left to right, then from top to bottom. The page choice comes first; copies, reverse order and double sided then work on the finished sheets.

**From other apps:** tap Print in the other app and choose **Epson L4150**. Android's print screen has the copies, page range and colour. If the printer is missing there, open Settings > Print from other apps > Printing settings and turn on L4150 Print. These jobs take turns with the app's own prints and scans, and print at real size, one-sided and in Normal quality. Pages larger than A4 are made to fit.

**Double sided:** the printer prints one side only. The app prints pages 1, 3, 5 and so on, then asks you to turn the stack over and prints the other sides after you tap **Done**. The prompt stays even if the app is closed meanwhile. With an odd number of pages the last sheet gets a blank back, so the whole stack goes back in and every sheet ends up in the tray. Reverse order is switched off, because the stack has to go back in its original order.

**Scan:** tap **Scan**, put a page on the glass and tap **Scan page 1**. Swap the paper and go on, then tap **Finish** to name the file and save, share or print it. Every page is stored on the device as soon as it is scanned, so an unfinished scan is still there after the app is closed. A failed or cancelled scan leaves the other pages as they are.

**ID Scan:** put the card face down in the corner with the arrow mark, its long side along the short edge of the glass, and leave a tiny gap to the edges. Scan the front, turn the card over and scan the back. **Print copy** prints both sides at real size, **Just save** makes a PDF where you choose. The app deletes its own pictures of the card after that, also if the print fails, and when you leave the screen.

**Maintenance** (in Settings): **Nozzle check** prints a test pattern on one sheet. If lines are missing, **Head cleaning** can help. It uses ink. Neither can be cancelled once it has started.

**Searchable text** is on by default and applies to PDFs, not to JPEG images. Pages are read in the background while you place the next one. If you save before that is done, the app shows "Reading page 3 of 5" and saves the file when it is ready. Going back meanwhile stops the save. If a page cannot be read, the PDF is saved all the same and the app says which part of it has no text. 200 dpi is enough for normal print. For small print, choose 300 dpi.

With colour on Auto, a page without colour is saved in greyscale. The scanner makes a colour scan either way, so choosing Greyscale is faster. Measured times for one A4 page:

| Resolution | Colour or Auto | Greyscale, black and white |
|---|---|---|
| 200 dpi | 24 s | 9 to 11 s |
| 300 dpi | 28 s | not measured |
| 400 dpi | 115 s | not measured |
| 600 dpi | 115 s | 20 s |

## Known limits

- Made for the L4150 and A4 plain paper only. Other printers are not supported.
- It scans or prints, not both at once.
- The device must stay on Wi-Fi until the last page has started. Force-stopping the app or switching the device off interrupts the job.
- Cancel stops the pages that follow. With Settings > When I cancel, stop > Midway, the current page also stops if you are quick; once the printer has the whole page, it comes out in full. Without paper, a cancel only goes through once paper is loaded.
- ID Scan, Maintenance, printing from other apps and several pages per sheet have only been tested with a simulated printer so far. See [docs/findings.md](docs/findings.md).
- Each page opened in the app is fitted inside the printable area and centred, never cropped. An A4 page comes out at about 97% size because the printer needs 3 mm margins. Landscape pages are turned.
- After a paper jam the job goes on without the jammed page. The app says that a page may be missing.
- Draft is not in Epson's list for plain paper on this printer, so it may look the same as Normal.
- PDFs with a password cannot be opened. Filled-in PDF form fields print only on Android 15 or later.
- Searchable text works for printed text in Latin and Arabic letters. Clear handwriting mostly works, with some wrong words. Greek words come out wrong, formulas and chemical equations only partly right, and brackets in Arabic text are often left out. A page has to be upright to be read, so turn it in the app if needed. The picture of the page is never affected.
- The PDF viewer in Samsung's My Files scrambles Arabic text when it is copied. Google Drive copies the same PDF correctly.
- Apart from ID Scan, pages are always scanned as A4. Crop them afterwards.
- The scanner needs up to 4 seconds after a page before it takes the next one. The app waits for it.
- The printer is only found again in networks of up to 510 addresses around the device. Home networks usually have 254.
- The app keeps copies of the last 8 files for the Recent list. Clear removes them.
- Tried on a phone with Android 16 and an Android 17 emulator. Older versions, including the storage permission that saving scans needs on Android 8 and 9, are untested. [docs/findings.md](docs/findings.md) says what was confirmed on paper and what was only tested with a simulated printer.

## Build

You need Android Studio with Android SDK platform 37.0 and build tools 36. In PowerShell, in this folder:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:assembleRelease
```

The APK is written to `app\build\outputs\apk\release\app-release.apk`. Windows needs long paths enabled if this folder is deeply nested.

It is signed with the Android debug key of the computer that builds it. Your own build therefore does not install over the released APK: uninstall that one first, which also removes the app's settings and unfinished scans.

To install it with USB debugging on:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\release\app-release.apk
```

## Test

```powershell
.\gradlew.bat :core:test
```

No paper is used. With a device or an emulator with Android 15 or later connected, `:app:connectedDebugAndroidTest` also reads drawn pages with the real text reader and searches the PDFs made from them. It installs a debug version of the app, which is removed again afterwards together with its settings and unfinished scans, so do not run it on the phone you scan with.

The main test decodes print files made by Epson's own Linux driver, encodes them again and requires the same bytes. To compare more driver files, set `ESCPR_PRN_DIR` to a folder of `.prn` files first.

To test the scanner without the app (no paper or ink, no picture is kept), put in your printer's address:

```powershell
$env:L4150_IP = "192.168.1.20"; $env:L4150_SCANS = "GREY 200, COLOUR 300"
.\gradlew.bat :core:test --tests "*RealScannerTest" --rerun -i
```

To test on the printer, print the test page from the app's settings (1 sheet). [docs/double-sided-test.pdf](docs/double-sided-test.pdf) with Double sided on (5 pages, 3 sheets) shows the page order, the turning direction and the blank last back.

To try the nozzle check from a PC before using it in the app (1 sheet), put in your printer's address:

```powershell
powershell -ExecutionPolicy Bypass -File tools\nozzle-check.ps1 -Ip 192.168.1.20
```

## Layout

| Folder | Contents |
|---|---|
| `core` | Print data encoder, network sender, scanner client and PDF writer. Plain Kotlin, tested on the PC. |
| `ocr` | Finds the text on a page. The only part that uses PaddleOCR, so that another engine can replace it. Its models are downloaded during the build. |
| `app` | The Android app (Jetpack Compose). |
| `docs` | Measurements of the printer and scanner, and a test file. |

## License

The source code is under GPL-2.0-or-later, see [LICENSE](LICENSE). The built APK is distributed under GPL version 3, which "or later" allows, because some of the libraries in it use the Apache License 2.0. That license is compatible with version 3 of the GPL but not with version 2.

The APK contains the following. The full texts are in [app/src/main/assets](app/src/main/assets), and in the app under Settings > Licences.

| Part | License |
|---|---|
| This app | [GPL version 3](app/src/main/assets/licenses/GPL-3.0.txt) |
| [PDFium](https://pdfium.googlesource.com/pdfium/), build 8230 from [pdfium-binaries](https://github.com/bblanchon/pdfium-binaries), and the libraries in it, such as Abseil, Anti-Grain Geometry, Brotli, FreeType, HarfBuzz, ICU, Little CMS, libjpeg-turbo, OpenJPEG and zlib | [Several](app/src/main/assets/licenses/PDFium.txt) |
| [PdfiumAndroidKt](https://github.com/johngray1965/PdfiumAndroidKt) 2.0.3, with its PDFium replaced and, in the 32-bit versions, one function call redirected (see `PdfiumLibraries` in [app/build.gradle.kts](app/build.gradle.kts)) | [Apache License 2.0](app/src/main/assets/licenses/PdfiumAndroidKt.txt) |
| The models PP-OCRv6 and PP-OCRv5 (Arabic) from [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) | [Apache License 2.0](app/src/main/assets/licenses/PaddleOCR.txt) |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) 1.23.2 and the libraries in it, such as Eigen, Abseil and Protocol Buffers | [MIT License and others](app/src/main/assets/licenses/ONNX-Runtime.txt) |
| AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines, kotlinx.serialization, Guava and annotation libraries | [Apache License 2.0](app/src/main/assets/licenses/Apache-2.0.txt) |
| [Figtree](https://github.com/erikdkennedy/figtree) font, Copyright 2022 The Figtree Project Authors | [SIL Open Font License 1.1](app/src/main/assets/Figtree-OFL.txt) |

This software is based in part on the work of the Independent JPEG Group. Portions of this software are copyright © 2026 The FreeType Project (www.freetype.org). All rights reserved.

### Where the printer and scanner code comes from

**Printing:** the print data encoder is ported from the Epson Inkjet Printer Driver (ESC/P-R) for Linux 1.7.17, Copyright (C) Seiko Epson Corporation 2002-2019, which is under GPL-2.0-or-later. It was rewritten in Kotlin in 2026.

**Scanning:** how to talk to the scanner was learned from the `epsonds` driver of [sane-backends](https://gitlab.com/sane-project/backends) 1.2.1. Test scripts that followed that driver were tried on the printer, and the app's scanner client was then written in Kotlin from those scripts and the replies measured ([docs/Epson-L4150-scanning-summary.md](docs/Epson-L4150-scanning-summary.md)). `epsonds` is under GPL version 2 only, which does not fit version 3, so none of its code is included.
