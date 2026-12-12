# CLAUDE.md

## ห้ามแตะโปรเจกต์อื่น

ทำงานเฉพาะใน repo นี้ (`vendora_backend`) เท่านั้น เครื่องนี้มีโปรเจกต์อื่นอยู่ด้วย เช่น `kgov-*`

- ห้ามแก้ สร้าง หรือลบไฟล์นอก repo นี้ (ยกเว้น scratchpad, memory ของ Claude และ `../vendora_frontend` ที่ทีมนี้ทำงาน frontend ด้วยตั้งแต่ 2026-12-12)
- Docker: จัดการได้เฉพาะ compose project `vendora-dev` ห้าม start, stop, ลบ หรือแก้ container, volume, network และ database ของโปรเจกต์อื่น
- ข้อยกเว้น: สร้าง container ชั่วคราวของ Vendora เพื่อทดสอบได้ ใช้เฉพาะ image ของ Vendora หรือ image สาธารณะที่มีในเครื่องแล้ว ตั้งชื่อให้มีคำว่า `test` เช่น `vendora-backup-test` (ยกเว้นที่ Testcontainers สร้าง) ลบด้วยชื่อเต็มเท่านั้น ห้ามลบด้วย filter `vendora-` เพราะโดน `vendora` และ `vendora-dev` ด้วย **ใช้เสร็จต้องลบ container, volume, network และ image ที่ตัวเองสร้างทุกครั้ง แม้เทสต์จะล้ม** แล้วเช็กว่าไม่มีอะไรค้าง
- ห้ามใช้คำสั่งที่กระทบทั้งเครื่อง เช่น `docker system prune`, `docker volume prune`, `docker stop $(docker ps -q)`
- ถ้างานจำเป็นต้องยุ่งกับโปรเจกต์อื่น เช่น port ชนกัน ให้หยุดและถามผู้ใช้ก่อน
