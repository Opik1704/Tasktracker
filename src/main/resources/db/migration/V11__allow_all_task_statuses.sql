ALTER TABLE tasks DROP CONSTRAINT tasks_status_check;

ALTER TABLE tasks ADD CONSTRAINT tasks_status_check
    CHECK (status IN ('NEW', 'IN_PROGRESS', 'TESTING', 'REVIEW', 'COMPLETED', 'CANCELLED', 'ARCHIVED'));
