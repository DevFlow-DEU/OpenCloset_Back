# Open Closet 출시 전 체크리스트

2026-12-15 저장소 기준. 운영 환경은 별도 확인이 필요하다. 배포 설정은 다음 푸시 전에 먼저 확인한다.

- [ ] **운영 배포 브랜치 제한** — `.github/workflows/deploy.yml`은 `main`과 `jin_part` 푸시로 실행된다. 개발 브랜치 푸시가 운영 배포로 이어지지 않도록 트리거와 서버 체크아웃 대상을 확인한다.
- [ ] **테스트 실패 시 배포 차단** — 배포 빌드가 `./gradlew clean build -x test`로 테스트를 생략한다. 동일 커밋의 격리된 CI 테스트가 통과해야만 운영 배포가 실행되는지 확인한다.
- [ ] **MariaDB 노출 및 JPA 운영 설정 점검** — `docker-compose.yml`의 `3306:3306` 공개 매핑을 검토하고 DB 접근을 내부망으로 제한한다. `src/main/resources/application.properties`의 `ddl-auto=update`, `show-sql=true`가 운영에서 덮어써지는지 확인한다. 운영 SQL 출력은 끄고, 스키마 변경은 마이그레이션으로 관리한다. 자동 변경을 끄기 전에 `rental_history` 등 신규 테이블 반영을 확인한다.
- [ ] **HTTPS 및 실시간 채팅 연결 확인** — Compose에는 `80:8080`이 설정돼 있다. 앞단 프록시나 로드밸런서에서 TLS를 종료하는지 확인한다. 미구성 시 인증서와 443 연결을 설정한다. 출시용 iOS·Android 앱에서 HTTPS API와 WSS 채팅을 확인한다.
