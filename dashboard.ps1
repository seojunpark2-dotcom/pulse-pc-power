$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing

$root = Join-Path $env:LOCALAPPDATA 'PulsePower'
$form = New-Object Windows.Forms.Form
$form.Text = 'Pulse - PC 전원 상태'
$form.StartPosition = 'CenterScreen'
$form.ClientSize = [Drawing.Size]::new(560, 306)
$form.MinimumSize = [Drawing.Size]::new(576, 345)
$form.BackColor = [Drawing.Color]::FromArgb(11, 24, 39)
$form.Font = [Drawing.Font]::new('Malgun Gothic', 10)

function Add-Label($text, $y, $height, $size, $color) {
    $label = New-Object Windows.Forms.Label
    $label.Text = $text
    $label.Font = [Drawing.Font]::new('Malgun Gothic', $size)
    $label.ForeColor = $color
    $label.SetBounds(24, $y, 512, $height)
    $label.Anchor = 'Top, Left, Right'
    $form.Controls.Add($label)
    return $label
}

$white = [Drawing.Color]::WhiteSmoke
$mint = [Drawing.Color]::FromArgb(101, 245, 199)
$muted = [Drawing.Color]::FromArgb(164, 187, 211)
$heading = Add-Label 'Pulse PC 전원' 22 40 22 $white
$heading.Width = 350
$connection = Add-Label '상태 확인 중' 77 34 16 $mint
$reported = Add-Label '' 115 25 10 $muted
$request = Add-Label '' 161 28 12 $white
$event = Add-Label '' 199 28 12 $white

function Open-PulseWindow($button, $mode, $errorMessage) {
    try {
        $directory = $env:PULSE_SETUP_DIRECTORY
        $entry = Join-Path $directory 'setup_windows.py'
        $runtime = Join-Path $directory 'runtime/pythonw.exe'
        $button.Tag = Start-Process -FilePath $runtime -ArgumentList ('"' + $entry + '" ' + $mode) -WorkingDirectory $directory -WindowStyle Hidden -PassThru
        $button.Enabled = $false
    } catch {
        [void][Windows.Forms.MessageBox]::Show($form, $errorMessage, 'Pulse')
    }
}

$qrButton = New-Object Windows.Forms.Button
$qrButton.Text = '앱 연결 QR'
$qrButton.SetBounds(416, 24, 120, 36)
$qrButton.Anchor = 'Top, Right'
$qrButton.FlatStyle = 'Flat'
$qrButton.BackColor = $mint
$qrButton.ForeColor = $form.BackColor
$qrButton.Add_Click({
    Open-PulseWindow $qrButton '--reconnect-qr' 'QR 화면을 열지 못했습니다. Pulse를 다시 실행해 주세요.'
})
$form.Controls.Add($qrButton)

$wolButton = New-Object Windows.Forms.Button
$wolButton.Text = '공유기 깨우기 설정'
$wolButton.SetBounds(24, 242, 170, 36)
$wolButton.FlatStyle = 'Flat'
$wolButton.BackColor = $mint
$wolButton.ForeColor = $form.BackColor
$wolButton.Add_Click({
    try {
        $adapter = Get-NetAdapter -Physical | Where-Object Status -eq Up |
            Sort-Object { $_.PhysicalMediaType -ne '802.3' } | Select-Object -First 1
        if (!$adapter) { throw 'Physical adapter unavailable' }
        $route = Get-NetRoute -InterfaceIndex $adapter.ifIndex -AddressFamily IPv4 -DestinationPrefix '0.0.0.0/0' |
            Where-Object { $_.NextHop -ne '0.0.0.0' } |
            Sort-Object { $_.RouteMetric + $_.InterfaceMetric } |
            Select-Object -First 1
        if (!$route) { throw 'Default route unavailable' }
        $message = "공유기의 WOL 메뉴에서 이 PC의 유선 MAC 주소를 등록하세요.`r`n`r`n" +
            "$($adapter.InterfaceDescription)`r`n$($adapter.MacAddress)`r`n`r`n" +
            '공유기가 표시하는 WOL 전용 외부 접속 주소를 Android Pulse 설정에 저장하세요. 공유기 관리 화면을 열까요?'
        $choice = [Windows.Forms.MessageBox]::Show($form, $message, 'Pulse', 'YesNo')
        if ($choice -eq [Windows.Forms.DialogResult]::Yes) {
            $gateway = [System.Net.IPAddress]::Parse($route.NextHop)
            Start-Process -FilePath "http://$gateway/"
        }
    } catch {
        [void][Windows.Forms.MessageBox]::Show($form, '기본 네트워크를 확인할 수 없습니다.', 'Pulse')
    }
})
$form.Controls.Add($wolButton)

