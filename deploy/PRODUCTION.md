# ขึ้น production บน VPS เครื่องเดียว

สำหรับ Ubuntu 24.04 x86, RAM 3 GB, 2 vCPU, ดิสก์ 50 GB, ไม่เกิน 10 ร้าน ใช้ `docker-compose.yml` ชุดเดียวกับในเครื่อง
แล้วทับด้วย `docker-compose.prod.yml` ซึ่ง `.env` บน VPS เลือกให้เองผ่าน `COMPOSE_FILE`

| | RAM สูงสุด (MB) | ค่าที่ตั้งคู่กัน |
|---|---|---|
| api | 1000 | heap 512, metaspace 192, code cache 96, DB pool 10 |
| postgres | 640 | `shared_buffers` 160, `max_connections` 30 |
| storefront | 320 | Node heap 192 |
| redis | 128 | `maxmemory` 64 |
| caddy | 128 | |
| **รวม** | **2216** | เหลือราว 850 ให้ Ubuntu, Docker และ cron |

## 1. เตรียมเครื่อง (ครั้งเดียว)

**1.1 ผู้ใช้** ทำในฐานะ `root` (`adduser` ถามรหัสผ่าน จึงต้องรันแยกก่อน)

```bash
adduser deploy
```

```bash
usermod -aG sudo deploy
install -d -m 700 -o deploy -g deploy /home/deploy/.ssh
```

จาก Mac ส่ง public key ขึ้นไป แล้ว**เปิดหน้าต่างใหม่ลองเข้าด้วย `deploy` ให้ได้ก่อน**

```bash
ssh root@VPS 'install -m 600 -o deploy -g deploy /dev/stdin /home/deploy/.ssh/authorized_keys' < ~/.ssh/id_ed25519.pub
ssh deploy@VPS 'echo ok'        # ต้องขึ้น ok โดยไม่ถามรหัสผ่านของ deploy ถ้าไม่ได้ ห้ามทำข้อ 1.2
```

**1.2 ปิดการเข้าด้วยรหัสผ่านและ root** ทำใน session `root` เดิมและเปิดค้างไว้จนกว่า `ssh deploy@VPS` จะเข้าได้อีกครั้งหลังรัน
ถ้าเข้าไม่ได้เลย ต้องแก้ผ่าน console บนเว็บของผู้ให้บริการ VPS

```bash
# ใช้ชื่อ 00- เพราะ Ubuntu ใช้ค่าแรกที่เจอ และ image ของ VPS มักมีไฟล์ 50-cloud-init.conf เปิดไว้
printf 'PasswordAuthentication no\nKbdInteractiveAuthentication no\nPermitRootLogin no\n' > /etc/ssh/sshd_config.d/00-vendora.conf
sshd -t && systemctl restart ssh
sshd -T | grep -E '^(passwordauthentication|permitrootlogin)'        # ต้องเป็น no ทั้งคู่
```

**1.3 Firewall, swap และ Docker** (`ufw allow OpenSSH` เปิดเฉพาะพอร์ต 22 ถ้า SSH ใช้พอร์ตอื่นให้เปิดพอร์ตนั้นก่อน `ufw enable`)
ผู้ใช้ในกลุ่ม docker มีสิทธิ์เท่า root จึงมีคนเดียวและเข้าด้วย key เท่านั้น

```bash
apt update && apt -y upgrade
# Firewall, อัปเดตความปลอดภัยอัตโนมัติ, เวลาไทย (cron และชื่อไฟล์ backup ใช้เวลานี้)
ufw default deny incoming && ufw allow OpenSSH && ufw allow 80,443/tcp && ufw allow 443/udp && ufw --force enable
apt install -y fail2ban unattended-upgrades rclone
timedatectl set-timezone Asia/Bangkok

# Swap 2 GB
fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
echo '/swapfile none swap sw 0 0' >> /etc/fstab
echo 'vm.swappiness=10' > /etc/sysctl.d/90-vendora.conf && sysctl --system >/dev/null

# Docker จาก repo ทางการ (ต้องมี Compose 2.24.4 ขึ้นไป)
install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
echo "deb [arch=amd64 signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu noble stable" > /etc/apt/sources.list.d/docker.list
apt update && apt install -y docker-ce docker-ce-cli containerd.io docker-compose-plugin
usermod -aG docker deploy

# จำกัดขนาด log ของทุก container (service ของ Vendora ตั้งไว้ใน compose แล้วด้วย)
echo '{ "log-driver": "json-file", "log-opts": { "max-size": "20m", "max-file": "5" } }' > /etc/docker/daemon.json
systemctl restart docker
```

Docker เปิดพอร์ตข้าม UFW ได้ ห้ามใส่ `ports:` ให้ service อื่นนอกจาก Caddy

**DNS** ควรเสร็จก่อน deploy ครั้งแรก เพราะ Let's Encrypt จำกัดจำนวนครั้งที่ขอพลาด ถ้ายังไม่ชี้มา `deploy.sh` จะผ่านแต่เตือนว่า
ไม่มีใบรับรอง และยังไม่มีใครเปิดเว็บได้ เมื่อ DNS ถูกแล้ว Caddy จะขอใหม่เอง ถ้าไม่อยากรอให้ `docker compose restart caddy`

