# deploy — ทั้งระบบบนเครื่องนี้ (v0.1.0)

รัน API, หน้าร้าน, หลังร้าน, Postgres, Redis และ Caddy ในรูปเดียวกับ production (doc 11) แต่เข้าได้จากเครื่องนี้เท่านั้น
และอีเมลทุกฉบับไปที่ Mailpit ต้องมี repo `vendora_frontend` อยู่ข้าง `vendora_backend`
(ถ้าอยู่ที่อื่น แก้ `WEB_SRC` ใน `.env`)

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
| `scripts/restore.sh backups/<ไฟล์>` | แทนที่ฐานข้อมูลด้วย dump ไฟล์ที่เสียจะไม่ทำให้ข้อมูลเดิมหาย |
| `scripts/restore-drill.sh <ไฟล์>` | ซ้อมกู้ลงฐานข้อมูลชั่วคราว ไม่แตะของจริง |
| `scripts/offsite.sh list` / `get <ไฟล์>` | ดูและดึงไฟล์ที่อยู่นอกเครื่อง |
| `scripts/backup-key.sh <ที่เก็บกุญแจ>` | สร้างกุญแจเข้ารหัส ทำครั้งเดียวบนเครื่องตัวเอง |
| `test/backup-test.sh` | ทดสอบทั้งหมดนี้กับ container ชั่วคราว |
| `scripts/reset.sh` | ลบ stack นี้พร้อมข้อมูลทั้งหมด ต้องพิมพ์ `yes` |

ลบ volume แล้ว แต่เก็บ `.env` เดิมไว้ได้ ในทางกลับกันถ้าลบ `.env` แต่ volume ยังอยู่ API จะเข้าฐานข้อมูลไม่ได้
เพราะรหัสผ่านถูกเขียนลงฐานข้อมูลตั้งแต่ครั้งแรก

## Backup

สำรองเฉพาะ PostgreSQL ส่วน Redis กับใบรับรอง HTTPS สร้างใหม่ได้ และ**รูปบน Cloudinary ยังไม่มีสำเนา**

ตั้งค่าครั้งแรก:

1. บนเครื่องตัวเอง: `scripts/backup-key.sh ~/vendora-backup.key` แล้วเก็บกุญแจกับ passphrase ไว้ 2 ที่
   กุญแจนี้ห้ามอยู่บน VPS และถ้าหายจะเปิดสำเนานอกเครื่องไม่ได้
2. คัดลอก `deploy/backup-public.pem` ไปที่ `deploy/` บน VPS
3. บน VPS: `sudo apt install rclone` แล้วสร้าง `.env.backup` จาก `.env.backup.example`
4. ที่ R2 ตั้ง bucket lock กับ lifecycle (ลบเมื่อครบอายุ) ตามตารางด้านล่าง สคริปต์ไม่ลบไฟล์นอกเครื่องเอง
5. เก็บค่าใน `.env` และ `.env.api` ไว้ใน password manager เพราะไม่อยู่ใน backup
6. `crontab -e` แล้วใส่:

```
30 3,9,15,21 * * *  ~/vendora/deploy/scripts/backup.sh >> ~/vendora-backup.log 2>&1
```

| โฟลเดอร์นอกเครื่อง | เก็บ | บน VPS |
|---|---|---|
| `regular/` ทุก 6 ชั่วโมง | 7 วัน | 2 วัน |
| `daily/` ชุดแรกของวัน | 30 วัน | 7 วัน |
| `weekly/` ชุดแรกของสัปดาห์ | 56 วัน | - |
| `labelled/` เช่นก่อน deploy | 30 วัน | `pre-deploy-*` 30 วัน ชื่ออื่นไม่ลบ |

ซ้อมกู้เดือนละครั้งบนเครื่องตัวเอง (ต้องมี `.env.backup` และ Docker):

```bash
scripts/offsite.sh list
scripts/offsite.sh get daily/<ไฟล์>
BACKUP_KEY=~/vendora-backup.key scripts/restore-drill.sh backups/offsite/<ไฟล์>
```

VPS พังทั้งเครื่อง: ติดตั้งเครื่องใหม่ ใส่ `.env` และ `.env.api` เดิม รัน `up.sh` แล้วถอดรหัสบนเครื่องตัวเองด้วย
`scripts/decrypt-backup.sh <ไฟล์>.cms vendora.dump` ส่ง `vendora.dump` ขึ้นไป และรัน `scripts/restore.sh`

## ต่างจาก doc 11 ตรงไหน

- ไม่มี volume `uploads` และ `/files` เพราะรูปอยู่บน Cloudinary (VDR-120) ใส่ `CLOUDINARY_URL` ใน `.env.api` ถึงจะอัปโหลดได้
- CSP ตั้งที่ Caddy และอนุญาตรูปจาก `res.cloudinary.com` ส่วนหน้าร้านส่ง CSP ของตัวเองที่มี nonce
- รหัสผ่านที่หลาย service ใช้ร่วมกันอยู่ใน `.env` ที่เดียว
- บน Mac ทุกคนที่เข้าจากเครื่องนี้มี IP เดียวกันคือ `172.28.0.1` rate limit จึงนับรวมกัน บน VPS Linux จะเห็น IP จริง
- ยังไม่มี Let's Encrypt, Uptime Kuma และยังไม่ได้ต่อที่เก็บ backup จริง ต้องได้รับอนุมัติแยกก่อน
