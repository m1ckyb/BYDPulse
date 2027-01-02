# BYD Pulse / Nag Killer remover for Windows. Run it by double-clicking uninstall-windows.bat.
# Lets you remove BYD Pulse (and its "Who's Driving?" dock shortcut), Nag Killer, or everything
# from the car — for example before a service or warranty visit. Can keep settings/trips in the
# car's storage, and saves backups to "byd-app-backup" next to this file first.
#
#   $env:BYD_APP          = "pulse" | "nagkiller" | "all"   skip the app prompt
#   $env:NAGKILLER_IP     = "192.168.1.50"                  skip the search and use this address
#   $env:NAGKILLER_REMOVE = "keep" | "all"                  keep settings/trips, or remove everything
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$PulsePkg = "au.m1ckyb.bydpulse"
$DockPkg  = "au.m1ckyb.bydpulse.driver"
$PinPkg   = "au.m1ckyb.bydpulse.dock"
$NagPkg   = "au.jaso.naglab"
$Here = Split-Path -Parent $MyInvocation.MyCommand.Path
$Work = Join-Path $Here "byd-app-install"
$Save = Join-Path $Here "byd-app-backup"
New-Item -ItemType Directory -Force -Path $Work | Out-Null

function Stop-Remove($msg) {
    Write-Host ""
    Write-Host "STOPPED: $msg" -ForegroundColor Yellow
    Write-Host ""
    Read-Host "Press Enter to close" | Out-Null
    exit 1
}

Write-Host "BYD Pulse / Nag Killer remover"
Write-Host "=============================="
Write-Host "Takes BYD Pulse, its dock shortcut, and/or Nag Killer off the car."
Write-Host "Before you start, in the car (parked, on the same Wi-Fi as this computer), turn"
Write-Host "debugging on the same way as for the install:"
Write-Host "  Settings > System > Version. Tap the white words `"Factory reset`" 7 times"
Write-Host "  (NOT the blue Reset button), turn the screen upright, and tap"
Write-Host "  `"CONNECT USB TO ENABLE DEBUGGING MODE`"."

# ---- 1. adb (Google's platform-tools)
$Adb = Join-Path $Work "platform-tools\adb.exe"
$onPath = Get-Command adb.exe -ErrorAction SilentlyContinue
if ($onPath) { $Adb = $onPath.Source }
elseif (-not (Test-Path $Adb)) {
    Write-Host ""
    Write-Host "Downloading Google's adb tool..."
    $zip = Join-Path $Work "platform-tools.zip"
    try { Invoke-WebRequest -UseBasicParsing -Uri "https://dl.google.com/android/repository/platform-tools-latest-windows.zip" -OutFile $zip }
    catch { Stop-Remove "Couldn't download adb. Check this computer's internet connection." }
    Expand-Archive -Force -Path $zip -DestinationPath $Work
}
if (-not (Test-Path $Adb)) { Stop-Remove "adb is missing." }

# ---- 2. find the car
function Test-Port($ip) {
    $c = New-Object Net.Sockets.TcpClient
    try {
        $r = $c.BeginConnect($ip, 5555, $null, $null)
        if ($r.AsyncWaitHandle.WaitOne(2000) -and $c.Connected) { return $true }
        return $false
    } catch { return $false } finally { $c.Close() }
}
function Find-Cars {
    $found = @()
    $mine = [Net.Dns]::GetHostAddresses([Net.Dns]::GetHostName()) |
        Where-Object { $_.AddressFamily -eq "InterNetwork" -and -not $_.ToString().StartsWith("127.") -and -not $_.ToString().StartsWith("169.254.") }
    foreach ($a in $mine) {
        $parts = $a.ToString().Split(".")
        $base = "$($parts[0]).$($parts[1]).$($parts[2])"
        $tries = @()
        foreach ($i in 1..254) {
            $c = New-Object Net.Sockets.TcpClient
            try { $tries += ,@("$base.$i", $c, $c.BeginConnect("$base.$i", 5555, $null, $null)) } catch { $c.Close() }
        }
        $deadline = (Get-Date).AddMilliseconds(4000)
        while ((Get-Date) -lt $deadline) {
            if (@($tries | Where-Object { $_[2].IsCompleted -and $_[1].Connected }).Count -gt 0) { Start-Sleep -Milliseconds 500; break }
            Start-Sleep -Milliseconds 250
        }
        foreach ($t in $tries) {
            if ($t[2].IsCompleted -and $t[1].Connected) { $found += $t[0] }
            $t[1].Close()
        }
    }
    if ($found.Count -eq 0) {
        $seen = arp -a | ForEach-Object { if ($_ -match '^\s+(\d+\.\d+\.\d+\.\d+)\s+[0-9a-f-]{17}\s+dynamic') { $Matches[1] } }
        foreach ($ip in $seen) { if (Test-Port $ip) { $found += $ip } }
    }
    return $found | Sort-Object -Unique
}
$Ip = $env:NAGKILLER_IP
while (-not $Ip) {
    Write-Host ""
    Write-Host "Looking for the car on your Wi-Fi (a few seconds)..."
    $found = @(Find-Cars)
    if ($found.Count -eq 1) { $Ip = $found[0]; Write-Host "Found it at $Ip." }
    elseif ($found.Count -gt 1) {
        Write-Host "More than one device answered:"
        $found | ForEach-Object { Write-Host "  $_" }
        $Ip = Read-Host "Type the car's address (Settings > Wi-Fi > your network on the car)"
    } else {
        Write-Host "Didn't find the car. Check debugging is on and the car is on the same Wi-Fi as this computer."
        $Ip = Read-Host "Press Enter to look again, or type the car's address (e.g. 192.168.1.50)"
    }
}
$Ser = "${Ip}:5555"
if (-not (Test-Port $Ip)) { Stop-Remove "Nothing is answering at $Ip. Is debugging on in the car, and is it on this Wi-Fi?" }

