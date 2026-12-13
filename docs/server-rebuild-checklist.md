# 서버 재구축 체크리스트

AWS 계정을 복구하지 못해 **서버를 새로 만들어야 할 때** 필요한 것을 코드 기준으로 정리한다. (2026-12-13 기준)
원인 진단은 먼저 [서비스 중단 대응 가이드](outage-runbook.md)를 따른다. 계정 복구가 가능하면 이 문서의 작업은 필요 없다.

## 0. 지금 바로 할 일 (계정 상태와 무관)

저장소에 없어서 **작업 PC 에만 있는 파일**을 다른 곳에도 백업한다.

| 파일 | 왜 필요한가 |
|---|---|
| `lambda/collage_function.zip`, `lambda/synklog_function.zip` | 배포 패키지. 저장소에서 뺀 굵은 글꼴 파일 등이 여기에만 있을 수 있다 |
| `lambda/deps/`, `lambda/deps_collage/` | Lambda 에 함께 넣는 Pillow |
| `src/main/resources/firebase-service-account.json` | 푸시 발송 키 (Firebase 콘솔에서 새로 발급할 수도 있다) |
| `src/main/resources/application-local.yaml` | 로컬 실행 설정 |

비밀 파일은 공개된 곳(저장소, 메신저)에 올리지 않는다. DB(Supabase)는 AWS 와 별개라 남아 있지만 백업을 한 번 받아 둔다.

## 1. 살릴 수 있는 것과 없는 것

| 대상 | 새 계정으로 옮길 때 |
|---|---|
| 코드, Lambda 소스, 글꼴 `NanumGothic.ttc`·`Korean.ttf`, 로고 | 저장소에 있음 |
| 회원·방·미션·채팅 데이터 | Supabase 에 있음 |
| 업로드한 영상·이미지, 콜라주, SYNKLOG | **S3 에만 있음.** 옛 계정에서 꺼낼 수 없으면 사라진다 |

DB 에는 옛 S3 주소가 저장돼 있다(`users.profile_image`, `rooms.thumbnail`, `submissions`, `collages`, `synklogs`, `collection_records`).
파일을 못 살리면 이 주소들은 깨진 링크가 되므로, 비우거나 안내 화면을 보여줄지 정해야 한다.

## 2. 새로 만들 AWS 리소스 (리전 `ap-northeast-2`)

- [ ] **S3 버킷**
  - 버킷 이름은 전 세계에서 유일해야 해서, 옛 계정이 `synk-videos` 를 갖고 있는 동안은 **다른 이름**을 써야 한다. (3번)
  - 저장된 주소로 바로 재생하므로 읽기가 가능해야 한다.
  - 브라우저가 presigned URL 로 직접 올리므로 CORS 에 `PUT`, `GET` 과 프론트 주소(`https://synk.ai.kr`, `https://synk-front.vercel.app`)를 넣는다.
- [ ] **IAM 사용자** (백엔드용 액세스 키): 버킷의 `s3:PutObject`, 두 Lambda 의 `lambda:InvokeFunction` 만 준다.
- [ ] **Lambda 2개** — 런타임·메모리·제한 시간은 [Lambda 배포 가이드](lambda-deploy.md) 1번 표를 따른다.
  - `ffmpeg` 레이어를 새로 만든다. 실행 파일이 `/opt/ffmpeg` 에 있어야 한다. (리눅스용 바이너리)
  - 실행 역할에 버킷의 `s3:GetObject`, `s3:PutObject` 와 로그 권한
  - `deploy.sh` 는 이미 있는 함수의 코드만 바꾸므로 **함수를 먼저 만든다.**
  - 콜라주 zip: `lambda_function.py`, `NanumGothic.ttc`, Pillow (`deploy.sh` 가 만든다)
  - SYNKLOG zip: `synklog_function.py`, `Korean.ttf`, 로고, Pillow. 코드가 `NanumGothicBold.ttf` 도 참조하는데 저장소에는 없다(원래 파일이 글꼴이 아니었다). 없으면 보통 글꼴로 대체되어 굵은 글씨가 얇게 나온다. 굵게 쓰려면 `NanumGothic.ttc`(index 1)를 쓰도록 고친다.
