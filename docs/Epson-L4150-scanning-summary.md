# Epson L4150: scanning over Wi-Fi

Tests run on 25 December 2026 from a Windows PC. Printer IP: `PRINTER-IP`.

## 1. Summary

**Scanning over Wi-Fi works** without Epson's apps. A PowerShell script talked to the scanner directly on TCP port 1865 and completed a scan of the glass.

## 2. What we did

| Step | What | Result |
|---|---|---|
| 1 | Checked ports 80, 443 and 1865 | All open |
| 2 | Asked for eSCL (AirScan) at `http://PRINTER-IP/eSCL/ScannerCapabilities` | **404 Not Found** |
| 3 | Asked the scanner what it supports on port 1865 (`scanner-info.ps1`) | Answered |
| 4 | Ran a test scan (`scan-test.ps1`): colour, 300 dpi, A4, JPEG | **Worked** |

eSCL was not available at the standard address, so we used Epson's own protocol, **ESC/I-2**. The scripts were written by following the open-source Linux scanner driver (`sane-backends` 1.2.1, `epsonds`).

The result of step 4 was reported as "it worked". Sharpness, cropping, orientation and scan time were not checked in detail.

## 3. What the scanner reports

| Capability | Values |
|---|---|
| Area | 8.5 × 11.7 inches (flatbed) |
| Main resolutions | 75, 150, 300, 600, 1200 dpi |
| Modes | 24-bit colour (`C024`), 8-bit grey (`M008`), 1-bit black and white (`M001`) |
| Formats | JPEG, raw |
| JPEG quality | 1–100 |

Raw replies:

```
--- INFO ---
#FB ALGNLEFT#FB AREAd850i0001170#FB RESOi0001200#IMXi0065535i0065535#PRDh010PID 1135        #VERh008FB  1.00#DSZi0001536
--- CAPA ---
#FB RSMSLISTd075d150d300d600i0001200#COLLISTC024M001M008#FMTLISTRAW JPG #JPGRANGd001d100#THRRANGd000d255#GMMLISTUG10UG18#GMTLISTRED GRN BLU MONO#CMXLISTUNITUM08#RSMLISTd075d150d300d600i0001200#RSSLISTd075d150d300d400d600i0001200i0002400
```

## 4. How a scan works

1. Connect to port 1865 and read the greeting.
2. Reserve (lock) the scanner.
3. Switch to ESC/I-2 mode.
4. Send the settings (`PARA`).
5. Start the scan (`TRDT`).
6. Request image data repeatedly (`IMG`) until the page ends.
7. Finish (`FIN`) and release the scanner.

Settings used:

```
#FB #COLC024#FMTJPG #JPGd090#GMMUG18#RSMd300#RSSd300#BSZi1048576#ACQi0000000i0000000i0002480i0003507
```

This means: flatbed, colour, JPEG at quality 90, 300 dpi, 2480 × 3507 pixels.

## 5. Running it again

Close Epson Scan, place the page on the glass, then:

```powershell
powershell -ExecutionPolicy Bypass -File "$HOME\Downloads\scan-test.ps1"
```

The image is saved as `scan-test.jpg` in Downloads, replacing any earlier one. Options: add `-Dpi 150` or `-Dpi 600` for another resolution, or `-Grey` for greyscale. Only 300 and 200 dpi in colour have been tried on the printer.

## 6. Planned in the app

Defaults match Epson Scan 2 on Windows.

| Setting | Default | Other choices |
|---|---|---|
| Colour | Auto | Colour, greyscale, black and white |
| Resolution | 200 dpi | 300, 400, 600 |
| Area | A4 | Crop after scanning |
| Save as | PDF | JPEG |

Flow: scan, preview, then save or share.

**200 dpi was tested directly and works**, although it is not in the main resolution list. The file was about a third of the size of the 300 dpi scan.

The app exposes only 200, 300, 400 and 600 dpi. 400 dpi is not tested yet.

Epson Scan 2 offers 100, 200, 240 and 400 dpi, which are not in the scanner's main resolution list, and "Auto" colour, which is not a scanner mode. The app may have to produce these itself, for example by scanning at a higher resolution and shrinking, or by scanning in colour and detecting whether the page has any colour.

Epson Scan 2 also offers rotation and skew correction.

## 7. How the app's scanning would work

Like Epson ScanSmart: each scan is added as the next page of one PDF until you finish.

1. **Start:** check the settings, place page 1 on the glass, tap **Scan**.
2. **Add pages:** swap the paper and tap **Scan page N**. Repeat as often as needed.
3. **Fix pages (optional):** reorder, rotate, crop, rescan or delete any page.
4. **Finish:** name the file, then save, share or print it. PDF keeps all pages in one file; JPEG saves one image per page.

System behaviour:

- Each scan arrives from the scanner as a JPEG and is stored on the phone straight away.
- The PDF is built from those images when you tap Finish.
- Unfinished scans are kept if the app is closed, so you can continue later.
- A failed scan adds no page and leaves the earlier pages untouched.
- With Auto colour, pages without colour are saved as greyscale.

## 8. Not tested yet

- Greyscale, black and white, and other resolutions
- Cancelling a scan
- Scanning while the printer is printing, or while another device is scanning
- Multi-page scanning into one PDF
- Scanning from a phone
