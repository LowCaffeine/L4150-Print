# Epson L4150: behaviour and test results

Tests run on 24–25 December 2026, over the home network, from a Windows PC.

## 1. Summary

- The printer **accepts print jobs sent straight to port 9100**. No print server, plugin or Windows driver is needed for this.
- It **reports its state, errors and page count** over SNMP.
- A job can be **cancelled cleanly**, both between pages and partway through a page, if the sender feeds it gradually and closes it properly.

## 2. Network

| Item | Result |
|---|---|
| Printer IP | `PRINTER-IP` |
| Self-description | `EPSON Built-in 11b/g/n Print Server` |
| Ping from PC | Succeeded, 4 ms |
| TCP 9100 (raw printing) | **Open**, used for all direct prints |
| TCP 515 (LPR) | Open, no print job tried |
| TCP 631 (IPP) | **Connection failed** |
| UDP 161 (SNMP v1, community `public`) | **Answers** |

## 3. Status over SNMP

| Value | OID | Meaning |
|---|---|---|
| Device status | `1.3.6.1.2.1.25.3.2.1.5.1` | 2 = OK, 3 = warning, 5 = down |
| Printer status | `1.3.6.1.2.1.25.3.5.1.1.1` | 1 = other, 3 = idle, 4 = printing, 5 = warming up |
| Error flags | `1.3.6.1.2.1.25.3.5.1.2.1` | Bit field, shown as hex |
| Page counter | `1.3.6.1.2.1.43.10.2.1.4.1.1` | Total pages printed |
| Screen text | `1.3.6.1.2.1.43.16.5.1.2.1.1` | Always empty in our tests |

### States observed

| Situation | Device | Printer | Errors |
|---|---|---|---|
| Idle | 2 | 3 | `00` |
| Printing | 2 | 4 | `00` |
| Out of paper (first reading) | 2 | 1 | `42` |
| Out of paper (afterwards) | 5 | 1 | `42` |

`42` = no paper (`0x40`) + offline (`0x02`).

Warming up (5) was never observed.

**Lost replies:** some single values occasionally returned no reply. An app should retry, and not report the printer as offline after one miss.

## 4. Page counter

| Test | Counter |
|---|---|
| 5 blank pages from Windows | Stayed at 8851 |
| 1 numbered page | 8851 → 8852 |
| 2-page job (picture + number) | 8852 → 8853 while printing → 8854 at the end |

- It **rises during a job**, so it can show page-by-page progress.
- It **did not count blank pages**.
- It counts whole pages only. Progress within a page has to be estimated from the data sent.

## 5. Out of paper

1. With the tray empty, the status stayed normal until a job was sent.
2. The status showed printing, then changed to the out-of-paper error.
3. The printer **kept the job**.
4. After paper was loaded, it resumed and returned to idle about 24 seconds after the last error reading.

An app therefore cannot warn about an empty tray before printing starts.

## 6. Direct printing

| Job | Result |
|---|---|
| Blank A4 page (226 bytes) | Sheet fed |
| Colour test page: text, colour blocks, picture | Completely correct |
| Black-and-white test page | Perfect |

The print data was made with Epson's open-source Linux driver (`epson-inkjet-printer-escpr` 1.7.17, "L4150 Series" profile), plain paper, standard quality, A4.

## 7. Cancelling

| Test | What happened |
|---|---|
| Between pages: 3 numbered pages, cancelled after page 1 was sent | Page 1 printed, pages 2 and 3 did not |
| Mid-page: picture, cancelled with 68% of the data sent | Stopped about halfway, printer ready to print again |

The slow, stepped movement in the mid-page test came from the test script, which spread the data over at least 40 seconds.

### Method that worked

1. Send the job one complete command at a time.
2. On cancel, finish the current command and send nothing more of the picture.
3. If a page is open, send "end page" with no next page.
4. Send "end job", reset, and the closing remote command.
5. Close the connection.

Not yet known: how much data the printer can hold, and how cancel behaves when data is sent at full speed.

## 8. Print data layout (ESC/P-R)

1. Job header: exit packet mode, printer reset, remote-mode setup (date/time, job start)
2. Switch to ESC/P-R
3. `setq` (quality, colour or mono), `setj` (paper and margins)
4. For each page: `sttp` (start page), `dsnd` (image strips), `endp` (end page)
5. `endj` (end job), reset, remote-mode job end

Commands after the header follow this pattern: `ESC`, a class letter, a 4-byte length (little-endian), a 4-letter name, then the data.

## 9. Not tested yet

- Paper jam, open cover, low ink, printer switched off
- Cancel while out of paper (while the printer is holding a job)
- Jobs from two devices at once
- Multi-page direct printing from start to finish
- Draft or high quality, photo paper
- Anything sent from a phone, including background printing and notifications

## 10. Commands for re-testing

Status check (needs `printer-status.ps1` in Downloads):

```powershell
powershell -ExecutionPolicy Bypass -File "$HOME\Downloads\printer-status.ps1" -Ip PRINTER-IP
```

Repeated check, 40 times:

```powershell
1..40 | % { Get-Date -Format T; powershell -ExecutionPolicy Bypass -File "$HOME\Downloads\printer-status.ps1" -Ip PRINTER-IP; Start-Sleep 2 }
```

Port check:

```powershell
9100, 515, 631 | % { "$_ : " + (Test-NetConnection PRINTER-IP -Port $_).TcpTestSucceeded }
```

Send a prepared print file:

```powershell
$b = [IO.File]::ReadAllBytes("$HOME\Downloads\test-page.prn")
$c = New-Object Net.Sockets.TcpClient("PRINTER-IP", 9100)
$s = $c.GetStream()
$s.Write($b, 0, $b.Length)
Start-Sleep 2
$c.Close()
```
