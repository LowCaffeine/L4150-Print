# L4150 Print: sends a nozzle check to the printer from a PC, to try the command before using the app.
# It is byte for byte the job of nozzleCheckJob() in core/src/main/kotlin/com/l4150print/core/escpr/Maintenance.kt,
# which names the sources. GNU General Public License, version 2 or later: see the LICENSE file.
#
#   powershell -ExecutionPolicy Bypass -File tools\nozzle-check.ps1 -Ip <address of the printer>
param([Parameter(Mandatory = $true)][string]$Ip)
$ErrorActionPreference = 'Stop'

$answer = Read-Host "Print a nozzle check on the printer at $Ip ? Load A4 plain paper; it uses one sheet. (y/n)"
if ($answer -ne 'y') { Write-Host 'Nothing was sent.'; exit 1 }

$ascii = [Text.Encoding]::ASCII
$init = [byte[]](0x1B, 0x40)
$remote = [byte[]](0x1B, 0x28, 0x52, 8, 0, 0) + $ascii.GetBytes('REMOTE1')
$leave = [byte[]](0x1B, 0, 0, 0)
[byte[]]$job =
    [byte[]](0, 0, 0, 0x1B, 1) + $ascii.GetBytes("@EJL 1284.4`n@EJL     `n") +
    $init + $remote + $ascii.GetBytes('NC') + [byte[]](2, 0, 0, 0) + $leave + [byte[]](0x0C) +
    $init + $remote + $ascii.GetBytes('JE') + [byte[]](1, 0, 0) + $leave

$client = New-Object Net.Sockets.TcpClient
try {
    if (-not $client.ConnectAsync($Ip, 9100).Wait(5000)) { throw "No connection to $Ip on port 9100." }
    $stream = $client.GetStream()
    $stream.Write($job, 0, $job.Length)
    $stream.Flush()
    Start-Sleep -Seconds 2  # as the app does, before closing
} finally {
    $client.Close()
}
Write-Host "Sent $($job.Length) bytes."