- A record ของโดเมน → IP ของ VPS ตรวจด้วย `dig +short โดเมน`
- อย่าใส่ AAAA (IPv6) และอย่าเปิด proxy ของ Cloudflare (ใช้ "DNS only") เพราะระบบจะไม่เห็น IP จริงของลูกค้า
  ทุกคนจะถูกนับ rate limit รวมกัน
- SPF, DKIM และ DMARC ตามที่ผู้ให้บริการ SMTP บอก ไม่เช่นนั้นอีเมลจะลง spam

## 2. สร้าง image บน Mac

```bash
deploy/scripts/build-images.sh 0.2.0 example.com      # ได้ deploy/images/vendora-0.2.0.tar.gz
```

- สร้างจาก commit ล่าสุดของทั้งสอง repo งานที่ยังไม่ commit ไม่ถูกรวม ให้ใช้เลขใหม่ทุกครั้ง
- โดเมนถูกฝังในหน้าร้านตอน build เปลี่ยนโดเมนต้อง build ใหม่
- ครั้งแรกจะดาวน์โหลด base image แบบ amd64 จาก Docker Hub และช้ากว่าปกติเพราะจำลอง x86 ไม่มีการส่งอะไรขึ้น registry

ส่งไฟล์ขึ้น VPS (รันที่โฟลเดอร์ `vendora_backend`) คำสั่งแรกส่งเฉพาะไฟล์ที่อยู่ใน git จึงไม่มีทางส่งหรือทับ `.env`:

```bash
git archive HEAD deploy docker | ssh deploy@VPS 'mkdir -p ~/vendora/deploy/images && tar -x -C ~/vendora'
scp deploy/images/vendora-0.2.0.tar.gz deploy@VPS:vendora/deploy/images/
```

## 3. Deploy ครั้งแรก

บน VPS ด้วยผู้ใช้ `deploy`:

```bash
cd ~/vendora/deploy
scripts/init-env.sh prod            # สร้าง .env และ .env.api พร้อม secret แบบสุ่ม
nano .env                           # BASE_DOMAIN, ACME_EMAIL
nano .env.api                       # SMTP_*, MAIL_FROM, CLOUDINARY_URL, BOOTSTRAP_SUPER_ADMIN_*
scripts/load-images.sh images/vendora-0.2.0.tar.gz
scripts/deploy.sh 0.2.0
```

1. เก็บค่าใน `.env` และ `.env.api` ไว้ใน password manager เพราะไม่อยู่ใน backup
2. เข้า `https://โดเมน/admin` ด้วยบัญชี SUPER_ADMIN แล้วลบค่า `BOOTSTRAP_*` ทั้งสองออก และรัน `docker compose up -d api`
3. ตั้ง backup นอกเครื่องและ cron ตามหัวข้อ Backup ใน `README.md` แล้วรัน `scripts/backup.sh` เองหนึ่งครั้ง
   ต้องเห็นคำว่า `sent` **ห้ามเปิดให้ร้านใช้ก่อนขั้นนี้ผ่าน**
4. จากเครื่องอื่น ตรวจว่าเข้าได้เฉพาะพอร์ต 22, 80, 443 เช่น `nc -vz VPS 5432` ต้องเข้าไม่ได้
5. `sudo reboot` หนึ่งครั้ง แล้วดูว่า `docker compose ps` กลับมา healthy ครบเอง

## 4. อัปเดต

ทำข้อ 2 ด้วยเลขใหม่ แล้วบน VPS (เปิด `tmux` ก่อน เผื่อ SSH หลุด):

```bash
cd ~/vendora/deploy
scripts/load-images.sh images/vendora-0.3.0.tar.gz && scripts/deploy.sh 0.3.0
```

`deploy.sh` ทำตามลำดับนี้ ระหว่างเปลี่ยน ระบบหยุดรับ request ช่วงสั้น ๆ จึงควรทำตอนร้านปิด:

1. ตรวจค่าที่จำเป็น, image ครบและเป็นชนิดเดียวกับเครื่อง, โดเมนตรงกับที่ build, Caddyfile ถูกต้อง
2. `backup.sh pre-deploy-<เลข>-<เวลา>` **ถ้า backup ไม่ผ่านจะหยุดทันที** โดยยังไม่เปลี่ยนอะไร
3. เปิดเวอร์ชันใหม่ รอจน healthy แล้วลองเข้า API, หน้าร้าน และหลังร้านผ่าน Caddy
4. ไม่ผ่าน: กลับไปเวอร์ชันก่อนหน้าเอง และจบด้วย error ส่วนเลขใน `.env` จะเปลี่ยนเมื่อผ่านแล้วเท่านั้น

**สิ่งที่การย้อนเวอร์ชันไม่ได้ย้อนให้**

