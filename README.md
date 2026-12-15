# Pulse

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
