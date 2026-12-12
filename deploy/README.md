# deploy — ทั้งระบบบนเครื่องนี้ (v0.1.0)

รัน API, หน้าร้าน, หลังร้าน, Postgres, Redis และ Caddy ในรูปเดียวกับ production (doc 11) แต่เข้าได้จากเครื่องนี้เท่านั้น
และอีเมลทุกฉบับไปที่ Mailpit ต้องมี repo `vendora_frontend` อยู่ข้าง `vendora_backend`
(ถ้าอยู่ที่อื่น แก้ `WEB_SRC` ใน `.env`)

**ขึ้น VPS จริง อ่าน [PRODUCTION.md](PRODUCTION.md)**

```bash
deploy/scripts/up.sh        # ครั้งแรกสร้าง .env พร้อม secret แบบสุ่มให้ แล้ว build และรอจนทุกตัวพร้อม
deploy/scripts/smoke.sh     # ตรวจว่าระบบที่รันอยู่ใช้ได้จริง
cd deploy && docker compose stop      # หยุด ข้อมูลยังอยู่
```

| หน้า | ที่อยู่ |
|---|---|
| Landing และสมัครร้าน | https://vendora.localhost |
| หลังร้าน | https://vendora.localhost/admin |
| หน้าร้านตัวอย่าง | https://vendora.localhost/s/vendora-coffee |
| อีเมลทั้งหมด | http://127.0.0.1:8027 |

บัญชีตัวอย่างอยู่ใน README ของ repo รหัสผ่านคือ `SEED_DEFAULT_PASSWORD` ใน `deploy/.env.api`

## เบราว์เซอร์เตือนว่าใบรับรองไม่น่าเชื่อถือ

ใบรับรองออกโดย Caddy บนเครื่องนี้เอง ทำครั้งเดียวให้เครื่องเชื่อถือ (ถามรหัสผ่านเครื่อง และต้องทำใหม่หลัง `reset.sh`):

```bash
sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain deploy/caddy-root.crt
```

## Scripts

| คำสั่ง | ทำอะไร |
|---|---|
| `scripts/init-env.sh` | สร้าง `.env` และ `.env.api` ถ้ายังไม่มี ไม่แก้ไฟล์เดิม |
| `scripts/backup.sh` | dump ฐานข้อมูลลง `backups/` และส่งสำเนาเข้ารหัสออกนอกเครื่องถ้าตั้ง `.env.backup` |
| `scripts/restore.sh backups/<ไฟล์> [เลข]` | แทนที่ฐานข้อมูลด้วย dump ไฟล์ที่เสียหรือว่างจะถูกปฏิเสธ และเก็บฐานข้อมูลเดิมไว้ให้ย้อนกลับได้ |
| `scripts/restore-drill.sh <ไฟล์>` | ซ้อมกู้ลงฐานข้อมูลชั่วคราว ไม่แตะของจริง |
| `scripts/offsite.sh list` / `get <ไฟล์>` | ดูและดึงไฟล์ที่อยู่นอกเครื่อง |
| `scripts/backup-key.sh <ที่เก็บกุญแจ>` | สร้างกุญแจเข้ารหัส ทำครั้งเดียวบนเครื่องตัวเอง |
| `test/backup-test.sh` | ทดสอบทั้งหมดนี้กับ container ชั่วคราว |
| `scripts/build-images.sh <เลข> <โดเมน>` | บน Mac: สร้าง image สำหรับ VPS แบบ x86 เก็บเป็นไฟล์เดียว |
| `scripts/load-images.sh <ไฟล์>` / `scripts/deploy.sh <เลข>` | บน VPS: โหลด image แล้ว deploy ย้อนเองถ้าไม่ผ่าน |
| `test/prod-test.sh` | ทดสอบชุด production และ `deploy.sh` บนเครื่องนี้ แยกจาก stack หลัก |
| `scripts/reset.sh` | ลบ stack นี้พร้อมข้อมูลทั้งหมด ต้องพิมพ์ `yes` |

