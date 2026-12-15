param([switch]$Client)
$ErrorActionPreference = 'Stop'
$adb = "$env:LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
$path = "$env:LOCALAPPDATA/PulsePower"
New-Item -ItemType Directory -Force $path | Out-Null
if (!(Test-Path "$path/secret")) {
    if ($Client) { throw 'Pair relay first' }
    $secret = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)).ToLowerInvariant()
    ConvertTo-SecureString $secret -AsPlainText -Force | ConvertFrom-SecureString | Set-Content "$path/secret"
}
$key = [Net.NetworkCredential]::new('',(Get-Content "$path/secret" | ConvertTo-SecureString)).Password
if (!$Client) {
    $match = (& $adb shell ip -4 addr | Select-String 'inet (100\.\d+\.\d+\.\d+)/32 .*tun\d+')
    if (!$match) { throw 'Connect Android Tailscale' }
    $match.Matches[0].Groups[1].Value | Set-Content "$path/relay"
}
$relay = Get-Content "$path/relay"
$adapter = Get-NetAdapter -Physical | Where-Object Status -eq Up | Select-Object -First 1
$ip = Get-NetIPAddress -InterfaceIndex $adapter.ifIndex -AddressFamily IPv4 | Select-Object -First 1
if ($ip.PrefixLength -ne 24) {throw 'This pairing tool requires a /24 LAN'}
$prefix = $ip.IPAddress -replace '\d+$',''
$mac = $adapter.MacAddress.Replace('-','')
$packet = [Convert]::ToBase64String([Convert]::FromHexString('FFFFFFFFFFFF'+$mac*16))
$role = if ($Client) {'client'} else {'relay'}
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,38762)
$nonce = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
$listener.Start()
try {
    & $adb reverse tcp:38762 tcp:38762
    if ($LASTEXITCODE -ne 0) {throw 'ADB reverse failed'}
    & $adb shell am start -W -n kr.pulse.power/.Pair --es nonce $nonce | Out-Null
    $pending = $listener.AcceptTcpClientAsync()
    if (!$pending.Wait(8000)) {throw 'Pairing timed out'}
    $peer = $pending.Result
    $peer.ReceiveTimeout = 3000
    $stream = $peer.GetStream()
    $reader = [IO.StreamReader]::new($stream)
    if ($reader.ReadLine() -cne $nonce) {throw 'Unrecognized pairing session'}
    $stream.Write([Text.Encoding]::ASCII.GetBytes("$relay $key $prefix $packet $role`n"))
    if ($reader.ReadLine() -ne 'ok') {throw 'Failed to pair'}
    Write-Output "Paired $role"
} finally {
    if ($peer) {$peer.Dispose()}
    $listener.Stop()
    & $adb reverse --remove tcp:38762
}
