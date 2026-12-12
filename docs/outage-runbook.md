# 서비스 중단 대응·복구 점검 가이드

서비스가 응답하지 않을 때 **어디가 문제인지 좁히는 순서**와 **복구 후 확인할 것**을 정리한다.
(2026-12-11 EC2 무응답 · AWS 키 무효 · S3 접근 차단을 겪으며 확인한 내용 기준)

## 1. 구성 요소와 서로의 관계

| 구성 요소 | 어디에 있나 | AWS 가 멈추면? |
|---|---|---|
| 프론트(PWA) | Vercel | 화면은 뜨지만 API 호출이 모두 실패한다 |
| API 서버 | AWS EC2 (Docker 컨테이너 `synk`, nginx 가 80/443 → 8080 으로 전달) | **멈춘다** |
| DB | Supabase (PostgreSQL) | 그대로 살아 있다 |
| 영상·썸네일 | AWS S3 (`synk-videos`) | **접근 불가** |
| 콜라주·SYNKLOG 합성 | AWS Lambda | **멈춘다** |
| 푸시 알림 | Firebase (FCM) — 호출은 EC2 서버가 한다 | 서버가 멈추면 알림도 멈춘다 |
| 서버 배포 | GitHub Actions → Docker Hub → EC2 SSH | SSH 가 안 되면 배포가 실패한다 |

## 2. 진단 순서 (위에서 아래로)

| 확인 | 명령 | 결과의 의미 |
|---|---|---|
| API 가 살아 있나 | `curl -s -o /dev/null -w "%{http_code}\n" https://api.synk.ai.kr/debug` | **403** 이면 앱이 정상(운영에서 `/debug` 는 막혀 있다). **000**(시간 초과)이면 서버·네트워크 문제 |
| 포트가 열려 있나 | `nc -z -G 6 43.200.193.154 443` (22, 80 도) | 전부 무응답이면 서버가 꺼졌거나 네트워크가 막힌 것 |
| 프론트는 살아 있나 | `curl -s -o /dev/null -w "%{http_code}\n" https://synk-front.vercel.app` | 200 이면 프론트는 정상이고 문제는 서버 쪽 |
| 배포 로그 | Actions 의 deploy 단계 | `dial tcp …:22: i/o timeout` → 서버에 접속 자체가 안 됨. **스크립트는 실행되지 않았으니** 코드 문제가 아니다 |
| AWS 키가 유효한가 | `aws sts get-caller-identity` | `InvalidClientTokenId` / `AuthFailure` → 키가 삭제·비활성화됐거나 **계정이 정지**됨 |
| S3 가 열려 있나 | `curl -s https://synk-videos.s3.ap-northeast-2.amazonaws.com/` | 보통 `AccessDenied`(목록 비공개). **`AllAccessDisabled`** 는 계정 단위로 접근이 막힌 것 |

## 3. 원인별 대응

### A. 서버만 문제 (AWS 키는 유효)
1. EC2 콘솔에서 인스턴스 상태(실행 중/중지)와 상태 검사를 본다. 중지됐으면 시작한다.
2. Elastic IP(`api.synk.ai.kr` 이 가리키는 주소)가 인스턴스에 연결돼 있는지, 보안 그룹에 22·80·443 이 열려 있는지 본다.
3. 접속되면 4번(복구 후 점검)으로.

### B. AWS 키 거부 + 서버 무응답 + S3 `AllAccessDisabled` → 계정 문제 가능성
1. AWS 가입 메일함(스팸함 포함)에서 정지·결제 실패·보안 경고 메일을 찾는다.
2. 루트 계정으로 콘솔에 로그인해 상단 경고, **Billing**(미납·결제수단), **Support Center** 의 케이스를 본다.
3. 보안 경고라면 루트 비밀번호 변경 + MFA 설정, 모르는 액세스 키·리소스 확인 후 AWS 지원 케이스에 답한다.
4. **인스턴스·S3 를 먼저 지우지 않는다.** 계정이 폐쇄됐다면 일정 기간 안에 복구를 요청할 수 있으니 바로 AWS 지원에 문의한다.
5. DB(Supabase)·프론트(Vercel)는 AWS 와 별개라 데이터는 남아 있다. 영상 원본은 S3 에만 있어 계정과 함께 막힌다.

## 4. 복구 후 점검 순서

1. **컨테이너와 nginx**
   - `docker ps` — `synk` 컨테이너가 떠 있어야 한다. (`--restart unless-stopped` 라 재부팅하면 자동으로 올라온다)
   - `docker logs --tail 100 synk` 로 시작 오류가 없는지 본다.
   - `systemctl status nginx`, 인증서 만료 확인 `sudo certbot certificates`
2. **멈춰 있는 동안 머지된 변경 반영** — 배포는 SSH 가 안 되면 실패하므로, 복구되면 GitHub Actions 의 `deploy` 워크플로를 **Run workflow**(수동 실행)로 다시 돌린다. 서버 환경변수 파일은 이때 GitHub Secrets 로 다시 만들어진다.
3. **상태 확인** — `/debug` 가 403, 소셜 로그인(카카오·구글) 정상, 방 목록이 보이는지.
4. **푸시** — 방장 계정으로 방의 테스트 알림(`POST /api/rooms/{roomId}/test-notification`, 방장만 가능)을 보내 푸시가 오는지 본다.
5. **영상** — 미션 영상 업로드와 콜라주 재생, 콜라주 합성 스모크 테스트 ([lambda-deploy.md](lambda-deploy.md) 5번).
6. **중단 중에 발동됐어야 할 미션**이 비어 있지 않은지 확인한다.
7. 계정 문제가 **보안 사고**였다면 AWS 키를 새로 만들고 GitHub Secrets 를 교체한다. ([secret-rotation.md](secret-rotation.md))

## 5. 다시 겪지 않으려면

- AWS 계정 연락처 메일을 자주 보는 주소로 하고, 루트 계정에 MFA 를 켠다.
- AWS Budgets 로 비용 알림을 받는다. 결제 수단 만료를 미리 알 수 있다.
- 영상 원본이 S3 한 곳에만 있다. 중요한 데이터는 다른 곳에 사본을 두는 방안을 검토한다.
- 비밀값이 저장소에 남지 않게 한다. ([secret-rotation.md](secret-rotation.md))