- **Migration ของฐานข้อมูล** ทุก migration จึงต้องใช้กับเวอร์ชันก่อนหน้าได้ ถ้าใช้ไม่ได้ ดูหัวข้อถัดไป
- **ไฟล์ใน `deploy/` ที่ส่งขึ้นไปใหม่** ถ้าไฟล์ใหม่คือสาเหตุ ทั้งสองเวอร์ชันจะล้ม ให้ส่งไฟล์ของเวอร์ชันเก่ากลับขึ้นไปแล้ว deploy เลขเก่า
  commit ของแต่ละเวอร์ชันอยู่ใน image:

  ```bash
  ssh deploy@VPS "docker image inspect -f '{{index .Config.Labels \"org.opencontainers.image.revision\"}}' vendora-api:0.2.0"
  git archive <commit ที่ได้> deploy docker | ssh deploy@VPS 'tar -x -C ~/vendora'
  ```
- ค่าใน `.env` และ `.env.api` ที่แก้เอง

### กลับเวอร์ชันเก่าหลัง deploy ผ่านไปแล้ว

สมมติรัน 0.3.0 อยู่และต้องการกลับ 0.2.0 ให้ทำตามลำดับ:

1. `scripts/deploy.sh 0.2.0` ถ้าผ่านก็จบ ข้อมูลอยู่ครบ
2. ถ้าไม่ผ่าน script จะกลับไป 0.3.0 เอง แปลว่า 0.2.0 ใช้ฐานข้อมูลใหม่ไม่ได้ ต้องใช้ฐานข้อมูลจาก**ก่อน** deploy 0.3.0:

   ```bash
   ls backups/vendora-pre-deploy-0.3.0-*                                     # ชื่อไฟล์คือเวอร์ชันที่กำลังจะเปิดตอนนั้น
   scripts/restore.sh backups/vendora-pre-deploy-0.3.0-<เวลา>.dump 0.2.0     # deploy.sh พิมพ์คำสั่งนี้ไว้ให้แล้ว
   ```

   **ต้องใส่เลขเวอร์ชันท้ายคำสั่ง** ไม่เช่นนั้น 0.3.0 จะเปิดขึ้นมารัน migration ซ้ำ ถ้าไม่มี image ของเลขนั้นจะหยุดก่อนเปลี่ยนอะไร

ข้อมูลที่บันทึกหลัง backup นั้นจะไม่อยู่ในระบบ แต่ไม่หาย เพราะฐานข้อมูลเดิมถูกเก็บในชื่อ `vendora_before_restore_<เวลา>`
`restore.sh` พิมพ์คำสั่งย้อนกลับพร้อมเลขเวอร์ชันที่เข้ากัน และคำสั่งลบให้ ลบเมื่อแน่ใจแล้วเท่านั้น
ดูรายชื่อทั้งหมดด้วย `docker compose exec postgres psql -U postgres -l` ทุกฐานกินดิสก์เท่าฐานข้อมูลเดิม

อื่น ๆ:

- แก้ `.env` หรือ `.env.api`: สำรองไว้ก่อนด้วย `cp -p .env.api .env.api.before` แล้วรัน `deploy.sh` ด้วยเลขเดิม
  ค่าที่ผิดทำให้ API ดับทันที เพราะไม่มีเวอร์ชันอื่นให้ย้อน ให้คัดลอกไฟล์สำรองกลับแล้วรันอีกครั้ง
- แก้ `postgres/postgresql.conf` หรือ `redis/redis.conf` แล้ว ต้อง `docker compose restart postgres redis` เอง
- Caddy, Postgres และ Redis ระบุรุ่นตายตัวใน `docker-compose.prod.yml` จะอัปเดตให้แก้เลขที่นั่น ทดสอบด้วย `test/prod-test.sh` ส่งไฟล์ขึ้น VPS
  แล้วรัน `deploy.sh` เลขเดิม ถ้ามีปัญหาให้ส่งไฟล์เดิมกลับ (Postgres เปลี่ยนได้เฉพาะภายใน 17)
- แต่ละเวอร์ชันใช้ดิสก์ราว 1 GB เก็บเวอร์ชันที่รันกับก่อนหน้าไว้ ลบที่เก่ากว่าทีละตัวด้วย
  `docker image rm vendora-api:เลข vendora-storefront:เลข vendora-backoffice:เลข` และลบไฟล์ใน `images/`

## 5. ดูอาการ

| อยากรู้ | คำสั่ง |
|---|---|
| ทุกตัวทำงานไหม | `docker compose ps` |
| ใช้ RAM เท่าไร | `docker stats --no-stream`, `free -m` |
| เคยถูกปิดเพราะ RAM เต็มไหม | `sudo dmesg -T \| grep -i 'out of memory'` |
| log ของ API | `docker compose logs --tail 100 api` |
| ขอใบรับรองไม่ได้ | `docker compose logs caddy` |
| ดิสก์ | `df -h /`, `docker system df` |

`smoke.sh` ใช้บัญชีตัวอย่างจึงใช้บน production ไม่ได้ ส่วน `reset.sh` ลบข้อมูลทั้งหมด ห้ามใช้บน production
ยังไม่มีตัวเฝ้าเว็บ ควรใช้บริการนอก VPS เปิด `https://โดเมน/api/v1/public/health` ทุกนาที
