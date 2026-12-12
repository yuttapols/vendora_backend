# vendora-api

Backend ของ Vendora (Spring Boot 4.1, Java 25, PostgreSQL 17, Redis 7) — สเปกอยู่ที่ repo `vendora_document`

## รันบนเครื่อง

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
cp .env.example .env                                # ค่า dev; เติม JWT_SECRET_CURRENT / GUEST_COOKIE_SECRET ด้วย openssl rand -base64 48
docker compose -f docker-compose.dev.yml up -d      # postgres:17, redis:7.4, mailpit (http://localhost:8025)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

- Health: `http://localhost:8080/api/v1/public/health`
- Swagger (dev): `http://localhost:8080/api/v1/docs`
- หยุด dev stack: `docker compose -f docker-compose.dev.yml down`

## ตรวจก่อน commit

```bash
scripts/ci-local.sh      # spotless:check + test (Testcontainers ต้องมี Docker) + jacoco
./mvnw spotless:apply    # จัด format
```

## Log

- dev/test: console แบบอ่านง่าย `เวลา LEVEL [requestId] c=companyId u=userId logger - ข้อความ`
- sit/prod: JSON ทั้ง console และไฟล์ `logs/vendora-api.log` (หมุนไฟล์ 50MB, เก็บ 14 วัน) — ตั้ง `LOG_DIR` เพื่อเปลี่ยนที่เก็บ
