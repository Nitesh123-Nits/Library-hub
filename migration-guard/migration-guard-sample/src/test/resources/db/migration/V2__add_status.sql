ALTER TABLE loan ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'PENDING';

-- migration-guard: allow drop-column because version 1.4 stopped using it
ALTER TABLE loan DROP COLUMN note;
