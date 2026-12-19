# SYNK — 랜덤 미션 숏폼 콜라주 SNS

![Java](https://img.shields.io/badge/Java-17-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-Supabase-4169E1?logo=postgresql&logoColor=white)
![AWS](https://img.shields.io/badge/AWS-EC2%20·%20Lambda%20·%20S3-FF9900?logo=amazonaws&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?logo=docker&logoColor=white)
![Firebase](https://img.shields.io/badge/FCM-Firebase-FFCA28?logo=firebase&logoColor=black)

> "우리는 지금, 같은 순간을 산다."
> 예고 없는 랜덤 알림이 울리면 5분 안에 지금 그 순간을 찍고, 친구들의 순간이 하나의 콜라주 영상으로 자동 합성되는 실시간 동기화 SNS.

- **배포 URL**: https://synk-front.vercel.app
- **API**: https://api.synk.ai.kr
- **Frontend 레포**: https://github.com/Ahyoung00/SYNK_front

## 프로젝트 정보

| 항목 | 내용 |
|---|---|
| 기간 | 2026.05 ~ 2026.07 (약 8주) |
| 팀 구성 | 2인 (Backend / Frontend) |
| 담당(Backend) | 콜라주 영상 파이프라인, 랜덤 미션 스케줄러, FCM 푸시, 실시간 채팅, 인증·도감 API, 인프라/CI·CD |
| 플랫폼 | PWA (iOS Safari / Android Chrome "홈 화면에 추가") |

## 핵심 기능

1. **랜덤 사이렌** — 하루 1~5회, 예고 없이 방 멤버 전원에게 동시 푸시(FCM)
2. **5분 타임어택** — 알림 후 5분 이내 3~5초 영상 제출
3. **Group Collage** — 전원 제출/만료 시 1~10명 분할 콜라주 자동 합성 (AWS Lambda + FFmpeg)
4. **SYNKLOG** — 당일 콜라주를 이어붙인 9:16 일별 릴스 (방 단위 공유)
5. **도감** — 완료 미션 개인 수집 + 카테고리별 수집률
6. **실시간 채팅** — 방별 WebSocket(STOMP) + 백그라운드 푸시

## 기술 스택

| 구분 | 기술 |
|---|---|
| Backend | Spring Boot (Java 17), Spring Security, WebSocket(STOMP), JPA/Hibernate |
| Database | PostgreSQL (Supabase) |
| 인증 | JWT (Access/Refresh) + Kakao·Google OAuth2 |
| 영상 처리 | AWS Lambda (Python + FFmpeg), AWS S3 |
| 푸시 | Firebase Cloud Messaging |
| 인프라 | AWS EC2 + Docker, GitHub Actions CI/CD |
| Frontend | React 18 + TypeScript + Vite, PWA, Zustand |

## 콜라주 합성 플로우

```
미션 만료 / 전원 제출
  → Backend가 submissions[] + 콜백 URL 구성
  → AWS Lambda 비동기 Invoke (응답 대기 없음, API 논블로킹)
  → Lambda: S3 영상 다운로드 → FFmpeg 분할 합성 → S3 업로드
  → Backend 콜백 URL로 결과 POST
  → Collage 상태 PROCESSING → COMPLETED
```

- 콜라주를 **비동기 Invoke + 콜백**으로 처리해 영상 합성 시간 동안 API가 멈추지 않습니다.
- 당일 콜라주들은 다시 `synk-synklog` Lambda가 이어붙여 9:16 **SYNKLOG** 릴스로 생성합니다.

## 문서

- [프로젝트 포트폴리오](SYNK_포트폴리오.md)
- [시스템 아키텍처 다이어그램](docs/architecture.html)
- [ERD](ERD.md) · [API 명세](API.md)
- [Git 작업 흐름](docs/git-workflow.md) — 커밋·이슈·브랜치·PR 규칙

운영·개발 가이드

- [Lambda 배포 가이드](docs/lambda-deploy.md) — 콜라주·SYNKLOG Lambda 배포·검증·롤백
- [푸시 알림 트러블슈팅](docs/push-notification-troubleshooting.md) — 알림이 안 올 때 원인 좁히는 순서
- [서비스 중단 대응 가이드](docs/outage-runbook.md) — 서버·AWS 가 응답하지 않을 때 진단과 복구 후 점검
- [서버 재구축 체크리스트](docs/server-rebuild-checklist.md) — AWS 계정 복구가 안 될 때 새로 만들 것
- [API 입력값 규칙](docs/api-input-rules.md) — 길이·범위·형식 제한과 위반 시 응답
- [미션 제한 시간 변경 가이드](docs/mission-duration-guide.md) — 5분을 바꿀 때 고칠 곳
- [백엔드 HTTPS 도메인 적용](docs/https-domain-setup.md)
- [MySQL → Supabase 마이그레이션](docs/mysql-to-supabase-migration.md)
- [개발 작업 전체 정리](docs/개발작업_전체정리.md)

## 로컬 실행

```bash
./gradlew bootRun
```

프로필별 설정은 `src/main/resources/application-{local,prod}.yaml`을 참고하세요.

## 배포

- **Backend**: `main` 브랜치 push 시 GitHub Actions가 Gradle 빌드 → Docker Hub push → AWS EC2 자동 배포
  - 문서(`docs/`, `*.md`)·`lambda/`·이슈/PR 템플릿만 바뀐 push 는 배포를 건너뜁니다. 필요하면 Actions 탭에서 수동 실행할 수 있습니다.
- **Lambda**(콜라주·SYNKLOG): 위 워크플로로 배포되지 않고 직접 배포합니다. 절차는 [Lambda 배포 가이드](docs/lambda-deploy.md) 참고
- **Frontend**: Vercel 자동 배포 (`synk-front.vercel.app`)
- **API 도메인**: `api.synk.ai.kr` (Elastic IP + Nginx 리버스 프록시 + HTTPS)
