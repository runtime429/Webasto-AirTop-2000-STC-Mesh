param([Parameter(Mandatory=$true)][string]$Build,[string]$Packages)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot/..").Path
$android=Join-Path $root 'Android'
New-Item -ItemType Directory -Force $Build | Out-Null
$Build=(Resolve-Path $Build).Path
& javac -encoding UTF-8 --release 11 -d $Build "$android/src/DialScale.java" "$android/src/VitoL1.java" "$android/src/Wire.java" "$android/src/Local.java" "$android/src/Monitoring.java" "$android/src/History.java" "$android/src/Alerts.java" "$android/src/UpdateBundle.java" "$android/src/DfuStatus.java" "$android/src/DfuChecklist.java" "$android/src/ReceiverAccess.java" "$android/src/RadioContact.java" "$android/src/SenderHandshake.java" "$android/test/SenderHandshakeTest.java" "$android/src/ArchiveEntry.java" "$android/test/UpdateTest.java" "$android/test/LinkTest.java" "$android/src/NodePair.java" "$android/src/ReleaseDownload.java" "$android/test/PairTest.java" "$android/src/ApkVersion.java" "$android/src/ApkAsset.java" "$android/src/SerialDfu.java" "$android/test/SerialTest.java" "$android/src/Diagnostics.java" "$android/src/DiagnosticQueue.java" "$android/test/DiagnosticQueueTest.java" "$android/test/DirectTest.java" "$android/src/WBusCapture.java" "$android/test/CaptureTest.java" "$android/src/WBusArchive.java" "$android/test/ArchiveTest.java"
if ($LASTEXITCODE -ne 0){throw 'Java-Kompilierung fehlgeschlagen'}
& java -cp $Build de.vito.fernwaerme.LinkTest "$Build/pb.bin"
if ($LASTEXITCODE -ne 0){throw 'Protokolltest fehlgeschlagen'}
& java -cp $Build de.vito.fernwaerme.SenderHandshakeTest
if ($LASTEXITCODE -ne 0){throw 'XIAO handshake test failed'}
& java -cp $Build de.vito.fernwaerme.PairTest
if ($LASTEXITCODE -ne 0){throw 'Pair test failed'}
& java -cp $Build de.vito.fernwaerme.DiagnosticQueueTest
if ($LASTEXITCODE -ne 0){throw 'Diagnostic queue test failed'}
& java -cp $Build de.vito.fernwaerme.DirectTest
if ($LASTEXITCODE -ne 0){throw 'Direct test failed'}
& java -cp $Build de.vito.fernwaerme.CaptureTest "$Build"
if ($LASTEXITCODE -ne 0){throw 'Capture test failed'}
& java -cp $Build de.vito.fernwaerme.ArchiveTest "$Build"
if ($LASTEXITCODE -ne 0){throw 'Archive test failed'}
if (!$Packages) {
    & java -cp $Build de.vito.fernwaerme.SerialTest
    if ($LASTEXITCODE -ne 0){throw 'USB test failed'}
    & java -cp $Build de.vito.fernwaerme.UpdateTest
    if($LASTEXITCODE -ne 0){throw 'Update test failed'}
    return
}
& java -cp $Build de.vito.fernwaerme.SerialTest "$Packages/w447.ota" "$android/assets/update.der"
if($LASTEXITCODE -ne 0){throw 'USB test failed'}
& java -cp $Build de.vito.fernwaerme.UpdateTest "$Packages/w447.ota" "$android/assets/update.der" "$Packages/Firmware/T114-WBus-Fahrzeug-R17-ota.zip" "$Packages/Firmware/XIAO-Sender-R17-ota.zip"
if($LASTEXITCODE -ne 0){throw 'Pakettest fehlgeschlagen'}
if ((Test-Path "$android/assets/w447.ota") -and (Get-FileHash "$Packages/w447.ota").Hash -ne (Get-FileHash "$android/assets/w447.ota").Hash){throw 'Dateien weichen ab'}
