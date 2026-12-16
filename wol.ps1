function Get-PulseEthernet {
    # Match the companion's target selection. Never change a wireless adapter.
    $adapter = Get-NetAdapter -Physical | Where-Object Status -eq Up |
        Sort-Object { $_.PhysicalMediaType -ne '802.3' } | Select-Object -First 1
    if ($adapter.PhysicalMediaType -eq '802.3') { return $adapter }
}

function Get-PulseWol($adapter) {
    $sameDescription = @(Get-NetAdapter -Physical | Where-Object InterfaceDescription -eq $adapter.InterfaceDescription)
    if ($sameDescription.Count -ne 1) { throw 'Ambiguous Ethernet adapter description' }
    $device = $null
    $magic = 'Unknown'
    $property = @(Get-NetAdapterAdvancedProperty -InterfaceDescription $adapter.InterfaceDescription -AllProperties -ErrorAction SilentlyContinue |
        Where-Object { $_.RegistryKeyword -eq '*WakeOnMagicPacket' -and $_.InterfaceDescription -eq $adapter.InterfaceDescription })
    $standard = $property.Count -eq 1 -and [string]$property[0].RegistryValue[0] -in '0','1'
    if ($standard) {
        $magic = if ($property[0].RegistryValue[0] -eq '1') { 'Enabled' } else { 'Disabled' }
    } else {
        try {
            $matches = @(Get-NetAdapterPowerManagement -InterfaceDescription $adapter.InterfaceDescription -ErrorAction Stop |
                Where-Object InterfaceDescription -eq $adapter.InterfaceDescription)
            if ($matches.Count -eq 1) { $device = $matches[0]; $magic = [string]$device.WakeOnMagicPacket }
        } catch { $magic = 'Unknown' }
    }
    $armed = @(& powercfg.exe /devicequery wake_armed)
    if ($LASTEXITCODE -ne 0) { throw 'Cannot query wake_armed' }
    $programmable = @(& powercfg.exe /devicequery wake_programmable)
    if ($LASTEXITCODE -ne 0) { throw 'Cannot query wake_programmable' }
    [pscustomobject]@{
        Device = $device
        Property = $property | Select-Object -First 1
        Magic = $magic
        Standard = $standard
        Armed = @($armed | Where-Object { ([string]$_).Trim() -eq $adapter.InterfaceDescription }).Count -eq 1
        Programmable = @($programmable | Where-Object { ([string]$_).Trim() -eq $adapter.InterfaceDescription }).Count -eq 1
    }
}

function Set-PulseWol([guid]$expected) {
    $adapter = Get-PulseEthernet
    if (!$adapter -or [guid]$adapter.InterfaceGuid -ne $expected) { throw 'Ethernet adapter changed' }
    $state = Get-PulseWol $adapter
    if ($state.Magic -eq 'Disabled' -and $state.Standard) {
        Set-NetAdapterAdvancedProperty -InputObject $state.Property -RegistryValue '1' -NoRestart -ErrorAction Stop
    } elseif ($state.Magic -eq 'Disabled') {
        Set-NetAdapterPowerManagement -InputObject $state.Device -WakeOnMagicPacket Enabled -NoRestart -ErrorAction Stop
    }
    if (!$state.Armed -and $state.Programmable) {
        & powercfg.exe /deviceenablewake $adapter.InterfaceDescription | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Cannot enable device wake' }
    }
}

