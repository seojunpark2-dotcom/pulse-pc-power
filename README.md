# Pulse

## Android 1.0.0

Pulse 앱 한 대가 집 Wi-Fi에 연결된 중계기 역할을 합니다. 외출 중 깨우기에는 집에 남아 있는 중계기와 외부에서 조작하는 휴대폰이 각각 필요합니다. PC가 켜진 동안에는 Windows 프로그램이 중계기의 Tailscale 주소로 연결합니다. 공유기 포트 개방은 필요 없습니다.

1. PC와 중계기에 Tailscale을 연결합니다. Windows에서는 Python 3.10 이상, PowerShell 7.4 이상과 Android SDK를 사용합니다. 중계기 쪽 집 LAN은 /24, PC는 유선 어댑터 하나를 전제로 합니다.
2. 비공개 GitHub Releases에서 서명 APK를 받아 설치합니다. 직접 빌드하려면 Android Studio JBR, SDK 35와 Build Tools 36.0.0을 준비하고 `pwsh -File android/build.ps1`을 실행합니다. 서명키와 APK는 사용자 로컬 앱 데이터의 PulsePower 폴더에 저장됩니다.
3. ADB에 중계기 한 대만 연결한 뒤 `pwsh -File pair.ps1`을 실행합니다. 앱을 열어 전경 서비스가 실행되는지 확인합니다. 휴대폰 재부팅 후에는 앱을 다시 엽니다. 중계 중지를 누르면 앱을 다시 열 때까지 중계가 중지됩니다.
4. 같은 Windows 사용자로 `pythonw companion.py`를 실행합니다. 로그인 시 자동 실행하려면 사용자 시작프로그램 폴더에 바로가기를 추가합니다. 로그인 전과 로그아웃 후에는 Windows 프로그램이 동작하지 않습니다.
5. 별도 제어폰을 쓰려면 같은 APK를 설치하고 해당 제어폰만 ADB로 연결한 뒤 `pwsh -File pair.ps1 -Client`를 실행합니다. 모든 연동 기기는 같은 제어 키를 공유하므로 본인 소유의 신뢰하는 기기에만 연결하세요.

Windows 절전 진입 알림과 세션 종료 알림을 받아 중계기에 수신 시각을 남깁니다. 재시작도 종료 신호를 보낼 수 있습니다. 24시간이 지나거나 알림 없이 연결이 끊기면 상태 미확인으로 표시합니다. 전원 차단이나 통신 장애로 마지막 신호가 유실될 수 있습니다. PC가 다시 통신하면 온라인 표시로 돌아갑니다. 휴대폰의 절전 정책이나 Wi-Fi 연결 상태에 따라 전송이 지연될 수 있습니다.

## 기존 웹 앱 구성

Windows PC를 제어하는 모바일 웹 앱입니다. PC가 절전 또는 종료 상태일 때는 같은 유선 네트워크의 상시 가동 장치에서 Wake-on-LAN 패킷을 보냅니다.

## 구성

1. Windows PC와 같은 네트워크에 상시 가동 장치를 준비합니다. 두 장치와 휴대폰을 동일한 Tailscale 네트워크에 연결합니다.
2. 각 장치에 Python 3.9 이상을 사용합니다. 동일한 긴 무작위 비밀을 실행 환경의 `PULSE_TOKEN`에 설정합니다. 예를 들어 Python의 `secrets.token_urlsafe(32)`로 생성할 수 있습니다.
3. Windows에서 `windows.local.json`을 만들고 내용으로 `{"port":8765}`를 저장합니다. `python pulse.py windows windows.local.json`을 실행하고 별도 터미널에서 `tailscale serve --bg 8765`로 비공개 HTTPS 주소를 만듭니다.
4. 중계 장치에서 아래 형식으로 `bridge.local.json`을 작성합니다. 실제 Windows HTTPS 주소, 유선 MAC 주소와 대상 LAN의 브로드캐스트 주소를 사용합니다.

```json
{"port":8765,"agent":"https://windows-host.example.ts.net","mac":"00:00:00:00:00:00","broadcast":"192.168.1.255"}
```

5. 중계 장치에서 `python pulse.py bridge bridge.local.json`과 `tailscale serve --bg 8765`를 실행합니다. 인터넷 공개 기능인 Funnel은 필요하지 않습니다.
6. 휴대폰에서 중계 장치의 HTTPS 주소를 열고, 상태 확인 시 뜨는 로그인에 사용자명 `pulse`와 설정한 비밀을 사용합니다. 브라우저 메뉴에서 홈 화면에 추가합니다. 두 Python 프로세스는 각 장치 재부팅 후에도 실행되도록 설정해야 합니다.

## 검증 범위

Windows가 응답하면 온라인으로 표시합니다. Pulse에서 보낸 절전·종료 요청을 Windows 에이전트가 받으면 화면에 해당 요청을 표시합니다. 이후 Windows가 응답하지 않으면 물리적 전원 상태는 미확인으로 표시합니다. Windows에서 직접 한 절전·종료와 네트워크 단절은 구분할 수 없습니다. S3 절전과 S5 종료 상태에서의 깨우기는 PC 펌웨어와 유선 어댑터 설정을 각각 확인해야 합니다.

`python -m unittest -v`로 실제 패킷을 전송하거나 전원을 조작하지 않고 테스트할 수 있습니다.
