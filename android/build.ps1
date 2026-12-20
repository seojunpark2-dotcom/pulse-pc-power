$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$tools = "$sdk\build-tools\36.0.0"
$jar = "$sdk\platforms\android-35\android.jar"
$keys = "$env:LOCALAPPDATA\PulsePower"
New-Item -ItemType Directory -Force $keys | Out-Null
$path = Join-Path $env:TEMP ([guid]::NewGuid())
New-Item -ItemType Directory "$path\classes" -Force | Out-Null
Copy-Item -LiteralPath $PSScriptRoot -Destination "$path\src" -Recurse
$apk = "$keys\Pulse - 3.2.0.apk"
$env:PULSE_STORE = if (Test-Path "$keys\password") {
    [Net.NetworkCredential]::new('',(Get-Content "$keys\password" | ConvertTo-SecureString)).Password
} else {
    $pw = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
    ConvertTo-SecureString $pw -AsPlainText -Force | ConvertFrom-SecureString | Set-Content "$keys\password"
    $pw
}
try {
    $qr = "$path\zxing-core.jar"
    Invoke-WebRequest 'https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar' -OutFile $qr
    if ((Get-FileHash -LiteralPath $qr -Algorithm SHA256).Hash -ne '8D8064C1636FDAEF7189DD9055C7D59950A8940A12F2293956446EC3C109FD82') {
        throw 'QR dependency checksum mismatch'
    }
    $licenses = Join-Path $path 'assets/licenses'
    New-Item -ItemType Directory -Force $licenses | Out-Null
    Copy-Item -LiteralPath "$PSScriptRoot/desktop.html" -Destination "$path/assets/desktop.html"
    $qrLicense = Join-Path $licenses 'zxing.txt'
    Invoke-WebRequest 'https://raw.githubusercontent.com/zxing/zxing/zxing-3.5.3/LICENSE' -OutFile $qrLicense
    if ((Get-FileHash -LiteralPath $qrLicense -Algorithm SHA256).Hash -ne '3F62881F0566227A24B12E5A754CC79F39AAA94883038E95C94812E1F50AF42F') {
        throw 'QR license checksum mismatch'
    }
    if (!(Test-Path "$keys\release.p12")) {
        & "$env:JAVA_HOME\bin\keytool" -genkeypair -keystore "$keys\release.p12" -storepass:env PULSE_STORE -alias pulse -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Pulse'
    }
    & "$tools\aapt2" compile --dir "$path\src\res" -o "$path\res.zip"
    & "$tools\aapt2" link -I $jar --manifest "$path\src\AndroidManifest.xml" --java $path -A "$path\assets" -o "$path\raw.apk" "$path\res.zip"
    $sources = (Get-ChildItem "$path\src\*.java").FullName
    & "$env:JAVA_HOME\bin\javac" -encoding UTF-8 -source 8 -target 8 -classpath "$jar;$qr" -d "$path\classes" "$path\kr\pulse\power\R.java" @sources
    & "$env:JAVA_HOME\bin\jar" cf "$path\code.jar" -C "$path\classes" .
    & "$tools\d8.bat" --min-api 29 --lib $jar --output $path "$path\code.jar" $qr
    & "$env:JAVA_HOME\bin\jar" uf "$path\raw.apk" -C $path classes.dex
    & "$tools\zipalign" -f 4 "$path\raw.apk" "$path\aligned.apk"
    & "$tools\apksigner.bat" sign --ks "$keys\release.p12" --ks-pass env:PULSE_STORE --out $apk "$path\aligned.apk"
    & "$tools\apksigner.bat" verify --verbose $apk
} finally { Remove-Item Env:PULSE_STORE }
