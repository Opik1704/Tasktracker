ALTER TABLE tasks ADD COLUMN team_id BIGINT;

ALTER TABLE tasks ADD CONSTRAINT fk_tasks_team
    FOREIGN KEY (team_id) REFERENCES teams(id);

CREATE INDEX idx_tasks_team_id ON tasks(team_id);
