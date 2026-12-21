param([Parameter(Mandatory=$true)][string]$Sdk,[Parameter(Mandatory=$true)][string]$Out,[switch]$IncludeFirmware)
$ErrorActionPreference='Stop'
New-Item -ItemType Directory -Force "$PSScriptRoot/assets" | Out-Null
if(!(Test-Path "$PSScriptRoot/assets/update.der")){
    $public=[Convert]::FromBase64String((Get-Content "$PSScriptRoot/project-update-key.b64" -Raw).Trim())
    [IO.File]::WriteAllBytes("$PSScriptRoot/assets/update.der",$public)
}
function Invoke-BuildTool([string]$Tool, [string[]]$Arguments){
    & $Tool @Arguments
    if($LASTEXITCODE -ne 0){throw "Build failed $Tool ($LASTEXITCODE)"}
}
$Sdk=(Resolve-Path $Sdk).Path
$Build="$Sdk/build-tools/35.0.0"
if(!(Test-Path "$Build/aapt2.exe")){$Build="$Sdk/android-15"}
$Jar="$Sdk/platforms/android-35/android.jar"
if(!(Test-Path $Jar)){$Jar="$Sdk/android-35/android.jar"}
New-Item $Out -ItemType Directory -Force | Out-Null
$Out=(Resolve-Path $Out).Path
$Tmp=Join-Path $Out ([guid]::NewGuid().ToString())
New-Item "$Tmp/classes","$Tmp/gen" -ItemType Directory -Force | Out-Null
$env:TMP=$Tmp
$env:TEMP=$Tmp
Invoke-BuildTool "$Build/aapt2.exe" @('compile','--dir',"$PSScriptRoot/res",'-o',"$Tmp/res.zip")
New-Item "$Tmp/assets" -ItemType Directory | Out-Null
Copy-Item "$PSScriptRoot/assets/update.der" "$Tmp/assets/update.der"
if($IncludeFirmware){Copy-Item "$PSScriptRoot/assets/w447.ota" "$Tmp/assets/w447.ota"}
Invoke-BuildTool "$Build/aapt2.exe" @('link','-I',$Jar,'--manifest',"$PSScriptRoot/AndroidManifest.xml",'--java',"$Tmp/gen",'--version-code','20','--version-name','0.20','-A',"$Tmp/assets",'-o',"$Tmp/base.apk","$Tmp/res.zip")
$files=(Get-ChildItem "$PSScriptRoot/src","$Tmp/gen" -Filter *.java -Recurse).FullName
Invoke-BuildTool javac (@('-encoding','UTF-8','--release','11','-classpath',"$Jar;$PSScriptRoot/lib/*",'-d',"$Tmp/classes")+$files)
Invoke-BuildTool jar @('cf',"$Tmp/app.jar",'-C',"$Tmp/classes",'.')
Invoke-BuildTool java @('-cp',"$Build/lib/d8.jar",'com.android.tools.r8.D8','--min-api','26','--lib',$Jar,'--output',$Tmp,"$Tmp/app.jar","$PSScriptRoot/lib/local.jar","$PSScriptRoot/lib/gson.jar")
Invoke-BuildTool jar @('uf',"$Tmp/base.apk",'-C',$Tmp,'classes.dex')
Invoke-BuildTool "$Build/zipalign.exe" @('-f','4',"$Tmp/base.apk","$Tmp/app.apk")
$ks="$Out/debug.jks"
if(!(Test-Path $ks)){
    Invoke-BuildTool keytool @('-genkeypair','-keystore',$ks,'-alias','debug','-storepass','android','-keypass','android','-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=Local Debug')
}
Invoke-BuildTool java @('-jar',"$Build/lib/apksigner.jar",'sign','--ks',$ks,'--ks-pass','pass:android','--out',"$Out/Vito-Test.apk","$Tmp/app.apk")
Invoke-BuildTool java @('-jar',"$Build/lib/apksigner.jar",'verify','--verbose',"$Out/Vito-Test.apk")
Invoke-BuildTool "$Build/aapt2.exe" @('dump','badging',"$Out/Vito-Test.apk")