$ErrorActionPreference = "Continue"
function Adb { & $Adb -s $Ser @args 2>&1 | ForEach-Object { "$_" } }

# ---- 3. connect
& $Adb disconnect $Ser 2>&1 | Out-Null
& $Adb connect $Ser 2>&1 | Out-Null
$told = $false
$state = ""
foreach ($n in 1..60) {
    $state = (Adb get-state | Select-Object -First 1)
    if ($state -eq "device") { break }
    if (-not $told) {
        Write-Host ""
        Write-Host "Look at the car's screen: if it asks `"Allow USB debugging?`", tick `"Always allow`" and tap Allow."
        $told = $true
    }
    Start-Sleep -Seconds 2
    & $Adb connect $Ser 2>&1 | Out-Null
}
if ($state -ne "device") { Stop-Remove "The car didn't allow the connection. Run this again and tap Allow on the car's screen." }

# ---- 4. detect installed apps
function Get-PkgState($pkg) {
    if (@(Adb shell pm list packages $pkg) | Where-Object { $_.Trim() -eq "package:$pkg" }) { return "app" }
    if (@(Adb shell pm list packages -u $pkg) | Where-Object { $_.Trim() -eq "package:$pkg" }) { return "kept" }
    return "nothing"
}
function Get-PkgVer($pkg) {
    $line = @(Adb shell dumpsys package $pkg) | Where-Object { $_ -match "versionName=" } | Select-Object -First 1
    if ($line) { return ($line -split "=")[1].Trim() }
    return ""
}

$stPulse = Get-PkgState $PulsePkg
$stDock  = Get-PkgState $DockPkg
$stNag   = Get-PkgState $NagPkg

Write-Host ""
Write-Host "Detected on the car ($Ip):"
Write-Host ("  BYD Pulse:                {0} {1}" -f $stPulse, $(if ($stPulse -eq "app") { Get-PkgVer $PulsePkg } else { "" }))
Write-Host ("  Who's Driving? dock app:  {0} {1}" -f $stDock,  $(if ($stDock  -eq "app") { Get-PkgVer $DockPkg  } else { "" }))
Write-Host ("  Nag Killer:               {0} {1}" -f $stNag,   $(if ($stNag   -eq "app") { Get-PkgVer $NagPkg   } else { "" }))

$Target = $env:BYD_APP
if ($Target -ne "pulse" -and $Target -ne "nagkiller" -and $Target -ne "all") {
    $def = "3"
    if ($stNag -eq "nothing" -and ($stPulse -ne "nothing" -or $stDock -ne "nothing")) { $def = "1" }
    elseif ($stPulse -eq "nothing" -and $stDock -eq "nothing" -and $stNag -ne "nothing") { $def = "2" }
    Write-Host ""
    Write-Host "What would you like to remove?"
    Write-Host "  1  BYD Pulse (and its `"Who's Driving?`" dock app if installed)"
    Write-Host "  2  Nag Killer"
    Write-Host "  3  Everything (BYD Pulse, dock app, and Nag Killer)"
    $ans = ("" + (Read-Host "Type 1, 2, or 3 and press Enter (Enter alone = $def)")).Trim()
    if (-not $ans) { $ans = $def }
    if ($ans -eq "1") { $Target = "pulse" }
    elseif ($ans -eq "2") { $Target = "nagkiller" }
    else { $Target = "all" }
}

