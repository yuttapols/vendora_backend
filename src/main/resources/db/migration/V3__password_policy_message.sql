UPDATE app_messages SET message = 'รหัสผ่านต้องมี 8–72 ตัว มีทั้งตัวอักษรและตัวเลข และต้องไม่เดาง่ายหรือเหมือนอีเมล', updated_at = now()
WHERE message_key = 'error.PASSWORD_POLICY' AND locale = 'th';
UPDATE app_messages SET message = 'Use 8–72 characters with letters and numbers. Avoid common passwords and your email.', updated_at = now()
WHERE message_key = 'error.PASSWORD_POLICY' AND locale = 'en';
