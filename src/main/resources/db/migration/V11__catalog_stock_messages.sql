-- V11: messages for Iteration 2 (ER-003-008 STOCK_OUT_OF_RANGE, ER-001-014 PERMISSION_DENIED).
-- {0} in STOCK_OUT_OF_RANGE is the current stock.
INSERT INTO app_messages (message_key, locale, category, message) VALUES
    ('error.STOCK_OUT_OF_RANGE', 'th', 'ERROR', 'ปรับสต็อกไม่ได้ คงเหลือต้องอยู่ระหว่าง 0 ถึง 1,000,000 (ตอนนี้มี {0})'),
    ('error.STOCK_OUT_OF_RANGE', 'en', 'ERROR', 'Stock must stay between 0 and 1,000,000 (currently {0}).'),
    ('error.PERMISSION_DENIED', 'th', 'ERROR', 'คุณไม่มีสิทธิ์ทำรายการนี้ กรุณาติดต่อผู้ดูแลร้าน'),
    ('error.PERMISSION_DENIED', 'en', 'ERROR', 'You do not have permission to do this. Please contact the shop admin.')
ON CONFLICT (message_key, locale) DO NOTHING;

-- Validation messages for catalog and stock rules that span several fields.
INSERT INTO app_messages (message_key, locale, category, message) VALUES
    ('validation.noControlChars', 'th', 'VALIDATION', 'ห้ามมีอักขระควบคุม'),
    ('validation.noControlChars', 'en', 'VALIDATION', 'Must not contain control characters.'),
    ('validation.notZero', 'th', 'VALIDATION', 'ต้องไม่เป็น 0'),
    ('validation.notZero', 'en', 'VALIDATION', 'Must not be 0.'),
    ('validation.ids.incomplete', 'th', 'VALIDATION', 'ต้องส่งรหัสของทุกหมวดที่มีอยู่ หมวดละหนึ่งครั้ง'),
    ('validation.ids.incomplete', 'en', 'VALIDATION', 'Send every category id exactly once.'),
    ('validation.ids.duplicate', 'th', 'VALIDATION', 'มีรหัสซ้ำกัน'),
    ('validation.ids.duplicate', 'en', 'VALIDATION', 'Ids must not repeat.'),
    ('validation.option.minAboveMax', 'th', 'VALIDATION', 'จำนวนขั้นต่ำต้องไม่มากกว่าจำนวนสูงสุด'),
    ('validation.option.minAboveMax', 'en', 'VALIDATION', 'Minimum must not exceed maximum.'),
    ('validation.option.maxAboveOptions', 'th', 'VALIDATION', 'จำนวนสูงสุดต้องไม่เกินจำนวนตัวเลือก'),
    ('validation.option.maxAboveOptions', 'en', 'VALIDATION', 'Maximum must not exceed the number of options.'),
    ('validation.dateRange', 'th', 'VALIDATION', 'วันที่เริ่มต้องไม่อยู่หลังวันที่สิ้นสุด'),
    ('validation.dateRange', 'en', 'VALIDATION', 'Start date must not be after end date.'),
    ('validation.cursor', 'th', 'VALIDATION', 'ข้อมูลหน้าถัดไปไม่ถูกต้อง กรุณาโหลดใหม่'),
    ('validation.cursor', 'en', 'VALIDATION', 'Invalid page cursor. Please reload.'),
    ('validation.stock.restockPositive', 'th', 'VALIDATION', 'จำนวนที่เติมต้องมากกว่า 0'),
    ('validation.stock.restockPositive', 'en', 'VALIDATION', 'Restock quantity must be greater than 0.')
ON CONFLICT (message_key, locale) DO NOTHING;
