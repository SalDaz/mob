$ErrorActionPreference="Stop"
Set-Location $PSScriptRoot
$sdk=if($env:ANDROID_HOME){$env:ANDROID_HOME}else{"$env:LOCALAPPDATA\Android\Sdk"}
$bt="$sdk\build-tools\36.0.0"
$jar="$sdk\platforms\android-35\android.jar"
$manifest=[xml](Get-Content -Raw "$PSScriptRoot\AndroidManifest.xml")
$minApi=$manifest.manifest.'uses-sdk'.GetAttribute('minSdkVersion', 'http://schemas.android.com/apk/res/android')
if(!$env:JAVA_HOME){$env:JAVA_HOME="C:\Program Files\Java\jdk-22"}
$env:Path="$env:JAVA_HOME\bin;$env:Path"
New-Item -ItemType Directory -Force build,build/classes,build/local/lens/study | Out-Null
function Invoke-LensBuild($tool) { & $tool @args; if($LASTEXITCODE){throw "$tool exit $LASTEXITCODE"} }
Invoke-LensBuild "$bt\aapt2.exe" compile --dir res -o build/res.zip
Invoke-LensBuild "$bt\aapt2.exe" link -I $jar -o build/base.apk --manifest AndroidManifest.xml --java build build/res.zip
Invoke-LensBuild javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$jar;$bt\core-lambda-stubs.jar" -d build/classes Main.java Capture.java Appearance.java Vault.java History.java RegionPicker.java build/local/lens/study/R.java
Invoke-LensBuild jar cf build/classes.jar -C build/classes .
Invoke-LensBuild "$bt\d8.bat" --lib $jar --min-api $minApi --output build build/classes.jar
Set-Location build
Invoke-LensBuild "$bt\aapt.exe" add base.apk classes.dex
Invoke-LensBuild "$bt\zipalign.exe" -f 4 base.apk aligned.apk
if(!(Test-Path 'local.p12')){
 $k=[Guid]::NewGuid().ToString('N')
 Set-Content private.txt $k
 Invoke-LensBuild keytool -genkeypair -keystore local.p12 -storepass $k -alias lens -keyalg RSA -keysize 3072 -validity 9000 -dname "CN=Local Lens"
}
Invoke-LensBuild "$bt\apksigner.bat" sign --ks local.p12 --ks-pass file:private.txt --out Lens.apk aligned.apk
Invoke-LensBuild "$bt\apksigner.bat" verify --verbose Lens.apk


