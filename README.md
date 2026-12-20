# Pulse 3.0.0

## 바로 다운로드

- **[Pulse 3.2.0 테스트 릴리스 · Windows ZIP 및 Android APK](https://github.com/seojunpark2-dotcom/pulse-pc-power/releases/tag/v3.2.0)**

- **[Android 앱 다운로드 (APK)](https://github.com/seojunpark2-dotcom/pulse-pc-power/releases/download/v3.0.0/Pulse.-.3.0.0.apk)**
- **[Windows PC 프로그램 다운로드 (ZIP)](https://github.com/seojunpark2-dotcom/pulse-pc-power/releases/download/v3.0.0/Pulse-Windows-3.0.0.zip)**

GitHub 로그인 없이 받을 수 있습니다. [최신 릴리스와 변경 내역](https://github.com/seojunpark2-dotcom/pulse-pc-power/releases/latest)

## Windows 잠금 화면에서 종료

Windows용 Pulse는 잠금 오류로 정상 종료가 거부됐을 때 강제 종료를 재시도할 수 있습니다. 사용할 PC에서 `%LOCALAPPDATA%\PulsePower\allow-locked-shutdown` 파일을 만들면 이 옵션이 활성화됩니다. 강제 종료 시 저장하지 않은 작업이 사라질 수 있습니다. Android 앱의 기존 종료 버튼으로 요청할 수 있습니다.

## 2.6.1 전원 상태와 집 Wi-Fi 알림 설정

전원 화면은 집 안과 밖 모두 서버의 최근 Windows 상태 보고를 바탕으로 **온라인**, **절전**, **오프라인**을 표시합니다. 전원 요청을 보낸 뒤에도 상태를 확인하며, 서버에서 바뀐 상태를 받으면 화면에 반영합니다.

**설정 → 집 Wi-Fi → 현재 Wi-Fi 추가**에서 집 네트워크를 하나씩 등록합니다. 등록된 Wi-Fi에서는 PC 시작 및 절전 해제 알림을 생략합니다. 집 Wi-Fi가 등록된 상태에서 Android가 연결된 Wi-Fi 이름을 가리면 해당 알림도 생략합니다. 앱이 닫혀 있을 때도 Wi-Fi 이름을 확인하려면 Android의 위치 서비스와 정확한 위치 권한을 켜고 앱 위치 권한을 **항상 허용**으로 설정합니다. 등록 목록은 휴대폰에 저장됩니다.

Android **설정 → PC 켜짐 · 절전 해제**를 켜고 알림을 허용하면 PC에서 직접 켜거나 절전을 해제했을 때도 알림을 받을 수 있습니다. Windows용 Pulse 2.5.0과 서버의 `cloud_power_events.sql`이 필요합니다. 부팅 알림은 Windows 로그인 후 Pulse가 실행되고 서버에 연결되면 전달됩니다. Android에서 알림을 켜 두면 알림 확인 서비스가 백그라운드에서 실행됩니다. 배터리 절약 정책이나 네트워크 단절로 전달이 늦어질 수 있습니다.

## Windows 연결 안내

처음 QR 연결을 마치면 Windows에서 유선 랜카드와 Wake-on-LAN 설정을 확인할 프롬프트를 복사할 수 있습니다. 절전 해제와 완전 종료 후 켜기는 별도로 검증하세요.

시작 메뉴의 **Pulse PC 전원**에는 온라인 상태, 서버 보고 시각, 휴대폰에서 받은 요청과 Windows 전원 알림이 표시됩니다. 휴대폰에서 연결을 해제했다면 우측 상단의 **앱 연결 QR**로 새 QR을 열 수 있습니다. 창을 닫아도 Windows용 Pulse는 백그라운드에서 실행됩니다. 업데이트 직후 이전 프로그램이 실행 중이면 Windows에 다시 로그인하여 교체할 수 있습니다.

## 휴대폰·태블릿에서 원격 조종

### Android 휴대폰·태블릿

1. 집 PC에서 Tailscale에 한 번 로그인하고 Windows용 Pulse를 실행합니다. Pulse 상태 창에서 **원격 조종 허용 · QR**을 엽니다. Tailscale에서 Funnel 활성화를 요청하면 PC에서 승인한 뒤 QR 버튼을 다시 누릅니다.
2. PC 전원 연결을 마친 Android Pulse에서 **내 PC → 원격 조종 → QR 스캔**을 눌러 원격 조종 권한을 등록합니다. 새 원격 조종 QR을 열면 이전 등록을 교체합니다.
3. PC 화면에서 탭으로 클릭하고, 누른 채 움직여 드래그하고, 두 손가락으로 스크롤합니다. 화면 하단에 입력한 글은 **보내기**로 PC에 전달합니다. PC 상태 창의 **원격 조종 끄기**로 접속을 해제할 수 있습니다.

Android 기기에는 Pulse만 설치하면 됩니다. Windows Pulse는 Tailscale Funnel의 HTTPS 8443을 사용하고, QR을 통해 발급한 권한으로 화면 및 입력 요청을 확인합니다. 실제 외부 접속은 휴대폰 Wi-Fi를 끈 상태에서 확인하세요. [Tailscale 설정 안내](docs/pulse-desktop-deployment.md)

### iPad 및 Pulse 웹 대시보드

현재 Pulse 웹 대시보드의 **원격 조종**은 Guacamole에 연결합니다.

1. 신뢰할 수 있는 서버에 [Apache Guacamole](https://guacamole.apache.org/doc/gug/guacamole-docker.html)을 설치하고 집 PC에 대한 연결을 하나 등록합니다. Windows Pro·Enterprise 등 호스트 기능을 지원하는 에디션은 [Windows 원격 데스크톱](https://learn.microsoft.com/en-us/windows-server/remote/remote-desktop-services/clients/remote-desktop-allow-access)을 사용할 수 있습니다. Windows Home에서는 집 PC의 로컬 화면을 공유하는 VNC 서버를 별도로 설치한 뒤 [Guacamole의 VNC 연결](https://guacamole.apache.org/doc/gug/configuring-guacamole.html#vnc)을 사용합니다. Guacamole 서버가 집 LAN 또는 사설 VPN을 통해 PC에 닿아야 합니다.
2. [Guacamole에 HTTPS를 설정](https://guacamole.apache.org/doc/gug/security.html)하고 PC 접속 권한만 있는 일반 계정을 준비합니다. 기본 관리자 비밀번호를 바꾸고 [TOTP 2단계 인증](https://guacamole.apache.org/doc/gug/totp-auth.html)을 활성화합니다. PC의 RDP·VNC 포트와 guacd 포트는 인터넷에 공개하지 않습니다. 외부에서는 사설 VPN을 통해 게이트웨이에 접속하거나 인증을 적용한 HTTPS 게이트웨이를 사용합니다.
3. Pulse에서 Guacamole의 HTTPS 주소(예: `https://remote.example.com/guacamole/`)를 저장하고 Guacamole 화면에서 로그인합니다. 웹 설정에서는 Pulse와 다른 오리진의 Guacamole을 사용합니다. Guacamole 응답의 `Content-Security-Policy`에 정확한 Pulse 웹 오리진만 `frame-ancestors`로 허용하고, 프레임을 차단하는 기존 정책이 있다면 Guacamole 경로의 프록시 설정에서 조정하세요. Android에서는 Guacamole 자체 계정과 TOTP를 사용하세요.
4. PC가 꺼져 있으면 Pulse에서 먼저 깨운 뒤 원격 조종을 시작합니다. 한 번 탭하면 클릭하며, 탭한 직후 다시 누른 채 움직이면 드래그합니다. 왼쪽 가장자리에서 오른쪽으로 밀어 Guacamole 메뉴를 열고 **터치패드 모드**에서 두 손가락을 위아래로 밀어 스크롤합니다. 휴대폰 키보드로 타이핑하려면 **텍스트 입력 모드**를 선택합니다. [Guacamole 터치 및 키보드 도움말](https://guacamole.apache.org/doc/gug/using-guacamole.html#mobile-or-touch-devices)

Pulse는 게이트웨이 주소를 기기에 저장합니다. Guacamole 계정과 PC 인증 정보는 게이트웨이에서 관리합니다. 외부 접속은 휴대폰의 Wi-Fi를 끄고 모바일 데이터에서 로그인, 화면 표시, 클릭, 드래그, 스크롤, 키보드 입력을 차례대로 확인하세요.

## QR로 PC와 집 중계기 연결

1. Windows용 최신 ZIP의 압축을 풀고 `Pulse.cmd`를 실행하세요. Pulse가 인터넷에 연결되면 일회용 QR이 표시되고 만료 전에 새 QR로 바뀝니다.
2. Android Pulse에서 **PC 연결 · QR 스캔**을 누르세요. 서버가 QR 사용을 확인하면 Windows에서 WOL 프롬프트가 열립니다. 프롬프트 화면에서 다음으로 넘어가면 PC 상태 창이 열립니다.
3. 외부에서 깨우려면 집에 둘 공기계도 새 QR로 같은 PC에 연결한 뒤 **이 기기를 집 중계기로 사용**을 누르세요. 조작용 휴대폰에 **집 중계기 온라인**이 표시되면 모바일 데이터로 전환해 테스트하세요.
4. **정상 종료**, **절전 해제**, **완전 종료 후 켜기**를 각각 확인하세요. 중계기에 요청이 전달되어도 전원 상태는 PC가 다시 온라인으로 보고할 때 확인할 수 있습니다. 완전 종료 후 켜기는 펌웨어와 유선 랜카드의 지원에 따라 달라집니다.

전원 켜기·절전 해제는 집 중계기를 사용합니다. 집 중계기가 연결되지 않으면 앱에 연결 상태가 표시됩니다. Windows에서 WOL 설정 도움말이 다시 필요하면 **Pulse PC 전원 → WOL 프롬프트 보기**를 누르세요.

QR 등록을 제공하려면 기존 Pulse Supabase 데이터베이스에 `cloud_pairing.sql`, `cloud_pairing_confirmation.sql` 순서로 적용합니다. 이미 첫 파일을 적용한 서버에는 확인 마이그레이션만 적용합니다. 자체 서버를 처음 구성할 때는 `cloud.sql`을 먼저 적용합니다.

중계기는 재부팅 후 처음 잠금을 해제하면 시작을 시도합니다. 단말의 배터리 정책 때문에 중계기가 오프라인이면 공기계에서 Pulse를 열어 주세요. Windows 프로그램은 사용자 로그인 때 시작합니다.

## 참고 · Android 2.1 시절의 집 Wi-Fi와 Home Assistant

Android 2.1.0은 PC 프로그램 없이 쓸 수 있는 두 연결 방식을 추가했습니다. 기존 2.0 연결은 ‘이전 방식’에서 사용할 수 있습니다.

- **집 Wi-Fi**에서 ‘주변 PC 검색’을 누릅니다. Windows가 WS-Discovery로 응답하면 IP 주소가 표시됩니다. 검색이 지원되지 않거나 PC가 꺼져 있으면 직접 추가할 수 있습니다. Windows 설정 → 네트워크 및 인터넷 → 이더넷에서 유선 물리적 주소를 한 번 입력합니다. 이후에는 등록한 PC의 전원 켜기·절전 해제 버튼이 열립니다. PC의 펌웨어와 LAN 어댑터가 해당 전원 상태에서 Wake-on-LAN을 지원해야 합니다. 이 방식은 로컬 네트워크로 신호를 전송하며 종료와 상태 확인은 지원하지 않습니다.
- **외부에서 제어**하려면 PC와 독립적으로 켜져 있고 외부에서 HTTPS로 접근 가능한 Home Assistant 서버에 PC를 제어하는 스위치가 설정되어 있어야 합니다. 서버 주소와 장기 액세스 토큰을 입력하고 해당 스위치를 선택합니다. 켜기 동작에 WOL을, 끄기 동작에 인증된 정상 종료를 연결한 스위치만 사용하세요. 일반 스마트 플러그는 정상 종료를 수행하지 않습니다. 화면은 스위치가 보고한 상태를 표시합니다. 연결 해제로 앱의 저장 정보를 삭제할 수 있습니다. 서버에서 토큰을 폐기할 수 있습니다.

Android 16 에뮬레이터에서 설치·검색 화면·주소 검증·저장 후 재실행·전송 화면을 확인했습니다. tests/DirectCheck.java는 모의 HTTPS 응답을 사용하고 tests/PacketCheck.java는 데스크톱 루프백 UDP 수신을 검사합니다. 실제 외부망 전원 제어와 기기별 검색 호환성은 검증이 필요합니다.

## 참고 · Android 2.0 시절의 연결 방식

Windows PC를 안드로이드에서 제어합니다. 2.0은 인터넷을 통해 서울 리전의 Pulse 서버와 통신합니다. Tailscale, ADB, 공유기 포트 개방은 필요 없습니다.

## 처음 사용하기

1. Windows 11 x64에서 Pulse-Windows-2.0.0.zip의 압축을 모두 풀고 Pulse.cmd를 실행합니다. 실행 환경이 포함되어 있습니다. PC 로그인 때마다 자동 시작합니다.
2. 휴대폰에 Pulse 2.0 APK를 설치하고 PC 화면의 16자리 연결 코드를 한 번 입력합니다. 첫 등록은 몇 초 걸릴 수 있습니다. 코드를 가진 사람은 PC를 제어할 수 있으므로 본인 기기에서만 사용하세요.
3. 온라인 상태에서 종료 또는 절전을 누릅니다. 같은 집 Wi-Fi에서 전원 켜기 버튼은 현재 Wi-Fi로 Wake-on-LAN 신호를 보냅니다. PC의 유선 랜카드와 펌웨어가 해당 전원 상태에서 깨우기를 지원하고 설정이 활성화돼 있어야 합니다.
4. 외부에서 깨우려면 집에 남는 안드로이드에도 같은 코드를 입력하고 ‘이 기기를 집 중계기로 사용’을 켭니다. PC와 같은 네트워크에 연결된 상태로 두세요. 재부팅 후 앱을 다시 열어야 하며 배터리 절약 정책에 따라 중계가 지연될 수 있습니다. 다른 Wi-Fi에서 중계기 없이 전송하면 그 Wi-Fi에 패킷이 전송됩니다.

## 연결 관리

- 1.0에서 업데이트할 때 기존 앱을 유지한 채 APK를 설치합니다. Windows 프로그램도 함께 업데이트하고 기존 프로세스가 실행 중이면 로그아웃 후 로그인합니다. 앱이 기존 키를 재사용합니다.
- 새 사용자에게는 APK와 Windows 압축 파일만 전달합니다. 각 PC에 별도 코드가 생성됩니다. 새 코드가 필요하거나 휴대폰을 분실하면 PC의 Reset-Code.cmd를 실행하고 Windows에 다시 로그인합니다. 기존 연결을 해제하고 새 코드를 입력합니다.
- 휴대폰 한 대에는 PC 한 대를 연결합니다. ‘다른 PC 연결’로 변경할 수 있습니다. PC 프로그램은 사용자 로그인 후 동작하며, 제어가 필요 없으면 시작프로그램 폴더의 Pulse Power 바로가기를 제거하고 로그아웃합니다.

## 동작 범위

서버는 파생된 기기 식별 정보, 가려진 랜카드 주소, 전원 신호와 수신 시각, 서명된 전원 요청을 처리합니다. 명령은 24초 안에 수신해야 합니다. 절전·종료 표시는 마지막 Windows 알림에 근거하며 재시작도 종료로 표시될 수 있습니다. 신호 유실, 강제 전원 차단, 연결 장애에서는 상태를 확인할 수 없습니다. 24시간 이후에는 마지막 전원 알림을 숨깁니다. 인터넷과 서버가 필요합니다.

## 빌드

Android Studio JBR, SDK 35, Build Tools 36.0.0 환경에서 `pwsh -File android/build.ps1`을 실행합니다. Windows 패키지는 CPython 3.14 x64에서 `python package_windows.py Pulse-Windows-2.5.0.zip`으로 만듭니다. 자체 서버를 사용하려면 `cloud.py`와 `android/Cloud.java`의 프로젝트 주소와 게시 가능한 키를 함께 교체합니다.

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
