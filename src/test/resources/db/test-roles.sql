CREATE ROLE vendora_app LOGIN PASSWORD 'vendora_app_test';
GRANT USAGE ON SCHEMA public TO vendora_app;
-- Same default privileges as production, so a REVOKE in a migration is tested for real.
ALTER DEFAULT PRIVILEGES FOR ROLE test IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO vendora_app;