$Mode = $env:NAGKILLER_REMOVE
if ($Mode -ne "keep" -and $Mode -ne "all") {
    Write-Host ""
    Write-Host "How should settings and trips be handled?"
    Write-Host "  1  Take the app(s) off, but keep settings, trips and battery test in the car's storage."
    Write-Host "     Nothing runs or shows on the home screen, and everything returns on reinstall."
    Write-Host "  2  Remove everything completely (dealer / warranty prep — clears all app data)."
    if (("" + (Read-Host "Type 1 or 2 and press Enter (Enter alone = 1)")).Trim() -eq "2") { $Mode = "all" } else { $Mode = "keep" }
}

function Remove-MainApp($name, $pkg, $repo, $apkName, $prefix, $wdBase, $wdDir) {
    $have = Get-PkgState $pkg
    $ver = ""
    if ($have -eq "app") {
        $ver = Get-PkgVer $pkg
        New-Item -ItemType Directory -Force -Path $Save | Out-Null
        Write-Host ""
        Write-Host "Backing up $name $ver before removal..."
        $saved = @()
        $gotTrips = $false
        $fname = if ($ver) { "$prefix-$ver.apk" } else { "$prefix-car.apk" }
        $copy = Join-Path $Save $fname
        $onCar = @(Adb shell pm path $pkg) | Where-Object { $_ -match "^package:" } | Select-Object -First 1
        if ($onCar) {
            $remote = $onCar.Trim().Substring(8)
            Adb pull $remote $copy | Out-Null
            if ((Test-Path $copy) -and (Get-Item $copy).Length -gt 0) { $saved += "the app ($fname)" }
            elseif (Test-Path $copy) { Remove-Item -Force $copy }
        }
        $pull = Join-Path $Save "pull-tmp"
        if (Test-Path $pull) { Remove-Item -Recurse -Force $pull }
        Adb pull "/sdcard/Android/data/$pkg/files" $pull | Out-Null
        if (Test-Path $pull) {
            $destDir = Join-Path $Save $prefix
            New-Item -ItemType Directory -Force -Path $destDir | Out-Null
            foreach ($f in @(Get-ChildItem -Path $pull -Recurse | Where-Object { -not $_.PSIsContainer })) {
                if ($f.Name -eq "update.apk") { continue }
                Move-Item -Force -Path $f.FullName -Destination (Join-Path $destDir $f.Name)
                $saved += $f.Name
                if ($f.Name -eq "trips.csv") { $gotTrips = $true }
            }
            Remove-Item -Recurse -Force $pull
        }
        if ($saved.Count -gt 0) { Write-Host "Saved in `"byd-app-backup`": $($saved -join ', ')" }
        else { Write-Host "Nothing could be copied (the car didn't let this computer read the files)." }
        if ($Mode -eq "all" -and -not $gotTrips -and -not $env:NAGKILLER_REMOVE) {
            Write-Host "Trip log for $name couldn't be copied. Removing everything deletes its trips for good."
            if (("" + (Read-Host "Type yes to remove $name completely anyway")).Trim() -ne "yes") {
                Write-Host "Skipped $name."
                return
            }
        }
    }

    if ($have -eq "app" -or ($have -eq "kept" -and $Mode -eq "all")) {
        Write-Host ""
        Write-Host "Removing $name from the car..."
        if ($Mode -eq "keep") { $out = @(Adb shell pm uninstall -k $pkg) -join "`n" }
        else { $out = @(Adb shell pm uninstall $pkg) -join "`n" }
        if ($Mode -eq "all" -and $have -eq "kept" -and $out -notmatch "Success") {
            $apk = Get-ChildItem -Path $Save -Filter "$prefix-*.apk" -ErrorAction SilentlyContinue |
                Sort-Object LastWriteTime -Descending | Select-Object -First 1
            $apkPath = if ($apk) { $apk.FullName } else { $null }
            if (-not $apkPath) {
                $apkPath = Join-Path $Work $apkName
                try { Invoke-WebRequest -UseBasicParsing -Uri "https://github.com/$repo/releases/latest/download/$apkName" -OutFile $apkPath }
                catch { $apkPath = $null }
            }
            if ($apkPath -and ((@(Adb install -r $apkPath) -join "`n") -match "Success")) {
                $out = @(Adb shell pm uninstall $pkg) -join "`n"
            }
        }
        if ($out -notmatch "Success") {
            Write-Host $out
            Write-Host "Warning: couldn't uninstall $name ($pkg)." -ForegroundColor Yellow
        }
    } else {
        Write-Host ""
        Write-Host "$name isn't installed. Cleaning up any leftover helper files..."
    }

    # Stop watchdog and clean helper files
    $stop = "for d in /data/local/tmp $wdDir; do [ -d `$d ] || continue; touch `$d/$wdBase.disabled; p=`$(tr -cd 0-9 < `$d/$wdBase.pid); case x`$p in x) ;; *) grep -q $wdBase /proc/`$p/cmdline && { kill -- -`$p || kill `$p; } ;; esac; done 2>/dev/null"
    Adb shell $stop | Out-Null
    $pat = "[" + $wdBase.Substring(0,1) + "]" + $wdBase.Substring(1)
    foreach ($n in 1..6) {
        $pids = @(@(Adb shell "pgrep -f '$pat'") | Where-Object { $_.Trim() -match '^[0-9]+$' })
        if ($pids.Count -eq 0) { break }
        Start-Sleep -Seconds 2
    }
    Adb shell "pkill -f '$pat'" | Out-Null
    Adb shell "rm -f /data/local/tmp/$prefix*; rm -rf $wdDir" | Out-Null
    if ($Mode -eq "all") {
        Adb shell "rm -rf /sdcard/Android/data/$pkg" | Out-Null
    }

    $problems = @()
    if ((Get-PkgState $pkg) -eq "app") { $problems += "the app is still installed" }
    $pids = @(@(Adb shell "pgrep -f '$pat'") | Where-Object { $_.Trim() -match '^[0-9]+$' })
    if ($pids.Count -gt 0) { $problems += "background helper still running" }
    if ($problems.Count -gt 0) { Write-Host "Warning ($name): $($problems -join '; ')" -ForegroundColor Yellow }
    else { Write-Host "$name removed cleanly." -ForegroundColor Green }
}

function Remove-DockApp {
    $st = Get-PkgState $DockPkg
    if ($st -eq "app" -or $st -eq "kept") {
        Write-Host ""
        Write-Host "Removing `"Who's Driving?`" dock shortcut ($DockPkg)..."
        Adb shell pm uninstall $DockPkg | Out-Null
        if ((Get-PkgState $DockPkg) -eq "nothing") { Write-Host "Dock shortcut removed cleanly." -ForegroundColor Green }
        else { Write-Host "Warning: couldn't remove dock shortcut ($DockPkg)." -ForegroundColor Yellow }
    }
}

function Remove-PinApp {
    $st = Get-PkgState $PinPkg
    if ($st -eq "app" -or $st -eq "kept") {
        Write-Host ""
        Write-Host "Removing `"Pulse Pin`" dock shortcut ($PinPkg)..."
        Adb shell pm uninstall $PinPkg | Out-Null
        if ((Get-PkgState $PinPkg) -eq "nothing") { Write-Host "Pulse Pin removed cleanly." -ForegroundColor Green }
        else { Write-Host "Warning: couldn't remove Pulse Pin ($PinPkg)." -ForegroundColor Yellow }
    }
}

if ($Target -eq "pulse" -or $Target -eq "all") {
    Remove-DockApp
    Remove-PinApp
    Remove-MainApp "BYD Pulse" $PulsePkg "BYDPulse/BYDPulse" "bydpulse.apk" "bydpulse" "bydpulse_watchdog" "/sdcard/Download/.bydpulse"
}

if ($Target -eq "nagkiller" -or $Target -eq "all") {
    Remove-MainApp "Nag Killer" $NagPkg "jasoisjaso/byd-nag-killer" "naglab.apk" "naglab" "naglab_watchdog" "/sdcard/Download/.naglab"
}

Write-Host ""
Write-Host "Done." -ForegroundColor Green
Write-Host "The car switches its own alerts back on the next time it's started. Debugging turns itself"
Write-Host "off once the car has been parked a while."
if (Test-Path $Save) { Write-Host "Keep the `"byd-app-backup`" folder. You can delete `"byd-app-install`"." }
Write-Host ""
Read-Host "Press Enter to close" | Out-Null