function Show-PulseWol {
    $dialog = New-Object Windows.Forms.Form
    $dialog.Text = 'Pulse - WOL 설정 및 테스트'
    $dialog.StartPosition = 'CenterParent'
    $dialog.ClientSize = [Drawing.Size]::new(610, 345)
    $dialog.FormBorderStyle = 'FixedDialog'
    $dialog.MaximizeBox = $false
    $dialog.Font = [Drawing.Font]::new('Malgun Gothic', 10)
    $summary = New-Object Windows.Forms.Label
    $summary.SetBounds(18, 14, 575, 110)
    $dialog.Controls.Add($summary)
    $results = New-Object Windows.Forms.Label
    $results.SetBounds(18, 235, 575, 100)
    $dialog.Controls.Add($results)
    $path = Join-Path $root 'wol-test-results.json'
    $records = @{ sleep = '미실행'; shutdown = '미실행' }
    try {
        if (Test-Path -LiteralPath $path) {
            $saved = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
            foreach ($key in 'sleep', 'shutdown') { if ($saved.$key) { $records[$key] = [string]$saved.$key } }
        }
    } catch { $results.Text = '저장된 테스트 기록을 읽지 못했습니다.' }

    function Add-WolButton($caption, $x, $y, $action) {
        $button = New-Object Windows.Forms.Button
        $button.Text = $caption
        $button.SetBounds($x, $y, 275, 34)
        $button.Add_Click($action)
        $dialog.Controls.Add($button)
        return $button
    }

    function Update-WolInfo {
        $apply.Enabled = $false
        try {
            $adapter = Get-PulseEthernet
            if (!$adapter) { $summary.Text = 'PC를 랜 케이블로 연결한 뒤 다시 확인하세요.'; return }
            $state = Get-PulseWol $adapter
            $summary.Text = "유선 랜카드  $($adapter.Name)`n매직 패킷  $($state.Magic)   ·   Windows 깨우기 허용  $($state.Armed)"
            $apply.Enabled = $state.Magic -eq 'Disabled' -or (!$state.Armed -and $state.Programmable)
            if (!$apply.Enabled -and ($state.Magic -ne 'Enabled' -or !$state.Armed)) {
                $summary.Text += "`nWindows에서 자동 적용할 항목을 확인할 수 없습니다. 랜카드 드라이버와 PC 제조사의 WOL 지원을 확인하세요."
            } elseif (!$apply.Enabled) {
                $summary.Text += "`nWindows 설정을 확인했습니다. 아래에서 PC가 실제로 깨어나는지 시험하세요."
            }
        } catch { $summary.Text = 'Windows의 랜카드 설정을 읽지 못했습니다. 유선 연결과 드라이버를 확인하세요.' }
    }

    function Update-TestResults {
        $results.Text = "절전 해제  $($records.sleep)`n완전 종료 후 켜기  $($records.shutdown)`n결과는 사용자가 관찰하여 기록합니다."
    }

    function Record-WolTest($kind) {
        if ($records[$kind] -ne '테스트 진행 중') {
            $state = if ($kind -eq 'sleep') { '휴대폰 Pulse에서 절전을 요청하거나 PC를 절전 모드로 전환하세요.' } else { '작업을 저장한 뒤 휴대폰 Pulse의 PC 종료를 사용하세요.' }
            $message = "$state`n`nPC가 해당 상태에 들어간 뒤 휴대폰에서 전원 켜기를 누르세요. 집에서는 같은 네트워크, 모바일 데이터에서는 온라인 집 중계기를 사용하세요.`n`n앱으로 켜지 않으면 직접 전원 버튼을 눌러 복구하세요. Windows로 돌아오면 같은 테스트 버튼에서 결과를 기록하세요."
            if ([Windows.Forms.MessageBox]::Show($dialog, $message, '테스트 시작', 'OKCancel') -eq 'OK') {
                $records[$kind] = '테스트 진행 중'
            }
        } else {
            $answer = [Windows.Forms.MessageBox]::Show($dialog, '물리 전원 버튼의 도움 없이 휴대폰으로 PC가 깨어났나요? 예는 성공, 아니요는 실패, 취소는 결과 보류입니다.', '결과 기록', 'YesNoCancel')
            if ($answer -eq 'Yes') { $records[$kind] = '성공 · 사용자 확인' }
            if ($answer -eq 'No') {
                $records[$kind] = '실패 · 사용자 확인'
                [void][Windows.Forms.MessageBox]::Show($dialog, '집 네트워크와 Windows WOL 설정을 다시 확인하세요. 같은 네트워크에서 신호가 전달되고 Windows 설정도 올바른데 실패하면, PC 제조사의 BIOS/UEFI에서 Wake on LAN 또는 Power On By PCI-E 설정과 해당 전원 상태의 지원 여부를 확인하세요.', '깨우기 실패')
            }
        }
        try {
            $records | ConvertTo-Json -Compress | Set-Content -LiteralPath $path -Encoding UTF8
            Update-TestResults
        } catch { $results.Text = '테스트 기록을 저장할 수 없습니다.' }
    }

    $check = Add-WolButton '설정 다시 확인' 18 127 { Update-WolInfo }
    $apply = Add-WolButton 'Windows 설정 자동 적용' 318 127 {
        $adapter = Get-PulseEthernet
        if (!$adapter) { Update-WolInfo; return }
        if ([Windows.Forms.MessageBox]::Show($dialog, '선택된 유선 랜카드의 매직 패킷 및 깨우기 허용 설정을 적용합니다. 관리자 승인 창이 표시됩니다.', 'Windows WOL 설정', 'OKCancel') -ne 'OK') { return }
        $definitions = foreach ($name in 'Get-PulseEthernet', 'Get-PulseWol', 'Set-PulseWol') {
            "function $name { $((Get-Item -LiteralPath function:\$name).ScriptBlock) }"
        }
        $script = "`$ErrorActionPreference = 'Stop'`n" + ($definitions -join "`n") + "`nSet-PulseWol '$([guid]$adapter.InterfaceGuid)'"
        $encoded = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($script))
        try {
            $powershell = Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
            $worker = Start-Process $powershell -Verb RunAs -ArgumentList '-NoProfile','-NonInteractive','-EncodedCommand',$encoded -Wait -PassThru -WindowStyle Hidden
            if ($worker.ExitCode -ne 0) { throw 'WOL setup failed' }
            Update-WolInfo
            $summary.Text += "`n설정을 적용했습니다. 드라이버에 따라 재시작 후 반영됩니다."
        } catch { $summary.Text = '자동 설정을 완료하지 못했습니다. 승인 여부를 확인한 뒤 설정을 다시 점검하세요.' }
    }
    $sleep = Add-WolButton '절전 해제 테스트 / 결과 기록' 18 175 { Record-WolTest 'sleep' }
    $shutdown = Add-WolButton '완전 종료 후 켜기 테스트 / 결과 기록' 318 175 { Record-WolTest 'shutdown' }
    Update-TestResults
    Update-WolInfo
    try { [void]$dialog.ShowDialog($form) } finally { $dialog.Dispose() }
}
