# vendora-api

Backend ของ Vendora (Spring Boot 4.1, Java 25, PostgreSQL 17, Redis 7) — สเปกอยู่ที่ repo `vendora_document`

## รันบนเครื่อง

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
docker compose -f docker-compose.dev.yml up -d      # postgres:17, redis:7.4, mailpit (http://localhost:8026)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

- พอร์ต dev: Postgres 5433, Redis 6380, SMTP 1026 (ตั้งให้ไม่ชนกับ project อื่นบนเครื่อง)
- profile `dev` มีค่าเริ่มต้นครบ ไม่ต้องตั้ง env; `.env.example` คือรายการตัวแปรทั้งหมดสำหรับ sit/prod
- Health: `http://localhost:8080/api/v1/public/health`
- Swagger (dev): `http://localhost:8080/api/v1/docs`
- หยุด dev stack: `docker compose -f docker-compose.dev.yml down`

## รันทั้งระบบบนเครื่อง (local stack)

API + หน้าร้าน + หลังร้าน + Postgres + Redis + Caddy + Mailpit ในรูปเดียวกับ production (compose project `vendora`, ไฟล์อยู่ใน `deploy/`)
ต้องมี repo `vendora_frontend` อยู่ข้าง repo นี้

```bash
deploy/scripts/up.sh        # ครั้งแรกสร้าง .env และ .env.api พร้อม secret สุ่มให้ แล้ว build และรอจนพร้อม
deploy/scripts/smoke.sh     # ตรวจระบบที่รันอยู่จากภายนอก
cd deploy && docker compose stop     # หยุด ข้อมูลยังอยู่
```

| หน้า | ที่อยู่ |
|---|---|
| Landing และสมัครร้าน | https://vendora.localhost |
| หลังร้าน / console ของ SUPER_ADMIN | https://vendora.localhost/admin |
| หน้าร้านตัวอย่าง | https://vendora.localhost/s/vendora-coffee |
| Mailpit (อีเมลทั้งหมด) | http://127.0.0.1:8027 |

- บัญชี seed เป็นชุดเดียวกับตารางด้านล่าง ส่วนรหัสผ่านคือ `SEED_DEFAULT_PASSWORD` ในไฟล์ `deploy/.env.api` (ไฟล์นี้ไม่ถูก commit)
- เบราว์เซอร์เตือนใบรับรอง: ดูวิธีเชื่อถือใบรับรองของ Caddy ใน [deploy/README.md](deploy/README.md)
- **E2E ยังไม่มี**: Iteration 1 ปิดโดยไม่มีชุด E2E อัตโนมัติ ผู้ใช้ทดสอบมือบน stack นี้เอง (ใช้ `smoke.sh` และ `scripts/ci-local.sh` เป็นด่านอัตโนมัติ)
- ขึ้น VPS จริงดู [deploy/PRODUCTION.md](deploy/PRODUCTION.md)

## ข้อมูลตัวอย่าง (dev/sit)

profile `dev` seed ให้เองด้วยรหัสเริ่มต้นของ dev (ดู `application-dev.yml`) — รันซ้ำได้ ร้านที่มี slug อยู่แล้วจะถูกข้าม
profile `sit` ไม่มีค่าเริ่มต้น ต้องตั้ง `SEED_DEFAULT_PASSWORD` เอง (ไม่ตั้ง = ไม่ seed)

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

| บัญชี | role | ร้าน |
|---|---|---|
| `super@vendora.local` | SUPER_ADMIN | — |
| `owner.coffee@vendora.local` / `staff.coffee@vendora.local` | ADMIN_COMPANY / EMPLOYEE | `vendora-coffee` (RETAIL_QUEUE, PromptPay + เงินสด) |
| `owner.somtam@vendora.local` / `staff.somtam@vendora.local` | ADMIN_COMPANY / EMPLOYEE | `baan-somtam` (DINE_IN_TABLE, โอนธนาคาร + เงินสด) |

ทุกบัญชีใช้รหัสผ่านเดียวกัน (เปลี่ยนได้ด้วย `SEED_DEFAULT_PASSWORD` ก่อน seed ครั้งแรก; บน local stack ค่าอยู่ใน `deploy/.env.api`)

**SUPER_ADMIN คนแรกของ environment จริง**: ตั้ง `BOOTSTRAP_SUPER_ADMIN_EMAIL` + `BOOTSTRAP_SUPER_ADMIN_PASSWORD`
ตอน start ครั้งแรก (ทุก profile) — สร้างให้เฉพาะตอนที่ยังไม่มี SUPER_ADMIN เลย จากนั้นลบ env ออกได้

- Mailpit (อีเมลทั้งหมดของ dev): `http://localhost:8026`
- Swagger (dev): `http://localhost:8080/api/v1/docs` — OpenAPI JSON: `/api/v1/docs/openapi.json`
- `scripts/export-openapi.sh` สร้าง `target/openapi.json` แล้วคัดลอกไปที่ `../vendora_frontend/packages/api-client/openapi.json`
  (เปลี่ยนปลายทางด้วย `OPENAPI_TARGET`)

## รูปภาพ (Cloudinary)

- ใส่ `CLOUDINARY_URL` (API key เฉพาะของ backend ห้ามใช้ Root) และ `VENDORA_ENV=dev|sit|prod` ใน `.env`
  ไม่ใส่ `CLOUDINARY_URL` = แอปรันได้ปกติ แต่การอัปโหลดตอบ `ER-000-010`
- profile `prod` กับ `VENDORA_ENV=prod` ต้องมาคู่กัน และ `prod` ต้องเป็น profile เดียว ไม่งั้นแอปไม่เริ่ม
- ขนาดไฟล์สูงสุดและรอบของ job แก้ที่ `vendora.images.*` ใน `application.yml`
- test ปกติไม่ต่อ Cloudinary จริง ทดสอบของจริงด้วย
  `CLOUDINARY_LIVE_TEST=true CLOUDINARY_URL=... ./mvnw test -Dtest=CloudinaryLiveTest`

## Deploy บน VPS เครื่องเดียว

- backend เป็น instance เดียว: lockout/rate limit/cache อยู่ใน Redis ตัวเดียวกันบนเครื่อง, outbox poll ใน process
- ค่าเริ่มต้นคือ **same-origin**: Caddy เสิร์ฟ frontend และ `/api` บนโดเมนเดียว ไม่ต้องตั้ง CORS
- ถ้าวาง frontend บน Cloudflare Pages ให้ใช้ custom domain ใต้โดเมนเดียวกับ API (เช่น frontend `app.example.com`,
  API `api.example.com`) แล้วตั้ง `CORS_ALLOWED_ORIGINS=https://app.example.com` — cookie refresh เป็น `SameSite=Strict`
  จึงใช้ได้เฉพาะ same-site; โดเมน `*.pages.dev` เป็น cross-site, cookie refresh จะไม่ถูกส่ง
- `DB_POOL_MAX` (ค่าเริ่มต้น 20) ลดได้ถ้าเครื่องเล็ก

## ตรวจก่อน commit

```bash
scripts/ci-local.sh      # spotless:check + test (Testcontainers ต้องมี Docker) + jacoco
./mvnw spotless:apply    # จัด format
```

## Log

- dev/test: console แบบอ่านง่าย `เวลา LEVEL [requestId] c=companyId u=userId logger - ข้อความ`
- sit/prod: JSON ทั้ง console และไฟล์ `logs/vendora-api.log` (หมุนไฟล์ 50MB, เก็บ 14 วัน) — ตั้ง `LOG_DIR` เพื่อเปลี่ยนที่เก็บ
