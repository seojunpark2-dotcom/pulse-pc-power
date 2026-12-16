$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing

$root = Join-Path $env:LOCALAPPDATA 'PulsePower'
$form = New-Object Windows.Forms.Form
$form.Text = 'Pulse - PC 전원 상태'
$form.StartPosition = 'CenterScreen'
$form.ClientSize = [Drawing.Size]::new(520, 422)
$form.MinimumSize = [Drawing.Size]::new(536, 461)
$form.BackColor = [Drawing.Color]::FromArgb(11, 24, 39)
$form.Font = [Drawing.Font]::new('Malgun Gothic', 10)

function Add-Label($text, $y, $height, $size, $color) {
    $label = New-Object Windows.Forms.Label
    $label.Text = $text
    $label.Font = [Drawing.Font]::new('Malgun Gothic', $size)
    $label.ForeColor = $color
    $label.SetBounds(24, $y, 472, $height)
    $label.Anchor = 'Top, Left, Right'
    $form.Controls.Add($label)
    return $label
}

$white = [Drawing.Color]::WhiteSmoke
$mint = [Drawing.Color]::FromArgb(101, 245, 199)
$muted = [Drawing.Color]::FromArgb(164, 187, 211)
$heading = Add-Label 'Pulse PC 전원' 22 40 22 $white
$connection = Add-Label '상태 확인 중' 77 34 16 $mint
$reported = Add-Label '' 115 25 10 $muted
$request = Add-Label '' 161 28 12 $white
$event = Add-Label '' 199 28 12 $white
$details = Add-Label "휴대폰에서 종료와 절전을 요청할 수 있어요.`n전원 켜기와 절전 해제는 PC가 꺼져 있거나 잠들었을 때 Wake-on-LAN으로 처리합니다." 255 76 10 $muted
$foot = Add-Label '이 창을 닫아도 Pulse는 백그라운드에서 계속 실행됩니다.' 336 28 10 $muted
$wolButton = New-Object Windows.Forms.Button
$wolButton.Text = 'WOL 설정 및 테스트'
$wolButton.SetBounds(24, 371, 200, 34)
$wolButton.BackColor = $mint
$wolButton.Add_Click({ Show-PulseWol })
$form.Controls.Add($wolButton)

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
        '서버에 마지막으로 상태를 보낸 시각  ' + (Format-Time $snapshot.reported_at)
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
$timer.Add_Tick({ Refresh-Status })
Refresh-Status
$timer.Start()
try { [void]$form.ShowDialog() } finally { $timer.Dispose(); $form.Dispose() }
