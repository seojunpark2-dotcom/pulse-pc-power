# Pulse 원격 조종 · Tailscale Funnel

1. Windows PC에서 Tailscale Personal 계정에 로그인합니다. [Tailscale Windows 설치 안내](https://tailscale.com/kb/1022/install-windows)
2. Windows용 Pulse를 업데이트한 뒤 **앱 연결 QR**을 누릅니다. Pulse가 Funnel을 백그라운드에서 준비합니다. Tailscale이 HTTPS 또는 Funnel 승인을 요청하면 PC에서 승인합니다. [Tailscale Funnel 안내](https://tailscale.com/docs/features/tailscale-funnel)
3. Android Pulse에서 **PC 연결 · QR 스캔**으로 전원 제어와 원격 조종을 함께 등록합니다. 이미 PC를 등록한 앱은 **설정 → 앱 연결 QR 다시 스캔**을 한 번 실행합니다. 이후에는 **내 PC → 원격 조종**으로 접속합니다.
4. 휴대폰 Wi-Fi를 끄고 모바일 데이터에서 화면 표시, 클릭, 드래그, 두 손가락 스크롤, 키보드 입력을 확인합니다. Windows의 **원격 조종 끄기**를 누르면 기존 QR로도 화면과 입력 요청이 거부됩니다.

Pulse는 PC 내부의 루프백 포트 47631에 연결되는 전용 Funnel HTTPS 포트 8443을 구성합니다. 이미 다른 서비스가 HTTPS 8443을 사용하면 기존 설정을 보존하고 설정 오류를 표시합니다. Funnel에 도달할 수 있는 주소와 별도로 화면 및 입력에 대한 권한이 필요합니다. QR을 사진이나 링크로 공유하지 마세요.

원격 조종에 Cloudflare 결제나 TURN 키 설정은 필요하지 않습니다. PC가 켜져 있고 Windows에 로그인되어 있어야 화면을 볼 수 있습니다. iPad 웹 접속은 README의 Guacamole 경로를 사용합니다.