ลบ volume แล้ว แต่เก็บ `.env` เดิมไว้ได้ ในทางกลับกันถ้าลบ `.env` แต่ volume ยังอยู่ API จะเข้าฐานข้อมูลไม่ได้
เพราะรหัสผ่านถูกเขียนลงฐานข้อมูลตั้งแต่ครั้งแรก

## Backup

สำรองเฉพาะ PostgreSQL ส่วน Redis กับใบรับรอง HTTPS สร้างใหม่ได้ และ**รูปบน Cloudinary ยังไม่มีสำเนา**

ตั้งค่าครั้งแรก:

1. บนเครื่องตัวเอง: `brew install openssl rclone` (openssl ที่มากับ macOS ใช้ไม่ได้) แล้ว `scripts/backup-key.sh ~/vendora-backup.key`
   เก็บกุญแจกับ passphrase ไว้ 2 ที่ กุญแจนี้ห้ามอยู่บน VPS และถ้าหายจะเปิดสำเนานอกเครื่องไม่ได้
2. คัดลอก `deploy/backup-public.pem` ไปที่ `deploy/` บน VPS
3. สร้างตัวเฝ้าที่อยู่นอก VPS ซึ่งส่งอีเมลเมื่อไม่มี ping เกิน 8 ชั่วโมง แล้วเก็บ URL ไว้ใส่ในข้อ 4
4. บน VPS: `sudo apt install rclone` แล้ว `install -m 600 .env.backup.example .env.backup` และกรอกค่า
5. ที่ R2 ตั้ง bucket lock กับ lifecycle (ลบเมื่อครบอายุ) ตามตารางด้านล่าง สคริปต์ไม่ลบไฟล์นอกเครื่องเอง
   prefix ต้องมีโฟลเดอร์จาก `BACKUP_REMOTE` นำหน้า เช่น `r2:BUCKET/FOLDER` ใช้ `FOLDER/regular/`
6. เก็บค่าใน `.env`, `.env.api` และ `.env.backup` ไว้ใน password manager เพราะไม่อยู่ใน backup
7. รัน `scripts/backup.sh` บน VPS หนึ่งครั้ง แล้วดู `scripts/offsite.sh list` **จากเครื่องตัวเอง** ต้องเห็นไฟล์ครบ 3 ชุด
8. `crontab -e` แล้วใส่:

```
30 3,9,15,21 * * *  ~/vendora/deploy/scripts/backup.sh >> ~/vendora-backup.log 2>&1
```

| โฟลเดอร์นอกเครื่อง | เก็บ | บน VPS |
|---|---|---|
| `regular/` ทุก 6 ชั่วโมง | 7 วัน | 2 วัน |
| `daily/` ชุดแรกของวัน | 30 วัน | 7 วัน |
| `weekly/` ชุดแรกของสัปดาห์ | 56 วัน | - |
| `labelled/` เช่นก่อน deploy | 30 วัน | `pre-deploy-*` 30 วัน ชื่ออื่นไม่ลบ |

ถ้าชุด `daily/` หรือ `weekly/` ที่ส่งไว้เสีย รอบถัดไปจะส่งชุดใหม่โดยต่อเวลาไว้ท้ายชื่อ เพราะไฟล์เดิมถูกล็อก
`backups/sent.txt` จดว่าชุดไหนถึงปลายทางครบแล้ว

**ขนาดสูงสุด 1 GB ต่อ dump** เกินนี้ `backup.sh` จะจบด้วย error และไม่ส่ง (dump ยังอยู่ใน `backups/`, `deploy.sh` จะหยุดด้วย)
เพราะ openssl ถอดรหัสไฟล์เกินราว 2 GB ไม่ได้ และใช้ RAM ราว 5 เท่าของไฟล์ `backup.sh` เริ่มเตือนที่ 70% ให้เปลี่ยนเป็นแบ่งไฟล์ก่อนเข้ารหัสก่อนถึงจุดนั้น
ถ้าเกินไปแล้ว ไฟล์เก่าใน `backups/` จะไม่ถูกลบเองด้วย ต้องลบเองก่อนดิสก์เต็ม
**ให้ถอดรหัสบนเครื่องตัวเองเสมอ** บน VPS RAM ไม่พอ และกุญแจไม่ควรไปอยู่ที่นั่น