$promptButton = New-Object Windows.Forms.Button
$promptButton.Text = 'WOL 프롬프트 보기'
$promptButton.SetBounds(206, 242, 170, 36)
$promptButton.FlatStyle = 'Flat'
$promptButton.BackColor = $mint
$promptButton.ForeColor = $form.BackColor
$promptButton.Add_Click({
    Open-PulseWindow $promptButton '--wol-prompt' 'WOL 프롬프트를 열지 못했습니다. Pulse를 다시 실행해 주세요.'
})
$form.Controls.Add($promptButton)

function Format-Time($seconds) {
    if (!$seconds) { return '' }
    return [DateTimeOffset]::FromUnixTimeSeconds([long]$seconds).ToLocalTime().ToString('MM.dd HH:mm:ss')
}

function Refresh-Status {
    $snapshot = $null
    try {
        $path = Join-Path $root 'pc-status.json'
        if (Test-Path -LiteralPath $path) {
            $snapshot = Get-Content -LiteralPath $path -Raw -Encoding UTF8 | ConvertFrom-Json
        }
    } catch {
        $snapshot = $null
    }

    $now = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
    $fresh = $snapshot.reported_at -and ($now - [long]$snapshot.reported_at) -le 30
    $isOnline = $fresh -and $snapshot.connection -eq 'online'
    $connection.Text = if ($isOnline) { '●  PC 온라인' } elseif ($fresh -and $snapshot.connection -eq 'sleep') {
        '○  절전 신호 전송됨'
    } elseif ($fresh -and $snapshot.connection -eq 'shutdown') {
        '○  종료 신호 전송됨'
    } else { '○  PC 상태 미확인' }
    $connection.ForeColor = if ($isOnline) { $mint } else { $muted }
    $reported.Text = if ($snapshot.reported_at) {
        '마지막 서버 보고  ' + (Format-Time $snapshot.reported_at)
    } else { '백그라운드 프로그램의 첫 응답을 기다리는 중입니다.' }

    $requestName = switch ($snapshot.request) {
        'sleep' { '절전 요청 수신' }
        'shutdown' { '종료 요청 수신' }
        default { '받은 요청 없음' }
    }
    $request.Text = '휴대폰 요청    ' + $requestName + '  ' + (Format-Time $snapshot.request_at)
    $eventName = switch ($snapshot.event) {
        'start' { 'Pulse 시작' }
        'sleep' { '절전 진입 알림' }
        'resume' { '절전 해제 감지' }
        'shutdown' { '종료 알림' }
        'sleep_failed' { '절전 요청 실행 실패' }
        'shutdown_failed' { '종료 요청 실행 실패' }
        default { '기록 없음' }
    }
    $event.Text = 'Windows 알림    ' + $eventName + '  ' + (Format-Time $snapshot.event_at)
}

$timer = New-Object Windows.Forms.Timer
$timer.Interval = 2000
$timer.Add_Tick({
    Refresh-Status
    foreach ($button in @($qrButton, $promptButton)) {
        if ($button.Tag -and $button.Tag.HasExited) {
            $button.Tag.Dispose()
            $button.Tag = $null
            $button.Enabled = $true
        }
    }
})
Refresh-Status
$timer.Start()
try { [void]$form.ShowDialog() } finally { $timer.Dispose(); $form.Dispose() }
