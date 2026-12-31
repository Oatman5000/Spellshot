# DumpStall.ps1 - capture a thread dump of the running Hytale server.
#
# USE A SECOND POWERSHELL WINDOW. Do not type this into the window that is
# running StartServer.bat - that console is the server's own input, and typing
# into it kills the server before it can be dumped.
#
# Run this WHILE the server is frozen (commands not responding). The frozen
# process is still alive and dumpable; that is exactly what we want to capture.

$jdk    = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.7-hotspot\bin'
$outDir = 'C:\Users\dkibb\Downloads'

$serverPid = $null

# 1. Normal route: jps.
$jps = & "$jdk\jps.exe" -l | Where-Object { $_ -notmatch 'GradleDaemon|sun\.tools\.jps|Jps$' }

if ($jps -and @($jps).Count -eq 1) {
    $serverPid = (@($jps)[0] -split '\s+')[0]
}
elseif ($jps -and @($jps).Count -gt 1) {
    Write-Host "More than one candidate process:" -ForegroundColor Yellow
    @($jps) | ForEach-Object { Write-Host "   $_" }
    Write-Host "Re-run with the right one: jstack.exe -l <number> > $outDir\stall.txt"
    exit 1
}
else {
    # 2. Fallback: jps can miss a JVM whose perf data is disabled or stale.
    #    Find java.exe running HytaleServer.jar by its actual command line.
    $proc = Get-CimInstance Win32_Process -Filter "Name='java.exe'" |
            Where-Object { $_.CommandLine -match 'HytaleServer' -and $_.CommandLine -notmatch 'GradleDaemon' }
    if ($proc) { $serverPid = @($proc)[0].ProcessId }
}

if (-not $serverPid) {
    Write-Host "No server process found." -ForegroundColor Red
    Write-Host ""
    Write-Host "Order matters:" -ForegroundColor Yellow
    Write-Host "  1. In the OTHER window, run StartServer.bat and join."
    Write-Host "  2. Play until /gm or /kill stop responding."
    Write-Host "  3. Leave it frozen - do NOT Ctrl+C - and run this script here."
    Write-Host ""
    Write-Host "A frozen server is still a live process. Stopping it destroys the"
    Write-Host "evidence we need, which is why it has to stay running."
    exit 1
}
Write-Host "Server PID: $serverPid" -ForegroundColor Green

# Three dumps 5s apart - one snapshot can't distinguish "stuck" from "busy".
# If the same frame sits in all three, that's the stall.
foreach ($i in 1..3) {
    $out = "$outDir\stall-$i.txt"
    & "$jdk\jstack.exe" -l $serverPid > $out 2>&1
    Write-Host "  wrote $out"
    if ($i -lt 3) { Start-Sleep -Seconds 5 }
}

Write-Host ""
Write-Host "=== WorldThread - Moshpit, dump 1 ===" -ForegroundColor Cyan
$d = Get-Content "$outDir\stall-1.txt" -Raw
$m = [regex]::Match($d, '(?s)"WorldThread - Moshpit".*?(?=\r?\n\r?\n")')
if ($m.Success) { Write-Host $m.Value } else { Write-Host "(world thread not found - send me stall-1.txt)" }

Write-Host ""
Write-Host "Send me the three stall-N.txt files, or just the block above." -ForegroundColor Green
