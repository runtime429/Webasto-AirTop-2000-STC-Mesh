param([Parameter(Mandatory=$true)][string]$Build)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot/..").Path
$android=Join-Path $root 'Android'
New-Item -ItemType Directory -Force $Build | Out-Null
$Build=(Resolve-Path $Build).Path
& javac -encoding UTF-8 --release 11 -d $Build "$android/src/DialScale.java" "$android/src/VitoL1.java" "$android/src/Wire.java" "$android/src/Local.java" "$android/src/Monitoring.java" "$android/src/History.java" "$android/src/Alerts.java" "$android/src/UpdateBundle.java" "$android/test/UpdateTest.java" "$android/test/LinkTest.java"
if ($LASTEXITCODE -ne 0){throw 'Java-Kompilierung fehlgeschlagen'}
& java -cp $Build de.vito.fernwaerme.LinkTest "$Build/pb.bin"
if ($LASTEXITCODE -ne 0){throw 'Protokolltest fehlgeschlagen'}
if (!(Test-Path "$root/w447.ota")) {
    & java -cp $Build de.vito.fernwaerme.UpdateTest
    if($LASTEXITCODE -ne 0){throw 'Update test failed'}
    return
}
& java -cp $Build de.vito.fernwaerme.UpdateTest "$root/w447.ota" "$android/assets/update.der" "$root/Firmware/T114-WBus-Fahrzeug-R8-ota.zip" "$root/Firmware/XIAO-Sender-R8-ota.zip"
if($LASTEXITCODE -ne 0){throw 'Pakettest fehlgeschlagen'}
if ((Get-FileHash "$root/w447.ota").Hash -ne (Get-FileHash "$android/assets/w447.ota").Hash){throw 'Dateien weichen ab'}
