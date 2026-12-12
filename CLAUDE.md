# CLAUDE.md

## ห้ามแตะโปรเจกต์อื่น

ทำงานเฉพาะใน repo นี้ (`vendora_backend`) เท่านั้น เครื่องนี้มีโปรเจกต์อื่นอยู่ด้วย เช่น `kgov-*`

- ห้ามแก้ สร้าง หรือลบไฟล์นอก repo นี้ (ยกเว้น scratchpad และ memory ของ Claude)
- Docker: จัดการได้เฉพาะ compose project `vendora-dev` ห้าม start, stop, ลบ หรือแก้ container, volume, network และ database ของโปรเจกต์อื่น
- ห้ามใช้คำสั่งที่กระทบทั้งเครื่อง เช่น `docker system prune`, `docker volume prune`, `docker stop $(docker ps -q)`
- ถ้างานจำเป็นต้องยุ่งกับโปรเจกต์อื่น เช่น port ชนกัน ให้หยุดและถามผู้ใช้ก่อน