- [ ] **EC2** (Ubuntu) + **Elastic IP**
  - 보안 그룹: 22, 80, 443
  - Docker 와 nginx 설치, 인증서 발급: [HTTPS 도메인 적용](https-domain-setup.md)
  - `/ws` 는 순수 WebSocket 이라 nginx 에 업그레이드 헤더가 필요하다. HTTPS 문서의 기본 설정에는 없으니 `location` 에 추가한다.
    `proxy_http_version 1.1;` `proxy_set_header Upgrade $http_upgrade;` `proxy_set_header Connection "upgrade";`
  - 메모리가 작은 인스턴스는 스왑을 잡는다. (앱은 `-Xmx448m` 으로 실행)
- [ ] **DNS** (가비아): `api.synk.ai.kr` A 레코드를 새 Elastic IP 로 바꾼다. 주소가 그대로라 프론트 설정은 바꾸지 않아도 된다.
- [ ] **예산 알림**(AWS Budgets)과 루트 계정 MFA

## 3. 버킷 이름이 바뀌면 고칠 곳

- [ ] 서버: 환경변수 `AWS_S3_BUCKET`. **지금 `deploy.yml` 은 이 값을 넘기지 않는다.** `env`, `envs`, `synk.env` 세 곳에 추가하고 GitHub Secrets 에 등록한다. 추가하지 않으면 기본값 `synk-videos` 를 쓴다.
- [ ] Lambda 2개: 환경변수 `S3_BUCKET`
- [ ] 리전이 바뀌면 서버 `AWS_REGION`, Lambda `AWS_REGION_NAME`

## 4. GitHub Secrets

| 구분 | 이름 | 새 계정에서 |
|---|---|---|
| 배포 | `EC2_HOST`, `EC2_USER`, `EC2_SSH_KEY` | **새 값** |
| AWS | `AWS_ACCESS_KEY`, `AWS_SECRET_KEY` | **새 값** |
| AWS | `AWS_LAMBDA_COLLAGE_FUNCTION` | 함수 이름이 같으면 그대로 |
| DB | `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | 그대로 |
| 인증 | `JWT_SECRET`, `JWT_EXPIRATION`, `KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | 그대로 |
| 콜백 | `COLLAGE_CALLBACK_SECRET`, `COLLAGE_CALLBACK_URL` | 도메인이 같으면 그대로 |
| 빌드 | `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `FIREBASE_SERVICE_ACCOUNT` | 그대로 |

계정이 **보안 사고**로 막혔다면 "그대로" 항목도 새로 발급한다. ([비밀값 교체](secret-rotation.md))

코드에 기본값이 있어 따로 넘기지 않는 환경변수: `AWS_S3_BUCKET`(`synk-videos`), `AWS_REGION`(`ap-northeast-2`),
`AWS_LAMBDA_SYNKLOG_FUNCTION`(`synk-synklog`), `SYNKLOG_CALLBACK_URL`(`https://api.synk.ai.kr/api/synklogs/callback`)

## 5. 순서와 확인

1. S3 → IAM → Lambda 를 만들고 [Lambda 배포 가이드](lambda-deploy.md) 5번의 스모크 테스트를 한다.
2. EC2 · nginx · 인증서 · DNS 를 준비한다.
3. GitHub Secrets 를 바꾸고 Actions 의 `deploy` 워크플로를 수동 실행한다.
4. [서비스 중단 대응 가이드](outage-runbook.md) 4번의 복구 후 점검을 한다.

## AWS 가 아닌 곳으로 옮긴다면

- API 서버는 Docker 이미지라 Docker 가 도는 리눅스 서버면 어디든 실행할 수 있다.
- S3 와 Lambda 는 **코드 수정이 필요하다.** 업로드 주소를 `https://{버킷}.s3.{리전}.amazonaws.com/` 형식으로 만들고(`UploadService`, Lambda), 합성은 Lambda 비동기 호출(`CollageService`, `AlbumService`)에 묶여 있다.
