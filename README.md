# root-showcase

Root(링크를 공유하면 제목·썸네일을 받아 폴더로 정리하는 iOS 앱) 백엔드에서 내린 판단 네 가지를, 혼자서 빌드되고 테스트되는 작은 프로젝트로 다시 구성한 저장소입니다.

운영 저장소의 사본이 아닙니다. 판단이 담긴 metadata·statistic 패키지와 배포 스크립트만 남겼고, 인증·폴더·콘텐츠 도메인과 S3 업로드는 뺐습니다. 키·도메인·버킷 이름 같은 운영 정보는 지웠습니다.

```bash
./gradlew test
```

JDK 17이 필요합니다. Redis는 Mockito로, DB는 H2 메모리로 대신해 외부 서비스 없이 180개 테스트가 돕니다. 앱을 직접 띄우려면 `localhost:6379`에 Redis가 있어야 합니다.

## 판단별 코드 위치

각 판단이 코드 어디에 있는지와, 그 판단을 증명하는 테스트입니다. 배경은 아래 절에 있습니다.

| 판단 | 코드 위치 | 여기서 볼 점 | 증명하는 테스트 |
|---|---|---|---|
| 병목은 폴링 주기였다 | [MetadataQueueWorker L28–38](src/main/java/root/showcase/metadata/worker/MetadataQueueWorker.java#L28-L38)<br>[application.yml L18](src/main/resources/application.yml#L18) | rightPop(count) 한 번에 꺼내므로 대기 상한은 폴링 주기. 그래서 스레드 대신 1000→200ms | [MetadataQueueWorkerTest L73](src/test/java/root/showcase/metadata/worker/MetadataQueueWorkerTest.java#L73) |
| 꺼낸 작업은 잃지 않는다 | [MetadataExecutorConfig L34–49](src/main/java/root/showcase/metadata/config/MetadataExecutorConfig.java#L34-L49) | 포화 시 CallerRunsPolicy로 역압하고 꺼낸 작업은 버리지 않음(L46). 잘못된 설정은 부팅 실패 | [MetadataExecutorConfigTest L54](src/test/java/root/showcase/metadata/config/MetadataExecutorConfigTest.java#L54) |
| 실패해도 done으로 | [MetadataAsyncProcessor L86–137](src/main/java/root/showcase/metadata/worker/MetadataAsyncProcessor.java#L86-L137) | Permanent는 즉시 실패, Transient만 재시도(L97–104). 최종 실패도 URL이 있으면 done 대체 결과(L126–130) | [MetadataAsyncProcessorTest L405](src/test/java/root/showcase/metadata/worker/MetadataAsyncProcessorTest.java#L405) |
| SSRF는 해석된 IP로 막는다 | [UrlSafetyValidator L57–81](src/main/java/root/showcase/metadata/security/UrlSafetyValidator.java#L57-L81) | 호스트 이름이 아니라 해석된 모든 IP를 비교. 알고 남긴 빈틈: 리다이렉트 대상은 재검사 안 함 | [UrlSafetyValidatorTest L103](src/test/java/root/showcase/metadata/security/UrlSafetyValidatorTest.java#L103) |
| 배포 실패에도 기존 유지 | [deploy.sh L57–75](deploy/deploy.sh#L57-L75) | 기동·응답 실패면 새 색만 내리고 종료(L57–69), 기존 색은 SIGTERM 후 40초. 테스트는 운영 설정 생성 전 | [워크플로 L39–52 (테스트 게이트)](deploy/github-actions-deploy.yml#L39-L52) |
| 지표는 버려도 된다 | [RootEventWriter L40–69](src/main/java/root/showcase/statistic/service/RootEventWriter.java#L40-L69) | Redis 중복 확인 동안 DB 커넥션을 잡지 않음. 실행기 포화 시 버리고 경고는 10초에 한 번 | [RootEventWriterConnectionTest L66](src/test/java/root/showcase/statistic/service/RootEventWriterConnectionTest.java#L66) |

## 1. 병목은 스레드가 아니라 폴링 주기였다

`root.showcase.metadata.worker` · `root.showcase.metadata.config`

링크를 저장하면 API는 `requestId`만 돌려주고 끝납니다. 느린 외부 사이트 수집은 Redis 리스트 큐 뒤의 워커가 맡고, 앱은 결과를 폴링합니다.

크롤링 지연을 큐 대기와 처리 시간으로 나눠 재 보니, 큐 대기 p95가 0.97초로 워커의 폴링 주기 1초에 붙어 있었습니다. 큐 길이는 계속 0이었으므로 작업이 밀린 것이 아니라 다음 폴링을 기다린 시간이었습니다. 그래서 설정 한 줄(`fixed-delay-ms: 1000 → 200`)만 바꿨습니다.

| 운영 p95 (7일 창) | 변경 전 (표본 62건) | 변경 후 (표본 76건) |
|---|---|---|
| 큐 대기 | 0.97초 | 0.2초 |
| 전체 (큐 대기 + 처리) | 2.3초 | 1.9초 |

남은 1.9초는 대부분 외부 사이트를 수집하는 처리 시간입니다. 폴링 주기로 줄일 수 있는 것은 큐 대기뿐입니다.

![변경 후 큐 대기와 처리 시간의 p95 그래프. 큐 대기는 0.2초 부근에서 일정하고 처리 시간은 약 1.7초에서 3.1초 사이로 움직인다](docs/images/queue-wait-vs-processing-p95.png)

변경 후인 2026년 11월 24일~12월 1일의 운영 대시보드입니다(7일 이동 창). 초록 선이 큐 대기, 노란 선이 처리 시간입니다. 큐 대기 p95는 0.2초 부근을 유지했습니다. 반면 처리 시간 p95는 약 1.7~3.1초로 움직였으므로, 위 표의 전체 1.9초는 비교한 7일 구간의 값이지 고정된 값이 아닙니다. 이 변경의 효과는 큐 대기로 판단합니다.

버린 대안은 두 가지입니다.

- **스레드 늘리기.** 큐가 쌓이지 않아 스레드가 부족한 상황이 아니었습니다.
- **Redis Stream(블로킹 읽기)으로 전환.** 폴링 대기는 사라지지만 처리량이 7일에 100건이 안 됩니다. 이 규모에서 큐 구조를 바꿀 이유가 없다고 봤습니다.

| 파일 | 역할 |
|---|---|
| `MetadataQueueWorker` | `fixed-delay-ms`마다 큐에서 `batch-size`개를 한 번에 꺼내 비동기 처리에 넘김 |
| `MetadataExecutorConfig` | 메타데이터 전용 풀(core 4 / max 16). 설정이 누락·0·음수면 부팅에서 실패. 재배포 때 진행 중 작업을 30초 기다리고, 포화되면 `CallerRunsPolicy`로 역압 |
| `MetadataQueueService` | enqueue 시각을 작업에 함께 넣어 큐 대기를 잴 수 있게 함. 큐가 한도를 넘으면 503 |
| `JobTiming` · `MetadataEventLogger` | 큐 대기·처리·전체 시간과 시도 횟수를 작업 단위 JSON 로그로 남김 |

### 어떻게 쟀나

서버 로그만으로는 느린 원인이 외부 사이트인지 내부 처리인지 구분할 수 없어, 관측 환경부터 만들었습니다.

```
앱(JSON 이벤트 로그) → Alloy → Loki ← Grafana ← SSH 터널
```

- **구간을 나눠 기록.** 작업이 끝날 때마다 `queue_wait_ms`·`processing_ms`·`total_ms`를 한 줄로 남기고, 대시보드에서 큐 대기와 처리 시간의 p95를 나란히 봅니다.
- **외부에 열지 않음.** Grafana는 서버의 `127.0.0.1`에만 열어 SSH 터널로 접속하고, Loki와 Alloy는 호스트 포트를 열지 않습니다.
- **적은 표본으로 판단하지 않음.** 표본이 20건 미만이면 p95는 사실상 최댓값이라, 표본 수 패널을 빨갛게 표시합니다. 하루 처리량이 적어 주 지표는 7일 이동 창으로 봅니다.
- **대시보드 값을 검산.** 같은 구간의 로그 파일에서 p95를 직접 계산하는 스크립트를 만들어 대시보드 값과 맞춰 봤습니다.

이 저장소에는 로그를 남기는 코드(`JobTiming`, `MetadataEventLogger`)만 있고, Alloy·Loki·Grafana 설정과 검산 스크립트는 운영 저장소에 있습니다.

## 2. 배포된 앱을 고치지 않고 무한 대기를 끝냈다

`root.showcase.metadata.worker.MetadataAsyncProcessor` · `root.showcase.metadata.service`

x.com·네이버 링크는 저장 버튼이 영원히 켜지지 않았습니다. 서버는 15초 안에 `done`이나 `failed`를 기록하고 있었고, 원인은 공유 익스텐션이 `done`일 때만 폴링을 멈추는 조건이었습니다.

앱을 고치면 심사·업데이트 전까지 기존 사용자는 계속 기다립니다. 그래서 서버 쪽을 바꿨습니다.

- **실패해도 `done` + 대체 데이터.** URL을 추출할 수 있으면 원본 URL과 호스트명 제목으로 `done`을 씁니다. URL이 아예 없는 입력만 `failed(invalid_url)`입니다. 이벤트 로그는 실제 결과(`failed`)대로 남깁니다.
- **재시도할 실패만 재시도.** 5xx·타임아웃·빈 HTML은 `TransientMetadataException`, 4xx·DNS 실패·차단 호스트는 `PermanentMetadataException`으로 나눠 앞의 것만 다시 시도합니다.
- **최악 대기 단축.** 응답 5초·재시도 2회(약 15초)에서 4초·1회로 줄였습니다.

## 3. fetch 직전, 해석된 IP로 사설망을 막는다

`root.showcase.metadata.security.UrlSafetyValidator`

사용자가 보낸 URL을 서버가 대신 가져오므로 SSRF 대상이 됩니다. 호스트 이름이 아니라 DNS로 해석된 IP를 보고 루프백·사설망·링크 로컬(클라우드 메타데이터 주소)·IPv6 ULA를 막습니다. 파싱 실패와 DNS 실패는 여기서 막지 않고 각각 `invalid_url`·`dns_fail`로 분류되게 넘깁니다.

알고 남긴 빈틈: 검사와 실제 연결 사이의 DNS 재해석(TOCTOU), 리다이렉트 대상은 다시 검사하지 않습니다.

## 4. 배포가 실패해도 서비스는 살아 있어야 한다

`deploy/`

단일 EC2에서 Docker Blue/Green(8081 / 8082)으로 배포하고, Nginx upstream에 두 포트를 모두 둬서 한쪽이 내려가도 요청이 살아 있는 쪽으로 갑니다. 2026년 10월에 세 가지 결함을 고쳤습니다.

| 결함 | 결과 | 수정 (`deploy.sh`) |
|---|---|---|
| 새 컨테이너 기동 실패를 무시하고 기존 컨테이너를 내림 | 배포 실패 = 서비스 중단 | 실패하면 새 컨테이너만 정리하고 기존 유지 |
| 기존 컨테이너를 `rm -f`(즉시 SIGKILL) | 처리 중 크롤링이 끊김 | SIGTERM 후 40초. 메타데이터 풀의 graceful 30초보다 길게 |
| 워크플로가 CodeDeploy 시작만 확인 | 실패해도 Actions 성공 | 배포 결과까지 대기 |

`github-actions-deploy.yml`은 운영 워크플로의 참고용 사본입니다. 테스트를 운영 설정(`application.yml`) 생성보다 앞에 둬서, 테스트가 운영 DB에 닿을 수 있는 경로를 구조적으로 없앴습니다. 이 저장소에서 실제로 도는 CI는 `.github/workflows/test.yml`입니다.

## 추가 사례. 지표는 버려도 되게, 본 기능은 막지 않게

`root.showcase.statistic`

앱이 행동 이벤트를 보내지 않는다는 것을 확인하고, 앱 배포 없이 서버 API가 성공하는 순간 기록하게 바꿨습니다.

- `RootEventWriter`는 전용 풀(`eventTaskExecutor`)에서 비동기로 저장합니다. 중복 확인(Redis `SET NX`, 사용자별 30초 창) 동안 DB 커넥션을 잡지 않고, 커넥션은 `save` 동안만 씁니다. Redis가 죽으면 유실보다 과다 집계를 택합니다.
- `ThrottledDiscardPolicy`: 실행기가 포화되면 이벤트를 버리고, 버린 건수는 10초마다 한 번만 경고합니다. 메타데이터 풀(`CallerRunsPolicy`)과 일부러 반대로 설계했습니다. 지표는 잃어도 되지만 링크는 잃으면 안 됩니다.

## 운영 코드와 다른 점

- 썸네일 S3 업로드는 `ThumbnailStoreService` 인터페이스와 원본 URL을 그대로 돌려주는 `PassThroughThumbnailStore`로 바꿨습니다.
- 이벤트를 기록하는 컨트롤러(폴더·콘텐츠·사용자)는 넣지 않았습니다. `RootEventService.record(userId, type)`가 그 입구입니다.
- Swagger·인증·Actuator 설정은 뺐습니다.
- 관측 스택(Alloy·Loki·Grafana) 설정과 대시보드는 넣지 않았습니다. 구성은 1절의 '어떻게 쟀나'에 적었습니다.