ซ้อมกู้เดือนละครั้งบนเครื่องตัวเอง (ต้องมี `.env.backup` และ Docker):

```bash
scripts/offsite.sh list
scripts/offsite.sh get daily/<ไฟล์>
BACKUP_KEY=~/vendora-backup.key scripts/restore-drill.sh backups/offsite/<ไฟล์>
```

VPS พังทั้งเครื่อง (**เปลี่ยน DNS เป็นขั้นเกือบท้าย** ไม่เช่นนั้นลูกค้าจะเข้าฐานข้อมูลที่ยังว่าง):

1. เตรียมเครื่องใหม่ตามข้อ 1 ของ `PRODUCTION.md` แล้วใส่ `.env`, `.env.api`, `.env.backup` และ `backup-public.pem` เดิม
   ลบเลขหลัง `VENDORA_TAG=` ออก **ยังไม่เปิด cron** ไม่เช่นนั้นฐานข้อมูลว่างจะกลายเป็นชุด daily และ weekly ของรอบนั้น
2. `scripts/load-images.sh` แล้ว `scripts/deploy.sh` ด้วยเวอร์ชันเดิม จะเตือนว่าไม่มีใบรับรองเพราะ DNS ยังไม่ชี้มา ซึ่งปกติ
3. บนเครื่องตัวเอง: `scripts/offsite.sh get daily/<ไฟล์>` แล้ว
   `BACKUP_KEY=~/vendora-backup.key scripts/decrypt-backup.sh backups/offsite/<ไฟล์> backups/vendora.dump`
4. บน VPS: `mkdir -p backups` ส่ง `backups/vendora.dump` ไปที่ `deploy/backups/` แล้วรัน `scripts/restore.sh backups/vendora.dump`
5. ดูว่าข้อมูลกลับมา เช่น `docker compose exec postgres psql -U postgres -d vendora -c 'SELECT count(*) FROM companies'`
6. เปลี่ยน A record ไปที่ IP ใหม่ รอจน `dig +short โดเมน` ตอบ IP ใหม่ แล้ว `docker compose restart caddy` เพื่อขอใบรับรองทันที
7. เปิดเว็บตรวจอีกครั้ง ลบ `backups/vendora.dump` **ทั้งสองเครื่อง** เพราะไม่ได้เข้ารหัส แล้วเปิด cron

`restore.sh` เก็บฐานข้อมูลก่อนหน้าไว้ในชื่อ `vendora_before_restore_...` และพิมพ์คำสั่งย้อนกลับกับคำสั่งลบให้ ทุกครั้งที่ restore
หรือย้อนกลับจะเก็บเพิ่มอีกหนึ่งฐาน ให้ลบเมื่อแน่ใจแล้ว ดูรายชื่อด้วย `docker compose exec postgres psql -U postgres -l`

## ต่างจาก doc 11 ตรงไหน

- ไม่มี volume `uploads` และ `/files` เพราะรูปอยู่บน Cloudinary (VDR-120) ใส่ `CLOUDINARY_URL` ใน `.env.api` ถึงจะอัปโหลดได้
- CSP ตั้งที่ Caddy และอนุญาตรูปจาก `res.cloudinary.com` ส่วนหน้าร้านส่ง CSP ของตัวเองที่มี nonce
- รหัสผ่านที่หลาย service ใช้ร่วมกันอยู่ใน `.env` ที่เดียว
- บน Mac ทุกคนที่เข้าจากเครื่องนี้มี IP เดียวกันคือ `172.28.0.1` rate limit จึงนับรวมกัน บน VPS Linux จะเห็น IP จริง
- ยังไม่มี Uptime Kuma และยังไม่ได้ต่อที่เก็บ backup จริง ส่วน Let's Encrypt เตรียมไว้ใน `docker-compose.prod.yml` แต่ยังไม่เคยใช้จริง
